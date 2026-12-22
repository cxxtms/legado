package io.legado.app.ui.book.manga.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import coil3.Extras
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.bitmapConfig
import coil3.request.maxBitmapSize
import coil3.size.Size
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.help.image.mangaPageCacheKey
import io.legado.app.model.manga.MangaModel

/**
 * 漫画页图片请求, 显示端 [MangaCoilImage] 与预载 [preloadMangaImageAndroid] 共用, 保证同 key 同参:
 * 显式 [mangaPageCacheKey] + Size.ORIGINAL, 长条图的解码尺寸由 [MangaLongImageDecoderFactory] 决定。
 */
fun mangaPageRequestAndroid(
    context: Context,
    url: String,
    book: Book,
    source: BookSource?,
): ImageRequest.Builder = ImageRequest.Builder(context)
    .data(MangaModel(url, book, source))
    .memoryCacheKey(mangaPageCacheKey(book, url, source))
    .diskCachePolicy(CachePolicy.DISABLED)
    .size(Size.ORIGINAL)
    .decoderFactory(MangaLongImageDecoderFactory)

/**
 * 预载一页漫画 (app 端 `AndroidMangaReaderPlatform.preloadImage` 的实现体)。
 *
 * 内存缓存读开启——已在缓存的页直接命中返回, 不重新取数解码; 未命中才下载解码并写缓存,
 * 翻到该页时显示请求按同一 key 同步 peek/execute 直接命中 (原实现未显式指定 key 且显示请求
 * 带采样 size/灰度 transformations，会因 coil3 isCacheValueValidForSize / extras 追加 key 两条规则 miss)。
 */
suspend fun preloadMangaImageAndroid(
    context: Context,
    url: String,
    book: Book,
    source: BookSource?,
) {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return
    val request = mangaPageRequestAndroid(context, url, book, source)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .build()
    SingletonImageLoader.get(context).execute(request)
}

/**
 * 长条图专用: 先读图片尺寸, 按 [mangaDecodeSize] 放宽图片库默认的边长上限, 再交给图片库自己的解码器。
 * 普通尺寸的图不接手 (返回 null)。长条图用软件位图: 高度可能超过显卡单张纹理上限, 硬件位图会创建失败。
 */
private object MangaLongImageDecoderFactory : Decoder.Factory {
    override fun create(
        result: SourceFetchResult,
        options: Options,
        imageLoader: ImageLoader,
    ): Decoder? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(result.source.source().peek().inputStream(), null, bounds)
        val size = mangaDecodeSize(
            bounds.outWidth,
            bounds.outHeight,
            options.context.resources.displayMetrics.widthPixels,
        ) ?: return null
        val extras = Extras.Builder(options.extras)
            .set(Extras.Key.maxBitmapSize, Size(size.width, size.height))
            .set(Extras.Key.bitmapConfig, Bitmap.Config.ARGB_8888)
            .build()
        return imageLoader.components
            .newDecoder(result, options.copy(extras = extras), imageLoader)
            ?.first
    }
}
