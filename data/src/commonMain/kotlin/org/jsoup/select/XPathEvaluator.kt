package org.jsoup.select

import com.fleeksoft.ksoup.nodes.Comment
import com.fleeksoft.ksoup.nodes.DataNode
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import com.fleeksoft.ksoup.select.Elements as KsElements
import io.legado.app.exception.NoStackTraceException
import io.legado.app.exception.RegexTimeoutException
import io.legado.app.utils.RuleRegexes

/**
 * 书源 XPath 求值: XPath 1.0 + 原版所用 JsoupXpath 的扩展写法。
 *
 * 现有书源都按 JsoupXpath 编写, 与规范有出入时以它为准:
 * - 绝对路径以传入的元素为根, 不跳回整页: 列表条目里的 `//a` 只在该条目内查找, 且包含条目自身。
 * - 节点测试 `text()` `node()` `comment()` 之外还有 `html()` `outerHtml()` `allText()` `num()`。
 * - 运算符 `^=` `$=` `*=` `~=` `!~` (开头/结尾/包含/正则匹配/正则不匹配)。
 * - 轴 `following-sibling-one` `preceding-sibling-one`, 负数序号 `[-1]` 从末尾数。
 *
 * 语法错误与不认识的函数一律抛 [NoStackTraceException], 不静默当作"没有数据"或"全部命中"。
 */
object XPathEvaluator {

    /** 求值结果的一项: 节点, 或取出的字符串 (属性值、html() 等)。 */
    sealed interface Item {
        data class OfNode(val node: Node) : Item
        data class OfAttribute(val owner: Element, val name: String) : Item
        data class OfText(val owner: Element, val text: String) : Item
    }

    /** 选中的节点; 字符串结果包成文本节点。 */
    fun evaluate(xpath: String, element: Element): List<Node> = evaluateNodes(xpath, listOf(element))

    fun evaluateNodes(xpath: String, roots: List<Element>): List<Node> = evaluateItems(xpath, roots).map {
        when (it) {
            is Item.OfNode -> it.node
            else -> TextNode(it.string())
        }
    }

    fun evaluateElements(xpath: String, element: Element): KsElements =
        KsElements(evaluate(xpath, element).filterIsInstance<Element>())

    /** 每项的文本: 元素给出含自身标签的 HTML (正文规则靠标签分段), 文本节点与属性给出其内容。 */
    fun evaluateStrings(xpath: String, roots: List<Element>): List<String> = evaluateItems(xpath, roots).map {
        if (it is Item.OfNode && it.node is Element) it.node.outerHtml() else it.string()
    }

    private fun evaluateItems(xpath: String, roots: List<Element>): List<Item> {
        val expression = XPathParser(xpath).parse()
        return roots.flatMap { root ->
            val scope = Scope(Item.OfNode(root), root, position = 1, size = 1)
            when (val value = expression.evaluate(scope)) {
                is Value.Nodes -> value.items
                else -> listOf(Item.OfText(root, value.string()))
            }
        }
    }
}

private typealias Item = XPathEvaluator.Item

/** 一次求值的上下文: [root] 是绝对路径的起点。 */
private class Scope(val current: Item, val root: Element, val position: Int, val size: Int)

private fun interface Expression {
    fun evaluate(scope: Scope): Value
}

private sealed interface Value {
    class Nodes(val items: List<Item>) : Value
    class Text(val value: String) : Value
    class Number(val value: Double) : Value
    class Flag(val value: Boolean) : Value
}

// region 取值

/** 节点的字符串值: 元素取全部文本, 与规范一致。 */
private fun Item.string(): String = when (this) {
    is XPathEvaluator.Item.OfAttribute -> owner.attr(name)
    is XPathEvaluator.Item.OfText -> text
    is XPathEvaluator.Item.OfNode -> when (val node = node) {
        is TextNode -> node.text().trim()
        is Element -> node.fullText()
        is DataNode -> node.getWholeData()
        is Comment -> node.getData()
        else -> node.toString()
    }
}

/** 脚本与样式的内容不是文本节点, 直接取原文。 */
private fun Element.fullText(): String = if (isRawText()) data() else text()

private fun Element.isRawText(): Boolean = tagName().let { it == "script" || it == "style" }

/** 条件与函数只认真实存在的属性; 结果列表则给缺失的属性留空串, 与元素一一对应。 */
private fun Value.Nodes.present(): List<Item> =
    items.filter { it !is XPathEvaluator.Item.OfAttribute || it.owner.hasAttr(it.name) }

private fun Value.string(): String = when (this) {
    is Value.Nodes -> present().firstOrNull()?.string().orEmpty()
    is Value.Text -> value
    is Value.Flag -> value.toString()
    is Value.Number -> if (value == kotlin.math.floor(value) && !value.isInfinite()) {
        value.toLong().toString()
    } else {
        value.toString()
    }
}

private fun Value.number(): Double = when (this) {
    is Value.Number -> value
    is Value.Flag -> if (value) 1.0 else 0.0
    else -> string().trim().toDoubleOrNull() ?: Double.NaN
}

private fun Value.flag(): Boolean = when (this) {
    is Value.Nodes -> present().isNotEmpty()
    is Value.Text -> value.isNotEmpty()
    is Value.Number -> !value.isNaN() && value != 0.0
    is Value.Flag -> value
}

/** 节点集参与比较时逐项比, 任一项成立即成立; 空节点集恒不成立。 */
private fun compare(left: Value, right: Value, test: (Value, Value) -> Boolean): Boolean {
    fun expand(value: Value, other: Value): List<Value> =
        if (value is Value.Nodes && other !is Value.Flag) value.present().map { Value.Text(it.string()) } else listOf(value)
    val rightValues = expand(right, left)
    return expand(left, right).any { leftValue -> rightValues.any { test(leftValue, it) } }
}

private fun equalValues(left: Value, right: Value): Boolean = when {
    left is Value.Flag || right is Value.Flag -> left.flag() == right.flag()
    left is Value.Number || right is Value.Number -> left.number() == right.number()
    else -> left.string() == right.string()
}

private fun matchesRegex(text: String, pattern: String): Boolean = try {
    RuleRegexes.get().matchesEntire(text, pattern, multiline = false, timeout = REGEX_TIMEOUT)
} catch (_: RegexTimeoutException) {
    false
}

private const val REGEX_TIMEOUT = 3000L

// endregion

// region 路径

private enum class Axis(val key: String) {
    CHILD("child"),
    DESCENDANT("descendant"),
    DESCENDANT_OR_SELF("descendant-or-self"),
    SELF("self"),
    PARENT("parent"),
    ANCESTOR("ancestor"),
    ANCESTOR_OR_SELF("ancestor-or-self"),
    FOLLOWING("following"),
    FOLLOWING_SIBLING("following-sibling"),
    FOLLOWING_SIBLING_ONE("following-sibling-one"),
    PRECEDING("preceding"),
    PRECEDING_SIBLING("preceding-sibling"),
    PRECEDING_SIBLING_ONE("preceding-sibling-one"),
    ATTRIBUTE("attribute"),
}

/** 由上下文元素直接算出字符串的节点测试 (JsoupXpath 扩展)。 */
private val textFunctions: Map<String, (Element) -> String?> = mapOf(
    "html" to { element: Element -> element.html() },
    "outerHtml" to { element: Element -> element.outerHtml() },
    "allText" to { element: Element -> element.fullText() },
    "num" to { element: Element -> firstNumber(element.fullText()) },
)

private val nodeTypes = setOf("text", "node", "comment")

private fun firstNumber(text: String): String? = Regex("\\d*\\.?\\d+").find(text)?.value

/**
 * 一个路径步。
 *
 * @param recursive 前面是 `//`
 * @param test 标签名/属性名、`*`, 或 [nodeTypes]、[textFunctions] 里的名字 (此时 [isFunction] 为 true)
 */
private class Step(
    val recursive: Boolean,
    val axis: Axis,
    val test: String,
    val isFunction: Boolean,
    val predicates: List<Expression>,
) {

    fun select(contexts: List<Item>, root: Element, isFirst: Boolean): List<Item> {
        val selected = LinkedHashSet<Item>()
        for (context in contexts) {
            val node = (context as? XPathEvaluator.Item.OfNode)?.node ?: continue
            if (recursive && axis == Axis.CHILD && test !in textFunctions) {
                selected.addAll(descendantMatches(node, includeSelf = isFirst && node !is Document, root))
            } else {
                for (group in candidates(node)) selected.addAll(filter(group, root))
            }
        }
        return selected.toList()
    }

    /** `//li[1]` 是每个列表各取第一个: 序号按父节点分组计, 再按文档顺序合回 (嵌套列表的各组互相交错)。 */
    private fun descendantMatches(node: Node, includeSelf: Boolean, root: Element): List<Item> {
        val matched = node.descendants(includeSelf).filter(::matches).map { XPathEvaluator.Item.OfNode(it) }.toList()
        if (predicates.isEmpty()) return matched
        val kept = matched.groupBy { it.node.parent() }.values.flatMap { filter(it, root) }.toHashSet()
        return matched.filter { it in kept }
    }

    /** 候选项, 每组内各自计序号。 */
    private fun candidates(node: Node): List<List<Item>> {
        if (isFunction && test in textFunctions) {
            val element = node as? Element ?: return emptyList()
            val text = textFunctions.getValue(test)(element) ?: return emptyList()
            return listOf(listOf(XPathEvaluator.Item.OfText(element, text)))
        }
        if (axis == Axis.ATTRIBUTE) {
            val element = node as? Element ?: return emptyList()
            if (!recursive) return listOf(attributesOf(element, keepMissing = true))
            return element.descendants(includeSelf = true).filterIsInstance<Element>()
                .map { attributesOf(it, keepMissing = false) }.toList()
        }
        val origins = if (recursive) node.descendants(includeSelf = true) else sequenceOf(node)
        return origins.map { origin ->
            axisNodes(origin).filter(::matches).map { XPathEvaluator.Item.OfNode(it) }.toList()
        }.toList()
    }

    private fun filter(group: List<Item>, root: Element): List<Item> {
        var remaining = group
        for (predicate in predicates) {
            val round = remaining
            remaining = round.filterIndexed { index, item ->
                val value = predicate.evaluate(Scope(item, root, index + 1, round.size))
                if (value is Value.Number) {
                    val wanted = if (value.value < 0) round.size + value.value + 1 else value.value
                    wanted == (index + 1).toDouble()
                } else {
                    value.flag()
                }
            }
        }
        return remaining
    }

    private fun attributesOf(element: Element, keepMissing: Boolean): List<Item> = if (test == "*") {
        element.attributes().map { XPathEvaluator.Item.OfAttribute(element, it.key) }
    } else if (keepMissing || element.hasAttr(test)) {
        listOf(XPathEvaluator.Item.OfAttribute(element, test))
    } else {
        emptyList()
    }

    private fun matches(node: Node): Boolean = if (isFunction) {
        when (test) {
            // `//script/text()` 取脚本原文; `//text()` 只收可见文字
            "text" -> node is TextNode || node is DataNode && !recursive
            "comment" -> node is Comment
            else -> true
        }
    } else {
        node is Element && node !is Document && (test == "*" || node.tagName().equals(test, ignoreCase = true))
    }

    private fun axisNodes(node: Node): Sequence<Node> = when (axis) {
        Axis.CHILD -> childrenOf(node)
        Axis.DESCENDANT -> node.descendants(includeSelf = false)
        Axis.DESCENDANT_OR_SELF -> node.descendants(includeSelf = true)
        Axis.SELF -> sequenceOf(node)
        Axis.PARENT -> node.ancestors().take(1)
        Axis.ANCESTOR -> node.ancestors()
        Axis.ANCESTOR_OR_SELF -> sequenceOf(node) + node.ancestors()
        Axis.FOLLOWING_SIBLING -> node.followingSiblings()
        Axis.FOLLOWING_SIBLING_ONE -> node.followingSiblings().filterIsInstance<Element>().take(1)
        Axis.PRECEDING_SIBLING -> node.precedingSiblings()
        Axis.PRECEDING_SIBLING_ONE -> node.precedingSiblings().filterIsInstance<Element>().take(1)
        Axis.FOLLOWING -> (sequenceOf(node) + node.ancestors())
            .flatMap { it.followingSiblings() }.flatMap { it.descendants(includeSelf = true) }
        Axis.PRECEDING -> (sequenceOf(node) + node.ancestors())
            .flatMap { it.precedingSiblings() }.flatMap { it.descendants(includeSelf = true).toList().asReversed() }
        Axis.ATTRIBUTE -> emptySequence()
    }

    /** 整页作起点时 `/html/body` 与 `/body` 都可用: 原版以 html 元素为起点。 */
    private fun childrenOf(node: Node): Sequence<Node> {
        val children = node.childNodes().asSequence()
        if (node !is Document || isFunction || children.any(::matches)) return children
        return children.filterIsInstance<Element>().flatMap { it.childNodes() }
    }
}

private fun Item.scopeRoot(): Element = when (this) {
    is XPathEvaluator.Item.OfAttribute -> owner
    is XPathEvaluator.Item.OfText -> owner
    is XPathEvaluator.Item.OfNode -> node as? Element ?: node.parent() as Element
}

private fun Node.descendants(includeSelf: Boolean): Sequence<Node> {
    val start = this
    return sequence {
        if (includeSelf) yield(start)
        // 显式栈: 畸形页面可嵌套上千层, 递归会爆栈
        val pending = ArrayDeque<Node>()
        pending.addAll(start.childNodes())
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            yield(node)
            pending.addAll(0, node.childNodes())
        }
    }
}

private fun Node.ancestors(): Sequence<Element> =
    generateSequence(parent() as? Element) { it.parent() as? Element }.filter { it !is Document }

private fun Node.followingSiblings(): Sequence<Node> = generateSequence(nextSibling()) { it.nextSibling() }

private fun Node.precedingSiblings(): Sequence<Node> = generateSequence(previousSibling()) { it.previousSibling() }

private class PathExpression(
    private val absolute: Boolean,
    private val steps: List<Step>,
    private val start: Expression? = null,
) : Expression {

    override fun evaluate(scope: Scope): Value {
        var items = when {
            start != null -> (start.evaluate(scope) as? Value.Nodes)?.items
                ?: throw NoStackTraceException("XPath 路径起点不是节点")

            absolute -> listOf(XPathEvaluator.Item.OfNode(scope.root))
            else -> listOf(scope.current)
        }
        steps.forEachIndexed { index, step ->
            items = step.select(items, scope.root, isFirst = index == 0 && absolute && start == null)
        }
        return Value.Nodes(items)
    }
}

// endregion

// region 语法

private sealed interface Token {
    data class Symbol(val text: String) : Token
    data class Name(val text: String) : Token
    data class Literal(val text: String) : Token
    data class Number(val value: Double) : Token
}

private class XPathParser(private val source: String) {

    private val tokens = tokenize()
    private var index = 0

    fun parse(): Expression {
        if (tokens.isEmpty()) fail()
        val expression = parseOr()
        if (index != tokens.size) fail()
        return expression
    }

    private fun fail(): Nothing = throw NoStackTraceException("XPath 语法不支持: $source")

    // region 词法

    private fun tokenize(): List<Token> {
        val result = ArrayList<Token>()
        var position = 0
        while (position < source.length) {
            val char = source[position]
            if (char.isWhitespace()) {
                position++
                continue
            }
            val afterOperand = result.lastOrNull().isOperandEnd()
            if (char == '\'' || char == '"') {
                val close = source.indexOf(char, position + 1)
                if (close < 0) fail()
                result.add(Token.Literal(source.substring(position + 1, close)))
                position = close + 1
                continue
            }
            if (char.isDigit() || char == '.' && source.getOrNull(position + 1)?.isDigit() == true) {
                var end = position
                while (end < source.length && (source[end].isDigit() || source[end] == '.')) end++
                result.add(Token.Number(source.substring(position, end).toDoubleOrNull() ?: fail()))
                position = end
                continue
            }
            val symbol = SYMBOLS.firstOrNull { source.startsWith(it, position) && (it != "*=" || afterOperand) }
            if (symbol != null) {
                // 操作数后面的 * 是乘号, 其余位置是通配
                result.add(Token.Symbol(if (symbol == "*" && afterOperand) MULTIPLY else symbol.trim('`')))
                position += symbol.length
                continue
            }
            if (!char.isNameStart()) fail()
            var end = position + 1
            while (end < source.length && source.isNamePart(end)) end++
            val name = source.substring(position, end)
            result.add(if (afterOperand && name in WORD_OPERATORS) Token.Symbol(name) else Token.Name(name))
            position = end
        }
        return result
    }

    private fun Token?.isOperandEnd(): Boolean = when (this) {
        null -> false
        is Token.Symbol -> text == ")" || text == "]" || text == "." || text == ".." || text == "*"
        else -> true
    }

    private fun Char.isNameStart(): Boolean = isLetter() || this == '_'

    /** 名字可含单个冒号 (XML 前缀), 双冒号是轴。 */
    private fun String.isNamePart(at: Int): Boolean {
        val char = this[at]
        if (char == ':') return getOrNull(at + 1)?.isNameStart() == true && this[at - 1] != ':'
        return char.isLetterOrDigit() || char == '_' || char == '-' || char == '.'
    }

    // endregion

    private fun peekSymbol(vararg texts: String): String? =
        (tokens.getOrNull(index) as? Token.Symbol)?.text?.takeIf { it in texts }

    private fun takeSymbol(vararg texts: String): String? = peekSymbol(*texts)?.also { index++ }

    private fun expect(symbol: String) {
        takeSymbol(symbol) ?: fail()
    }

    private fun parseOr(): Expression {
        var left = parseAnd()
        while (takeSymbol("or") != null) {
            val first = left
            val second = parseAnd()
            left = Expression { Value.Flag(first.evaluate(it).flag() || second.evaluate(it).flag()) }
        }
        return left
    }

    private fun parseAnd(): Expression {
        var left = parseEquality()
        while (takeSymbol("and") != null) {
            val first = left
            val second = parseEquality()
            left = Expression { Value.Flag(first.evaluate(it).flag() && second.evaluate(it).flag()) }
        }
        return left
    }

    private fun parseEquality(): Expression {
        var left = parseRelational()
        while (true) {
            val operator = takeSymbol("=", "!=") ?: return left
            left = comparison(left, parseRelational()) { first, second ->
                equalValues(first, second) == (operator == "=")
            }
        }
    }

    private fun parseRelational(): Expression {
        var left = parseAdditive()
        while (true) {
            val operator = takeSymbol("<", "<=", ">", ">=", "^=", "$=", "*=", "~=", "!~") ?: return left
            left = comparison(left, parseAdditive()) { first, second ->
                when (operator) {
                    "<" -> first.number() < second.number()
                    "<=" -> first.number() <= second.number()
                    ">" -> first.number() > second.number()
                    ">=" -> first.number() >= second.number()
                    "^=" -> first.string().startsWith(second.string())
                    "$=" -> first.string().endsWith(second.string())
                    "*=" -> first.string().contains(second.string())
                    "~=" -> matchesRegex(first.string(), second.string())
                    else -> !matchesRegex(first.string(), second.string())
                }
            }
        }
    }

    private fun comparison(left: Expression, right: Expression, test: (Value, Value) -> Boolean) =
        Expression { Value.Flag(compare(left.evaluate(it), right.evaluate(it), test)) }

    private fun parseAdditive(): Expression {
        var left = parseMultiplicative()
        while (true) {
            val operator = takeSymbol("+", "-") ?: return left
            left = arithmetic(left, parseMultiplicative()) { first, second ->
                if (operator == "+") first + second else first - second
            }
        }
    }

    private fun parseMultiplicative(): Expression {
        var left = parseUnary()
        while (true) {
            val operator = takeSymbol(MULTIPLY, "div", "mod") ?: return left
            left = arithmetic(left, parseUnary()) { first, second ->
                when (operator) {
                    MULTIPLY -> first * second
                    "div" -> first / second
                    else -> first % second
                }
            }
        }
    }

    private fun arithmetic(left: Expression, right: Expression, compute: (Double, Double) -> Double) =
        Expression { Value.Number(compute(left.evaluate(it).number(), right.evaluate(it).number())) }

    private fun parseUnary(): Expression {
        if (takeSymbol("-") == null) return parseUnion()
        val operand = parseUnary()
        return Expression { Value.Number(-operand.evaluate(it).number()) }
    }

    private fun parseUnion(): Expression {
        val branches = arrayListOf(parsePath())
        while (takeSymbol("|") != null) branches.add(parsePath())
        if (branches.size == 1) return branches[0]
        return Expression { scope ->
            Value.Nodes(branches.flatMap { branch ->
                when (val value = branch.evaluate(scope)) {
                    is Value.Nodes -> value.items
                    else -> listOf(XPathEvaluator.Item.OfText(scope.current.scopeRoot(), value.string()))
                }
            }.distinct())
        }
    }

    private fun parsePath(): Expression {
        val token = tokens.getOrNull(index) ?: fail()
        val next = tokens.getOrNull(index + 1)
        val isFunctionCall = token is Token.Name && next == Token.Symbol("(") &&
            token.text !in nodeTypes && token.text !in textFunctions
        val isPrimary = token is Token.Literal || token is Token.Number || token == Token.Symbol("(") || isFunctionCall
        if (isPrimary) {
            val primary = parsePrimary()
            if (peekSymbol("/", "//") == null) return primary
            return PathExpression(absolute = false, parseSteps(takeSymbol("/", "//") == "//"), start = primary)
        }
        val slash = takeSymbol("/", "//")
        if (slash == "/" && !atStep()) return PathExpression(absolute = true, emptyList())
        return PathExpression(absolute = slash != null, parseSteps(slash == "//"))
    }

    private fun atStep(): Boolean = when (val token = tokens.getOrNull(index)) {
        is Token.Name -> true
        is Token.Symbol -> token.text in STEP_STARTS
        else -> false
    }

    private fun parseSteps(firstRecursive: Boolean): List<Step> {
        val steps = arrayListOf(parseStep(firstRecursive))
        while (true) {
            val slash = takeSymbol("/", "//") ?: return steps
            steps.add(parseStep(slash == "//"))
        }
    }

    private fun parseStep(recursive: Boolean): Step {
        takeSymbol(".", "..")?.let {
            val axis = if (it == ".") Axis.SELF else Axis.PARENT
            return Step(recursive, axis, "node", isFunction = true, parsePredicates())
        }
        var axis = Axis.CHILD
        if (takeSymbol("@") != null) {
            axis = Axis.ATTRIBUTE
        } else if (tokens.getOrNull(index + 1) == Token.Symbol("::")) {
            val name = (tokens[index] as? Token.Name)?.text
            axis = Axis.entries.firstOrNull { it.key == name } ?: fail()
            index += 2
        }
        if (takeSymbol("*") != null) return Step(recursive, axis, "*", isFunction = false, parsePredicates())
        val name = (tokens.getOrNull(index++) as? Token.Name)?.text ?: fail()
        val isFunction = takeSymbol("(") != null
        if (isFunction) {
            if (name !in nodeTypes && name !in textFunctions) fail()
            expect(")")
        }
        return Step(recursive, axis, name, isFunction, parsePredicates())
    }

    private fun parsePredicates(): List<Expression> {
        val predicates = ArrayList<Expression>()
        while (takeSymbol("[") != null) {
            predicates.add(parseOr())
            expect("]")
        }
        return predicates
    }

    private fun parsePrimary(): Expression = when (val token = tokens[index++]) {
        is Token.Literal -> Expression { Value.Text(token.text) }
        is Token.Number -> Expression { Value.Number(token.value) }
        is Token.Symbol -> parseOr().also { expect(")") }
        is Token.Name -> {
            expect("(")
            val arguments = ArrayList<Expression>()
            if (takeSymbol(")") == null) {
                do arguments.add(parseOr()) while (takeSymbol(",") != null)
                expect(")")
            }
            function(token.text, arguments)
        }
    }

    // region 函数

    private fun function(name: String, arguments: List<Expression>): Expression {
        fun argument(at: Int): Expression = arguments.getOrNull(at) ?: fail()
        fun text(compute: (Scope) -> String) = Expression { Value.Text(compute(it)) }
        fun number(compute: (Scope) -> Double) = Expression { Value.Number(compute(it)) }
        fun flag(compute: (Scope) -> Boolean) = Expression { Value.Flag(compute(it)) }

        /** 可省略参数时取当前节点。 */
        fun textOrCurrent(scope: Scope): String =
            arguments.firstOrNull()?.evaluate(scope)?.string() ?: scope.current.string()

        fun twoTexts(compute: (String, String) -> String): Expression {
            val target = argument(0)
            val separator = argument(1)
            return text { compute(target.evaluate(it).string(), separator.evaluate(it).string()) }
        }

        fun anyText(test: (String, String) -> Boolean): Expression {
            val target = argument(0)
            val wanted = argument(1)
            // 与规范只看第一个节点不同: `contains(text(),'x')` 在文字被子标签隔开时逐段查找
            return flag { scope ->
                compare(target.evaluate(scope), Value.Text(wanted.evaluate(scope).string())) { first, second ->
                    test(first.string(), second.string())
                }
            }
        }

        return when (name.lowercase()) {
            "position" -> number { it.position.toDouble() }
            "last" -> number { it.size.toDouble() }
            "first" -> number { 1.0 }
            "count" -> argument(0).let { nodes ->
                number { (nodes.evaluate(it) as? Value.Nodes ?: fail()).present().size.toDouble() }
            }

            "sum" -> argument(0).let { nodes ->
                number { scope ->
                    (nodes.evaluate(scope) as? Value.Nodes ?: fail()).present().sumOf { Value.Text(it.string()).number() }
                }
            }

            "true" -> flag { true }
            "false" -> flag { false }
            "not" -> argument(0).let { operand -> flag { !operand.evaluate(it).flag() } }
            "boolean" -> argument(0).let { operand -> flag { operand.evaluate(it).flag() } }
            "contains" -> anyText { target, wanted -> target.contains(wanted) }
            "starts-with" -> anyText { target, wanted -> target.startsWith(wanted) }
            "ends-with" -> anyText { target, wanted -> target.endsWith(wanted) }
            "matches" -> anyText(::matchesRegex)
            "string" -> text(::textOrCurrent)
            "number" -> number { Value.Text(textOrCurrent(it)).number() }
            "string-length" -> number { textOrCurrent(it).length.toDouble() }
            "normalize-space" -> text { textOrCurrent(it).trim().replace(Regex("\\s+"), " ") }
            "name", "local-name" -> text {
                val element = (it.current as? XPathEvaluator.Item.OfNode)?.node as? Element
                element?.tagName().orEmpty()
            }

            "concat" -> text { scope -> arguments.joinToString("") { it.evaluate(scope).string() } }
            "substring" -> substring(argument(0), argument(1), arguments.getOrNull(2), firstIndex = 1, endIsLength = true)
            "substring-ex" -> substring(argument(0), argument(1), arguments.getOrNull(2), firstIndex = 0, endIsLength = false)
            "substring-before" -> twoTexts { target, separator -> target.substringBefore(separator, "") }
            "substring-after" -> twoTexts { target, separator -> target.substringAfter(separator, "") }
            "substring-before-last" -> twoTexts { target, separator -> target.substringBeforeLast(separator) }
            "substring-after-last" -> twoTexts { target, separator -> target.substringAfterLast(separator, "") }
            else -> fail()
        }
    }

    private fun substring(
        target: Expression,
        start: Expression,
        end: Expression?,
        firstIndex: Int,
        endIsLength: Boolean,
    ) = Expression { scope ->
        val text = target.evaluate(scope).string()
        fun clamp(position: Int): Int = (if (position < 0) text.length + position else position).coerceIn(0, text.length)
        val from = start.evaluate(scope).number().toInt() - firstIndex
        val begin = if (endIsLength) from.coerceIn(0, text.length) else clamp(from)
        val stop = when {
            end == null -> text.length
            endIsLength -> (from + end.evaluate(scope).number().toInt()).coerceIn(0, text.length)
            else -> clamp(end.evaluate(scope).number().toInt())
        }
        Value.Text(if (begin < stop) text.substring(begin, stop) else "")
    }

    // endregion

    private companion object {
        const val MULTIPLY = "×"
        val WORD_OPERATORS = setOf("and", "or", "div", "mod")
        val STEP_STARTS = setOf(".", "..", "@", "*")

        /** 长的在前, 保证 `//` 不被切成两个 `/`。 */
        val SYMBOLS = listOf(
            "//", "::", "..", "!=", "<=", ">=", "^=", "$=", "*=", "~=", "!~",
            "`div`", "`mod`", "/", ".", "@", "[", "]", "(", ")", ",", "|", "*", "+", "-", "=", "<", ">",
        )
    }
}

// endregion

fun Element.selectXpath(xpath: String): KsElements = XPathEvaluator.evaluateElements(xpath, this)
