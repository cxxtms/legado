package io.legado.app.ui.about

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpClientProvider
import io.legado.app.help.http.OkHttpClientProviders
import io.legado.app.ui.book.read.PreferenceBackup
import io.legado.app.ui.main.MainActivity
import io.legado.app.ui.root.AppRoute
import io.legado.app.ui.root.LaunchRequest
import io.legado.app.ui.root.LaunchRequestBus
import kotlinx.coroutines.runBlocking
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.action_download
import legado.ui.generated.resources.check_update
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** 关于页点"检查更新", 弹出本仓库发布的新测试版。GitHub 的回应是假的, 不联网也不下载。 */
@RunWith(AndroidJUnit4::class)
class CheckUpdateTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val preferenceBackup = PreferenceBackup(PreferKey.updateToVariant, PreferKey.autoCheckUpdate)
    private val originalProvider = OkHttpClientProviders.get()
    private val requestedPaths = CopyOnWriteArrayList<String>()
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        PreferenceProviders.get().putString(PreferKey.updateToVariant, "beta_release_version")
        PreferenceProviders.get().putBoolean(PreferKey.autoCheckUpdate, false)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            if (url.host != "api.github.com") return@addInterceptor chain.proceed(chain.request())
            requestedPaths += url.encodedPath
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(RELEASE.toResponseBody())
                .build()
        }.build()
        OkHttpClientProviders.register(object : OkHttpClientProvider {
            override val okHttpClient: KmpHttpClient = client
        })
    }

    @After
    fun tearDown() {
        if (::scenario.isInitialized) scenario.close()
        OkHttpClientProviders.register(originalProvider)
        preferenceBackup.restore()
    }

    @Test
    fun aboutPageOffersReleaseFromOwnRepository() {
        val checkUpdate = runBlocking { getString(Res.string.check_update) }
        val download = runBlocking { getString(Res.string.action_download) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        dismissStartupDialogs()
        LaunchRequestBus.dispatch(LaunchRequest.OpenRoute(AppRoute.About))
        waitForText(checkUpdate)

        composeRule.onNodeWithText(checkUpdate).performClick()

        waitForText(NEW_VERSION)
        composeRule.onNodeWithText(download).assertExists()
        assertEquals(listOf("/repos/cxxtms/legado/releases/tags/beta"), requestedPaths.toList())
    }

    private fun waitForText(text: String) = composeRule.waitUntil(20_000) {
        composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    /** 首启会弹隐私协议, 只按返回键关掉, 不替用户点同意。 */
    private fun dismissStartupDialogs() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        repeat(3) {
            repeat(30) {
                if (hasWindowFocus()) return
                Thread.sleep(100)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
    }

    private fun hasWindowFocus(): Boolean {
        var focused = false
        scenario.onActivity { focused = it.hasWindowFocus() }
        return focused
    }

    private companion object {
        const val NEW_VERSION = "9.99.12312359"
        const val RELEASE = """{"name":"$NEW_VERSION","tag_name":"beta","body":"测试更新日志","assets":[
            {"id":1,"name":"all.apk","state":"uploaded","content_type":"application/octet-stream",
            "created_at":"2026-12-23T20:42:15Z","download_count":0,"url":"https://api.test/all.apk",
            "browser_download_url":"https://download.test/all.apk"}]}"""
    }
}
