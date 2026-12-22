package io.legado.app.data.entities

import io.legado.app.constant.BookSourceType
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.ExploreRule

/*
 * OldRssSource 扩展函数 (app 端)。
 *
 * OldRssSource 数据类已下沉到 shared jvmAndAndroidMain, 但其 toBookSource() 方法依赖
 * BookSource (app 端 C 类不下沉), 故方法体留在 app 端作为同包扩展函数。
 *
 * 调用方代码不变 (oldRss.toBookSource()), Kotlin 跨模块同包名 top-level 扩展自动可见。
 */

/** 旧订阅源列表规则留空表示标准 RSS: 原先由内置的 XML 解析器处理, 换成等价的规则。 */
private val standardFeedRule
    get() = ExploreRule(
        bookList = "item",
        name = "title@text",
        author = "pubDate@text",
        intro = "description@text",
        coverUrl = "@js:java.getString('@css:enclosure[type*=image]@url||media|thumbnail@url')" +
            " || (/<img[^>]*?src\\s*=\\s*[\"']([^\"']+)/i.exec(java.getString('description@text')) || [])[1] || ''",
        bookUrl = "link@text",
    )

/**
 * 旧订阅源可以不写分类 (直接打开源地址); 书源没有分类就没有入口, 补一个以源名命名的分类。
 * 单页源的 sortUrl 可以只写一个地址, 其余源里没有 "名称::地址" 的文字不算分类。
 */
private fun OldRssSource.toExploreUrl(): String {
    val sort = sortUrl?.trim().orEmpty()
    val isScript = sort.startsWith("<js>", true) || sort.startsWith("@js:", true)
    if (isScript || sort.contains("::")) return sort
    return "$sourceName::${if (singleUrl && sort.isNotEmpty()) sort else sourceUrl}"
}

fun OldRssSource.toBookSource(): BookSource {
    val bookSource = BookSource()
    bookSource.bookSourceUrl = sourceUrl
    bookSource.bookSourceName = sourceName
    bookSource.bookSourceGroup = sourceGroup
    bookSource.bookSourceType = BookSourceType.rss
    bookSource.bookSourceComment = sourceComment
    bookSource.bookSourceIcon = sourceIcon.takeIf { it.isNotBlank() }
    bookSource.customOrder = customOrder
    bookSource.enabled = enabled
    bookSource.enabledExplore = true
    bookSource.jsLib = jsLib
    bookSource.enabledCookieJar = enabledCookieJar
    bookSource.enableDangerousApi = enableDangerousApi
    bookSource.concurrentRate = concurrentRate
    bookSource.header = header
    bookSource.loginUrl = loginUrl
    bookSource.loginUi = loginUi
    bookSource.loginCheckJs = loginCheckJs
    bookSource.coverDecodeJs = coverDecodeJs
    bookSource.variableComment = variableComment
    bookSource.lastUpdateTime = lastUpdateTime
    bookSource.exploreUrl = toExploreUrl()
    bookSource.exploreStyle = articleStyle

    // 单页源没有列表: 分类页按详情页解析, 得到以源名命名、指向该网页的唯一条目
    val isSinglePage = singleUrl && ruleArticles.isNullOrBlank()
    if (isSinglePage) bookSource.bookInfoRule = BookInfoRule(name = "@js:source.getTag()")
    bookSource.exploreRule = if (ruleArticles.isNullOrBlank() && !isSinglePage) standardFeedRule else ExploreRule(
        bookList = ruleArticles,
        name = ruleTitle,
        author = rulePubDate,
        intro = ruleDescription,
        coverUrl = ruleImage,
        bookUrl = ruleLink,
        // 旧订阅源的列表下一页规则直接搬过来; 值为 PAGE 时表示"用页码翻页",
        // 本仓由地址模板/page 变量承担, 不作为下一页地址
        nextPageUrl = ruleNextPage?.trim()?.takeIf { !it.equals("PAGE", ignoreCase = true) }?.takeIf { it.isNotEmpty() },
    )

    val mStyle = style ?: ""
    val mInjectJs = injectJs ?: ""
    val webJs =
        (if (mStyle.isNotEmpty()) "var style = document.createElement('style');\nstyle.innerHTML = \"${
            io.legado.app.utils.EscapeUtils.escapeEcmaScript(mStyle)
        }\";\ndocument.head.appendChild(style);\n" else "") + mInjectJs

    bookSource.contentRule = ContentRule(
        content = ruleContent,
        webJs = webJs.ifEmpty { null },
        shouldOverrideUrlLoading = shouldOverrideUrlLoading
    )

    return bookSource
}
