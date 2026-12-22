package io.legado.app.ui.book.read.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.legado.app.help.config.LocalReadConfigProviders
import io.legado.app.help.config.ReadBookConfigShared
import io.legado.app.help.config.ReadTipConfigShared
import io.legado.app.ui.book.read.ReadBookEvents
import io.legado.app.ui.book.read.ReadConfigChange
import io.legado.app.ui.book.read.page.entities.column.InlineStyle
import io.legado.app.ui.compose.platform.LocalEventBusProvider
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.LocalEInk
import io.legado.app.ui.root.PlatformCapabilityProviders
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge

/**
 * 阅读画布的样式快照，对应 app 端 `TextStyleProvider.upStyle` 产出的
 * titlePaint / contentPaint / reviewPaint 三套 Paint 加 `ReadBookConfig` 的颜色项。
 *
 * @param letterSpacingEm 字距（em，与 Android `Paint.letterSpacing` 同口径），
 *        画布按 `fontSizePx * letterSpacingEm` 折算像素补偿量。
 */
@Immutable
data class ReaderDrawStyle(
    val contentStyle: TextStyle,
    val titleStyle: TextStyle,
    val rubyStyle: TextStyle,
    val letterSpacingEm: Float,
    val textColor: Color,
    val accentColor: Color,
    val selectedColor: Color,
    val searchColor: Color,
    val reviewColor: Color,
    val reviewTextSize: TextUnit,
    /** 不透明底层色；图片背景在其上按 [backgroundImageAlpha] 叠加。 */
    val bgColor: Color,
    /** 当前生效图片背景地址，纯色背景为 null。 */
    val backgroundImageSource: String?,
    /** 图片背景透明度（0..1），对应 ReadBookConfig.bgAlpha。 */
    val backgroundImageAlpha: Float,
    val tipColor: Color,
    val underline: Boolean,
    val isEInk: Boolean,
    val fonts: ReaderFonts,
) {
    fun styleFor(base: TextStyle, inline: InlineStyle?): TextStyle {
        if (inline == null) return base
        var result = base
        if (inline.bold) result = result.copy(fontWeight = FontWeight.Bold)
        if (inline.italic) result = result.copy(fontStyle = FontStyle.Italic)
        if (inline.bold || inline.italic) {
            result = result.copy(fontFamily = fonts.inline(inline.bold, inline.italic))
        }
        if (inline.scale != 1f) result = result.copy(fontSize = base.fontSize * inline.scale)
        return result
    }
}

/** 阅读页各处文字使用的字体, 由同一个字体来源按字重与斜体取出。 */
@Immutable
class ReaderFonts(
    private val family: FontFamily,
    private val fontPath: String,
    private val contentWeight: Int,
    titleWeight: Int,
) {
    val content: FontFamily = styledReaderFontFamily(family, fontPath, contentWeight)
    val title: FontFamily = styledReaderFontFamily(family, fontPath, titleWeight)

    /** 页眉页脚: 与原版一致, 用正文字体的常规字重, 不随粗细设置变化。 */
    val tip: FontFamily = styledReaderFontFamily(family, fontPath, 400)

    private val bold by lazy { styledReaderFontFamily(family, fontPath, 700) }
    private val italic by lazy { styledReaderFontFamily(family, fontPath, contentWeight, italic = true) }
    private val boldItalic by lazy { styledReaderFontFamily(family, fontPath, 700, italic = true) }

    /** 正文行内粗体 / 斜体片段的字体。 */
    fun inline(bold: Boolean, italic: Boolean): FontFamily = when {
        bold && italic -> boldItalic
        bold -> this.bold
        italic -> this.italic
        else -> content
    }
}

/**
 * 读取 [ReadBookConfigShared] 构建 [ReaderDrawStyle]，样式类事件与主题模式切换（RECREATE）
 * 到达时自增版本号重建；主题色/E-Ink 这类组合期输入直接作 remember 键，不经事件。
 */
@Composable
fun rememberReaderDrawStyle(): ReaderDrawStyle {
    val providers = LocalReadConfigProviders.current
    val readBookConfig = providers.readBookConfig
    val readTipConfig = providers.readTipConfig
    val accentColor = AppTheme.colors.accent
    val isEInk = LocalEInk.current
    val eventBus = LocalEventBusProvider.current

    // 切日/夜换的是 ReadBookConfig 的日/夜分支（curTextColor/curBgColor 直读 prefs、无快照），
    // 只发 RECREATE 不发 ReadConfigChange，故两个事件源合流（同 DesktopReaderPlatformProvider
    // 的标题栏着色）。
    var styleVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(eventBus) {
        merge(
            ReadBookEvents.configChange.filter { changes ->
                changes.any { it in redrawChanges }
            },
            eventBus.recreateEvent,
        ).collect { styleVersion++ }
    }

    // 两条文本管线均从同一字体描述解析；字体文件只在路径变化时读一次
    val fontPath = remember(styleVersion, readBookConfig) {
        readBookConfig.textFont.ifEmpty { systemReaderFontPath() }
    }
    val contentFont = remember(fontPath, readBookConfig.textBold) {
        readerFontDescription(fontPath, ReaderFontWeights.content(readBookConfig.textBold))
    }
    val titleFont = remember(fontPath, readBookConfig.textBold) {
        readerFontDescription(fontPath, ReaderFontWeights.title(readBookConfig.textBold))
    }
    // FontFamily 只由字体来源/回退策略决定；字重由下方 TextStyle 应用。
    // familyIdentity 不含 weight，切 textBold 不会重复读取同一个字体文件。
    val fontFamily = remember(contentFont.familyIdentity) {
        resolveReaderFontFamily(contentFont)
    }
    val fonts = remember(fontFamily, contentFont, titleFont) {
        ReaderFonts(fontFamily, fontPath, contentFont.weight, titleFont.weight)
    }

    return remember(
        styleVersion,
        fonts,
        contentFont,
        titleFont,
        accentColor,
        isEInk,
        readBookConfig,
        readTipConfig
    ) {
        buildReaderDrawStyle(
            readBookConfig,
            readTipConfig,
            fonts,
            contentFont,
            titleFont,
            accentColor,
            isEInk,
        )
    }
}

/** 触发画布重建的事件集合，与 app 端 ReadBookActivity 里走 upStyle / invalidate 的分支对齐。 */
private val redrawChanges = setOf(
    ReadConfigChange.BG,
    ReadConfigChange.BG_ALPHA,
    ReadConfigChange.STYLE,
    ReadConfigChange.CHAPTER_STYLE,
    ReadConfigChange.CHAPTER_LAYOUT,
    ReadConfigChange.LOAD_CONTENT,
    ReadConfigChange.UP_CONTENT,
    ReadConfigChange.INVALIDATE_TEXT_PAGE,
)

private fun buildReaderDrawStyle(
    readBookConfig: ReadBookConfigShared,
    readTipConfig: ReadTipConfigShared,
    fonts: ReaderFonts,
    contentFont: ReaderFontDescription,
    titleFont: ReaderFontDescription,
    accentColor: Color,
    isEInk: Boolean,
): ReaderDrawStyle {
    val textColor = Color(readBookConfig.textColor)
    // 与 app 端 getPaints 一致：0 标题粗/正文常规，1 标题 900/正文粗，2 标题常规/正文 300；
    // 字重映射单一来源见 ReaderFontWeights（排版度量侧取同一值，保证度量与绘制同字重）
    val titleWeight = FontWeight(titleFont.weight)
    val contentWeight = FontWeight(contentFont.weight)
    val letterSpacing = readBookConfig.letterSpacing
    val contentSize = readBookConfig.textSize.sp
    // 标题字号 = 正文 + titleSize 配置（与排版侧 ReaderRoute.titleSizePx 同一口径，
    // 见 TITLE_SIZE_EXTRA_SP）
    val titleSize = (readBookConfig.textSize + readBookConfig.titleSize + TITLE_SIZE_EXTRA_SP).sp
    // 页眉/页脚 tip 主题色（tipColor=0 时跟随正文色）
    val tipColor = Color(if (readTipConfig.tipColor == 0) readBookConfig.textColor else readTipConfig.tipColor)
    val contentStyle = TextStyle(
        color = textColor,
        fontSize = contentSize,
        fontWeight = contentWeight,
        fontFamily = fonts.content,
        // Android Paint.letterSpacing 是字号倍数，Compose 对应单位是 em
        letterSpacing = letterSpacing.em,
    )
    return ReaderDrawStyle(
        contentStyle = contentStyle,
        // 与原版 titlePaint 一致：标题用正文色
        titleStyle = contentStyle.copy(
            fontSize = titleSize,
            fontWeight = titleWeight,
            fontFamily = fonts.title,
        ),
        rubyStyle = contentStyle.copy(fontSize = contentSize * 0.5f),
        letterSpacingEm = letterSpacing,
        textColor = textColor,
        accentColor = accentColor,
        // 长按选中高亮: 动态主题色 (accent) + 透明度处理 (用户需求 2026-08-04,
        // 原版 btn_bg_press_2 固定黑色 0x20 透明度, 现跟随日夜主题)
        selectedColor = accentColor.copy(alpha = 0.25f),
        // 原版搜索结果只换文字色（accentColor），高亮底色沿用 accent 弱化值
        searchColor = accentColor.copy(alpha = 0.25f),
        // 与 app 端 reviewPaint 一致：正文色 60% 透明度 + 0.45 倍字号
        reviewColor = textColor.copy(alpha = 0.6f),
        reviewTextSize = contentSize * 0.45f,
        // 纯色背景按 bgStr + bgAlpha 折算；图片背景使用不透明代表色作为底层，
        // 实际图片在 PageViewComposable 中按 bgAlpha 叠加（对应 Android upBg 的 LayerDrawable）。
        bgColor = Color(readBookConfig.config.curBgColor()).copy(alpha = 1f),
        backgroundImageSource = readBookConfig.config.curBgImageSource(),
        backgroundImageAlpha = (readBookConfig.bgAlpha / 100f).coerceIn(0f, 1f),
        tipColor = tipColor,
        underline = readBookConfig.underline,
        isEInk = isEInk,
        fonts = fonts,
    )
}


/**
 * 页眉是否可见（对照原版 PageView.upTipStyle 的 `llHeader.isGone` 判定）：
 * - headerMode=1: 恒显
 * - headerMode=2: 恒隐
 * - headerMode=0（默认）: 有系统栏平台（Android/iOS/ohos）仅当"隐藏状态栏"开启时显示
 *   （状态栏显示时隐藏，跟随沉浸联动，对照原版 `else -> !ReadBookConfig.hideStatusBar`，
 *   与菜单显隐无关）；无系统栏平台（桌面）状态栏恒"不显示"，按原版沉浸语义
 *   （状态栏隐藏 → 页眉顶替显示时间/电量/章节）退化为恒显。
 *
 * 渲染侧（PageViewComposable 页眉子节点显隐）唯一判定；页眉高度不再由公式预留，
 * 显隐只控制布局子节点是否组合，高度由布局系统实测后反哺排版（单一来源）。
 */
fun headerTipVisible(headerMode: Int, hideStatusBar: Boolean): Boolean = when (headerMode) {
    1 -> true
    2 -> false
    else -> {
        // 无系统栏平台（桌面）：hideStatusBar 无入口可改且恒 false，状态栏恒不显示 →
        // headerMode=0 退化为恒显（原版语义：状态栏隐藏时页眉顶替显示）。
        !PlatformCapabilityProviders.get().hasSystemBars() || hideStatusBar
    }
}

/** 页眉/页脚 tip 文本字号（sp），与 PageViewComposable 的 TipSlot 渲染字号一致。 */
const val READ_TIP_TEXT_SIZE_SP = 12

/**
 * 正文标题在 `textSize + titleSize` 配置之上的固定字号增量（sp）。原版没有这项增量，故为 0。
 *
 * 绘制（[ReaderDrawStyle.titleStyle]）、排版度量（[io.legado.app.ui.route.ReaderRoute] 的
 * titleSizePx）与设置页的字号显示都取本值，否则行盒与字形错位。
 */
const val TITLE_SIZE_EXTRA_SP = 0
