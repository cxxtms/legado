package io.legado.app.model.analyzeRule

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** 网上现有书源的常见规则写法: 结果必须与换解析库之前一致。 */
class SourceRuleCompatTest {

    private val html = """
        <html><head><meta property="og:novel:author" content="某某"></head><body>
        <h1> 书名 </h1>
        <div id="content"><p>第一段</p><p>第二段<b>强调</b></p>尾巴<br>末行</div>
        <ul class="toc"><li><a href="/1.html">第一章</a></li><li><a href="/2.html">第二章</a></li></ul>
        <ol><li><a href="/3.html">第三章</a></li></ol>
        <dl><dt>最新</dt><dd><a href="/9.html">第九章</a></dd><dt>正文</dt><dd><a href="/1.html">第一章</a></dd></dl>
        <div class="page"><a href="/prev">上一页</a><a href="/next">下一页</a></div>
        <div class="item" id="item">甲</div><div class="item" id="item">乙</div>
        </body></html>
    """.trimIndent()

    private val xpath = AnalyzeByXPath(html)

    // region XPath

    @Test
    fun `xpath 取文本`() {
        assertEquals("书名", xpath.getString("//h1/text()"))
        assertEquals(listOf("第一章", "第二章"), xpath.getStringList("//ul[@class='toc']/li/a/text()"))
        assertEquals("第一段\n第二段\n强调\n尾巴\n末行", xpath.getString("//div[@id='content']//text()"))
        assertEquals("第一段 第二段强调 尾巴 末行", xpath.getString("//div[@id='content']/allText()"))
    }

    @Test
    fun `xpath 选中元素时保留标签 正文才能分段`() {
        val content = xpath.getString("//div[@id='content']").orEmpty()
        assertContains(content, "<p>第一段</p>")
        assertContains(content, "<br>")
        assertContains(xpath.getString("//div[@id='content']/html()").orEmpty(), "<p>第一段</p>")
    }

    @Test
    fun `xpath 取属性`() {
        assertEquals("某某", xpath.getString("//meta[@property='og:novel:author']/@content"))
        assertEquals(listOf("/1.html", "/2.html"), xpath.getStringList("//ul//@href"))
    }

    @Test
    fun `xpath 列表条目里的规则只在该条目内查找`() {
        val items = xpath.getElements("//ul/li").orEmpty().map(::AnalyzeByXPath)
        assertEquals(listOf("第一章", "第二章"), items.map { it.getString("//a/text()") })
        assertEquals(listOf("/1.html", "/2.html"), items.map { it.getString("/a/@href") })
        val links = xpath.getElements("//ul/li/a").orEmpty().map(::AnalyzeByXPath)
        assertEquals(listOf("第一章", "第二章"), links.map { it.getString("//a/text()") })
        assertEquals(listOf("/1.html", "/2.html"), links.map { it.getString("/@href") })
        assertEquals(listOf("第一章", "第二章"), links.map { it.getString("/text()") })
    }

    @Test
    fun `xpath 按文字找下一页`() {
        assertEquals("/next", xpath.getString("//a[text()='下一页']/@href"))
        assertEquals("/next", xpath.getString("//a[contains(text(),'下一')]/@href"))
        assertEquals("/next", xpath.getString("//div[@class='page']/a[last()]/@href"))
    }

    @Test
    fun `xpath 并集与轴`() {
        assertEquals(
            listOf("/1.html", "/2.html", "/3.html"),
            xpath.getStringList("//ul/li/a/@href | //ol/li/a/@href"),
        )
        assertEquals(listOf("第一章"), xpath.getStringList("//dt[2]/following-sibling::dd/a/text()"))
        assertEquals(listOf("第三章"), xpath.getStringList("//ul/following-sibling::ol/li/a/text()"))
    }

    // endregion

    @Test
    fun `同一个 id 出现多次时全部选中`() {
        assertEquals(listOf("甲", "乙"), AnalyzeByJSoup(html).getStringList("id.item@text"))
    }

    // region JSONPath

    private val json = """
        {"code":0,"data":{"list":[
          {"id":1,"name":"甲","vip":true,"tags":["玄幻","完结"]},
          {"id":"2","name":"乙","vip":false,"tags":[]},
          {"id":3,"name":"丙","vip":true,"author":null}
        ],"total":3},"a.b":"点"}
    """.trimIndent()

    private val jsonPath = AnalyzeByJSonPath(json)

    @Test
    fun `jsonPath 常见写法`() {
        assertEquals("甲\n乙\n丙", jsonPath.getString("$.data.list[*].name"))
        assertEquals("甲\n乙\n丙", jsonPath.getString("$..name"))
        assertEquals("甲", jsonPath.getString("$.data.list[0].name"))
        assertEquals("丙", jsonPath.getString("$.data.list[-1].name"))
        assertEquals("丙", jsonPath.getString("$.data.list[-1:].name"))
        assertEquals("乙\n丙", jsonPath.getString("$.data.list[1:].name"))
        assertEquals("甲\n丙", jsonPath.getString("$.data.list[?(@.vip==true)].name"))
        assertEquals("乙\n丙", jsonPath.getString("$.data.list[?(@.id>1)].name"))
        assertEquals("甲", jsonPath.getString("$.data.list[?(@.name=='甲')].name"))
        assertEquals("丙", jsonPath.getString("$.data.list[?(@.name=~/.*丙/)].name"))
        assertEquals("丙", jsonPath.getString("$.data.list[?(@.name=~/甲甲|丙/i)].name"))
        assertEquals("3", jsonPath.getString("$.data.list.length()"))
        assertEquals("甲", jsonPath.getString("$.data.list[?(@.tags[0]=='玄幻')].name"))
        assertEquals("甲", jsonPath.getString("$.data.list[?(@.tags.length()>1)].name"))
        assertEquals("甲", jsonPath.getString("$.data.list[?(@['name']=='甲')].name"))
        assertEquals("", jsonPath.getString("$.data.list[?(@.missing>1)].name"))
        assertEquals("甲\n乙\n丙", jsonPath.getString("$.data.list[?(@.vip)].name"))
        assertEquals("丙", jsonPath.getString("$.data.list[?(!@.tags)].name"))
        assertEquals("点", jsonPath.getString("$['a.b']"))
        assertEquals("玄幻\n完结", jsonPath.getString("$.data.list[0].tags"))
        assertEquals("甲:1", jsonPath.getString("{$.data.list[0].name}:{$.data.list[0].id}"))
        assertEquals("甲", AnalyzeByJSonPath("""{"name":"甲"}""").getString("name"))
        assertEquals(3, jsonPath.getList("$.data.list").size)
        assertEquals(3, jsonPath.getList("$.data.list[*]").size)
    }

    @Test
    fun `接口返回不规范的 json 时仍能解析`() {
        assertEquals("甲", AnalyzeByJSonPath("""{"name":"甲",}""").getString("$.name"))
        assertEquals("甲", AnalyzeByJSonPath("""{'name':'甲'}""").getString("$.name"))
        assertEquals("甲", AnalyzeByJSonPath("""{name:"甲"}""").getString("$.name"))
        assertEquals("甲", AnalyzeByJSonPath("\uFEFF" + """{"name":"甲"}""").getString("$.name"))
        assertEquals("甲", AnalyzeByJSonPath("{\"intro\":\"一\n二\t三\",\"name\":\"甲\"}").getString("$.name"))
    }

    // endregion
}
