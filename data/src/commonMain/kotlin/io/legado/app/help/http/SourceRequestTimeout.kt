package io.legado.app.help.http

import io.legado.app.exception.NoStackTraceException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** 书源操作级截止时刻: 一次书源操作从入口起共用同一剩余预算, 到点取消; 仅书源请求链安装, 随协程上下文传递。 */
internal class SourceRequestDeadline(
    val deadline: TimeSource.Monotonic.ValueTimeMark
) : AbstractCoroutineContextElement(SourceRequestDeadline) {
    companion object Key : CoroutineContext.Key<SourceRequestDeadline>
}

/** 书源请求超过时限。 */
class SourceRequestTimeoutException : NoStackTraceException("请求超时")

/**
 * 以 [timeoutMillis] 毫秒剩余预算运行 [block] (须为正); 同源截止只取更早不重置, 已过期立即超时。
 *
 * @throws SourceRequestTimeoutException 到点未完成
 */
internal suspend fun <T> withSourceRequestTimeout(
    timeoutMillis: Long,
    block: suspend () -> T
): T {
    val deadline = TimeSource.Monotonic.markNow() + timeoutMillis.milliseconds
    val existing = coroutineContext[SourceRequestDeadline]?.deadline
    val effective = if (existing != null && existing <= deadline) existing else deadline
    return try {
        withTimeout(effective - TimeSource.Monotonic.markNow()) {
            withContext(SourceRequestDeadline(effective)) { block() }
        }
    } catch (_: TimeoutCancellationException) {
        // 页面退出或外层时限到期时按取消上抛; 只是本次请求超时则报错,
        // 否则调用方会当成"已取消"而不提示, 页面一直停在加载中
        coroutineContext.ensureActive()
        throw SourceRequestTimeoutException()
    }
}

/** 应用剩余 [timeoutMillis] 毫秒 (须为正) 为 [call] 整体超时与绝对截止, 须在执行前调用, 不得扩大已配置值。 */
internal expect fun KmpCall.limitCallTimeout(timeoutMillis: Long)
