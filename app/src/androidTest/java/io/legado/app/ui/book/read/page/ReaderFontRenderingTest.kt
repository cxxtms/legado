package io.legado.app.ui.book.read.page

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 阅读页文字逐像素对照原版画法 (TextPaint + `ChapterProvider.getPaints` 的字形)。 */
@RunWith(AndroidJUnit4::class)
class ReaderFontRenderingTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** 设备自带的单字重字体文件, 当作用户自选字体。 */
    private val customFont = listOf("DancingScript-Regular.ttf", "ComingSoon.ttf", "CutiveMono.ttf")
        .map { File("/system/fonts", it) }.first { it.isFile }.path

    private fun oldPaint(typeface: Typeface) = TextPaint().apply {
        color = Color.BLACK
        isAntiAlias = true
        textSize = SIZE_PX
        this.typeface = typeface
    }

    private fun drawOld(typeface: Typeface): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        Canvas(bitmap).drawText(SAMPLE, START, BASELINE, oldPaint(typeface))
        return bitmap
    }

    private fun drawNew(fontPath: String, weight: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val density = Density(1f)
        val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
        val style = TextStyle(
            fontSize = SIZE_PX.sp,
            fontWeight = FontWeight(weight),
            fontFamily = styledReaderFontFamily(FontFamily.SansSerif, fontPath, weight),
        )
        val layout = measurer.measure(SAMPLE, style)
        CanvasDrawScope().draw(
            density, LayoutDirection.Ltr, ComposeCanvas(Canvas(bitmap)),
            Size(WIDTH.toFloat(), HEIGHT.toFloat()),
        ) {
            drawText(layout, topLeft = Offset(START, BASELINE - layout.getLineBaseline(0)))
        }
        return bitmap
    }

    private fun assertSameInk(fontPath: String, weight: Int, oldTypeface: Typeface) {
        assertTrue(
            "font=$fontPath weight=$weight differs from the old rendering",
            drawOld(oldTypeface).sameAs(drawNew(fontPath, weight)),
        )
    }

    @Test
    fun defaultFontMatchesOldRendering() {
        assertSameInk("", 400, Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL))
        assertSameInk("", 700, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
    }

    @Test
    fun customFontMatchesOldRenderingInEveryWeight() {
        val font = Typeface.createFromFile(customFont)

        assertSameInk(customFont, 400, Typeface.create(font, Typeface.NORMAL))
        assertSameInk(customFont, 700, Typeface.create(font, Typeface.BOLD))
        assertSameInk(customFont, 900, Typeface.create(font, 900, false))
        assertFalse(drawNew(customFont, 400).sameAs(drawNew(customFont, 700)))
    }

    @Test
    fun systemSerifAndMonospaceAreUsed() {
        assertSameInk("system:serif", 400, Typeface.create(Typeface.SERIF, Typeface.NORMAL))
        assertSameInk("system:monospace", 400, Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL))
        assertFalse(drawNew("system:serif", 400).sameAs(drawNew("", 400)))
    }

    private companion object {
        const val SAMPLE = "永字八法，Reading 2026"
        const val SIZE_PX = 72f
        const val WIDTH = 1200
        const val HEIGHT = 160
        const val START = 20f
        const val BASELINE = 110f
    }
}
