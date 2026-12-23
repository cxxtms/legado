package io.legado.app.ui.book.read

import android.os.SystemClock
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.help.config.ReadBookConfig
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 开了"隐藏状态栏/导航栏"时收起阅读菜单: 系统栏要等菜单滑出播完 (200ms) 再隐藏。
 * 边滑边隐藏会让顶栏高度跟着状态栏逐帧变化, 收起时发顿。
 */
@RunWith(AndroidJUnit4::class)
class ReaderMenuCloseTest {

    private val testBook = ReaderTestBook()
    private val originalHideStatusBar = ReadBookConfig.hideStatusBar
    private val originalHideNavigationBar = ReadBookConfig.hideNavigationBar
    private val settings = mutableListOf<SystemSettingOverride>()
    private lateinit var decorView: View

    @Before
    fun setUp() {
        // 系统首次全屏提示会抢走窗口焦点
        settings += SystemSettingOverride("secure", "immersive_mode_confirmations", "confirmed")
        ReadBookConfig.hideStatusBar = true
        ReadBookConfig.hideNavigationBar = true
        testBook.open()
        decorView = testBook.decorView
        // 模拟器常把动画关掉, 关掉就没有"滑出期间"可测。要在窗口打开后再改:
        // Compose 只在有窗口时监听这项设置, 同一进程里先改后开会一直沿用旧值
        settings += SystemSettingOverride("global", "animator_duration_scale", "1")
        SystemClock.sleep(500)
    }

    @After
    fun tearDown() {
        ReadBookConfig.hideStatusBar = originalHideStatusBar
        ReadBookConfig.hideNavigationBar = originalHideNavigationBar
        testBook.close()
        settings.forEach { it.restore() }
    }

    @Test
    fun systemBarsHideAfterMenuSlidOut() {
        // 首次展开会弹菜单帮助, 先走一遍
        openMenu()
        testBook.dismissDialogs()
        closeMenu()

        repeat(3) {
            openMenu()
            val hiddenAfter = closeMenu()
            assertTrue("菜单还在滑出, 状态栏 $hiddenAfter ms 就隐藏了", hiddenAfter >= 150)
        }
    }

    private fun openMenu() {
        testBook.tapCenter()
        testBook.waitFor("展开菜单后状态栏没有显示") { statusBarVisible() }
        SystemClock.sleep(700)
    }

    /** 点页面收起菜单, 返回从松手到状态栏开始隐藏的毫秒数。 */
    private fun closeMenu(): Long {
        testBook.tapCenter()
        val released = SystemClock.elapsedRealtime()
        testBook.waitFor("收起菜单后状态栏没有隐藏", pollMillis = 5) { !statusBarVisible() }
        return (SystemClock.elapsedRealtime() - released).also { SystemClock.sleep(700) }
    }

    private fun statusBarVisible(): Boolean =
        ViewCompat.getRootWindowInsets(decorView)
            ?.isVisible(WindowInsetsCompat.Type.statusBars()) == true
}
