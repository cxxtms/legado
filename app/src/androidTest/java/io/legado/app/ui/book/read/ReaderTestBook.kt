package io.legado.app.ui.book.read

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.model.ActiveReadBookRegistry
import io.legado.app.model.fileBook.FileBook
import io.legado.app.ui.main.MainActivity
import io.legado.app.ui.root.AppRoute
import io.legado.app.ui.root.LaunchRequest
import io.legado.app.ui.root.LaunchRequestBus
import io.legado.app.ui.root.toRouteRef
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertTrue
import java.io.File

/** 测试专用的本地书: 建一本、在阅读页打开, 用完只删自己这一本。 */
class ReaderTestBook(private val content: String = defaultContent()) {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext.applicationContext
    private val file = File(context.cacheDir, "阅读页自动测试.txt")

    lateinit var scenario: ActivityScenario<MainActivity>
        private set
    private lateinit var book: Book

    val decorView: View
        get() {
            lateinit var view: View
            scenario.onActivity { view = it.window.decorView }
            return view
        }

    fun open() {
        file.writeText(content)
        // 上次运行若被中途杀掉, 测试书会留在书架里挡住导入
        runBlocking {
            appDb.bookDao.findByName(file.nameWithoutExtension)
                .filter { it.originName == file.name }
                .forEach { remove(it) }
        }
        book = FileBook.importLocalFile(file.toUri().toString())
        scenario = ActivityScenario.launch(MainActivity::class.java)
        LaunchRequestBus.dispatch(LaunchRequest.OpenRoute(AppRoute.Reader(book.toRouteRef())))
        waitFor("阅读页没有打开测试书") {
            val current = ActiveReadBookRegistry.current
            current?.bookValue?.bookUrl == book.bookUrl &&
                (current.curTextChapter.value?.pageSize ?: 0) > 1
        }
        SystemClock.sleep(1000)
        dismissDialogs()
    }

    /** 关掉盖在阅读页上的弹窗 (首启隐私协议、菜单帮助); 只按返回键, 不替用户点同意。 */
    fun dismissDialogs() {
        repeat(3) {
            if (regainsWindowFocus()) return
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
        assertTrue("阅读页被弹窗挡住", regainsWindowFocus())
    }

    /** 点一下页面正中 (展开/收起阅读菜单)。 */
    fun tapCenter() = decorView.let { tapAt(it.width / 2f, it.height / 2f) }

    fun tapAt(x: Float, y: Float) = drag(x, y, y)

    /** 竖着拖动, [beforeRelease] 在抬手前执行。 */
    fun drag(x: Float, fromY: Float, toY: Float, beforeRelease: () -> Unit = {}) {
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromY)
        if (toY != fromY) {
            for (step in 1..10) send(MotionEvent.ACTION_MOVE, fromY + (toY - fromY) * step / 10)
        }
        beforeRelease()
        send(MotionEvent.ACTION_UP, toY)
    }

    /** 展开阅读菜单; 首次展开会弹菜单帮助, 一并关掉。 */
    fun openMenu() {
        tapCenter()
        SystemClock.sleep(1000)
        dismissDialogs()
    }

    /** 等屏幕上出现文字或说明为 [label] 的控件, 返回它的位置。 */
    fun boundsOf(label: StringResource): Rect {
        val text = runBlocking { getString(label) }
        repeat(50) {
            visibleNode(text)?.let { return it.bounds() }
            SystemClock.sleep(100)
        }
        throw AssertionError("屏幕上没有出现: $text")
    }

    fun isOnScreen(label: StringResource): Boolean =
        visibleNode(runBlocking { getString(label) }) != null

    fun tap(label: StringResource) = tap(runBlocking { getString(label) })

    fun tap(text: String) = act(text, longPress = false)

    fun longPress(label: StringResource) = act(runBlocking { getString(label) }, longPress = true)

    private fun act(text: String, longPress: Boolean) {
        repeat(50) {
            visibleNode(text)?.bounds()?.let { bounds ->
                if (longPress) {
                    drag(bounds.exactCenterX(), bounds.exactCenterY(), bounds.exactCenterY()) {
                        SystemClock.sleep(1000)
                    }
                } else {
                    tapAt(bounds.exactCenterX(), bounds.exactCenterY())
                }
                SystemClock.sleep(600)
                return
            }
            SystemClock.sleep(100)
        }
        throw AssertionError("屏幕上没有出现: $text")
    }

    /** 逐层找: Compose 的控件树不支持系统的 findAccessibilityNodeInfosByText。 */
    private fun visibleNode(
        text: String,
        parent: AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow,
    ): AccessibilityNodeInfo? {
        if (parent == null) return null
        val isMatch = parent.text?.toString() == text || parent.contentDescription?.toString() == text
        if (isMatch && parent.isVisibleToUser) return parent
        return (0 until parent.childCount).firstNotNullOfOrNull { index ->
            parent.getChild(index)?.let { visibleNode(text, it) }
        }
    }

    private fun AccessibilityNodeInfo.bounds() = Rect().also(::getBoundsInScreen)

    fun pressBack() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(600)
    }

    /** 测试书在数据库里存着的样子 */
    fun saved(): Book = checkNotNull(runBlocking { appDb.bookDao.getBook(book.bookUrl) })

    /** 弹窗关掉后焦点要过一会儿才回来; 没等到就再按返回, 会把阅读页也退掉。 */
    private fun regainsWindowFocus(): Boolean {
        repeat(30) {
            if (hasWindowFocus()) return true
            SystemClock.sleep(100)
        }
        return false
    }

    private fun hasWindowFocus(): Boolean {
        var focused = false
        scenario.onActivity { focused = it.hasWindowFocus() }
        return focused
    }

    fun close() {
        if (::scenario.isInitialized) scenario.close()
        if (::book.isInitialized) runBlocking { remove(book) }
        file.delete()
    }

    private suspend fun remove(target: Book) {
        appDb.bookChapterDao.delByBook(target.bookUrl)
        appDb.bookDao.delete(target)
    }

    fun waitFor(
        message: String,
        pollMillis: Long = 100,
        timeoutMillis: Long = 20_000,
        condition: () -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (true) {
            var satisfied = false
            instrumentation.runOnMainSync { satisfied = condition() }
            if (satisfied) return
            assertTrue(message, SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(pollMillis)
        }
    }
}

private fun defaultContent() = (1..6).joinToString("\n") { chapter ->
    "第${chapter}章 测试章节\n" + (1..60).joinToString("\n") { paragraph ->
        "　　这是第${chapter}章的第${paragraph}段。" + "山高月小，水落石出，清风徐来，水波不兴。".repeat(3)
    }
}
