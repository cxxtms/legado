package io.legado.app.help.tts

import android.speech.tts.UtteranceProgressListener

/**
 * 超长文本拆块朗读时, 每块自己的 utteranceId: 原 id + 块在原文中的偏移 + 是否首/末块。
 */
internal class ChunkedUtterance(
    val utteranceId: String,
    val offset: Int,
    val isFirst: Boolean,
    val isLast: Boolean,
) {

    fun encode(): String = listOf(utteranceId, offset, isFirst, isLast).joinToString(SEPARATOR)

    companion object {
        private const val SEPARATOR = "\u001F"

        /** 不是拆块产生的 id 返回 null。 */
        fun decode(id: String?): ChunkedUtterance? {
            val parts = id?.split(SEPARATOR)?.takeIf { it.size == 4 } ?: return null
            return ChunkedUtterance(parts[0], parts[1].toInt(), parts[2].toBoolean(), parts[3].toBoolean())
        }
    }
}

/** 把各块的回调合并成原文一次朗读的回调: 首块开始、末块结束, 字级进度加上块偏移。 */
internal class ChunkMergingListener(
    private val delegate: UtteranceProgressListener,
) : UtteranceProgressListener() {

    override fun onStart(utteranceId: String?) {
        val chunk = ChunkedUtterance.decode(utteranceId) ?: return delegate.onStart(utteranceId)
        if (chunk.isFirst) delegate.onStart(chunk.utteranceId)
    }

    override fun onDone(utteranceId: String?) {
        val chunk = ChunkedUtterance.decode(utteranceId) ?: return delegate.onDone(utteranceId)
        if (chunk.isLast) delegate.onDone(chunk.utteranceId)
    }

    override fun onStop(utteranceId: String?, interrupted: Boolean) {
        delegate.onStop(ChunkedUtterance.decode(utteranceId)?.utteranceId ?: utteranceId, interrupted)
    }

    override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
        val chunk = ChunkedUtterance.decode(utteranceId)
            ?: return delegate.onRangeStart(utteranceId, start, end, frame)
        delegate.onRangeStart(chunk.utteranceId, start + chunk.offset, end + chunk.offset, frame)
    }

    override fun onError(utteranceId: String?, errorCode: Int) {
        delegate.onError(ChunkedUtterance.decode(utteranceId)?.utteranceId ?: utteranceId, errorCode)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onError(utteranceId: String?) {
        delegate.onError(ChunkedUtterance.decode(utteranceId)?.utteranceId ?: utteranceId)
    }
}
