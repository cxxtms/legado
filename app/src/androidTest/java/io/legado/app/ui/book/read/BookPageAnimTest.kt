package io.legado.app.ui.book.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.constant.PageAnim
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.model.ActiveReadBookRegistry
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.book_page_anim
import legado.ui.generated.resources.btn_default_s
import legado.ui.generated.resources.interface_setting
import legado.ui.generated.resources.more_menu
import legado.ui.generated.resources.page_anim_scroll
import legado.ui.generated.resources.page_anim_slide
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 本书单独的翻页动画: 只影响这本书, 在界面设置里改全局动画会取消它。 */
@RunWith(AndroidJUnit4::class)
class BookPageAnimTest {

    private val testBook = ReaderTestBook()
    private val originalAnim = ReadBookConfig.pageAnim

    @Before
    fun setUp() {
        ReadBookConfig.pageAnim = PageAnim.coverPageAnim
        testBook.open()
        testBook.openMenu()
    }

    @After
    fun tearDown() {
        testBook.close()
        ReadBookConfig.pageAnim = originalAnim
    }

    @Test
    fun overridesGlobalAnimationForThisBookOnly() {
        chooseForBook(Res.string.page_anim_scroll)
        assertBookAnim(saved = PageAnim.scrollPageAnim, effective = PageAnim.scrollPageAnim)
        assertEquals("不该改到全局设置", PageAnim.coverPageAnim, ReadBookConfig.pageAnim)

        chooseForBook(Res.string.btn_default_s)
        assertBookAnim(saved = null, effective = PageAnim.coverPageAnim)
    }

    @Test
    fun changingGlobalAnimationClearsTheOverride() {
        chooseForBook(Res.string.page_anim_scroll)
        assertBookAnim(saved = PageAnim.scrollPageAnim, effective = PageAnim.scrollPageAnim)

        testBook.tap(Res.string.interface_setting)
        testBook.tap(Res.string.page_anim_slide)

        assertBookAnim(saved = null, effective = PageAnim.slidePageAnim)
        assertEquals(PageAnim.slidePageAnim, ReadBookConfig.pageAnim)
    }

    private fun chooseForBook(option: StringResource) {
        testBook.tap(Res.string.more_menu)
        testBook.tap(Res.string.book_page_anim)
        testBook.tap(option)
    }

    private fun assertBookAnim(saved: Int?, effective: Int) {
        testBook.waitFor("生效的动画应为 $effective") {
            ActiveReadBookRegistry.current?.pageAnim() == effective
        }
        testBook.waitFor("数据库里应存成 $saved") { testBook.saved().ownPageAnim() == saved }
        if (saved == null) assertNull(ActiveReadBookRegistry.current?.bookValue?.ownPageAnim())
    }
}
