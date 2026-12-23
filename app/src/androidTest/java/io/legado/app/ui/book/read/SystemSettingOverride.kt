package io.legado.app.ui.book.read

import androidx.test.platform.app.InstrumentationRegistry

/** 测试期间临时改一项系统设置, [restore] 还原成原值 (原来没设过就删掉)。 */
class SystemSettingOverride(
    private val namespace: String,
    private val key: String,
    value: String,
) {
    private val original = shell("settings get $namespace $key")

    init {
        shell("settings put $namespace $key $value")
    }

    fun restore() {
        if (original.isEmpty() || original == "null") {
            shell("settings delete $namespace $key")
        } else {
            shell("settings put $namespace $key $original")
        }
    }

    private fun shell(command: String): String {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(output)
            .bufferedReader().use { it.readText().trim() }
    }
}
