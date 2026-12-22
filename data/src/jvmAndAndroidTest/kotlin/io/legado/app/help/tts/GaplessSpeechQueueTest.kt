package io.legado.app.help.tts

import io.legado.app.help.tts.GaplessSpeechQueue.PlayResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GaplessSpeechQueueTest {

    private class Spoken(val text: String, val id: String, val flush: Boolean)

    private val spoken = ArrayList<Spoken>()
    private var accept = true
    private val queue = GaplessSpeechQueue("test") { text, id, flush ->
        if (accept) spoken.add(Spoken(text, id, flush))
        accept
    }

    private fun idOf(text: String) = spoken.last { it.text == text }.id

    @Test
    fun `下一段提前排队 控制器下发时不打断`() {
        assertEquals(PlayResult.SPEAKING, queue.play("一", 1, "二"))
        assertEquals(listOf("一" to true, "二" to false), spoken.map { it.text to it.flush })

        assertEquals(1L, queue.finish(idOf("一")))
        assertEquals(PlayResult.SPEAKING, queue.play("二", 2, "三"))
        assertEquals(listOf("一", "二", "三"), spoken.map { it.text })
        assertEquals(2L, queue.tokenOf(idOf("二")))
        assertEquals(2L, queue.finish(idOf("二")))
    }

    @Test
    fun `跳到别的段时清空引擎队列重念`() {
        queue.play("一", 1, "二")
        queue.play("五", 2, null)
        assertEquals("五" to true, spoken.last().let { it.text to it.flush })
        assertNull(queue.finish(idOf("二")))
        assertEquals(2L, queue.finish(idOf("五")))
    }

    @Test
    fun `停止后即使文本相同也重新提交`() {
        queue.play("一", 1, "二")
        queue.clear()
        assertNull(queue.finish(idOf("一")))
        queue.play("二", 2, null)
        assertEquals("二" to true, spoken.last().let { it.text to it.flush })
    }

    @Test
    fun `预排段在认领前就念完`() {
        queue.play("一", 1, "二")
        queue.finish(idOf("一"))
        assertNull(queue.finish(idOf("二")))
        assertEquals(PlayResult.ALREADY_FINISHED, queue.play("二", 2, "三"))
    }

    @Test
    fun `同一段的完成回调只推进一次`() {
        queue.play("一", 1, null)
        val id = idOf("一")
        assertEquals(1L, queue.finish(id))
        assertNull(queue.finish(id))
    }

    @Test
    fun `引擎拒绝时如实返回`() {
        accept = false
        assertEquals(PlayResult.REJECTED, queue.play("一", 1, "二"))
    }
}
