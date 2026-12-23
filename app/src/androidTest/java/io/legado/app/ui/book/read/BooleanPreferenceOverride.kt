package io.legado.app.ui.book.read

import io.legado.app.help.config.PreferenceProviders

/** 测试期间临时改一个开关, [restore] 还原 (原来没设过就删掉)。 */
class BooleanPreferenceOverride(private val key: String) {
    private val preferences = PreferenceProviders.get()
    private val original = if (preferences.contains(key)) preferences.getBoolean(key, false) else null

    fun get(default: Boolean): Boolean = preferences.getBoolean(key, default)

    fun set(value: Boolean) = preferences.putBoolean(key, value)

    fun clear() = preferences.remove(key)

    fun restore() {
        original?.let(::set) ?: clear()
        flushPreferences()
    }
}
