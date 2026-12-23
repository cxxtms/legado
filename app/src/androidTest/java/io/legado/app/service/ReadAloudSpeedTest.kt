package io.legado.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.help.config.AppConfig
import io.legado.app.help.tts.installedTtsEngines
import io.legado.app.model.ReadAloud
import io.legado.app.ui.book.read.ReaderTestBook
import io.legado.app.ui.book.read.flushPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 开始朗读时, 引擎收到的第一段就必须带上设置里的语速。 */
@RunWith(AndroidJUnit4::class)
class ReadAloudSpeedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val testBook = ReaderTestBook()

    private val originalEngine = AppConfig.ttsEngine
    private val originalFollowSystem = AppConfig.ttsFlowSys
    private val originalSpeechRate = AppConfig.ttsSpeechRate

    /** 引擎每收到一段就报一次语速 (百分比, 100 = 原速)。 */
    private val spokenRates = LinkedBlockingQueue<Int>()
    private val rateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            spokenRates += intent.getIntExtra(FakeTtsEngineService.EXTRA_SPEECH_RATE, -1)
        }
    }

    @Before
    fun setUp() {
        ContextCompat.registerReceiver(
            context,
            rateReceiver,
            IntentFilter(FakeTtsEngineService.ACTION_SPEAK),
            ContextCompat.RECEIVER_EXPORTED,
        )
        AppConfig.ttsEngine = context.packageManager.installedTtsEngines()
            .first { it.packageName == instrumentation.context.packageName }
            .toEngineConfig()
        ReadAloud.refreshAloudClass()
        testBook.open()
    }

    @After
    fun tearDown() {
        ReadAloud.stop(context)
        testBook.waitFor("朗读没有停止") { !BaseReadAloudService.isRun }
        testBook.close()
        context.unregisterReceiver(rateReceiver)
        AppConfig.ttsEngine = originalEngine
        AppConfig.ttsFlowSys = originalFollowSystem
        AppConfig.ttsSpeechRate = originalSpeechRate
        flushPreferences()
        ReadAloud.refreshAloudClass()
    }

    @Test
    fun firstParagraphUsesConfiguredSpeed() {
        AppConfig.ttsFlowSys = false
        AppConfig.ttsSpeechRate = 15

        ReadAloud.play(context)

        assertEquals("应为 2.0 倍速", 200, spokenRates.poll(20, TimeUnit.SECONDS))
    }
}
