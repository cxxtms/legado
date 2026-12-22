package io.legado.app.ui.book.read.page

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.model.ReadBookShared
import io.legado.app.ui.book.read.ReadBookViewModelShared
import io.legado.app.ui.book.read.page.delegate.PageDelegateCompose
import io.legado.app.ui.book.read.page.delegate.SimulationPageDelegateCompose
import io.legado.app.ui.book.read.page.entities.PageDirectionShared
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** 仿真翻页: 从屏幕中部拖动或往回翻时页面要平着卷, 只有从上下角拖才跟着手指斜着卷。 */
@RunWith(AndroidJUnit4::class)
class SimulationDragCornerTest {

    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val delegate = SimulationPageDelegateCompose(
        ReadBookViewModelShared(ReadBookShared(), scope), scope,
    ).apply { setViewSize(1000, 3000) }

    private val touchYField = PageDelegateCompose::class.java.getDeclaredField("touchY")
        .apply { isAccessible = true }

    @After
    fun tearDown() = scope.cancel()

    /** 已经开始拖动后再移动一次, 返回用来画卷角的纵坐标。 */
    private fun dragFrom(startY: Float, direction: PageDirectionShared): Float {
        delegate.onDown(900f, startY)
        delegate.setDirection(direction)
        delegate.isMoved = true
        delegate.onScroll(700f, startY + 50f)
        return touchYField.getFloat(delegate)
    }

    @Test
    fun draggingFromTheMiddleCurlsFlat() {
        assertEquals(1f, dragFrom(1200f, PageDirectionShared.NEXT), 0f)
        assertEquals(3000f, dragFrom(1800f, PageDirectionShared.NEXT), 0f)
    }

    @Test
    fun turningBackCurlsFlat() {
        assertEquals(3000f, dragFrom(300f, PageDirectionShared.PREV), 0f)
    }

    @Test
    fun draggingFromACornerFollowsTheFinger() {
        assertEquals(350f, dragFrom(300f, PageDirectionShared.NEXT), 0f)
        assertEquals(2850f, dragFrom(2800f, PageDirectionShared.NEXT), 0f)
    }
}
