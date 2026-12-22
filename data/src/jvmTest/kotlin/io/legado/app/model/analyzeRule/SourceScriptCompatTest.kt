package io.legado.app.model.analyzeRule

import io.legado.app.help.JsCryptoProviderJvm
import io.legado.app.help.JsCryptoProviders
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.model.script.JsBindingInjector
import io.legado.app.model.script.JsEngines
import io.legado.app.model.script.quickjs.QuickJsJsEngine
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 书源脚本里靠旧引擎自动转换才成立的写法。 */
class SourceScriptCompatTest {

    private val html = "<ul><li class='a'>一</li><li class='b'>二</li></ul>"

    /** 用不到的宿主接口: 所有成员都返回空。 */
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> null } as T

    @BeforeTest
    fun setUp() {
        JsBindingInjector.registerImageOps(unused())
        PreferenceProviders.register(unused())
        JsEngines.registerProvider { QuickJsJsEngine }
        JsCryptoProviders.register(JsCryptoProviderJvm)
    }

    private fun run(script: String, result: Any? = html): String =
        AnalyzeRuleCore().setContent(html, "http://a.com/x").evalJS(script, result).toString()

    @Test
    fun `规则取出的时间戳字符串能直接格式化`() {
        assertEquals(run("java.timeFormat(1609459200000)"), run("java.timeFormat(result)", "1609459200000"))
        assertEquals("2021", run("java.timeFormatUTC(result, 'yyyy', '0')", "1609459200000"))
    }

    @Test
    fun `取出的文字能用 Java 的字符串方法`() {
        assertEquals("true", run("java.getString('li.0@text').equals('一')"))
        assertEquals("false", run("java.getString('li.0@text').contains('二')"))
    }

    @Test
    fun `列表转 JSON 得到数组`() {
        assertEquals("""["一","二"]""", run("JSON.stringify(java.getStringList('li@text'))"))
    }
}
