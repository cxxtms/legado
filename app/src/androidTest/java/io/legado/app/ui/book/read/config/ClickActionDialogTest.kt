package io.legado.app.ui.book.read.config

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.legado.app.ui.compose.platform.AndroidAppConfigProvider
import io.legado.app.ui.compose.platform.AndroidEventBusProvider
import io.legado.app.ui.compose.platform.AndroidThemeStoreProvider
import io.legado.app.ui.compose.platform.LocalAppConfigProvider
import io.legado.app.ui.compose.platform.LocalEventBusProvider
import io.legado.app.ui.compose.platform.LocalThemeStoreProvider
import io.legado.app.ui.compose.theme.AppTheme
import kotlinx.coroutines.runBlocking
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.non_action
import legado.ui.generated.resources.read_aloud_pause_resume
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 点击区域设置里可以把一格设成"无操作"。 */
@RunWith(AndroidJUnit4::class)
class ClickActionDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun areaCanBeSetToNoAction() {
        // 每格给不同的动作, 免得按文字找格子时撞上重名
        var config by mutableStateOf(ClickActionConfig(mr = PAUSE_READ_ALOUD))
        composeRule.setContent {
            CompositionLocalProvider(
                LocalThemeStoreProvider provides AndroidThemeStoreProvider(),
                LocalAppConfigProvider provides AndroidAppConfigProvider(),
                LocalEventBusProvider provides AndroidEventBusProvider(),
            ) {
                AppTheme {
                    ClickActionDialog(clickActionConfig = config, onConfirm = { config = it }, onDismiss = {})
                }
            }
        }

        composeRule.onNodeWithText(text { getString(Res.string.read_aloud_pause_resume) }).performClick()
        composeRule.onNodeWithText(text { getString(Res.string.non_action) }).performClick()

        composeRule.runOnIdle { assertEquals(ClickActionConfig(mr = -1), config) }
        composeRule.onNodeWithText(text { getString(Res.string.non_action) }).assertExists("格子上没有显示无操作")
    }

    private fun text(load: suspend () -> String): String = runBlocking { load() }

    private companion object {
        const val PAUSE_READ_ALOUD = 13
    }
}
