package io.legado.app.model.analyzeRule

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.parser.Parser
import com.fleeksoft.ksoup.select.Elements
import io.legado.app.constant.AppLog
import org.jsoup.select.XPathEvaluator

// 书源 XPath 规则解析。@Keep 移除：commonMain 无 androidx.annotation，
// 反射保活改由 shared consumer-rules.pro -keep 登记（照 QueryTTF 先例）。
class AnalyzeByXPath(doc: Any) {
    private val roots: List<Element> = parse(doc)

    private fun parse(doc: Any): List<Element> {
        return when (doc) {
            is Element -> listOf(doc)
            is Elements -> doc
            is Node -> listOf(Ksoup.parse(doc.toString()))
            else -> listOf(strToElement(doc.toString()))
        }
    }

    private fun strToElement(html: String): Element {
        var html1 = html
        if (html1.endsWith("</td>")) {
            html1 = "<tr>${html1}</tr>"
        }
        if (html1.endsWith("</tr>") || html1.endsWith("</tbody>")) {
            html1 = "<table>${html1}</table>"
        }
        // 跳过首部空白匹配 XML 声明, 不为判定复制整串
        var start = 0
        while (start < html1.length && html1[start].isWhitespace()) start++
        if (html1.regionMatches(start, "<?xml", 0, 5, true)) {
            runCatching {
                Ksoup.parse(html1, parser = Parser.xmlParser())
            }.getOrNull()?.let { return it }
        }
        return Ksoup.parse(html1)
    }

    private fun <T> evaluate(xPath: String, block: () -> List<T>): List<T>? = try {
        block()
    } catch (e: Exception) {
        AppLog.putDebug("XPath 规则出错: $xPath\n${e.message}", e)
        null
    }

    private fun getNodes(xPath: String): List<Node>? =
        evaluate(xPath) { XPathEvaluator.evaluateNodes(xPath, roots) }

    private fun getStrings(xPath: String): List<String>? =
        evaluate(xPath) { XPathEvaluator.evaluateStrings(xPath, roots) }

    // internal→public: 消费者 AnalyzeRule 仍在 app 模块，跨模块 internal 不可见
    fun getElements(xPath: String): List<Node>? {
        if (xPath.isEmpty()) return null

        val nodes = ArrayList<Node>()
        val ruleAnalyzes = RuleAnalyzer(xPath)
        val rules = ruleAnalyzes.splitRule("&&", "||", "%%")

        if (rules.size == 1) {
            return getNodes(rules[0])
        } else {
            val results = ArrayList<List<Node>>()
            for (rl in rules) {
                val temp = getElements(rl)
                if (!temp.isNullOrEmpty()) {
                    results.add(temp)
                    if (temp.isNotEmpty() && ruleAnalyzes.elementsType == "||") {
                        break
                    }
                }
            }
            if (results.isNotEmpty()) {
                RuleCombiner.combineResults(results, ruleAnalyzes.elementsType, nodes)
            }
        }
        return nodes
    }

    fun getStringList(xPath: String): List<String> {
        val result = ArrayList<String>()
        val ruleAnalyzes = RuleAnalyzer(xPath)
        val rules = ruleAnalyzes.splitRule("&&", "||", "%%")

        if (rules.size == 1) {
            getStrings(xPath)?.let(result::addAll)
            return result
        } else {
            val results = ArrayList<List<String>>()
            for (rl in rules) {
                val temp = getStringList(rl)
                if (temp.isNotEmpty()) {
                    results.add(temp)
                    if (temp.isNotEmpty() && ruleAnalyzes.elementsType == "||") {
                        break
                    }
                }
            }
            if (results.isNotEmpty()) {
                RuleCombiner.combineResults(results, ruleAnalyzes.elementsType, result)
            }
        }
        return result
    }

    fun getString(rule: String): String? {
        val ruleAnalyzes = RuleAnalyzer(rule)
        val rules = ruleAnalyzes.splitRule("&&", "||")
        if (rules.size == 1) {
            // 标签之间的空白也是文本节点, 合并时不留空行
            return getStrings(rule)?.filter { it.isNotBlank() }?.joinToString("\n")
        } else {
            val textList = arrayListOf<String>()
            for (rl in rules) {
                val temp = getString(rl)
                if (!temp.isNullOrEmpty()) {
                    textList.add(temp)
                    if (ruleAnalyzes.elementsType == "||") {
                        break
                    }
                }
            }
            return textList.joinToString("\n")
        }
    }
}
