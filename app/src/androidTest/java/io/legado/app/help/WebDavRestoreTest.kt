package io.legado.app.help

import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.iki.elonen.NanoHTTPD
import io.legado.app.constant.PreferKey
import io.legado.app.data.appDb
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.ui.book.read.PreferenceBackup
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 从会把下载转到另一台服务器的网盘恢复旧版备份: 书和设置都要回来, 账号密码不能带给另一台服务器。 */
@RunWith(AndroidJUnit4::class)
class WebDavRestoreTest {

    private val preferences = PreferenceProviders.get()
    private val preferenceBackup = PreferenceBackup(
        PreferKey.webDavUrl,
        PreferKey.webDavDir,
        PreferKey.webDavAccount,
        PreferKey.webDavPassword,
        PreferKey.keyPageOnLongPress,
        PreferKey.brightness,
    )
    private val storage = StorageServer()
    private val cloud = CloudServer { "http://localhost:${storage.listeningPort}/signed.zip" }

    @Before
    fun setUp() {
        storage.start()
        cloud.start()
        preferenceBackup.clear()
        preferences.putString(PreferKey.webDavUrl, "http://127.0.0.1:${cloud.listeningPort}/dav/")
        preferences.putString(PreferKey.webDavAccount, "tester")
        preferences.putString(PreferKey.webDavPassword, "test")
        runBlocking { AppWebDav.upConfig() }
    }

    @After
    fun tearDown() {
        preferenceBackup.restore()
        runBlocking {
            AppWebDav.upConfig()
            appDb.bookDao.getBook(BOOK_URL)?.let { appDb.bookDao.delete(it) }
        }
        cloud.stop()
        storage.stop()
    }

    @Test
    fun restoresOldBackupThroughRedirect() {
        runBlocking { AppWebDav.restoreWebDav("backup2026-01-21.zip") }

        val book = runBlocking { appDb.bookDao.getBook(BOOK_URL) }
        assertNotNull("书没有恢复回来", book)
        assertEquals("本书的翻页动画没有恢复", 2, book?.ownPageAnim())
        assertEquals("本书的朗读引擎没有恢复", "123", book?.config?.ttsEngine)
        assertEquals("长按翻页开关没有恢复", false, preferences.getBoolean(PreferKey.keyPageOnLongPress, true))
        assertEquals("亮度没有恢复", 77, preferences.getInt(PreferKey.brightness, -1))
        assertEquals(1, storage.authorizations.size)
        assertNull("账号密码带给了另一台服务器", storage.authorizations.single())
    }

    /** 网盘: 只认带账号的请求, 下载一律转到 [downloadUrl]。 */
    private class CloudServer(private val downloadUrl: () -> String) : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response {
            session.parseBody(HashMap())
            return when {
                session.headers["authorization"] == null -> reply(Response.Status.UNAUTHORIZED)
                session.method == Method.GET -> reply(Response.Status.FOUND).apply {
                    addHeader("Location", downloadUrl())
                }

                else -> reply(Response.Status.OK)
            }
        }

        private fun reply(status: Response.IStatus) = newFixedLengthResponse(status, MIME_PLAINTEXT, "")
    }

    /** 真正存文件的服务器, 记下收到的账号信息。 */
    private class StorageServer : NanoHTTPD("127.0.0.1", 0) {
        val authorizations = CopyOnWriteArrayList<String?>()

        override fun serve(session: IHTTPSession): Response {
            authorizations += session.headers["authorization"]
            val zip = oldBackupZip()
            return newFixedLengthResponse(
                Response.Status.OK, "application/zip", ByteArrayInputStream(zip), zip.size.toLong(),
            )
        }
    }

    private companion object {
        const val BOOK_URL = "https://restore.test/book/1"

        /** 旧版应用写出的备份格式: 设置在 config.xml, 书架在 bookshelf.json。 */
        fun oldBackupZip(): ByteArray = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                mapOf(
                    "bookshelf.json" to """
                        [{"bookUrl":"$BOOK_URL","tocUrl":"$BOOK_URL","origin":"https://restore.test",
                        "originName":"恢复测试","name":"恢复测试书","author":"测试","type":8,"group":0,
                        "readConfig":{"reverseToc":false,"pageAnim":2,"reSegment":false,"imageStyle":null,
                        "useReplaceRule":true,"delTag":0,"ttsEngine":"123","splitLongChapter":true,
                        "readSimulating":false,"startChapter":0,"dailyChapters":3}}]
                    """.trimIndent(),
                    "config.xml" to """
                        <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                        <map>
                            <boolean name="keyPageOnLongPress" value="false" />
                            <int name="brightness" value="77" />
                        </map>
                    """.trimIndent(),
                ).forEach { (name, content) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()
    }
}
