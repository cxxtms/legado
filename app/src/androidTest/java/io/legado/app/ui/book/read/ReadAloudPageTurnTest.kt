package io.legado.app.ui.book.read

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.constant.PageAnim
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.help.tts.installedTtsEngines
import io.legado.app.model.ActiveReadAloudHostPorts
import io.legado.app.model.ActiveReadBookRegistry
import io.legado.app.model.PositionOrigin
import io.legado.app.model.ReadAloud
import io.legado.app.service.BaseReadAloudService
import io.legado.app.service.FakeTtsEngineService
import io.legado.app.ui.book.read.page.entities.getParagraphNum
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs

/** 边听边翻页: 一段话占好几页、引擎逐字报告进度时, 翻到哪页就从哪页念, 不被拉回去。 */
@RunWith(AndroidJUnit4::class)
class ReadAloudPageTurnTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    /** 第 1 章是一整段, 占好几页; 第 2 章全是一两行的短段。 */
    private val testBook = ReaderTestBook(
        "第1章 长段落\n　　" + "${FakeTtsEngineService.WORD_PROGRESS_MARKER}朗读的长段落，".repeat(250) +
            "\n第2章 短段落\n" + (1..60).joinToString("\n") { paragraph ->
            "　　${FakeTtsEngineService.WORD_PROGRESS_MARKER}朗读第${paragraph}段，山高月小，水落石出。"
        }
    )
    private val preferenceBackup = PreferenceBackup(PreferKey.clickActionMR)
    private val originalAnim = ReadBookConfig.pageAnim
    private val originalEngine = AppConfig.ttsEngine

    @After
    fun tearDown() {
        if (BaseReadAloudService.isRun) {
            ReadAloud.stop(context)
            testBook.waitFor("朗读没有停止") { !BaseReadAloudService.isRun }
        }
        testBook.close()
        ReadBookConfig.pageAnim = originalAnim
        AppConfig.ttsEngine = originalEngine
        preferenceBackup.restore()
        ReadAloud.refreshAloudClass()
    }

    @Test
    fun turningPageInsideParagraphMovesSpeech() {
        PreferenceProviders.get().putInt(PreferKey.clickActionMR, NEXT_PAGE)
        openAndSpeak(PageAnim.coverPageAnim)

        val view = testBook.decorView
        testBook.tapAt(view.width * 0.9f, view.height / 2f)

        testBook.waitFor("没有翻到下一页") { currentPage() == 1 }
        assertStaysOnPage(1)
        assertSpeaking()
    }

    @Test
    fun scrollingInsidePageMovesSpeechToTopLine() {
        openAndSpeak(PageAnim.scrollPageAnim)
        val before = screenshot()

        val jumps = speechJumpsDuring { dragUp(0.2f) }
        assertEquals("滑一次朗读该跳一次: $jumps", 1, jumps.size)
        assertTrue("往后滑, 朗读该往后跳: $jumps", jumps.single() > 0)
        val afterDrag = screenshot()
        assertTrue("先确认内容滑动了", difference(before, afterDrag) > MOVED)

        SystemClock.sleep(1500)
        assertTrue("滑到的位置被拉回去了", difference(afterDrag, screenshot()) < MOVED)
        assertEquals("只滑了一点, 不该换页", 0, currentPage())
        assertSpeaking()
    }

    @Test
    fun scrollingPastPageKeepsSpeakingFromThere() {
        openAndSpeak(PageAnim.scrollPageAnim)

        repeat(6) { if (currentPage() == 0) dragUp(0.4f) }

        val page = currentPage()
        assertTrue("没有滑过一页", page > 0)
        assertStaysOnPage(page)
        assertSpeaking()

        val jumps = speechJumpsDuring { dragDown(0.2f) }
        assertEquals("往回滑一次朗读该跳一次: $jumps", 1, jumps.size)
        assertTrue("往回滑, 朗读该往回跳: $jumps", jumps.single() < 0)
        assertSpeaking()
    }

    /** 滑过之后画面留在滑到的地方, 一直念到下一页才动。 */
    @Test
    fun screenStaysWhereScrolledUntilNextPage() {
        openAndSpeak(PageAnim.scrollPageAnim)
        dragUp(0.2f)
        val pageEnd = checkNotNull(readBook().curTextChapter.value).getReadLength(1)
        assertEquals("滑过头了, 该还在第 1 页", 0, currentPage())
        val before = screenshot()

        testBook.waitFor("没有念到页尾", timeoutMillis = 40_000) { announcedPosition() > pageEnd - 40 }
        val atPageEnd = screenshot()
        assertEquals("还没念完这一页 (念到 ${announcedPosition()}, 页尾 $pageEnd)", 0, currentPage())
        assertTrue("同一页里画面动了", difference(before, atPageEnd) < MOVED)

        testBook.waitFor("念到下一页时没有翻过去") { currentPage() == 1 }
        SystemClock.sleep(300)
        assertTrue("下一页没有停到屏幕顶端", difference(atPageEnd, screenshot()) > MOVED)
        assertStaysOnPage(1)
        assertSpeaking()
    }

    /** [action] 期间及之后 1 秒里, 朗读位置一次跳动超过 15 个字的各次跳动量。 */
    private fun speechJumpsDuring(action: () -> Unit): List<Int> {
        val jumps = Collections.synchronizedList(mutableListOf<Int>())
        val running = AtomicBoolean(true)
        val watcher = thread {
            var previous = announcedPosition()
            while (running.get()) {
                val current = announcedPosition()
                if (abs(current - previous) > 15) jumps += current - previous
                previous = current
                SystemClock.sleep(5)
            }
        }
        action()
        SystemClock.sleep(1000)
        running.set(false)
        watcher.join()
        return jumps.toList()
    }

    /** 同一页里念到哪段画面都不动 (高亮一段段往下走), 念到下一页时这一页停到屏幕顶端。 */
    @Test
    fun screenTurnsOnlyWhenSpeechEntersNextPage() {
        open(PageAnim.scrollPageAnim)
        instrumentation.runOnMainSync { ActiveReadAloudHostPorts.chapterNavigation.moveToChapter(1) }
        testBook.waitFor("没有打开第 2 章") {
            readBook().curTextChapter.value?.let { it.chapterIndex == 1 && it.pageSize > 1 } == true
        }
        SystemClock.sleep(500)
        ReadAloud.play(context)

        val tops = (3..7).map { paragraph ->
            testBook.waitFor("没有念到第 $paragraph 段", pollMillis = 30) { spokenParagraph() == paragraph }
            SystemClock.sleep(300)
            highlightTop(screenshot())
        }
        assertEquals(0, currentPage())
        assertTrue("画面跟着段落动了: $tops", tops.zipWithNext().all { (upper, lower) -> upper in 0 until lower })

        testBook.waitFor("念到下一页时没有翻过去", timeoutMillis = 90_000) { currentPage() == 1 }
        SystemClock.sleep(300)
        val top = highlightTop(screenshot())
        assertTrue("下一页没有停在屏幕顶端: $top", top in 0 until testBook.decorView.height / 10)
    }

    /** 正在念的是本章第几段 (标题算第 1 段)。 */
    private fun spokenParagraph(): Int =
        readBook().curTextChapter.value?.getParagraphNum(spokenPosition(), false) ?: -1

    /** 朗读高亮 (蓝字) 最靠上的一行像素; 没有高亮为 -1。 */
    private fun highlightTop(image: Bitmap): Int = (0 until image.height).firstOrNull { y ->
        (0 until image.width step 2).any { x ->
            val pixel = image.getPixel(x, y)
            Color.blue(pixel) > Color.red(pixel) + 80 && Color.blue(pixel) > Color.green(pixel) + 80
        }
    } ?: -1

    /** 打开书开始念, 等到长段落念了几个字。 */
    private fun openAndSpeak(pageAnim: Int) {
        open(pageAnim)
        ReadAloud.play(context)
        testBook.waitFor("朗读没有逐字推进") { spokenPosition() > 20 }
    }

    private fun open(pageAnim: Int) {
        ReadBookConfig.pageAnim = pageAnim
        AppConfig.ttsEngine = context.packageManager.installedTtsEngines()
            .first { it.packageName == instrumentation.context.packageName }
            .toEngineConfig()
        ReadAloud.refreshAloudClass()
        testBook.open()
        assertEquals(0, currentPage())
    }

    /** 盯 2 秒 (约 30 次逐字进度): 页不变, 且朗读确实在这一页里往前走。 */
    private fun assertStaysOnPage(page: Int) {
        testBook.waitFor("朗读没有跟到第 ${page + 1} 页") {
            readBook().positionSnapshot.value.origin == PositionOrigin.ReadAloud && currentPage() == page
        }
        val start = spokenPosition()
        repeat(40) {
            assertEquals("页被拉走了", page, currentPage())
            SystemClock.sleep(50)
        }
        assertTrue("朗读没有从新的一页往下念", spokenPosition() > start)
    }

    private fun assertSpeaking() = assertTrue("朗读不该停", BaseReadAloudService.isPlay())

    /** 往上拖屏幕高度的 [fraction], 等抬手后的惯性滑动停稳。 */
    private fun dragUp(fraction: Float) = drag(0.75f, 0.75f - fraction)

    private fun dragDown(fraction: Float) = drag(0.3f, 0.3f + fraction)

    private fun drag(from: Float, to: Float) {
        val view = testBook.decorView
        testBook.drag(view.width / 2f, view.height * from, view.height * to)
        var previous = screenshot()
        repeat(20) {
            SystemClock.sleep(300)
            val current = screenshot()
            if (difference(previous, current) < MOVED) return
            previous = current
        }
        throw AssertionError("画面一直停不下来")
    }

    private fun readBook() = checkNotNull(ActiveReadBookRegistry.current)

    private fun currentPage(): Int = readBook().durPageIndex.value

    private fun spokenPosition(): Int = readBook().positionSnapshot.value.chapterPosition

    /** 朗读报出的位置; 滑动期间阅读位置先不动, 这个照常往前走。 */
    private fun announcedPosition(): Int = ReadBookEvents.ttsProgress.replayCache.lastOrNull() ?: 0

    private fun screenshot(): Bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        .copy(Bitmap.Config.ARGB_8888, false)

    /** 两张截图正文区域里不同像素的占比 (上下各去掉一成, 避开时间和进度)。 */
    private fun difference(first: Bitmap, second: Bitmap): Float {
        var changed = 0
        var total = 0
        for (y in first.height / 10 until first.height * 9 / 10 step 4) {
            for (x in 0 until first.width step 4) {
                total++
                if (first.getPixel(x, y) != second.getPixel(x, y)) changed++
            }
        }
        return changed.toFloat() / total
    }

    private companion object {
        const val NEXT_PAGE = 1
        const val MOVED = 0.03f
    }
}
