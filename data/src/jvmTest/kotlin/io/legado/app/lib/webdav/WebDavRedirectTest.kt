package io.legado.app.lib.webdav

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpClientProvider
import io.legado.app.help.http.OkHttpClientProviders
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 网盘把下载转到别的地址 (Alist、123 云盘等常见做法) 时, 备份和书籍仍能下载, 且账号密码不外泄。 */
class WebDavRedirectTest {

    private class Hop(val path: String, val authorization: String?)

    private val cloud = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val storage = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val cloudHops = CopyOnWriteArrayList<Hop>()
    private val storageHops = CopyOnWriteArrayList<Hop>()
    private val target = File.createTempFile("backup", ".zip")

    private val rootUrl get() = "http://127.0.0.1:${cloud.address.port}/dav/legado/"
    private val storageUrl get() = "http://localhost:${storage.address.port}/files/signed.zip?sign=abc"
    private val authorization = Authorization("user", "test")
    private val scopedAuth = WebDavAuthProvider { requestUrl ->
        authorization.takeIf { isRequestUrlInScope(rootUrl, requestUrl) }
    }

    @BeforeTest
    fun setUp() {
        OkHttpClientProviders.register(object : OkHttpClientProvider {
            override val okHttpClient: KmpHttpClient = io.legado.app.help.http.okHttpClient
        })
        cloud.createContext("/") { exchange ->
            cloudHops += exchange.hop()
            when (exchange.requestURI.path) {
                "/dav/legado/elsewhere.zip" -> exchange.redirect(storageUrl)
                "/dav/legado/same-server.zip" -> exchange.redirect("/d/signed.zip")
                "/d/signed.zip" -> exchange.reply("same server")
                else -> exchange.reply("direct")
            }
        }
        storage.createContext("/") { exchange ->
            storageHops += exchange.hop()
            exchange.reply("other server")
        }
        cloud.start()
        storage.start()
    }

    @AfterTest
    fun tearDown() {
        cloud.stop(0)
        storage.stop(0)
        target.delete()
    }

    private fun HttpExchange.hop() = Hop(requestURI.path, requestHeaders.getFirst("Authorization"))

    private fun HttpExchange.redirect(location: String) {
        responseHeaders.add("Location", location)
        sendResponseHeaders(302, -1)
        close()
    }

    private fun HttpExchange.reply(body: String) {
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(200, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun download(url: String): String = runBlocking {
        WebDav(url, authorization, scopedAuth).downloadTo(target.absolutePath, true)
        target.readText()
    }

    @Test
    fun `下载被转到另一台服务器时能下完 且不带账号密码`() {
        assertEquals("other server", download("${rootUrl}elsewhere.zip"))
        assertNotNull(cloudHops.single().authorization)
        assertNull(storageHops.single().authorization)
    }

    @Test
    fun `下载被转到同一服务器的别的目录时能下完 且仍带账号密码`() {
        assertEquals("same server", download("${rootUrl}same-server.zip"))
        assertEquals(listOf("/dav/legado/same-server.zip", "/d/signed.zip"), cloudHops.map { it.path })
        assertTrue(cloudHops.all { it.authorization == authorization.data })
    }

    @Test
    fun `没有转地址时照常下载`() {
        assertEquals("direct", download("${rootUrl}backup2026-12-23.zip"))
    }

    @Test
    fun `一开始就不在配置范围内的地址仍然不发请求`() {
        assertFailsWith<IOException> { download("http://127.0.0.1:${cloud.address.port}/other/backup.zip") }
        assertTrue(cloudHops.isEmpty())
    }

    @Test
    fun `目录名含中文或空格时请求算在范围内`() {
        assertTrue(isRequestUrlInScope("http://host/dav/阅读/", "http://host/dav/%E9%98%85%E8%AF%BB/backup.zip"))
        assertTrue(isRequestUrlInScope("http://host/dav/my books/", "http://host/dav/my%20books/backup.zip"))
        assertFalse(isRequestUrlInScope("http://host/dav/阅读/", "http://host/dav/%E9%98%85/backup.zip"))
    }
}
