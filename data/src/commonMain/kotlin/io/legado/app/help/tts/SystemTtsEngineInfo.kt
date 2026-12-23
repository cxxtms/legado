package io.legado.app.help.tts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 系统里已安装的一个朗读引擎。 */
data class SystemTtsEngineInfo(
    val label: String,
    val packageName: String,
) {

    /** 写入 ttsEngine 的配置串, 与原版 `SelectItem(label, name)` 的 JSON 同构, 旧备份可直接沿用。 */
    fun toEngineConfig(): String = buildJsonObject {
        put("title", label)
        put("value", packageName)
    }.toString()

    companion object {

        /** 明确指定系统默认引擎的配置串 (与原版写入的相同); 本书单独设置里 null 表示跟随全局, 要用它区分。 */
        val SYSTEM_DEFAULT_CONFIG = SystemTtsEngineInfo("系统默认", "").toEngineConfig()

        /** 配置串指定的系统引擎包名; 系统默认 / 在线引擎 id / 无法解析时为 null。 */
        fun packageNameOf(engineConfig: String?): String? {
            if (engineConfig.isNullOrBlank()) return null
            val config = runCatching { Json.parseToJsonElement(engineConfig) }.getOrNull()
                as? JsonObject ?: return null
            return runCatching { config["value"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        }

        /** 是否为系统默认: 未设置, 或原版写入的空引擎名 `{"title":"系统默认","value":""}`。 */
        fun isSystemDefault(engineConfig: String?): Boolean =
            engineConfig.isNullOrBlank() ||
                (engineConfig.toLongOrNull() == null && packageNameOf(engineConfig) == null)
    }
}
