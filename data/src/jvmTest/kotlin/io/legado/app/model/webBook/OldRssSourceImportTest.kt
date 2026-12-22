package io.legado.app.model.webBook

import io.legado.app.data.entities.OldRssSource
import io.legado.app.data.entities.SearchBook
import io.legado.app.data.entities.toBookSource
import io.legado.app.help.JsCryptoProviderJvm
import io.legado.app.help.JsCryptoProviders
import io.legado.app.help.UserAgentProvider
import io.legado.app.help.UserAgentProviders
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.model.SharedJsScope
import io.legado.app.model.analyzeRule.AnalyzeUrlCore
import io.legado.app.model.analyzeRule.RuleData
import io.legado.app.model.script.JsBindingInjector
import io.legado.app.model.script.JsEngines
import io.legado.app.model.script.SharedJsScopeProvider
import io.legado.app.model.script.quickjs.QuickJsJsEngine
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 旧订阅源省略分类、列表规则时, 导入成书源后仍能打开。 */
class OldRssSourceImportTest {

    private val feedUrl = "https://blog.example.com/feed.xml"

    /** 用不到的宿主接口: 所有成员都返回空。 */
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> null } as T

    @BeforeTest
    fun setUp() {
        JsBindingInjector.registerImageOps(unused())
        PreferenceProviders.register(unused())
        JsEngines.registerProvider { QuickJsJsEngine }
        JsCryptoProviders.register(JsCryptoProviderJvm)
        UserAgentProviders.impl = UserAgentProvider { "test" }
        SharedJsScope.registerProviders { unused<SharedJsScopeProvider>() }
    }

    /** 打开 [source] 的分类页, 页面内容为 [body]。 */
    private fun articles(source: OldRssSource, body: String): List<SearchBook> = runBlocking {
        val bookSource = source.toBookSource()
        val url = bookSource.exploreUrl!!.substringAfter("::")
        BookList.analyzeBookList(
            bookSource = bookSource,
            ruleData = RuleData(),
            analyzeUrl = AnalyzeUrlCore(url, source = bookSource),
            baseUrl = url,
            body = body,
            isSearch = false,
        ).books
    }

    private val feedItems = """
        <channel><title>博客</title><link>https://blog.example.com</link>
        <item><title><![CDATA[第一篇]]></title><link>https://blog.example.com/1</link>
          <pubDate>Tue, 22 Dec 2026 08:00:00 GMT</pubDate>
          <description><![CDATA[<p>摘要</p><img src="https://img.example.com/1.jpg">]]></description></item>
        <item><title>第二篇</title><link>https://blog.example.com/2</link>
          <enclosure url="https://img.example.com/2.png" type="image/png"/></item>
        <item><title>第三篇</title><link>https://blog.example.com/3</link>
          <media:thumbnail url="https://img.example.com/3.png"/></item>
        </channel></rss>
    """.trimIndent()

    @Test
    fun `没写规则的标准 RSS 能列出文章`() {
        val source = OldRssSource(sourceUrl = feedUrl, sourceName = "博客")
        for (head in listOf("<?xml version=\"1.0\"?>\n<rss version=\"2.0\">", "<rss version=\"2.0\">")) {
            val articles = articles(source, head + feedItems)
            assertEquals(listOf("第一篇", "第二篇", "第三篇"), articles.map { it.name })
            assertEquals(List(3) { "https://blog.example.com/${it + 1}" }, articles.map { it.bookUrl })
            assertEquals(
                listOf("https://img.example.com/1.jpg", "https://img.example.com/2.png", "https://img.example.com/3.png"),
                articles.map { it.coverUrl },
            )
            assertEquals("Tue, 22 Dec 2026 08:00:00 GMT", articles.first().author)
        }
    }

    @Test
    fun `单页源得到指向该网页的唯一条目`() {
        val page = "<html><title>工具</title><body><p>内容</p></body></html>"
        val source = OldRssSource(sourceUrl = "https://tool.example.com/", sourceName = "工具", singleUrl = true)
        assertEquals(
            listOf("工具" to "https://tool.example.com/"),
            articles(source, page).map { it.name to it.bookUrl },
        )
        val withPage = source.copy(sortUrl = "https://tool.example.com/start")
        assertEquals(
            listOf("工具" to "https://tool.example.com/start"),
            articles(withPage, page).map { it.name to it.bookUrl },
        )
    }

    @Test
    fun `写了分类和规则的源原样转换`() {
        val source = OldRssSource(
            sourceUrl = feedUrl, sourceName = "博客", sortUrl = "新闻::/news\n科技::/tech",
            ruleArticles = "li", ruleTitle = "a@text", ruleLink = "a@href",
        ).toBookSource()
        assertEquals("新闻::/news\n科技::/tech", source.exploreUrl)
        assertEquals("li", source.exploreRule.bookList)
        assertEquals(null, source.bookInfoRule.name)
    }
}
