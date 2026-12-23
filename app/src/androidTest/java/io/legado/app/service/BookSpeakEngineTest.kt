package io.legado.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.help.config.AppConfig
import io.legado.app.help.tts.SystemTtsEngineInfo
import io.legado.app.help.tts.installedTtsEngines
import io.legado.app.model.ReadAloud
import io.legado.app.ui.book.read.ReaderTestBook
import io.legado.app.ui.book.read.flushPreferences
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.read_aloud
import legado.ui.generated.resources.setting
import legado.ui.generated.resources.speak_engine
import legado.ui.generated.resources.speak_engine_book_only
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 朗读引擎可以只给当前书用: 朗读走它, 全局设置不变; 关掉开关就回到全局引擎。 */
@RunWith(AndroidJUnit4::class)
class BookSpeakEngineTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val testBook = ReaderTestBook()
    private val originalEngine = AppConfig.ttsEngine
    private val fakeEngine: SystemTtsEngineInfo = context.packageManager.installedTtsEngines()
        .first { it.packageName == instrumentation.context.packageName }

    private val spoken = LinkedBlockingQueue<Intent>()
    private val speakReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            spoken += intent
        }
    }

    @Before
    fun setUp() {
        ContextCompat.registerReceiver(
            context,
            speakReceiver,
            IntentFilter(FakeTtsEngineService.ACTION_SPEAK),
            ContextCompat.RECEIVER_EXPORTED,
        )
        AppConfig.ttsEngine = null
        ReadAloud.refreshAloudClass()
        testBook.open()
    }

    @After
    fun tearDown() {
        ReadAloud.stop(context)
        testBook.waitFor("朗读没有停止") { !BaseReadAloudService.isRun }
        testBook.close()
        context.unregisterReceiver(speakReceiver)
        AppConfig.ttsEngine = originalEngine
        flushPreferences()
        ReadAloud.refreshAloudClass()
    }

    @Test
    fun engineCanBeUsedForThisBookOnly() {
        testBook.openMenu()
        testBook.longPress(Res.string.read_aloud)
        testBook.tap(Res.string.setting)
        testBook.tap(Res.string.speak_engine)

        testBook.tap(Res.string.speak_engine_book_only)
        testBook.tap(fakeEngine.label)
        testBook.waitFor("引擎没有存到书里") { savedEnginePackage() == fakeEngine.packageName }
        assertNull("不该改到全局引擎", AppConfig.ttsEngine)

        ReadAloud.play(context)
        assertNotNull("朗读没有用本书的引擎", spoken.poll(20, TimeUnit.SECONDS))
        ReadAloud.stop(context)
        testBook.waitFor("朗读没有停止") { !BaseReadAloudService.isRun }

        testBook.tap(Res.string.speak_engine_book_only)
        testBook.waitFor("关掉开关后书里还留着引擎") { testBook.saved().config.ttsEngine == null }
        assertNull(ReadAloud.ttsEngine)
    }

    private fun savedEnginePackage(): String? =
        SystemTtsEngineInfo.packageNameOf(testBook.saved().config.ttsEngine)
}
