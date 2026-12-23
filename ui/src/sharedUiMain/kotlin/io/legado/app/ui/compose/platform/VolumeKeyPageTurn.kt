package io.legado.app.ui.compose.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key

/** 音量键翻页快捷键 (小说/漫画共用); 抬起由 [dispatchShortcut] KeyUp 分支消费, 不放行系统音量。 */
private val volumePageTurnKeys = listOf(AppShortcut(Key.VolumeUp), AppShortcut(Key.VolumeDown))

/** 按 [isRepeating] 决定按住时连续触发还是只触发一次。 */
fun List<AppShortcut>.repeatingWhen(isRepeating: Boolean): List<AppShortcut> {
    val policy = if (isRepeating) KeyRepeatPolicy.TRIGGER else KeyRepeatPolicy.FILTER
    return map { it.copy(repeatPolicy = policy) }
}

/**
 * 音量键翻页完整接线 (小说 ReaderRoute / 漫画 MangaReaderScreenContent 共用):
 * 200ms 节流, 按住默认连翻。
 *
 * - 单击音量键 = 翻页 (首次立即触发, leading 语义)
 * - 长按 (repeat 每次触发) 经 [PageTurnThrottle] 200ms 节流 → 约 5 页/秒, 避免连翻过快
 * - 快速连按 200ms 内合并/忽略
 *
 * @param enabled 生效条件 (由调用方提供: 非栈顶路由不响应; 小说端另加菜单守卫与音量键翻页开关,
 *        漫画端都没有, 对照原版 ReadMangaActivity); 不生效时音量键交还系统
 * @param repeatsOnHold 按住时是否连续翻页 (每次按键现求值; 小说端由"长按按键连续翻页"开关决定)
 * @param throttle 节流窗口; 调用方传入本页翻页共用实例 (方向键/自定义键/音量键同窗口,
 *        对照原版小说 nextPageDebounce、漫画 nextPageThrottle 由各键共用同一实例)
 * @param onTurnPage 翻页回调 (volumeUp = true → VolumeUp/上一页, false → VolumeDown/下一页),
 *        调用方完成方向映射与翻页执行
 */
@Composable
fun VolumeKeyPageTurnHandler(
    enabled: () -> Boolean,
    repeatsOnHold: () -> Boolean = { true },
    throttle: PageTurnThrottle = remember { PageTurnThrottle() },
    onTurnPage: (volumeUp: Boolean) -> Unit,
) {
    AppShortcutHandler(
        shortcuts = { volumePageTurnKeys.repeatingWhen(repeatsOnHold()) },
        enabled = enabled,
    ) { shortcut ->
        throttle.tryTurn {
            onTurnPage(shortcut.key == Key.VolumeUp)
        }
    }
}
