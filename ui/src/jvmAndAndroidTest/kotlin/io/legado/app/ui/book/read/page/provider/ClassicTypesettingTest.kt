package io.legado.app.ui.book.read.page.provider

import io.legado.app.ui.book.read.page.entities.TextPage
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 原版排版规则：标点保持全角宽、中西文之间不加间距、余量均摊到每个字间。 */
class ClassicTypesettingTest {

    /** 每个字都是 [FONT_SIZE] 宽，可在任意字之间断行。 */
    private object MonospaceMeasurer : TextMeasurer {
        override val letterSpacingPx = 0f
        override val textSizePx = FONT_SIZE
        override val descent = 4f
        override val ascent = -16f
        override val leading = 0f
        override fun measureGlyphWidths(text: String, widths: FloatArray) =
            widths.fill(FONT_SIZE, 0, text.length)

        override fun measureWidth(text: String) = text.length * FONT_SIZE
        override fun lineBreakOpportunities(text: String) = IntArray(text.length + 1) { it }
    }

    private fun paragraph(text: String, classic: Boolean, visibleWidth: Int = 200) =
        ParagraphLayoutEngine.layoutParagraph(
            text = text,
            measurer = MonospaceMeasurer,
            visibleWidth = visibleWidth,
            paragraphIndent = "",
            classicTypesetting = classic,
        )

    private fun pages(text: String): List<TextPage> = runBlocking {
        PaginationEngine.paginate(
            paragraphs = listOf(paragraph(text, classic = true)),
            config = PaginationConfig(
                visibleWidth = 200, visibleHeight = 1000, textHeight = 20f, classicTypesetting = true,
            ),
        )
    }

    @Test
    fun punctuationKeepsFullWidth() {
        val text = "他说：“好。”"

        assertTrue(paragraph(text, classic = true).lines.single().widths.all { it == FONT_SIZE })
        assertTrue(paragraph(text, classic = false).lines.single().widths.any { it < FONT_SIZE })
    }

    @Test
    fun noExtraSpaceBetweenChineseAndLatin() {
        val line = paragraph("用A给", classic = true).lines.single()

        assertEquals(3 * FONT_SIZE, line.desiredWidth)
        assertNull(line.drawOffsets)
    }

    @Test
    fun shortLastLineStaysAsBroken() {
        val lines = paragraph("一二三四五六七八九十甲", classic = true).lines

        assertEquals(listOf(10, 1), lines.map { it.words.size })
    }

    @Test
    fun remainderIsSharedByEveryGap() {
        assertEquals(listOf(5f, 5f), JustifySpacing.distributeEvenly(10f, listOf("1", "2", "字"))?.toList())
        assertEquals(
            listOf(0f, 5f, 0f),
            JustifySpacing.distributeEvenly(10f, listOf("a", " ", "b", " "))?.toList(),
        )
        assertNull(JustifySpacing.distributeEvenly(10f, listOf("字")))
    }

    @Test
    fun justifiedLineReachesRightEdge() {
        // 宽 200 只放得下 10 个字；第 11 个字前的断点让首行满行，末行自然排列
        val firstLine = assertNotNull(pages("一二三四五六七八九十甲乙").first().lines.firstOrNull())

        assertEquals(200f, firstLine.columns.last().end)
    }

    @Test
    fun titleIsFollowedByParagraphAndTitleSpacing() {
        fun gapAfterTitle(classic: Boolean): Float = runBlocking {
            val title = ParagraphLayoutEngine.layoutParagraph(
                text = "第一章", measurer = MonospaceMeasurer, visibleWidth = 200,
                paragraphIndent = "", isTitle = true, classicTypesetting = classic,
            )
            val lines = PaginationEngine.paginate(
                paragraphs = listOf(title, paragraph("正文", classic)),
                config = PaginationConfig(
                    visibleWidth = 200, visibleHeight = 1000, textHeight = 20f, lineSpacingExtra = 1f,
                    paragraphSpacing = 6, titleBottomSpacing = 7, classicTypesetting = classic,
                ),
            ).first().lines
            lines[1].lineTop - lines[0].lineBottom
        }

        assertEquals(20f * 6 / 10f + 7f, gapAfterTitle(classic = true), 0.01f)
        assertEquals(7f, gapAfterTitle(classic = false), 0.01f)
    }

    private companion object {
        const val FONT_SIZE = 20f
    }
}
