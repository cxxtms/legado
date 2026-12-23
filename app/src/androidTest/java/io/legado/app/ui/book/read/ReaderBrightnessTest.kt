package io.legado.app.ui.book.read

import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.help.config.currentNightTheme
import io.legado.app.model.ActiveReadBookRegistry
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.adjust_pos
import legado.ui.generated.resources.brightness_auto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 阅读菜单的亮度条: 只改阅读页的亮度, 离开阅读页就还原。 */
@RunWith(AndroidJUnit4::class)
class ReaderBrightnessTest {

    private val testBook = ReaderTestBook()
    private val preferences = PreferenceProviders.get()
    private val preferenceBackup = PreferenceBackup(
        PreferKey.showBrightnessView,
        PreferKey.brightnessAuto,
        PreferKey.brightness,
        PreferKey.nightBrightness,
        PreferKey.brightnessVwPos,
    )

    @Before
    fun setUp() = preferenceBackup.clear()

    @After
    fun tearDown() {
        testBook.close()
        preferenceBackup.restore()
    }

    @Test
    fun barSetsBrightnessUntilReaderCloses() {
        testBook.open()
        testBook.openMenu()
        assertEquals("默认应跟随系统", BRIGHTNESS_OVERRIDE_NONE, windowBrightness())

        testBook.tap(Res.string.brightness_auto)
        waitForBrightness(100 / 255f)

        val autoButton = testBook.boundsOf(Res.string.brightness_auto)
        val sideButton = testBook.boundsOf(Res.string.adjust_pos)
        val trackHeight = (sideButton.top - autoButton.bottom).toFloat()
        testBook.drag(
            x = autoButton.exactCenterX(),
            fromY = autoButton.bottom + trackHeight * 0.6f,
            toY = autoButton.bottom.toFloat(),
        ) {
            waitForBrightness(1f)
            assertFalse("还没松手就存了", preferences.contains(levelKey))
        }
        testBook.waitFor("松手后没有保存亮度") { preferences.getInt(levelKey, -1) == 255 }
        waitForBrightness(1f)

        testBook.tap(Res.string.adjust_pos)
        val screenCenter = decorView.width / 2
        assertTrue("亮度条没有换到右边", testBook.boundsOf(Res.string.adjust_pos).left > screenCenter)

        testBook.tap(Res.string.brightness_auto)
        waitForBrightness(BRIGHTNESS_OVERRIDE_NONE)
        testBook.tap(Res.string.brightness_auto)
        waitForBrightness(1f)

        // 第一下收起菜单, 第二下退出阅读页
        testBook.pressBack()
        assertEquals("收起菜单后亮度应保持", 1f, windowBrightness())
        testBook.pressBack()
        testBook.waitFor("没有退出阅读页") { ActiveReadBookRegistry.current == null }
        waitForBrightness(BRIGHTNESS_OVERRIDE_NONE)
    }

    @Test
    fun hiddenBarFollowsSystem() {
        preferences.putBoolean(PreferKey.showBrightnessView, false)
        preferences.putBoolean(PreferKey.brightnessAuto, false)
        testBook.open()
        testBook.openMenu()

        assertFalse("关掉后仍显示亮度条", testBook.isOnScreen(Res.string.brightness_auto))
        assertEquals("亮度条关掉后应跟随系统", BRIGHTNESS_OVERRIDE_NONE, windowBrightness())
    }

    private val levelKey
        get() = if (currentNightTheme()) PreferKey.nightBrightness else PreferKey.brightness

    private fun waitForBrightness(expected: Float) {
        val view = decorView
        testBook.waitFor("亮度应为 $expected") { view.brightness() == expected }
    }

    private fun windowBrightness(): Float = decorView.brightness()

    // 只能在测试线程上取 (取的时候要切到主线程)
    private val decorView get() = testBook.decorView

    private fun View.brightness(): Float = (layoutParams as LayoutParams).screenBrightness
}
