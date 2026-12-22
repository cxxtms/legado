package io.legado.app.ui.book.manga.render

import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MangaDecodeSizeTest {

    @Test
    fun `普通尺寸的图按默认方式解码`() {
        assertNull(mangaDecodeSize(1200, 1800, 1080))
        assertNull(mangaDecodeSize(3000, 4096, 1080))
        assertNull(mangaDecodeSize(0, 0, 1080))
    }

    @Test
    fun `长条图不比屏幕宽时保持原尺寸`() {
        assertEquals(IntSize(800, 20_000), mangaDecodeSize(800, 20_000, 1080))
    }

    @Test
    fun `比屏幕宽的长条图缩到屏宽`() {
        assertEquals(IntSize(1080, 10_800), mangaDecodeSize(1600, 16_000, 1080))
    }

    @Test
    fun `极长的图不超过系统能画的大小`() {
        val size = assertNotNull(mangaDecodeSize(1080, 60_000, 1080))
        assertTrue(size.width.toLong() * size.height <= 24_100_000L, "太大: $size")
        assertTrue(size.width > 500, "太糊: $size")
    }
}
