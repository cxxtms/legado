package io.legado.app.model.webBook

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.TocRule
import io.legado.app.help.book.ContentProcessorAccessor
import io.legado.app.help.book.ContentProcessorProviders
import io.legado.app.help.config.AppConfigAccessor
import io.legado.app.help.config.AppConfigProviders
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 目录与详情规则的结果写进书籍和章节时的处理。 */
class BookRuleResultTest {

    /** 所有成员都返回该类型默认值的 [T]。 */
    private inline fun <reified T> defaults(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            when (method.returnType) {
                Boolean::class.java -> false
                Int::class.java -> 1
                Long::class.java -> 0L
                Float::class.java -> 0f
                String::class.java -> ""
                List::class.java -> emptyList<Any>()
                else -> null
            }
        } as T

    @BeforeTest
    fun setUp() {
        AppConfigProviders.register(defaults<AppConfigAccessor>())
        ContentProcessorProviders.register(defaults<ContentProcessorAccessor>())
    }

    private fun chapterUrls(redirectUrl: String): List<Pair<String, String>> = runBlocking {
        val book = Book(bookUrl = "https://www.example.com/book/7/", tocUrl = "https://www.example.com/book/7/")
        BookChapterList.analyzeChapterList(
            bookSource = BookSource(bookSourceUrl = "https://www.example.com").apply {
                tocRule = TocRule(chapterList = "li", chapterName = "a@text", chapterUrl = "a@href")
            },
            book = book,
            baseUrl = book.tocUrl,
            redirectUrl = redirectUrl,
            body = """<li><a href="1.html">第一章</a></li><li><a href="https://b.com/2.html">第二章</a></li>""",
        ).map { it.url to it.getAbsoluteURL(book) }
    }

    @Test
    fun `目录页跳转后章节地址按跳转后的页面拼接`() {
        assertEquals(
            listOf("https://m.example.com/b/7/1.html", "https://b.com/2.html"),
            chapterUrls("https://m.example.com/b/7/").map { it.second },
        )
    }

    @Test
    fun `没有跳转时章节地址保持规则结果`() {
        assertEquals(
            listOf(
                "1.html" to "https://www.example.com/book/7/1.html",
                "https://b.com/2.html" to "https://b.com/2.html",
            ),
            chapterUrls("https://www.example.com/book/7/"),
        )
    }

    @Test
    fun `详情规则取空时保留已有信息 书名去掉首尾空白`() = runBlocking {
        val book = Book(bookUrl = "https://www.example.com/book/7/").apply {
            kind = "玄幻"
            wordCount = "10万字"
            latestChapterTitle = "第十章"
            intro = "简介"
        }
        BookInfo.analyzeBookInfo(
            bookSource = BookSource(bookSourceUrl = "https://www.example.com").apply {
                bookInfoRule = BookInfoRule(
                    name = "$.name", author = "$.author", kind = "$.kind", wordCount = "$.words",
                    lastChapter = "$.last", intro = "$.intro",
                )
            },
            book = book,
            baseUrl = book.bookUrl,
            redirectUrl = book.bookUrl,
            body = """{"name":" 书名 ","author":"作者\n"}""",
            canReName = true,
        )
        assertEquals("书名", book.name)
        assertEquals("作者", book.author)
        assertEquals(listOf("玄幻", "10万字", "第十章", "简介"), listOf(book.kind, book.wordCount, book.latestChapterTitle, book.intro))
    }
}
