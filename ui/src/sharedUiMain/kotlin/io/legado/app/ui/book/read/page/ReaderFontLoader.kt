package io.legado.app.ui.book.read.page

import androidx.compose.ui.text.font.FontFamily

/**
 * 按字体文件绝对路径加载 [FontFamily]（对应 app 端 `TextStyleProvider.getTypeface`）。
 *
 * 加载失败或平台不支持返回 null；统一回退语义由 [resolveReaderFontFamily] 处理。
 */
expect fun loadReaderFontFamily(path: String): FontFamily?

/**
 * 未选字体文件时排版与绘制使用的字体标识: 安卓按"系统内置字体样式"返回衬线 / 等宽标识,
 * 其余平台与无衬线都为空串。
 */
expect fun systemReaderFontPath(): String

/**
 * [family] 在 [weight] / [italic] 下实际用于绘制的字体。
 *
 * 安卓上由字形直接建出的字体不受 `FontWeight` / `FontStyle` 影响, 须换成对应的字形;
 * 其余平台由文本栈应用字重, 原样返回 [family]。
 */
expect fun styledReaderFontFamily(
    family: FontFamily,
    fontPath: String,
    weight: Int,
    italic: Boolean = false,
): FontFamily
