package io.legado.app.service

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.help.config.AppConfig
import io.legado.app.help.tts.installedTtsEngines
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 在朗读引擎列表里选中的系统引擎, 朗读服务必须真的连接它, 而不是系统默认引擎。 */
@RunWith(AndroidJUnit4::class)
class SelectedTtsEngineTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val originalEngine = AppConfig.ttsEngine

    private val engineConnected = CountDownLatch(1)

    private val engineReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = engineConnected.countDown()
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }

    @After
    fun restoreEngine() {
        context.unbindService(serviceConnection)
        context.unregisterReceiver(engineReceiver)
        AppConfig.ttsEngine = originalEngine
    }

    @Test
    fun readAloudConnectsToSelectedSystemEngine() {
        ContextCompat.registerReceiver(
            context,
            engineReceiver,
            IntentFilter(FakeTtsEngineService.ACTION_CONNECTED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        // 与用户在列表里点选同一条路径: 列出引擎 → 写入它的配置串
        val fakeEngine = context.packageManager.installedTtsEngines()
            .first { it.packageName == instrumentation.context.packageName }
        AppConfig.ttsEngine = fakeEngine.toEngineConfig()

        // 服务创建时就按当前设置连接引擎
        context.bindService(
            Intent(context, TTSReadAloudService::class.java),
            serviceConnection,
            Context.BIND_AUTO_CREATE,
        )

        assertTrue(
            "朗读服务没有连接选中的引擎 ${fakeEngine.packageName}",
            engineConnected.await(20, TimeUnit.SECONDS),
        )
    }
}
