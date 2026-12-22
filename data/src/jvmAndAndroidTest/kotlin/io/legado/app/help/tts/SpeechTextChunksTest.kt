package io.legado.app.help.tts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechTextChunksTest {

    private fun chunksOf(text: String, maxLength: Int): List<String> =
        splitSpeechText(text, maxLength).map { text.substring(it) }

    @Test
    fun `不超限时原样一块`() {
        assertEquals(listOf("你好。"), chunksOf("你好。", 10))
        assertEquals(listOf("1234567890"), chunksOf("1234567890", 10))
        assertEquals(listOf(""), chunksOf("", 10))
    }

    @Test
    fun `优先在句末断开`() {
        assertEquals(listOf("今天，天气好。", "明天呢，也好。"), chunksOf("今天，天气好。明天呢，也好。", 10))
    }

    @Test
    fun `没有标点时硬切且不丢字`() {
        val text = "字".repeat(9001)
        val chunks = chunksOf(text, 3999)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.all { it.length in 1..3999 })
    }

    @Test
    fun `不拆开代理对`() {
        val text = "😀".repeat(10)
        val chunks = chunksOf(text, 5)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.none { it.last().isHighSurrogate() })
    }
}
