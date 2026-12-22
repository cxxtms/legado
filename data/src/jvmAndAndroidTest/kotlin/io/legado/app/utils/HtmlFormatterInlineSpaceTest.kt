package io.legado.app.utils

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** 正文排版: 行内标签前后的空格与带请求参数的图片地址。 */
class HtmlFormatterInlineSpaceTest {

    private fun plain(html: String): String = HtmlFormatter.formatKeepImg(html).stripInlineAnnotations()

    @Test
    fun `英文行内标签前后的空格保留`() {
        assertEquals("　　He said never again.", plain("<p>He said <i>never</i> again.</p>"))
        assertEquals("　　one two three", plain("<p>one<b> two </b>three</p>"))
        assertEquals("　　one two", plain("<p><b>one</b> <i>two</i></p>"))
        assertEquals("　　never.", plain("<p><i>never</i>.</p>"))
    }

    @Test
    fun `中文之间的排版空白不保留`() {
        assertEquals("　　他说好的", plain("<p>他说 <b>好</b>\n 的</p>"))
    }

    @Test
    fun `段落首尾的空白去掉`() {
        assertEquals("　　one\n　　two", plain("<p> one </p>\n<p> two </p>"))
        assertEquals("　　one\n　　two", plain("one <br> two"))
    }

    @Test
    fun `图片地址后的请求参数保留`() {
        val quoted = """<img src="https://a.com/1.jpg,{"headers":{"Referer":"https://a.com/"}}">"""
        assertContains(HtmlFormatter.formatKeepImg(quoted), """https://a.com/1.jpg,{"headers":{"Referer":"https://a.com/"}}""")
        val singleQuoted = """<img src="/1.jpg,{'headers':{'Referer':'https://a.com/'}}">"""
        assertContains(
            HtmlFormatter.formatKeepImg(singleQuoted, "https://a.com/x/"),
            """https://a.com/1.jpg,{'headers':{'Referer':'https://a.com/'}}""",
        )
    }
}
