package io.legado.app.ui.book.read

import android.preference.PreferenceManager
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.help.config.PreferenceProviders

/** 记下几项偏好的原值, [restore] 还原 (原来没设过就删掉)。 */
class PreferenceBackup(vararg keys: String) {
    private val preferences = PreferenceProviders.get()
    private val original = preferences.getAll().let { all -> keys.associateWith { all[it] } }

    fun clear() = original.keys.forEach(preferences::remove)

    fun restore() {
        original.forEach { (key, value) ->
            when (value) {
                null -> preferences.remove(key)
                is Boolean -> preferences.putBoolean(key, value)
                is Int -> preferences.putInt(key, value)
                is String -> preferences.putString(key, value)
                else -> error("没处理的偏好类型: $key = $value")
            }
        }
        flushPreferences()
    }
}

/** 等偏好写进磁盘: 最后一个测试结束后进程马上被杀, 还没写完的还原会丢, 下次运行就从改过的值开始。 */
@Suppress("DEPRECATION")
fun flushPreferences() {
    PreferenceManager.getDefaultSharedPreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        .edit()
        .commit()
}
