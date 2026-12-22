package com.script.jsdispatch

/**
 * JS 实参 → 数值。字符串按数值解析 (对齐 rhino NativeJavaObject.coerceToNumber):
 * 规则取出来的时间戳是字符串, 书源直接写 `java.timeFormat(result)`。
 */
object JsNumbers {

    fun toNumber(value: Any): Number = when (value) {
        is Number -> value
        is CharSequence -> parse(value.toString())
        // 其余形态保持原先的 ClassCastException
        else -> value as Number
    }

    private fun parse(text: String): Number {
        val trimmed = text.trim()
        // ECMAScript ToNumber("") 为 0
        if (trimmed.isEmpty()) return 0
        return trimmed.toLongOrNull()
            ?: trimmed.toDoubleOrNull()
            ?: throw IllegalArgumentException("Cannot convert \"$text\" to a number")
    }
}
