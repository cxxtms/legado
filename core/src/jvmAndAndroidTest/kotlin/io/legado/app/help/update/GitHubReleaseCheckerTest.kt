package io.legado.app.help.update

import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpClientProvider
import io.legado.app.help.http.OkHttpClientProviders
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** 检查更新查的是本仓库的发布页, 并挑出和已安装版本对应的安装包。 */
class GitHubReleaseCheckerTest {

    private val requestedUrls = mutableListOf<String>()
    private var status = 200
    private var body = ""

    @BeforeTest
    fun setUp() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requestedUrls += chain.request().url.toString()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("test")
                .body(body.toResponseBody())
                .build()
        }.build()
        OkHttpClientProviders.register(object : OkHttpClientProvider {
            override val okHttpClient: KmpHttpClient = client
        })
    }

    @Test
    fun betaChannelOffersMatchingApk() {
        body = release(tag = "beta", name = "3.26.12240426")

        val info = assertIs<UpdateCheckResult.NewVersion>(check(BETA)).info

        assertEquals(listOf("$API/tags/beta"), requestedUrls)
        assertEquals("3.26.12240426", info.versionName)
        assertEquals("arm64.apk", info.fileName)
        assertEquals("https://download.test/arm64.apk", info.downloadUrl)
    }

    @Test
    fun coexistPackageOffersCoexistApk() {
        body = release(tag = "beta", name = "3.26.12240426")

        val info = assertIs<UpdateCheckResult.NewVersion>(check(BETA, isCoexist = true)).info

        assertEquals("arm64_releaseA.apk", info.fileName)
    }

    @Test
    fun officialChannelReadsLatestRelease() {
        body = release(tag = "3.27.010108", name = "3.27.010108")

        val info = assertIs<UpdateCheckResult.NewVersion>(check(OFFICIAL)).info

        assertEquals(listOf("$API/latest"), requestedUrls)
        assertEquals("3.27.010108", info.versionName)
    }

    @Test
    fun installedVersionIsUpToDate() {
        body = release(tag = "beta", name = INSTALLED)

        assertEquals(UpdateCheckResult.UpToDate, check(BETA))
    }

    @Test
    fun missingOfficialReleaseIsUpToDate() {
        status = 404

        assertEquals(UpdateCheckResult.UpToDate, check(OFFICIAL))
    }

    @Test
    fun otherErrorsAreReported() {
        status = 404
        assertIs<UpdateCheckResult.Failed>(check(BETA))

        status = 403
        assertIs<UpdateCheckResult.Failed>(check(OFFICIAL))
    }

    private fun check(channel: String, isCoexist: Boolean = false): UpdateCheckResult = runBlocking {
        GitHubReleaseChecker().check(
            UpdateCheckRequest(
                platform = UpdatePlatform.ANDROID,
                currentVersionName = INSTALLED,
                isCoexistPackage = isCoexist,
                updateToVariant = channel,
                supportedAbis = listOf("arm64-v8a"),
            )
        )
    }

    private fun release(tag: String, name: String): String {
        val assets = listOf("all.apk", "all_releaseA.apk", "arm64.apk", "arm64_releaseA.apk", "windows_x64.msi")
            .joinToString(",") { fileName ->
                """{"id":1,"name":"$fileName","state":"uploaded","content_type":"application/octet-stream",
                "created_at":"2026-12-23T20:42:15Z","download_count":0,"url":"https://api.test/$fileName",
                "browser_download_url":"https://download.test/$fileName"}"""
            }
        return """{"name":"$name","tag_name":"$tag","body":"更新日志","assets":[$assets]}"""
    }

    private companion object {
        const val API = "https://api.github.com/repos/cxxtms/legado/releases"
        const val INSTALLED = "3.26.122323"
        const val BETA = "beta_release_version"
        const val OFFICIAL = "official_version"
    }
}
