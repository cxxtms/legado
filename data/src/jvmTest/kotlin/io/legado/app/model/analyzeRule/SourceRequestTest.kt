package io.legado.app.model.analyzeRule

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.legado.app.constant.AppConst
import io.legado.app.data.entities.BaseSource
import io.legado.app.data.entities.BookSource
import io.legado.app.help.CacheManager
import io.legado.app.help.JsCryptoProviderJvm
import io.legado.app.help.JsCryptoProviders
import io.legado.app.help.JsExtensionsCommon
import io.legado.app.help.UserAgentProvider
import io.legado.app.help.UserAgentProviders
import io.legado.app.help.http.CookieStoreBase
import io.legado.app.help.http.CookieStoreProvider
import io.legado.app.help.http.CookieStoreProviders
import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpProxyClientProvider
import io.legado.app.help.http.OkHttpProxyClientProviders
import io.legado.app.help.http.SourceRequestTimeoutException
import io.legado.app.help.http.mergeCookies
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.http.registerSharedCookieJarBridge
import io.legado.app.help.http.withSourceRequestTimeout
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.model.script.JsBindingInjector
import io.legado.app.model.script.JsEngines
import io.legado.app.model.script.quickjs.QuickJsJsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** 书源请求: 地址写法、时限、cookie 与旧版解密函数。网络部分走本机 HTTP 服务。 */
class SourceRequestTest {

    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val baseUrl get() = "http://127.0.0.1:${server.address.port}"
    private val cookies = MemoryCookieStore()

    /** 只存内存的 cookie 仓库, 取代数据库。 */
    private class MemoryCookieStore : CookieStoreBase(), CookieStoreProvider {
        val saved = HashMap<String, String>()
        private val session = HashMap<String, String>()

        override fun onInsertCookieToDb(domain: String, cookieStr: String) {
            saved[domain] = cookieStr
        }

        public override fun getCookieNoSession(url: String): String =
            saved[io.legado.app.utils.NetworkUtils.getSubDomain(url)].orEmpty()

        public override fun getSessionCookie(domain: String): String? = session[domain]

        override fun updateSessionCookie(domain: String, cookies: String) {
            session[domain] = mergeCookies(session[domain], cookies).orEmpty()
        }
    }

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
        OkHttpProxyClientProviders.impl = object : OkHttpProxyClientProvider {
            override fun getProxyClient(proxy: String?): KmpHttpClient = okHttpClient
        }
        CookieStoreProviders.register(cookies)
        registerSharedCookieJarBridge()
        CacheManager.deleteMemory("127.0.0.1_cookie")
        CacheManager.deleteMemory("example.com_cookie")

        server.executor = executor
        server.createContext("/text") { it.reply("ok".encodeToByteArray()) }
        server.createContext("/bytes") { it.reply(byteArrayOf(1, -1, 0x2A)) }
        server.createContext("/slow") {
            Thread.sleep(2_000)
            runCatching { it.reply("late".encodeToByteArray()) }
        }
        server.createContext("/login") {
            it.responseHeaders.add("Set-Cookie", "token=abc; Max-Age=3600; Path=/")
            it.responseHeaders.add("Set-Cookie", "visit=1; Path=/")
            it.responseHeaders.add("Location", "/home")
            it.sendResponseHeaders(302, -1)
            it.close()
        }
        server.createContext("/home") {
            it.reply(it.requestHeaders.getFirst("Cookie").orEmpty().encodeToByteArray())
        }
        server.start()
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        executor.shutdownNow()
    }

    private fun HttpExchange.reply(body: ByteArray) {
        sendResponseHeaders(200, body.size.toLong())
        responseBody.use { it.write(body) }
    }

    private fun request(url: String, source: BaseSource? = null, callTimeout: Long? = null) =
        AnalyzeUrlCore(url, source = source, callTimeout = callTimeout)

    // region 地址写法

    private fun pageUrl(rule: String, page: Int): String =
        AnalyzeUrlCore(rule, variables = mapOf(AppConst.JsVarName.PAGE to page)).url

    @Test
    fun `尖括号页码列表按页取值`() {
        assertEquals("https://a.com/list.html", pageUrl("https://a.com/list<,_{{page}}>.html", 1))
        assertEquals("https://a.com/list_2.html", pageUrl("https://a.com/list<,_{{page}}>.html", 2))
        assertEquals("https://a.com/a", pageUrl("https://a.com/<a,b>", 1))
        assertEquals("https://a.com/b", pageUrl("https://a.com/<a,b>", 9))
    }

    @Test
    fun `脚本后面的 @result 换成脚本结果`() {
        assertEquals("https://a.com/x7/", AnalyzeUrlCore("<js>'x' + 7</js>https://a.com/@result/").url)
    }

    @Test
    fun `没有传入的脚本变量是 null 而不是未定义`() {
        val result = AnalyzeUrlCore("https://a.com/").evalJS(
            "[page, key, speakText, speakSpeed].every(function (it) { return it == null })"
        )
        assertEquals(true, result)
        assertEquals("k", AnalyzeUrlCore("https://a.com/").evalJS("let key = 'k'; key"))
    }

    // endregion
    // region 请求与时限

    @Test
    fun `带 type 的地址返回十六进制`() = runBlocking {
        assertEquals("01ff2a", request("$baseUrl/bytes,{\"type\":\"ttf\"}").getStrResponseAwait().body)
    }

    @Test
    fun `请求超时按失败报告而不是取消`() = runBlocking {
        for (call in listOf<suspend (AnalyzeUrlCore) -> Any?>(
            { it.getStrResponseAwait() }, { it.getByteArrayAwait() },
        )) {
            val error = runCatching { call(request("$baseUrl/slow", callTimeout = 300)) }.exceptionOrNull()
            assertFalse(error == null || error is CancellationException, "$error")
        }
    }

    @Test
    fun `时限到点抛普通异常 外层取消仍是取消`() = runBlocking {
        assertFailsWith<SourceRequestTimeoutException> { withSourceRequestTimeout(50) { delay(5_000) } }
        assertNull(withTimeoutOrNull(50) { withSourceRequestTimeout(5_000) { delay(5_000) } })
        assertNull(withTimeoutOrNull(300) { request("$baseUrl/slow").getStrResponseAwait() })
    }

    @Test
    fun `限速排队的时间不算进请求时限`() = runBlocking {
        val source = BookSource(bookSourceUrl = "$baseUrl/limited", concurrentRate = "1/900")
        val bodies = List(3) {
            async { request("$baseUrl/text", source, callTimeout = 600).getStrResponseAwait().body }
        }.awaitAll()
        assertEquals(listOf<String?>("ok", "ok", "ok"), bodies)
    }

    // endregion
    // region cookie

    @Test
    fun `按域名保存的 cookie 能取回`() {
        cookies.setCookie("example.com", "a=1")
        cookies.replaceCookie("example.com", "b=2")
        assertEquals(mapOf("a" to "1", "b" to "2"), cookies.cookieToMap(cookies.getCookie("https://www.example.com/x")))
    }

    @Test
    fun `跳转途中下发的 cookie 会保存并带给下一跳`() = runBlocking {
        val source = BookSource(bookSourceUrl = baseUrl, enabledCookieJar = true)
        val sent = request("$baseUrl/login", source).getStrResponseAwait().body.orEmpty()
        assertEquals(mapOf("token" to "abc", "visit" to "1"), cookies.cookieToMap(sent))
        assertEquals("token=abc", cookies.saved["127.0.0.1"])
    }

    @Test
    fun `没有启用 cookie 管理的书源不保存 cookie`() = runBlocking {
        val source = BookSource(bookSourceUrl = baseUrl, enabledCookieJar = false)
        assertEquals("", request("$baseUrl/login", source).getStrResponseAwait().body)
        assertNull(cookies.saved["127.0.0.1"])
    }

    // endregion

    @Test
    fun `旧版解密函数`() {
        val java = object : JsExtensionsCommon {
            override fun getSource(): BaseSource? = null
        }
        val key = "0123456789abcdef"
        val iv = "fedcba9876543210"
        // openssl enc -aes-128-cbc 的结果
        val encrypted = "kFf35T12PxQvFWryS0DeHg=="
        val mode = "AES/CBC/PKCS5Padding"
        assertEquals("正文内容", java.aesBase64DecodeToString(encrypted, key, mode, iv))
        assertEquals("正文内容", java.aesDecodeToString(encrypted, key, mode, iv))
        assertEquals("正文内容", java.aesBase64DecodeToByteArray(encrypted, key, mode, iv)?.decodeToString())
        assertEquals(encrypted, java.aesEncodeToBase64String("正文内容", key, mode, iv))
        assertEquals(encrypted, java.aesEncodeArgsBase64Str("正文内容", key, "CBC", "PKCS5Padding", iv))
        assertEquals(
            "正文内容",
            java.aesDecodeArgsBase64Str(encrypted, java.base64Encode(key).orEmpty(), "CBC", "PKCS5Padding", java.base64Encode(iv).orEmpty()),
        )
        val desKey = "0123456789abcdef01234567"
        val desText = java.tripleDESEncodeBase64Str("正文", desKey, "CBC", "PKCS5Padding", "12345678").orEmpty()
        assertEquals("正文", java.tripleDESDecodeStr(desText, desKey, "CBC", "PKCS5Padding", "12345678"))
        assertEquals(
            "正文",
            java.tripleDESDecodeArgsBase64Str(desText, java.base64Encode(desKey).orEmpty(), "CBC", "PKCS5Padding", "12345678"),
        )
    }
}
