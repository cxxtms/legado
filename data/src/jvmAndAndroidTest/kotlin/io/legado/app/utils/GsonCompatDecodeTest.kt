package io.legado.app.utils

import io.legado.app.data.entities.BookSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [fromJsonObject] / [fromJsonArray] 对不规范字段值的容忍度, 与原 Gson 适配器一致。 */
class GsonCompatDecodeTest {

    private fun decodeSource(fields: String): BookSource =
        GSON.fromJsonObject<BookSource>("""{"bookSourceUrl":"https://a.com",$fields}""").getOrThrow()

    @Test
    fun `字符串字段写成对象或数组时保留原文`() {
        val source = decodeSource(""""header":{"User-Agent":"x"},"exploreUrl":[{"title":"热门","url":"/hot"}]""")
        assertEquals("""{"User-Agent":"x"}""", source.header)
        assertEquals("""[{"title":"热门","url":"/hot"}]""", source.exploreUrl)
    }

    @Test
    fun `整数字段为空串或小数时不报错`() {
        val source = decodeSource(""""weight":"","customOrder":3.0,"bookSourceType":1,"lastUpdateTime":1.7E12""")
        assertEquals(0, source.weight)
        assertEquals(3, source.customOrder)
        assertEquals(1, source.bookSourceType)
        assertEquals(1_700_000_000_000L, source.lastUpdateTime)
    }

    @Test
    fun `布尔字段为空串时视为 false`() {
        assertFalse(decodeSource(""""enabled":""""").enabled)
    }

    @Test
    fun `一条字段不规范不影响整批`() {
        val sources = GSON.fromJsonArray<BookSource>(
            """[{"bookSourceUrl":"https://a.com","weight":""},{"bookSourceUrl":"https://b.com","weight":5}]"""
        ).getOrThrow()
        assertEquals(listOf("https://a.com", "https://b.com"), sources.map { it.bookSourceUrl })
        assertEquals(listOf(0, 5), sources.map { it.weight })
    }

    @Test
    fun `单引号写法按引号解析`() {
        val headers = GSON.fromJsonObject<Map<String, String>>("{'User-Agent':'x'}").getOrThrow()
        assertEquals(mapOf("User-Agent" to "x"), headers)
    }

    @Test
    fun `标准 JSON 内容里的撇号原样保留`() {
        val source = decodeSource(""""bookSourceName":"it's","unknownKey":1""")
        assertEquals("it's", source.bookSourceName)
    }

    @Test
    fun `真正无效的 JSON 仍然失败`() {
        assertTrue(GSON.fromJsonObject<BookSource>("""{"bookSourceUrl":""").isFailure)
        assertTrue(GSON.fromJsonArray<BookSource>("""{"bookSourceUrl":"https://a.com"}""").isFailure)
    }
}
