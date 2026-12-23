package io.legado.app.ui.book.read

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfig
import io.legado.app.help.tts.installedTtsEngines
import io.legado.app.model.ActiveReadBookRegistry
import io.legado.app.model.ReadAloud
import io.legado.app.service.BaseReadAloudService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 阅读页音量键: 按"音量键翻页""朗读时音量键翻页"两个开关决定翻页还是调音量。 */
@RunWith(AndroidJUnit4::class)
class ReaderVolumeKeyTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val testBook = ReaderTestBook()
    private val switches = listOf(
        PreferKey.volumeKeyPage, PreferKey.volumeKeyPageOnPlay, PreferKey.keyPageOnLongPress,
    ).map(::BooleanPreferenceOverride)
    private val originalEngine = AppConfig.ttsEngine
    private val originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

    @Before
    fun setUp() {
        switches.forEach { it.clear() }
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2,
            0,
        )
        testBook.open()
    }

    @After
    fun tearDown() {
        if (BaseReadAloudService.isRun) {
            ReadAloud.stop(context)
            testBook.waitFor("朗读没有停止") { !BaseReadAloudService.isRun }
        }
        testBook.close()
        AppConfig.ttsEngine = originalEngine
        switches.forEach { it.restore() }
        ReadAloud.refreshAloudClass()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0)
    }

    @Test
    fun turnsPageByDefault() {
        val page = currentPage()
        val volume = mediaVolume()

        pressVolumeDown()

        assertEquals("音量键没有翻页", page + 1, currentPage())
        assertEquals("翻页时不该调音量", volume, mediaVolume())
    }

    @Test
    fun adjustsVolumeWhenSwitchedOff() {
        val page = currentPage()
        volumeKeyPage.set(false)

        assertVolumeKeyAdjustsVolume("关掉开关后音量键没有调音量")
        assertEquals("关掉开关后仍在翻页", page, currentPage())
    }

    @Test
    fun holdingKeepsTurningOnlyWhenSwitchedOn() {
        val volume = mediaVolume()
        val page = currentPage()
        holdVolumeDown()
        val pageAfterHold = currentPage()
        assertTrue("按住应连续翻页: $page -> $pageAfterHold", pageAfterHold >= page + 3)

        keyPageOnLongPress.set(false)
        holdVolumeDown()
        assertEquals("关掉连翻后按住应只翻一页", pageAfterHold + 1, currentPage())
        assertEquals("按住翻页时不该调音量", volume, mediaVolume())
    }

    @Test
    fun readAloudUsesItsOwnSwitch() {
        startReadAloud()

        assertVolumeKeyAdjustsVolume("朗读时音量键没有调音量")

        volumeKeyPageOnPlay.set(true)
        val volume = mediaVolume()
        repeat(MAX_PRESSES) { pressVolumeDown() }
        assertEquals("开了朗读时翻页, 仍在调音量", volume, mediaVolume())

        volumeKeyPage.set(false)
        assertVolumeKeyAdjustsVolume("总开关关掉后仍不能调音量")
    }

    private val volumeKeyPage get() = switches[0]
    private val volumeKeyPageOnPlay get() = switches[1]
    private val keyPageOnLongPress get() = switches[2]

    private fun startReadAloud() {
        AppConfig.ttsEngine = context.packageManager.installedTtsEngines()
            .first { it.packageName == instrumentation.context.packageName }
            .toEngineConfig()
        ReadAloud.refreshAloudClass()
        ReadAloud.play(context)
        testBook.waitFor("朗读没有开始") { BaseReadAloudService.isPlay() }
    }

    /** 没有声音在播时, 系统第一下只弹出音量条, 再按才调, 故按到变化为止。 */
    private fun assertVolumeKeyAdjustsVolume(message: String) {
        val volume = mediaVolume()
        repeat(MAX_PRESSES) {
            pressVolumeDown()
            if (mediaVolume() < volume) return
        }
        fail(message)
    }

    private fun pressVolumeDown() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_VOLUME_DOWN)
        SystemClock.sleep(800)
    }

    /** 按住约 1 秒: 系统会不断补发带重复计数的按下事件。 */
    private fun holdVolumeDown() {
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, repeatCount: Int) = instrumentation.sendKeySync(
            KeyEvent(
                downTime, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_VOLUME_DOWN, repeatCount,
            )
        )
        repeat(4) { repeatCount ->
            send(KeyEvent.ACTION_DOWN, repeatCount)
            SystemClock.sleep(250)
        }
        send(KeyEvent.ACTION_UP, 0)
        SystemClock.sleep(800)
    }

    private fun currentPage(): Int =
        checkNotNull(ActiveReadBookRegistry.current).durPageIndex.value

    private fun mediaVolume(): Int = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

    private companion object {
        const val MAX_PRESSES = 3
    }
}
