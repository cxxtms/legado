package io.legado.app.ui.book.video

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.ui.main.MainActivity
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 视频退到后台、或别的应用开始出声时, 必须停下来。 */
@RunWith(AndroidJUnit4::class)
class VideoBackgroundPauseTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext.applicationContext
    private val mediaFile = File(context.cacheDir, "video_background_pause_test.wav")

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var provider: AndroidVideoPlayPlatformProvider
    private lateinit var screenModel: VideoPlayScreenModel
    private lateinit var controller: AndroidVideoPlayerController

    @Before
    fun setUp() {
        mediaFile.writeBytes(silentWav(seconds = 60))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            provider = AndroidVideoPlayPlatformProvider(activity)
            screenModel = VideoPlayScreenModel()
            controller = provider.createController(screenModel) {} as AndroidVideoPlayerController
            provider.onControllerVisible(controller)
            controller.player.setMediaItem(MediaItem.fromUri(mediaFile.toUri()))
            controller.player.prepare()
            controller.player.play()
        }
        waitFor("没有开始播放") { controller.player.isPlaying }
    }

    @After
    fun tearDown() {
        scenario.onActivity {
            controller.player.release()
            screenModel.onCleared()
        }
        scenario.close()
        mediaFile.delete()
    }

    @Test
    fun goingToBackgroundPauses() {
        scenario.onActivity {
            // 系统的顺序: 先 onPause (页面转为不可见), 再 onStop
            provider.onControllerInvisible(controller)
            provider.onActivityStopped()
            assertFalse("退到后台后还在播放", controller.player.playWhenReady)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun anotherAppPlayingPauses() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            )
            .setOnAudioFocusChangeListener { }
            .build()
        audioManager.requestAudioFocus(request)
        try {
            waitFor("别的应用出声后视频没有暂停") { !controller.player.playWhenReady }
        } finally {
            audioManager.abandonAudioFocusRequest(request)
        }
    }

    private fun waitFor(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (true) {
            var satisfied = false
            instrumentation.runOnMainSync { satisfied = condition() }
            if (satisfied) return
            assertTrue(message, SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100)
        }
    }

    /** 8kHz 单声道 16 位静音。 */
    private fun silentWav(seconds: Int): ByteArray {
        val sampleRate = 8000
        val dataSize = sampleRate * 2 * seconds
        return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(dataSize)
            .array()
    }
}
