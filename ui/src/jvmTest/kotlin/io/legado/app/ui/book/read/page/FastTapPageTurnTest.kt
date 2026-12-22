package io.legado.app.ui.book.read.page

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.DrawScope
import io.legado.app.model.ReadBookShared
import io.legado.app.ui.book.read.ReadBookViewModelShared
import io.legado.app.ui.book.read.page.delegate.HorizontalPageDelegateCompose
import io.legado.app.ui.book.read.page.entities.PageDirectionShared
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 左右翻页时快速连点: 上一次动画没播完, 这一下点击也要翻页。 */
class FastTapPageTurnTest {

    /** 时钟不走, 动画一直处于播放中。 */
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined + BroadcastFrameClock())

    /** 前后都有页的左右翻页。 */
    private class EndlessPages(scope: CoroutineScope) :
        HorizontalPageDelegateCompose(ReadBookViewModelShared(ReadBookShared(), scope), scope) {
        override fun hasNext() = true
        override fun hasPrev() = true

        @Composable
        override fun renderPages(
            pageWidthPx: Int,
            currentOffset: Float,
            direction: PageDirectionShared,
            prevContent: @Composable () -> Unit,
            curContent: @Composable () -> Unit,
            nextContent: @Composable () -> Unit,
        ) = Unit

        override fun DrawScope.drawShadow(currentOffset: Float, viewWidth: Int) = Unit
    }

    private val delegate = EndlessPages(scope).apply { setViewSize(1000, 2000) }

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun `动画播放中再点一下继续翻页`() {
        for (direction in listOf(PageDirectionShared.NEXT, PageDirectionShared.PREV)) {
            repeat(4) { count ->
                delegate.onDown(900f, 1000f)
                delegate.clickTurnPage(direction)
                assertTrue(delegate.isStarted, "第 ${count + 1} 次点击没有翻页")
                assertEquals(direction, delegate.mDirection)
            }
        }
    }
}
