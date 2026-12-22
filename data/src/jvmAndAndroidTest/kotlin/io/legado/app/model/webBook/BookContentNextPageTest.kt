package io.legado.app.model.webBook

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.help.http.StrResponse
import io.legado.app.model.analyzeRule.AnalyzeUrlCore
import io.legado.app.model.analyzeRule.AnalyzeUrlFactories
import io.legado.app.model.analyzeRule.AnalyzeUrlFactory
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class BookContentNextPageTest {

    private val requested = ArrayList<String>()

    @AfterTest
    fun restoreFactory() {
        AnalyzeUrlFactories.register { rawUrl, baseUrl, source, ruleData, chapter, readTimeout, callTimeout,
                coroutineContext, headerMapF, hasLoginHeader, selectedOptions, variables, optionSelections ->
            AnalyzeUrlCore(
                rawUrl, baseUrl, source, ruleData, chapter, readTimeout, callTimeout, coroutineContext,
                headerMapF, hasLoginHeader, selectedOptions, variables, optionSelections,
            )
        }
    }

    @Test
    fun `正文下一页的相对链接按当前页地址拼接`() = runBlocking {
        val pages = mapOf(
            "https://m.example.com/book/7/1_2.html" to
                """<div id="c">第二页</div><a id="next" href="1_3.html">下一页</a>""",
            "https://m.example.com/book/7/1_3.html" to """<div id="c">第三页</div>""",
        )
        AnalyzeUrlFactories.register(AnalyzeUrlFactory { rawUrl, baseUrl, source, _, _, _, _, _, _, _, _, _, _ ->
            object : AnalyzeUrlCore(rawUrl, baseUrl, source) {
                override suspend fun getStrResponseAwait(
                    jsStr: String?,
                    sourceRegex: String?,
                    allowWebView: Boolean,
                ): StrResponse {
                    requested.add(url)
                    return StrResponse(url, pages[url] ?: "404")
                }
            }
        })
        val content = BookContent.analyzeContent(
            bookSource = BookSource(bookSourceUrl = "https://www.example.com").apply {
                contentRule = ContentRule(content = "id.c@html", nextContentUrl = "id.next@href")
            },
            book = Book(bookUrl = "https://www.example.com/book/7/", totalChapterNum = 2),
            bookChapter = BookChapter(url = "https://www.example.com/book/7/1.html", title = "第一章"),
            baseUrl = "https://www.example.com/book/7/1.html",
            redirectUrl = "https://m.example.com/book/7/1.html",
            body = """<div id="c">第一页</div><a id="next" href="1_2.html">下一页</a>""",
            nextChapterUrl = "https://www.example.com/book/7/2.html",
            needSave = false,
        )
        assertEquals(pages.keys.toList(), requested)
        for (page in listOf("第一页", "第二页", "第三页")) assertContains(content, page)
    }

    @Test
    fun `后续页的相对图片按该页地址拼接`() = runBlocking {
        AnalyzeUrlFactories.register(AnalyzeUrlFactory { rawUrl, baseUrl, source, _, _, _, _, _, _, _, _, _, _ ->
            object : AnalyzeUrlCore(rawUrl, baseUrl, source) {
                override suspend fun getStrResponseAwait(
                    jsStr: String?,
                    sourceRegex: String?,
                    allowWebView: Boolean,
                ) = StrResponse(url, """<div id="c"><img src="2.jpg"></div>""")
            }
        })
        val content = BookContent.analyzeContent(
            bookSource = BookSource(bookSourceUrl = "https://www.example.com").apply {
                contentRule = ContentRule(content = "id.c@html", nextContentUrl = "id.next@href")
            },
            book = Book(bookUrl = "https://www.example.com/book/7/", totalChapterNum = 2),
            bookChapter = BookChapter(url = "https://www.example.com/7/a/1.html", title = "第一章"),
            baseUrl = "https://www.example.com/7/a/1.html",
            redirectUrl = "https://www.example.com/7/a/1.html",
            body = """<div id="c"><img src="1.jpg"></div><a id="next" href="/7/b/2.html">下一页</a>""",
            nextChapterUrl = "https://www.example.com/8/a/1.html",
            needSave = false,
        )
        assertContains(content, "https://www.example.com/7/a/1.jpg")
        assertContains(content, "https://www.example.com/7/b/2.jpg")
    }

    @Test
    fun `正文规则里的网页脚本和嗅探规则用于正文请求`() = runBlocking {
        val passed = ArrayList<Pair<String?, String?>>()
        AnalyzeUrlFactories.register(AnalyzeUrlFactory { rawUrl, baseUrl, source, _, _, _, _, _, _, _, _, _, _ ->
            object : AnalyzeUrlCore(rawUrl, baseUrl, source) {
                override suspend fun getStrResponseAwait(
                    jsStr: String?,
                    sourceRegex: String?,
                    allowWebView: Boolean,
                ): StrResponse {
                    passed.add(jsStr to sourceRegex)
                    return StrResponse(url, """<div id="c">正文</div>""")
                }
            }
        })
        val content = WebBook.getContentAwait(
            bookSource = BookSource(bookSourceUrl = "https://www.example.com").apply {
                contentRule = ContentRule(content = "id.c@html", webJs = "play()", sourceRegex = ".*\\.mp3.*")
            },
            book = Book(bookUrl = "https://www.example.com/book/7/", tocUrl = "https://www.example.com/book/7/"),
            bookChapter = BookChapter(url = "https://www.example.com/7/1.html", title = "第一章"),
            nextChapterUrl = "https://www.example.com/7/2.html",
            needSave = false,
        )
        assertContains(content, "正文")
        assertEquals(listOf<Pair<String?, String?>>("play()" to ".*\\.mp3.*"), passed)
    }
}
