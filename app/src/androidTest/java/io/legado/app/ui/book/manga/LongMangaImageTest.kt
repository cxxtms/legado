package io.legado.app.ui.book.manga

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.toBitmap
import fi.iki.elonen.NanoHTTPD
import io.legado.app.data.entities.Book
import io.legado.app.help.image.mangaPageCacheKey
import io.legado.app.ui.book.manga.render.preloadMangaImageAndroid
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** 长条漫画图: 解码后要保持原来的清晰度, 而且画得出来。 */
@RunWith(AndroidJUnit4::class)
class LongMangaImageTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val book = Book(bookUrl = "test://long-manga", name = "长条漫画测试")

    private val server = object : NanoHTTPD("127.0.0.1", 0) {
        val image by lazy { longStripPng() }

        override fun serve(session: IHTTPSession): Response = newFixedLengthResponse(
            Response.Status.OK, "image/png", ByteArrayInputStream(image), image.size.toLong(),
        )
    }

    @Before
    fun startServer() = server.start()

    @After
    fun stopServer() {
        server.stop()
        SingletonImageLoader.get(context).memoryCache?.clear()
    }

    @Test
    fun longStripKeepsItsWidthAndDraws() {
        val url = "http://127.0.0.1:${server.listeningPort}/strip.png"
        runBlocking { preloadMangaImageAndroid(context, url, book, null) }

        val cached = SingletonImageLoader.get(context).memoryCache
            ?.get(MemoryCache.Key(mangaPageCacheKey(book, url, null)))?.image
        assertNotNull("长条图没有加载出来", cached)
        val bitmap = cached!!.toBitmap()
        assertEquals("长条图被缩小了", STRIP_WIDTH to STRIP_HEIGHT, bitmap.width to bitmap.height)

        val image = bitmap.asImageBitmap()
        composeRule.setContent {
            Canvas(Modifier.size(100.dp).testTag("strip")) {
                drawImage(image, topLeft = Offset(0f, -10f * BAND_HEIGHT - 10f))
            }
        }
        val drawn = composeRule.onNodeWithTag("strip").captureToImage().toPixelMap()
        assertEquals("长条图中段没有画出来", bandColor(10), drawn[20, 20].toArgb())
    }

    /** 每 1000 像素换一种颜色的长条图。 */
    private fun longStripPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(STRIP_WIDTH, STRIP_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        for (band in 0 until STRIP_HEIGHT / BAND_HEIGHT) {
            paint.color = bandColor(band)
            canvas.drawRect(
                0f, band * BAND_HEIGHT.toFloat(),
                STRIP_WIDTH.toFloat(), (band + 1) * BAND_HEIGHT.toFloat(), paint,
            )
        }
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    private fun bandColor(band: Int): Int =
        android.graphics.Color.rgb(band * 12, 255 - band * 12, 128)

    private companion object {
        const val STRIP_WIDTH = 800
        const val STRIP_HEIGHT = 20_000
        const val BAND_HEIGHT = 1000
    }
}
