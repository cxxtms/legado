package io.legado.app.ui.book.read

import io.legado.app.constant.PageAnim
import io.legado.app.data.TempTestDb
import io.legado.app.data.entities.Book
import io.legado.app.data.registerTempTestDb
import io.legado.app.help.config.AppConfigAccessor
import io.legado.app.help.config.AppConfigProviders
import io.legado.app.model.ActiveReadAloudHostPorts
import io.legado.app.model.PositionOrigin
import io.legado.app.model.PositionSnapshot
import io.legado.app.model.ReadBookPlatform
import io.legado.app.model.ReadBookPlatforms
import io.legado.app.model.ReadBookShared
import io.legado.app.ui.book.read.page.entities.TextChapterShared
import io.legado.app.ui.book.read.page.entities.TextLine
import io.legado.app.ui.book.read.page.entities.TextPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

/** 滚动模式边听边滑: 念到下一页才动画面; 滑动停稳后从屏幕最上面那一行接着念。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReadAloudScrollTest {

    private object FakePlatform : ReadBookPlatform {
        override var isReadAloudRun = true
        override var isReadAloudPause = false
        override suspend fun awaitReadAloudStopped() = Unit
        override fun playReadAloud(play: Boolean, startPos: Int) = Unit
        override fun pauseReadAloud() = Unit
        override val isCacheBookServiceRun = false
        override fun clearImageCache() = Unit
        override fun clearTextFileCache() = Unit
    }

    private lateinit var db: TempTestDb
    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private lateinit var readBook: ReadBookShared
    private lateinit var viewModel: ReadBookViewModelShared

    @Before
    fun setUp() {
        db = registerTempTestDb("legado-aloud-scroll-test")
        FakePlatform.isReadAloudRun = true
        FakePlatform.isReadAloudPause = false
        ReadBookPlatforms.register(FakePlatform)
        AppConfigProviders.register(
            Proxy.newProxyInstance(
                AppConfigAccessor::class.java.classLoader, arrayOf(AppConfigAccessor::class.java),
            ) { _, method, _ -> if (method.name == "getPreDownloadNum") 0 else error(method.name) } as AppConfigAccessor
        )
        // 每页 4 行、每行 9 字; 段: 0-1 行, 2 行, 3 行到下一页的 5 行, 6 行, 7 行
        val paragraphEnds = setOf(1, 2, 5, 6, 7)
        var position = 0
        val lines = (0..7).map { index ->
            TextLine(
                text = if (index == 6) "……………………………" else "一二三四五六七八九",
                chapterPosition = position,
                pagePosition = 0,
                lineTop = 20f + index % 4 * 100,
                lineBottom = 100f + index % 4 * 100,
                isParagraphEnd = index in paragraphEnds,
            ).also { position += it.charSize + if (it.isParagraphEnd) 1 else 0 }
        }
        starts = lines.map { it.chapterPosition }
        val chapter = TextChapterShared(1, listOf(page(lines.take(4)), page(lines.drop(4))))
        readBook = ReadBookShared().apply {
            bookValue = Book(bookUrl = "file:///a.txt").apply {
                config.pageAnim = PageAnim.scrollPageAnim
            }
            chapterSize = 2
            simulatedChapterSize = 2
            nextChapter = chapter
        }
        viewModel = ReadBookViewModelShared(readBook, scope)
        // 从空的第 1 章翻到第 2 章 (全书最后一章), 让页列表按正常路径装好
        viewModel.moveToNextChapter(resetOffset = true)
        scope.launch { ReadBookEvents.ttsProgress.collect { viewModel.onTtsProgress() } }
        dispatcher.scheduler.runCurrent()
        speak(0)
    }

    /** 各行在章内的起点。 */
    private lateinit var starts: List<Int>

    /** 页高 400, 一屏也是 400, 正文从 20 开始。 */
    private fun page(lines: List<TextLine>) = TextPage(height = 400f, chapterIndex = 1).apply {
        paddingTop = 20
        visibleHeight = 400
        visibleBottom = 420
        text = lines.joinToString("") { it.text + if (it.isParagraphEnd) "\n" else "" }
        lines.forEach { line ->
            line.pagePosition = line.chapterPosition - lines.first().chapterPosition
            addLine(line)
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    /** 朗读报一次进度, 等阅读页处理完。 */
    private fun speak(position: Int) {
        ReadBookEvents.postTtsProgress(position)
        dispatcher.scheduler.runCurrent()
    }

    /** 与滚动手势同序: 先报滑动, 再改偏移。 */
    private fun scrollTo(offset: Int) {
        viewModel.onUserScroll()
        viewModel.updateScrollOffset(offset)
    }

    private fun elapse(millis: Long) {
        dispatcher.scheduler.advanceTimeBy(millis)
        dispatcher.scheduler.runCurrent()
    }

    private val offset get() = viewModel.scrollOffset.value
    private val position get() = readBook.positionSnapshot.value

    @Test
    fun `同一页里念到哪段都不动画面, 念到下一页这一页停到顶端`() {
        listOf(starts[1] + 3, starts[2], starts[3]).forEach {
            speak(it)
            assertEquals(0, offset)
            assertEquals(0, readBook.durPageIndexValue)
        }
        speak(starts[4])
        assertEquals(0, offset)
        assertEquals(1, readBook.durPageIndexValue)
        assertEquals("高亮照常往下走", starts[4], viewModel.ttsHighlight.value?.chapterPos)
    }

    @Test
    fun `滑过之后画面留在滑到的地方, 念到下一页才停到顶端`() {
        scrollTo(-100)
        elapse(1000)
        listOf(starts[1], starts[2], starts[3], starts[3] + 8).forEach {
            speak(it)
            assertEquals(-100, offset)
        }
        speak(starts[4])
        assertEquals(1, readBook.durPageIndexValue)
        assertEquals(0, offset)
    }

    @Test
    fun `退回同一页里看不见的段时回到页顶`() {
        speak(starts[3])
        viewModel.updateScrollOffset(-300)
        speak(starts[1])
        assertEquals(0, offset)
    }

    @Test
    fun `滑动停稳后从最上面那行接着念`() {
        scrollTo(-100)
        assertEquals("还在滑, 位置先不动", PositionOrigin.ReadAloud, position.origin)
        elapse(1000)

        assertEquals(PositionSnapshot(starts[1], PositionOrigin.Scroll), position)
        speak(starts[1])
        assertEquals("画面停在用户滑到的地方", -100, offset)
    }

    @Test
    fun `滑动期间念到的内容不挪画面`() {
        // 停稳的同一刻又报一次旧进度: 停稳时它已发出、阅读页还没收到
        scope.launch {
            delay(400)
            repeat(2) { ReadBookEvents.postTtsProgress(starts[4] + 1) }
        }
        dispatcher.scheduler.runCurrent()
        scrollTo(-100)
        speak(starts[4])
        assertEquals(-100, offset)
        assertEquals("念到下一页也先不翻", 0, readBook.durPageIndexValue)
        elapse(1000)
        assertEquals("旧进度不能盖掉滑到的位置", PositionSnapshot(starts[1], PositionOrigin.Scroll), position)

        speak(starts[1])
        assertEquals(PositionOrigin.ReadAloud, position.origin)
        assertEquals(-100, offset)
    }

    @Test
    fun `滑过一页又滑回来, 补上期间念到的页`() {
        viewModel.onUserScroll()
        viewModel.nextPage()
        assertEquals("途中的位置不让朗读看见", 0, ActiveReadAloudHostPorts.currentPosition?.chapterPosition)
        speak(starts[4])
        viewModel.onUserScroll()
        viewModel.prevPage()
        assertEquals(0, readBook.durPageIndexValue)
        elapse(1000)

        assertEquals(PositionSnapshot(starts[4], PositionOrigin.ReadAloud), position)
        assertEquals(1, readBook.durPageIndexValue)
    }

    @Test
    fun `滑进还没装好的章时等正文出来再定位`() {
        val chapter = readBook.curChapter
        scrollTo(-100)
        readBook.curChapter = null
        elapse(2000)
        assertEquals("章还没装好, 位置先不动", PositionOrigin.ReadAloud, position.origin)

        readBook.curChapter = chapter
        elapse(1000)
        assertEquals(PositionSnapshot(starts[1], PositionOrigin.Scroll), position)
    }

    @Test
    fun `滑一下又回到原处不重念`() {
        speak(4)
        scrollTo(-80)
        scrollTo(0)
        speak(6)
        elapse(1000)

        assertEquals("接着念, 期间的进度补上", PositionSnapshot(6, PositionOrigin.ReadAloud), position)
    }

    @Test
    fun `滑到正在念的那一行不从行首重念`() {
        speak(starts[1] + 4)
        scrollTo(-100)
        elapse(1000)
        assertEquals(PositionSnapshot(starts[1] + 4, PositionOrigin.ReadAloud), position)
    }

    @Test
    fun `只有标点的行不作为起点`() {
        speak(starts[4])
        assertEquals(1, readBook.durPageIndexValue)
        scrollTo(-200)
        elapse(1000)
        assertEquals(PositionSnapshot(starts[7], PositionOrigin.Scroll), position)
    }

    @Test
    fun `顶端只剩页尾空白时换到下一页`() {
        scrollTo(-390)
        elapse(1000)
        assertEquals(PositionSnapshot(starts[4], PositionOrigin.Scroll), position)
        assertEquals(1, readBook.durPageIndexValue)
        assertEquals(0, offset)
    }

    @Test
    fun `滑动途中换页不告诉朗读, 停稳才告诉`() {
        val reported = mutableListOf<Int>()
        val collecting = scope.launch {
            ActiveReadAloudHostPorts.positionUpdates.collect { reported += it.chapterPosition }
        }
        elapse(1)
        reported.clear()

        viewModel.onUserScroll()
        viewModel.nextPage()
        viewModel.updateScrollOffset(-100)
        elapse(200)
        assertEquals(emptyList<Int>(), reported)
        elapse(1000)
        assertEquals(listOf(starts[5]), reported)
        collecting.cancel()
    }

    @Test
    fun `没在听书时滑动不改阅读位置`() {
        FakePlatform.isReadAloudRun = false
        val before = position
        scrollTo(-100)
        elapse(1000)
        assertEquals(before, position)
    }
}
