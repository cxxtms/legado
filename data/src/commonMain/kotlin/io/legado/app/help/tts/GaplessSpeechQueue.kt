package io.legado.app.help.tts

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * 让系统朗读引擎段间无缝: 念当前段的同时把下一段排进引擎队列。
 *
 * 控制器按段推进 (念完一段才下发下一段), 引擎若等到那时才收到文本, 段间就会空出一次合成的时间,
 * 合成慢的引擎尤其明显。这里提前排一段, 控制器随后下发同一段时直接认领, 不打断正在播的声音;
 * 下发的是别的段 (跳段/换章/翻页) 则清空引擎队列重念。
 *
 * 线程: 下发在 IO 协程, 引擎回调在 binder 线程, 全部状态由 [lock] 保护。
 *
 * @param speak 交给引擎朗读, 参数为 (文本, utteranceId, 是否清空引擎已有队列), 返回是否被接受
 */
class GaplessSpeechQueue(
    private val idPrefix: String,
    private val speak: (text: String, utteranceId: String, flush: Boolean) -> Boolean,
) {

    enum class PlayResult {
        /** 引擎已在念或已接受该段。 */
        SPEAKING,

        /** 该段在认领之前就已念完 (极短的段), 调用方应直接推进。 */
        ALREADY_FINISHED,

        /** 引擎拒绝该段。 */
        REJECTED,
    }

    private class Utterance(val id: String, val text: String) {
        var token = 0L
        var finished = false
    }

    private val lock = SynchronizedObject()
    private var sequence = 0L
    private var playing: Utterance? = null
    private var queued: Utterance? = null

    /**
     * 朗读控制器下发的一段, 并把 [upcoming] 预排在它后面。
     *
     * @param token 控制器给本段的播放令牌, 由 [tokenOf] / [finish] 在引擎回调里取回
     */
    fun play(text: String, token: Long, upcoming: String?): PlayResult = synchronized(lock) {
        val claimed = queued?.takeIf { it.text == text }
        queued = null
        val current = claimed ?: newUtterance(text)
        current.token = token
        playing = current
        if (claimed == null && !speak(text, current.id, true)) {
            playing = null
            return@synchronized PlayResult.REJECTED
        }
        if (current.finished) {
            playing = null
            return@synchronized PlayResult.ALREADY_FINISHED
        }
        if (upcoming != null) {
            val next = newUtterance(upcoming)
            queued = next
            if (!speak(upcoming, next.id, false)) queued = null
        }
        PlayResult.SPEAKING
    }

    /** 引擎队列已被清空 (停止/暂停/重建引擎): 之后的旧回调一律不认。 */
    fun clear(): Unit = synchronized(lock) {
        playing = null
        queued = null
    }

    /** 当前段的播放令牌; 不是当前段的回调返回 null。 */
    fun tokenOf(utteranceId: String?): Long? = synchronized(lock) {
        playing?.takeIf { it.id == utteranceId }?.token
    }

    /**
     * 引擎念完或念错一段。
     *
     * @return 需要推进的播放令牌; 预排段先记下, 等控制器认领时再推进
     */
    fun finish(utteranceId: String?): Long? = synchronized(lock) {
        val current = playing
        if (current != null && current.id == utteranceId) {
            playing = null
            return@synchronized current.token
        }
        queued?.takeIf { it.id == utteranceId }?.finished = true
        null
    }

    private fun newUtterance(text: String) = Utterance(idPrefix + ++sequence, text)
}
