package io.legado.app.utils

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** 标准 JSON 语法 + 忽略未知键: 文本含单引号时不能用 [KS_JSON], 它会把单引号当成内容的一部分。 */
@OptIn(ExperimentalSerializationApi::class)
private val standardSyntaxJson = Json(KS_JSON) {
    isLenient = false
}

/**
 * [fromJsonObject] / [fromJsonArray] 的解码入口, 补齐原 Gson 对字段值形态的容忍度。
 *
 * 先直接解码 (正常数据零额外开销); 失败才解析成 [JsonElement], 按目标类型改写后重试,
 * 这样一个写法不规范的字段不会让整条、整批书源或整张备份表作废。严格实例不做任何补救。
 */
@OptIn(ExperimentalSerializationApi::class)
@PublishedApi
internal fun <T> Json.decodeLikeGson(deserializer: DeserializationStrategy<T>, json: String): T {
    if (!configuration.isLenient) return decodeFromString(deserializer, json)
    val direct = if (json.contains('\'')) standardSyntaxJson else this
    return try {
        direct.decodeFromString(deserializer, json)
    } catch (failure: IllegalArgumentException) {
        try {
            val element = parseToJsonElementLenient(json)
            decodeFromJsonElement(deserializer, element.coerceLikeGson(deserializer.descriptor) ?: element)
        } catch (_: IllegalArgumentException) {
            throw failure
        }
    }
}

/**
 * 按目标字段类型改写值的形态, 规则取自原 GsonExtensions 的 StringJsonDeserializer / IntJsonDeserializer
 * 与 Gson 自带的 Boolean / Long 适配器。
 *
 * @return null 表示该值无法用于此类型, 调用方应去掉这个键让字段取默认值
 */
@OptIn(ExperimentalSerializationApi::class)
private fun JsonElement.coerceLikeGson(descriptor: SerialDescriptor): JsonElement? = when {
    this is JsonNull -> this
    // 字符串字段写成了对象/数组: 保留其 JSON 原文
    descriptor.kind == PrimitiveKind.STRING ->
        if (this is JsonPrimitive) this else JsonPrimitive(toString())

    // 整数字段: 小数截断, 空串等非数字跳过
    descriptor.kind == PrimitiveKind.INT -> {
        val primitive = this as? JsonPrimitive
        primitive?.takeIf { it.intOrNull != null }
            ?: primitive?.doubleOrNull?.let { JsonPrimitive(it.toInt()) }
    }

    descriptor.kind == PrimitiveKind.LONG && this is JsonPrimitive && longOrNull == null ->
        doubleOrNull?.takeIf { it == it.toLong().toDouble() }?.let { JsonPrimitive(it.toLong()) } ?: this

    descriptor.kind == PrimitiveKind.BOOLEAN && this is JsonPrimitive && isString && booleanOrNull == null ->
        JsonPrimitive(false)

    descriptor.kind == StructureKind.CLASS && this is JsonObject -> JsonObject(
        buildMap {
            this@coerceLikeGson.forEach { (key, value) ->
                val index = descriptor.getElementIndex(key)
                val coerced = if (index < 0) value else value.coerceLikeGson(descriptor.getElementDescriptor(index))
                if (coerced != null) put(key, coerced)
            }
        }
    )

    descriptor.kind == StructureKind.LIST && this is JsonArray -> {
        val itemDescriptor = descriptor.getElementDescriptor(0)
        JsonArray(map { it.coerceLikeGson(itemDescriptor) ?: it })
    }

    else -> this
}
