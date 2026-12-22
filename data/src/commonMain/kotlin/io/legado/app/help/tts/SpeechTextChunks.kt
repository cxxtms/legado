package io.legado.app.help.tts

private const val SENTENCE_END = "。！？；…!?;\n"
private const val CLAUSE_END = "，、：,: "

/**
 * 把超过引擎单次上限的文本切成多块, 返回每块在原文中的区间; 不超限时只有一块。
 *
 * 优先在句末断开, 其次在句内停顿处, 都没有才硬切 (不拆开代理对)。
 */
fun splitSpeechText(text: String, maxLength: Int): List<IntRange> {
    require(maxLength > 1) { "maxLength 必须大于 1" }
    val chunks = ArrayList<IntRange>()
    var start = 0
    while (text.length - start > maxLength) {
        val limit = start + maxLength
        // 断点只在后半段找, 避免切出大量碎块
        val searchFrom = start + maxLength / 2
        val breakAt = lastIndexIn(text, SENTENCE_END, searchFrom, limit)
            ?: lastIndexIn(text, CLAUSE_END, searchFrom, limit)
        val end = when {
            breakAt != null -> breakAt + 1
            text[limit - 1].isHighSurrogate() -> limit - 1
            else -> limit
        }
        chunks.add(start until end)
        start = end
    }
    chunks.add(start until text.length)
    return chunks
}

private fun lastIndexIn(text: String, breakChars: String, from: Int, until: Int): Int? =
    (until - 1 downTo from).firstOrNull { text[it] in breakChars }
