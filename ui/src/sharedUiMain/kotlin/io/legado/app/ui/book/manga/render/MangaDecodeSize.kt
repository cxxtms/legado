package io.legado.app.ui.book.manga.render

import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Coil 默认的解码边长上限; 边长都不超过它的图按默认方式解码 */
private const val DEFAULT_MAX_SIDE = 4096

/** 单张位图像素上限: 系统画布拒绝绘制超过 100MB (约 2621 万像素) 的位图, 留一点余量 */
private const val MAX_PIXELS = 24_000_000.0

/**
 * 长条漫画图的解码尺寸; 高度不超过 [DEFAULT_MAX_SIDE] 时返回 null, 按图片库默认方式解码。
 *
 * 图片库默认把整张图等比缩到边长 4096 以内, 800x20000 的条漫会缩成约 164 像素宽再放大, 变得很糊。
 * 这里按屏宽保留清晰度 (对照原版 Glide 的 override(屏宽, SIZE_ORIGINAL)), 只受单张像素上限约束。
 */
internal fun mangaDecodeSize(imageWidth: Int, imageHeight: Int, displayWidth: Int): IntSize? {
    if (imageWidth <= 0 || imageHeight <= DEFAULT_MAX_SIDE) return null
    val defaultScale = min(
        DEFAULT_MAX_SIDE.toDouble() / imageHeight,
        DEFAULT_MAX_SIDE.toDouble() / imageWidth,
    )
    val displayScale = min(1.0, displayWidth.toDouble() / imageWidth)
    val pixelScale = sqrt(MAX_PIXELS / (imageWidth.toDouble() * imageHeight))
    val scale = min(max(displayScale, defaultScale), pixelScale)
    return IntSize(
        (imageWidth * scale).roundToInt().coerceAtLeast(1),
        (imageHeight * scale).roundToInt().coerceAtLeast(1),
    )
}
