package io.legado.app.ui.book.read

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.model.ActiveReadBookRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** 点击区域设成"无操作"后, 点那里什么都不发生。 */
@RunWith(AndroidJUnit4::class)
class ReaderClickActionTest {

    private val testBook = ReaderTestBook()
    private val preferenceBackup = PreferenceBackup(PreferKey.clickActionMR)

    @After
    fun tearDown() {
        testBook.close()
        preferenceBackup.restore()
    }

    @Test
    fun noActionAreaIgnoresTaps() {
        PreferenceProviders.get().putInt(PreferKey.clickActionMR, NEXT_PAGE)
        testBook.open()
        val page = currentPage()
        tapMiddleRight()
        assertEquals("先确认这个区域点得到", page + 1, currentPage())
        testBook.close()

        PreferenceProviders.get().putInt(PreferKey.clickActionMR, NO_ACTION)
        testBook.open()
        val unchangedPage = currentPage()
        tapMiddleRight()
        assertEquals("无操作的区域翻了页", unchangedPage, currentPage())
        assertEquals("无操作的区域弹出了东西", true, hasFocus())
    }

    private fun tapMiddleRight() {
        val view = testBook.decorView
        testBook.tapAt(view.width * 0.9f, view.height / 2f)
        SystemClock.sleep(1000)
    }

    private fun currentPage(): Int =
        checkNotNull(ActiveReadBookRegistry.current).durPageIndex.value

    private fun hasFocus(): Boolean = testBook.decorView.hasWindowFocus()

    private companion object {
        const val NO_ACTION = -1
        const val NEXT_PAGE = 1
    }
}
