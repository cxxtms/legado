package io.legado.app.ui.book.read.config

import android.speech.tts.TextToSpeech
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.help.tts.SystemTtsEngineInfo
import io.legado.app.help.tts.installedTtsEngines
import io.legado.app.ui.compose.platform.AndroidAppConfigProvider
import io.legado.app.ui.compose.platform.AndroidEventBusProvider
import io.legado.app.ui.compose.platform.AndroidThemeStoreProvider
import io.legado.app.ui.compose.platform.LocalAppConfigProvider
import io.legado.app.ui.compose.platform.LocalEventBusProvider
import io.legado.app.ui.compose.platform.LocalThemeStoreProvider
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.root.PlatformCapabilities
import io.legado.app.ui.root.PlatformCapabilityProviders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpeakEngineDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** 对话框外壳需要平台能力; 正常由主界面注册, 单独显示对话框时补一份最小实现。 */
    @Before
    fun registerPlatformCapabilities() {
        if (PlatformCapabilityProviders.getOrNull() != null) return
        PlatformCapabilityProviders.register(object : PlatformCapabilities {
            override fun exitApplication() = Unit
            override fun openExternalUrl(url: String) = Unit
            override fun shareText(text: String) = Unit
        })
    }

    @Test
    fun systemEngineIsListedAndSelectable() {
        val engine = SystemTtsEngineInfo("MultiTTS", "org.nobody.multitts")
        var selected by mutableStateOf<String?>(null)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalThemeStoreProvider provides AndroidThemeStoreProvider(),
                LocalAppConfigProvider provides AndroidAppConfigProvider(),
                LocalEventBusProvider provides AndroidEventBusProvider(),
            ) {
                AppTheme {
                    SpeakEngineDialog(
                        engines = emptyList(),
                        selectedEngineUrl = selected,
                        onSelectEngine = { selected = it },
                        onEditEngines = {},
                        onDeleteEngine = {},
                        onLogin = {},
                        onTestSpeak = {},
                        onImportLocal = {},
                        onImportOnline = {},
                        onImportDefault = {},
                        onExport = {},
                        onDismiss = {},
                        systemEngines = listOf(engine),
                    )
                }
            }
        }

        composeRule.onNodeWithText("SYS").assertIsDisplayed()
        composeRule.onNodeWithText("MultiTTS").assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertEquals(engine.packageName, SystemTtsEngineInfo.packageNameOf(selected))
        }
    }

    /** 列出的引擎与系统 API 一致, 不漏掉任何一个。 */
    @Test
    fun listsEveryEngineReportedBySystem() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val textToSpeech = TextToSpeech(context, null)
        val expected = textToSpeech.engines.map { it.name }.toSet()
        textToSpeech.shutdown()

        val listed = context.packageManager.installedTtsEngines().map { it.packageName }

        assertTrue("missing: ${expected - listed.toSet()}", listed.containsAll(expected))
    }
}
