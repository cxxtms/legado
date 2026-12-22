package io.legado.app.help.book

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.ReplaceRule
import io.legado.app.utils.RegexReplacer
import io.legado.app.utils.RegexReplacers
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** 替换规则按「行首没有缩进」书写: 正文里的段首缩进不能让它们失配。 */
class ContentReplaceLineStartTest {

    private val content = "　　第一段正文\n　　广告：下载客户端\n　　第二段正文"

    @Before
    fun registerReplacer() {
        RegexReplacers.register(object : RegexReplacer {
            override fun replace(
                source: CharSequence,
                pattern: String,
                multiline: Boolean,
                replacement: String,
                timeout: Long
            ): String = source.toString().replace(Regex(pattern), replacement)
        })
    }

    private fun process(text: String, vararg rules: ReplaceRule): String {
        val processor = ContentProcessorShared("书", "源", object : ContentProcessorDeps {
            override val isAndroid8 = false
            override fun toastOnUi(msg: String) = Unit
            override fun getChapterFiles(book: Book): Set<String> = emptySet()
        })
        processor.setReplaceRules(contentRules = rules.toList())
        val book = Book(bookUrl = "url", name = "书", origin = "源").apply { config.useReplaceRule = true }
        return processor.getContent(
            book, BookChapter(title = "章"), text, includeTitle = false, chineseConvert = false, reSegment = false
        ).textList.single()
    }

    @Test
    fun `按行首匹配的规则能删掉带缩进的广告行`() {
        val rule = ReplaceRule(pattern = "(?m)^广告.*$", isRegex = true)
        assertEquals("　　第一段正文\n　　第二段正文", process(content, rule))
    }

    @Test
    fun `换行后紧跟文字的规则能匹配`() {
        val rule = ReplaceRule(pattern = "\n广告：下载客户端", isRegex = false)
        assertEquals("　　第一段正文\n　　第二段正文", process(content, rule))
    }

    @Test
    fun `没有规则命中时保持原样`() {
        assertEquals(content, process(content, ReplaceRule(pattern = "不存在", isRegex = false)))
    }

    @Test
    fun `居中的行不加缩进`() {
        val centered = "\uFFF9\u0002a=C\uFFFA\uFFFB居中"
        assertEquals("$centered\n　　正文", process("$centered\n　　正文广告", ReplaceRule(pattern = "广告", isRegex = false)))
    }
}
