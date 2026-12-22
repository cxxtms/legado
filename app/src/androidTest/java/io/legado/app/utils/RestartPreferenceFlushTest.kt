package io.legado.app.utils

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * [restart] 会立即杀进程, 重启前写入的设置 (如切换语言) 必须已经落盘。
 *
 * 直接读 SP 的 xml 文件而不是经 SharedPreferences 读, 后者只反映内存里的值。
 */
@RunWith(AndroidJUnit4::class)
class RestartPreferenceFlushTest {

    private val context =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val testKey = "test_restart_preference_flush"
    private val preferenceFile =
        File(context.dataDir, "shared_prefs/${context.packageName}_preferences.xml")

    @After
    fun removeTestKey() {
        context.removePref(testKey)
        context.flushDefaultSharedPreferences()
    }

    @Test
    fun pendingWriteIsOnDiskAfterFlush() {
        val value = "flush-${System.nanoTime()}"
        context.putPrefString(testKey, value)

        assertTrue(context.flushDefaultSharedPreferences())

        assertTrue(preferenceFile.readText().contains(value))
    }
}
