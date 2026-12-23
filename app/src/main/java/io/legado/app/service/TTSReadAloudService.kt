package io.legado.app.service

import android.app.PendingIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.lifecycleScope
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.help.MediaHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.i18n.androidAppString
import io.legado.app.help.tts.GaplessSpeechQueue
import io.legado.app.help.tts.SystemTtsEngineInfo
import io.legado.app.help.tts.TextToSpeechEngine
import io.legado.app.model.ReadAloud
import io.legado.app.utils.LogUtils
import io.legado.app.utils.servicePendingIntent
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 本地朗读
 */
class TTSReadAloudService : BaseReadAloudService() {

    private var engine: TextToSpeechEngine? = null
    private var speakJob: Coroutine<*>? = null

    /** 段间无缝: 念当前段时预排下一段。引擎的 stop / 重建必须同时 [GaplessSpeechQueue.clear]。 */
    private val speechQueue = GaplessSpeechQueue(AppConst.APP_TAG) { text, utteranceId, flush ->
        val engine = engine ?: return@GaplessSpeechQueue false
        val result = if (flush) engine.speak(text, utteranceId) else engine.enqueue(text, utteranceId)
        result != TextToSpeech.ERROR
    }

    /** 引擎初始化代次: 写侧在 @Synchronized 的 initEngine/play 内, 读侧在 TTS 进度回调的 binder
     *  线程 (拦旧引擎的迟到回调), 故需要可见性。 */
    @Volatile
    private var engineGeneration = 0L

    private var initializedEngineName: String? = null
    private val TAG = "TTSReadAloudService"

    override fun onCreate() {
        super.onCreate()
        try {
            initEngine()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLog.put("${androidAppString("tts_init_failed")}\n$e", e, true)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        engine?.shutdown()
        engine = null
    }

    /**
     * 用当前 [ReadAloud.ttsEngine] 配置创建一个新的引擎。
     * 引擎名变化(切换系统 TTS / 切换 HTTP TTS)时需要重新调用。
     */
    @Synchronized
    private fun initEngine() {
        val engineName = SystemTtsEngineInfo.packageNameOf(ReadAloud.ttsEngine)
        val generation = ++engineGeneration
        speakJob?.cancel()
        speakJob = null
        speechQueue.clear()
        engine?.stop()
        engine?.shutdown()
        LogUtils.d(TAG, "initEngine name:$engineName")
        val created = TextToSpeechEngine(engineName).apply {
            progressListener = TTSUtteranceListener(generation)
            onInitFailed = { toastOnUi(androidAppString("tts_init_failed")) }
        }
        engine = created
        initializedEngineName = engineName
        // 不能放进就绪回调: 就绪前到达的 play() 会用自己的回调顶掉它, 语速就丢了
        upSpeechRate()
        created.ensureReady(
            block = {
                if (engine !== created || generation != engineGeneration) return@ensureReady
                if (readAloudController.state.value == ReadAloudControllerShared.ReadAloudState.PLAYING) play()
            },
            onError = {
                if (engine === created && generation == engineGeneration) {
                    readAloudController.reportError(androidAppString("tts_init_failed"))
                }
            },
        )
    }

    @Synchronized
    override fun play() {
        val configuredName = SystemTtsEngineInfo.packageNameOf(ReadAloud.ttsEngine)
        if (engine == null || configuredName != initializedEngineName) {
            initEngine()
            return
        }
        val engine = engine ?: return
        if (!engine.isReady) {
            engine.ensureReady(block = { if (this.engine === engine) play() })
            return
        }
        if (!requestFocus()) return
        if (currentPlaybackText.isEmpty()) {
            AppLog.putDebug("朗读列表为空")
            readBook?.readAloud()
            return
        }
        super.play()
        MediaHelp.playSilentSound(this@TTSReadAloudService)
        speakJob?.cancel()
        speakJob = execute {
            LogUtils.d(TAG, "朗读列表大小 ${readAloudController.playbackQueue.snapshot.contentList.size}")
            LogUtils.d(TAG, "朗读页数 ${textChapter?.pageSize}")
            val token = currentPlaybackToken
            when (speechQueue.play(currentPlaybackText, token, upcomingParagraph())) {
                GaplessSpeechQueue.PlayResult.SPEAKING -> Unit
                GaplessSpeechQueue.PlayResult.ALREADY_FINISHED -> paragraphCompleted(token)
                GaplessSpeechQueue.PlayResult.REJECTED -> {
                    // 失败先停旧播放并作废本轮；重新初始化完成后 controller 会重放当前段。
                    engine.stop()
                    initEngine()
                }
            }
        }.onError {
            AppLog.put("tts朗读出错\n${it.localizedMessage}", it, true)
        }
    }

    override fun playStop() {
        speechQueue.clear()
        engine?.stop()
    }

    /** 当前段之后第一个可朗读段 (本章内); 没有则为 null。 */
    private fun upcomingParagraph(): String? {
        val playback = readAloudController.playbackQueue.snapshot
        return playback.contentList.asSequence()
            .drop(playback.nowSpeak + 1)
            .firstOrNull { !it.matches(AppPattern.notReadAloudRegex) }
    }

    private fun paragraphCompleted(token: Long) {
        lifecycleScope.launch(Dispatchers.Main) {
            readAloudController.paragraphCompleted(token)
        }
    }

    /**
     * 更新朗读速度
     */
    override fun upSpeechRate(reset: Boolean) {
        if (AppConfig.ttsFlowSys) {
            if (reset) initEngine()
        } else {
            val rate = (AppConfig.ttsSpeechRate + 5) / 10f
            engine?.setSpeechRate(rate)
        }
    }

    private inner class TTSUtteranceListener(
        private val generation: Long,
    ) : UtteranceProgressListener() {

        private val TAG = "TTSUtteranceListener"

        override fun onStart(s: String) {
            if (generation != engineGeneration || speechQueue.tokenOf(s) == null) return
            // 一次取快照: 段下标/段文本/已读位置必须同源 (本回调在 TTS binder 线程, 切章在调用方线程)
            val playback = readAloudController.playbackQueue.snapshot
            LogUtils.d(
                TAG,
                "onStart nowSpeak:${playback.nowSpeak} pageIndex:${readBook?.durPageIndexValue} utteranceId:$s"
            )
            textChapter ?: return
            val paragraph = playback.currentParagraph() ?: return
            if (paragraph.matches(AppPattern.notReadAloudRegex)) nextParagraph(s)
            // 进度发布与翻页联动由共享层订阅 speakPosition/paragraphIndex 驱动, 引擎回调不再自算位置
        }

        override fun onDone(s: String) {
            if (generation != engineGeneration) return
            LogUtils.d(TAG, "onDone utteranceId:$s")
            nextParagraph(s)
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            if (generation != engineGeneration) return
            val token = speechQueue.tokenOf(utteranceId) ?: return
            super.onRangeStart(utteranceId, start, end, frame)
            val playback = readAloudController.playbackQueue.snapshot
            LogUtils.d(
                TAG,
                "onRangeStart nowSpeak:${playback.nowSpeak} pageIndex:${readBook?.durPageIndexValue} utteranceId:$utteranceId " +
                    "start:$start end:$end frame:$frame"
            )
            textChapter ?: return
            // 位置合成 (段起点+段内偏移) 只在共享层做一份; 旧轮次由令牌校验挡掉
            readAloudController.reportEngineRangeStart(token, start)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            if (generation != engineGeneration) return
            LogUtils.d(
                TAG,
                "onError nowSpeak:${readAloudController.playbackQueue.snapshot.nowSpeak} pageIndex:${readBook?.durPageIndexValue} utteranceId:$utteranceId " +
                    "errorCode:$errorCode"
            )
            nextParagraph(utteranceId)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(s: String) {
            if (generation != engineGeneration) return
            LogUtils.d(
                TAG,
                "onError nowSpeak:${readAloudController.playbackQueue.snapshot.nowSpeak} pageIndex:${readBook?.durPageIndexValue} s:$s"
            )
            nextParagraph(s)
        }

        /**
         * 推进到下一段;若已到末尾则切下一章。预排段先记账, 等控制器认领时再推进。
         */
        private fun nextParagraph(utteranceId: String?) {
            speechQueue.finish(utteranceId)?.let(::paragraphCompleted)
        }
    }

    override fun aloudServicePendingIntent(actionStr: String): PendingIntent? {
        return servicePendingIntent<TTSReadAloudService>(actionStr)
    }
}
