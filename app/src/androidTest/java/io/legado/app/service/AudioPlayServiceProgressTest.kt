package io.legado.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Build
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.constant.BookType
import io.legado.app.constant.NotificationId
import io.legado.app.constant.Status
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.model.AudioPlayShared
import io.legado.app.ui.root.toRouteRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 有声书: 停止时要收尾并保存进度, 播放中也要定期保存, 系统播放控件要知道真实倍速。 */
@RunWith(AndroidJUnit4::class)
class AudioPlayServiceProgressTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext.applicationContext

    private val audioFile = File(context.cacheDir, "audio_play_progress_test.wav")
    private val book = Book(
        bookUrl = "test://audio-play-progress",
        tocUrl = "test://audio-play-progress/toc",
        origin = "test://audio-play-progress/source",
        name = "音频进度测试",
        type = BookType.audio,
        totalChapterNum = 1,
        durChapterPos = START_MS,
    )

    @Before
    fun setUp() = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        audioFile.writeBytes(silentWav(seconds = 120))
        deleteBook()
        appDb.bookDao.insert(book)
        appDb.bookChapterDao.insert(
            BookChapter(
                url = "test://audio-play-progress/1",
                title = "第一章",
                bookUrl = book.bookUrl,
                index = 0,
                resourceUrl = audioFile.toUri().toString(),
            )
        )
        AudioPlayShared.openPlayback(book.toRouteRef())
        onMain { AudioPlayShared.loadOrUpPlayUrl() }
        waitFor({ "没有开始播放" }, 20_000) {
            AudioPlayShared.status == Status.PLAY && savedPosition() >= START_MS
        }
    }

    @After
    fun tearDown() = runBlocking {
        onMain {
            AudioPlayShared.adjustSpeed(1f)
            AudioPlayShared.stop()
        }
        waitFor({ "服务没有停止" }, 10_000) { !AudioPlayService.isRun }
        onMain { AudioPlayShared.releasePlayback() }
        deleteBook()
        audioFile.delete()
        Unit
    }

    @Test
    fun stoppingSavesPositionAndResetsState() = runBlocking {
        onMain { AudioPlayShared.adjustProgress(SEEK_MS) }
        SystemClock.sleep(1500)

        // 与通知栏"停止"按钮同一条路径: 停掉服务
        onMain { AudioPlayShared.stop() }
        waitFor({ "服务没有停止" }, 10_000) { !AudioPlayService.isRun }

        waitFor({ "停止后状态仍是播放中" }, 5_000) { AudioPlayShared.status == Status.STOP }
        waitFor({ "停止时没有保存听到的位置, 存的是 ${savedPosition()}" }, 5_000) {
            savedPosition() >= SEEK_MS
        }
    }

    @Test
    fun positionIsSavedWhilePlaying() = runBlocking {
        waitFor({ "播放中一直没有保存进度, 存的是 ${savedPosition()}" }, 20_000) {
            savedPosition() >= START_MS + 5_000
        }
        assertEquals(Status.PLAY, AudioPlayShared.status)
    }

    @Test
    fun systemPlayerKnowsPlaybackSpeed() = runBlocking {
        onMain { AudioPlayShared.adjustSpeed(2f) }
        waitFor({ "系统播放控件的倍速不是 2 倍, 是 ${systemPlaybackSpeed()}" }, 5_000) {
            systemPlaybackSpeed() == 2f
        }
    }

    private suspend fun deleteBook() {
        appDb.bookChapterDao.delByBook(book.bookUrl)
        appDb.bookDao.getBook(book.bookUrl)?.let { appDb.bookDao.delete(it) }
    }

    private fun savedPosition(): Int = runBlocking {
        appDb.bookDao.getBook(book.bookUrl)?.durChapterPos ?: -1
    }

    @Suppress("DEPRECATION")
    private fun systemPlaybackSpeed(): Float? {
        val manager = context.getSystemService(NotificationManager::class.java)
        val token = manager.activeNotifications
            .firstOrNull { it.id == NotificationId.AudioPlayService }
            ?.notification?.extras
            ?.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
            ?: return null
        return MediaController(context, token).playbackState?.playbackSpeed
    }

    private suspend fun onMain(action: () -> Unit) = withContext(Dispatchers.Main) { action() }

    private fun waitFor(message: () -> String, timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            assertTrue(message(), SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100)
        }
    }

    /** 8kHz 单声道 16 位静音。 */
    private fun silentWav(seconds: Int): ByteArray {
        val dataSize = SAMPLE_RATE * 2 * seconds
        return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(dataSize)
            .array()
    }

    private companion object {
        const val SAMPLE_RATE = 8000
        const val START_MS = 20_000
        const val SEEK_MS = 60_000
    }
}
