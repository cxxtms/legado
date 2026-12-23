package io.legado.app.service

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.constant.NotificationId
import io.legado.app.ui.main.AndroidUpdateBookCallback
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 后台更新书架的前台服务: 刚启动就停止时, 系统会因为它没来得及进入前台而让整个应用崩溃
 * (ForegroundServiceDidNotStartInTimeException), 那时测试报的是 "Process crashed"。
 */
@RunWith(AndroidJUnit4::class)
class UpdateBookServiceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val callback = AndroidUpdateBookCallback
    private val wasActivityVisible = callback.isActivityVisible

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        callback.isActivityVisible = false
    }

    @After
    fun tearDown() {
        callback.onProgressCancel()
        waitFor("更新服务没有停止") { isStopped() }
        callback.isActivityVisible = wasActivityVisible
    }

    @Test
    fun cancellingRightAfterStartDoesNotCrash() {
        repeat(ROUNDS) {
            onMainThread {
                showProgress()
                callback.onProgressCancel()
            }
            waitFor("第 ${it + 1} 次取消后服务还在") { isStopped() }
        }
    }

    @Test
    fun returningToTheAppRightAfterStartDoesNotCrash() {
        repeat(ROUNDS) {
            onMainThread {
                showProgress()
                callback.isActivityVisible = true
                showProgress()
                callback.isActivityVisible = false
            }
            waitFor("第 ${it + 1} 次回到应用后服务还在") { isStopped() }
        }
    }

    @Test
    fun startingAgainAfterCancelKeepsTheServiceRunning() {
        onMainThread {
            showProgress()
            callback.onProgressCancel()
            showProgress()
        }
        waitFor("服务没有启动") { UpdateBookService.isRun }
        // 留时间给迟到的停止: 它不该把重新启动的服务停掉
        SystemClock.sleep(1_000)
        assertTrue("重新启动的服务被先前的取消停掉了", UpdateBookService.isRun && isInForeground())

        callback.onProgressCancel()
        waitFor("取消后服务还在") { isStopped() }
    }

    @Test
    fun notificationShowsProgressAndItsButtonStopsTheService() {
        showProgress()
        waitFor("服务没有进入前台") { UpdateBookService.isRun && isInForeground() }

        // 服务进入前台时先放占位通知, 下一次进度才刷出数字
        showProgress()
        waitFor("通知没有显示进度") { progressText() == PROGRESS }

        checkNotNull(notification()).actions.single().actionIntent.send()
        waitFor("点通知上的取消后服务还在") { isStopped() }
    }

    private fun showProgress() =
        callback.onProgressUpdate(active = true, title = "更新目录", content = PROGRESS, count = 1, total = 3)

    /** 占住主线程, 服务在这段代码结束前一定来不及进入前台 (真实情形: MainActivity 的 onStop / onStart)。 */
    private fun onMainThread(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun isStopped(): Boolean =
        runningService() == null && !UpdateBookService.isRun && notification() == null

    private fun notification(): Notification? =
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .firstOrNull { it.id == NotificationId.UpdateBookService }
            ?.notification

    private fun progressText(): String? =
        notification()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun isInForeground(): Boolean = runningService()?.foreground == true

    @Suppress("DEPRECATION")
    private fun runningService(): ActivityManager.RunningServiceInfo? =
        context.getSystemService(ActivityManager::class.java).getRunningServices(Int.MAX_VALUE)
            .firstOrNull { it.service.className == UpdateBookService::class.java.name }

    private fun waitFor(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (!condition()) {
            assertTrue(message, SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(50)
        }
    }

    private companion object {
        const val ROUNDS = 10
        const val PROGRESS = "1/3"
    }
}
