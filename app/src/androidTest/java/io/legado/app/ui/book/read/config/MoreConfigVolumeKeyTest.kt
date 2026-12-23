package io.legado.app.ui.book.read.config

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.constant.PreferKey
import io.legado.app.ui.book.read.BooleanPreferenceOverride
import io.legado.app.ui.compose.platform.AndroidAppConfigProvider
import io.legado.app.ui.compose.platform.AndroidEventBusProvider
import io.legado.app.ui.compose.platform.AndroidThemeStoreProvider
import io.legado.app.ui.compose.platform.LocalAppConfigProvider
import io.legado.app.ui.compose.platform.LocalEventBusProvider
import io.legado.app.ui.compose.platform.LocalThemeStoreProvider
import io.legado.app.ui.root.PlatformCapabilities
import io.legado.app.ui.root.PlatformCapabilityProviders
import kotlinx.coroutines.runBlocking
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.key_page_on_long_press
import legado.ui.generated.resources.volume_key_page
import legado.ui.generated.resources.volume_key_page_on_play
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 阅读设置里能看到并拨动几个翻页键开关。 */
@RunWith(AndroidJUnit4::class)
class MoreConfigVolumeKeyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val volumeKeyPage = BooleanPreferenceOverride(PreferKey.volumeKeyPage)
    private val volumeKeyPageOnPlay = BooleanPreferenceOverride(PreferKey.volumeKeyPageOnPlay)
    private val keyPageOnLongPress = BooleanPreferenceOverride(PreferKey.keyPageOnLongPress)

    @Before
    fun setUp() {
        volumeKeyPage.clear()
        volumeKeyPageOnPlay.clear()
        keyPageOnLongPress.clear()
        if (PlatformCapabilityProviders.getOrNull() != null) return
        PlatformCapabilityProviders.register(object : PlatformCapabilities {
            override fun exitApplication() = Unit
            override fun openExternalUrl(url: String) = Unit
            override fun shareText(text: String) = Unit
        })
    }

    @After
    fun tearDown() {
        volumeKeyPage.restore()
        volumeKeyPageOnPlay.restore()
        keyPageOnLongPress.restore()
    }

    @Test
    fun switchesCanBeToggled() {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalThemeStoreProvider provides AndroidThemeStoreProvider(),
                LocalAppConfigProvider provides AndroidAppConfigProvider(),
                LocalEventBusProvider provides AndroidEventBusProvider(),
            ) {
                MoreConfigScreen(
                    pageTouchSlopSummary = "",
                    onPageTouchSlop = {},
                    onClickRegionalConfig = {},
                )
            }
        }
        val pageTitle = runBlocking { getString(Res.string.volume_key_page) }
        val onPlayTitle = runBlocking { getString(Res.string.volume_key_page_on_play) }
        val longPressTitle = runBlocking { getString(Res.string.key_page_on_long_press) }

        click(pageTitle)
        click(onPlayTitle)
        click(longPressTitle)

        composeRule.runOnIdle {
            assertEquals("音量键翻页应被关掉", false, volumeKeyPage.get(true))
            assertEquals("朗读时音量键翻页应被打开", true, volumeKeyPageOnPlay.get(false))
            assertEquals("长按连续翻页应被关掉", false, keyPageOnLongPress.get(true))
        }
    }

    private fun click(title: String) {
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        composeRule.onNodeWithText(title).assertIsDisplayed().performClick()
    }
}
