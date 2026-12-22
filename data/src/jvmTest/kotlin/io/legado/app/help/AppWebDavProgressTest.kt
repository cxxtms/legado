package io.legado.app.help

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.legado.app.constant.PreferKey
import io.legado.app.data.AppDbAccessor
import io.legado.app.data.AppDbProviders
import io.legado.app.data.dao.BookDao
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.help.config.AppConfigAccessor
import io.legado.app.help.config.AppConfigProviders
import io.legado.app.help.config.PreferenceProvider
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpClientProvider
import io.legado.app.help.http.OkHttpClientProviders
import io.legado.app.help.http.okHttpClient
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 阅读进度与云端比对。网盘用本机 HTTP 服务代替: 只认目录是否存在与文件内容。 */
class AppWebDavProgressTest {

    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val folders: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val files: MutableMap<String, String> = ConcurrentHashMap()

    @Volatile
    private var downloadStatus = 200

    private val progressPath = "/dav/legado/bookProgress/书_作者.json"
    private val book = Book(
        bookUrl = "https://example.com/book",
        name = "书",
        author = "作者",
        durChapterIndex = 3,
        durChapterPos = 10,
    )

    private inline fun <reified T> stub(crossinline answer: (method: String, key: Any?) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method.name, args?.firstOrNull())
        } as T

    @BeforeTest
    fun setUp() {
        server.executor = executor
        server.createContext("/dav/") { handle(it) }
        server.start()
        val address = "http://127.0.0.1:${server.address.port}/dav/ "
        val settings = mapOf(
            PreferKey.webDavUrl to address,
            PreferKey.webDavAccount to "user",
            PreferKey.webDavPassword to "test",
        )
        PreferenceProviders.register(stub { method, key ->
            when (method) {
                "getAll" -> settings
                "getString" -> if (key == PreferKey.webDavDir) "legado" else settings[key].orEmpty()
                "getBoolean" -> false
                "getInt" -> 0
                else -> null
            }
        })
        AppConfigProviders.register(stub<AppConfigAccessor> { method, _ ->
            when (method) {
                "getSyncBookProgress" -> true
                "getWebDavUrl" -> address
                else -> null
            }
        })
        val bookDao = stub<BookDao> { _, _ -> null }
        AppDbProviders.register(stub<AppDbAccessor> { method, _ -> if (method == "getBookDao") bookDao else null })
        OkHttpClientProviders.register(object : OkHttpClientProvider {
            override val okHttpClient: KmpHttpClient = io.legado.app.help.http.okHttpClient
        })
        folders += "/dav/"
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        executor.shutdownNow()
        AppDbProviders.unregister()
    }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val body = exchange.requestBody.readBytes().decodeToString()
        val parent = path.removeSuffix("/").substringBeforeLast("/") + "/"
        when (exchange.requestMethod) {
            "PROPFIND" -> if (path in folders) {
                exchange.reply(
                    207,
                    """<d:multistatus xmlns:d="DAV:"><d:response><d:href>$path</d:href></d:response></d:multistatus>""",
                )
            } else {
                exchange.reply(404)
            }
            "MKCOL" -> if (parent in folders) {
                folders += path
                exchange.reply(201)
            } else {
                exchange.reply(409)
            }
            "PUT" -> if (parent in folders) {
                files[path] = body
                exchange.reply(201)
            } else {
                exchange.reply(409)
            }
            else -> when {
                downloadStatus != 200 -> exchange.reply(downloadStatus)
                path in files -> exchange.reply(200, files.getValue(path))
                else -> exchange.reply(404)
            }
        }
    }

    private fun HttpExchange.reply(status: Int, body: String = "") {
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun cloudProgress(index: Int) {
        folders += listOf("/dav/legado/", "/dav/legado/bookProgress/")
        files[progressPath] = """{"name":"书","author":"作者","durChapterIndex":$index,""" +
            """"durChapterPos":0,"durChapterTime":1,"durChapterTitle":"章"}"""
    }

    private fun sync(): BookProgress? = runBlocking {
        var newer: BookProgress? = null
        AppWebDavShared.syncProgress(book, onNewProgress = { newer = it })
        newer
    }

    @Test
    fun `还没认证时也会先认证再比对云端进度`() {
        cloudProgress(index = 9)
        assertEquals(9, sync()?.durChapterIndex)
    }

    @Test
    fun `没取到云端进度时不覆盖云端`() {
        cloudProgress(index = 9)
        val before = files[progressPath]
        downloadStatus = 503
        assertNull(sync())
        assertEquals(before, files[progressPath])
    }

    @Test
    fun `云端没有进度时上传 目录不存在则先建好`() {
        assertNull(sync())
        assertTrue(files.getValue(progressPath).contains("\"durChapterIndex\":3"), files.toString())
    }

    @Test
    fun `云端较旧时上传本机进度`() {
        cloudProgress(index = 1)
        assertNull(sync())
        assertTrue(files.getValue(progressPath).contains("\"durChapterIndex\":3"), files.toString())
    }
}
