package io.legado.app.service

import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.legado.app.R
import io.legado.app.base.BaseService
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.constant.NotificationId
import io.legado.app.help.i18n.androidAppString
import io.legado.app.help.setLiveOngoing
import io.legado.app.service.UpdateBookService.Companion.isRun
import io.legado.app.utils.postEvent
import io.legado.app.utils.servicePendingIntent
import io.legado.app.utils.startForegroundService
import io.legado.app.utils.stopService

/**
 * Android 端 "更新书籍" 前台 Service 薄壳 (仅负责通知管理 + 生命周期)。
 *
 * # 业务编排下沉说明 (UpdateBookShared)
 *
 * 原本目录更新 / 强制刷新 / 自动更新 / 预下载调度等**业务编排逻辑**位于
 * `io.legado.app.ui.main.MainViewModel` (upToc / forceRefresh / scheduleAutoUpdate /
 * refreshBook / updateToc / addDownload / cacheBook / startUpTocJob / cancelRefreshJobs 等),
 * 与桌面端 `DesktopMainViewModel` 高度重复, 已下沉到 shared commonMain 的
 * [io.legado.app.help.service.UpdateBookShared], 由 app / desktop / iOS / 鸿蒙复用。
 *
 * 本 Service **不参与业务编排**, 仅保留:
 * - **Android 前台通知占位**: [startForegroundNotification] 显示 "更新目录" 占位通知
 *   (进度由 `io.legado.app.ui.main.AndroidUpdateBookCallback.onProgressUpdate` 经
 *   `NotificationManagerCompat.notify` 实时刷写同一通知 ID, 与本 Service 解耦)
 * - **生命周期标志**: [isRun] (供 app 端其他组件判断 Service 是否在跑, 对照
 *   `CacheBookService.isRun` 模式)
 * - **停止 action 处理**: [onStartCommand] 收到 [IntentAction.stop] 时 postEvent
 *   [EventBus.STOP_UP_BOOK] (由 UpdateBookShared 的 FlowBus 监听器取消所有任务),
 *   再 stopSelf
 * - **通知清理**: [onDestroy] 取消通知栏进度
 *
 * # 调用关系
 *
 * - **启动**: `io.legado.app.ui.main.AndroidUpdateBookCallback.onProgressUpdate` 内
 *   [UpdateBookService.start] (有任务在跑时显示通知)
 * - **停止**: `io.legado.app.ui.main.AndroidUpdateBookCallback.onProgressCancel` 内
 *   [UpdateBookService.stop] (任务完成/取消时取消通知)
 * - **用户取消**: 通知栏 "取消" 按钮 → PendingIntent → [onStartCommand] (action=stop)
 *   → postEvent(STOP_UP_BOOK) → UpdateBookShared 监听器取消任务 → callback.onProgressCancel
 *   → [UpdateBookService.stop] → [onDestroy] 取消通知
 */
class UpdateBookService : BaseService() {

    companion object {
        private const val EXTRA_START = "start"

        var isRun = false
            private set

        private val startLock = Any()

        /** 最近一次 [start] 的序号 */
        private var requestedStart = 0

        /** 服务已收到的最近一次 [start] 的序号; 等于 [requestedStart] 时服务已在前台, 可以直接停 */
        private var deliveredStart = 0

        private var stopOnDelivery = false

        /** @return 是否已启动; 应用在后台太久时系统会拒绝启动前台服务 */
        fun start(context: Context): Boolean {
            synchronized(startLock) {
                val start = requestedStart + 1
                try {
                    context.startForegroundService<UpdateBookService> { putExtra(EXTRA_START, start) }
                } catch (e: IllegalStateException) {
                    AppLog.put("启动更新服务出错\n${e.localizedMessage}", e)
                    return false
                }
                requestedStart = start
                stopOnDelivery = false
                return true
            }
        }

        /**
         * 停止服务。刚启动还没进入前台时只记下, 由 [onStartCommand] 进入前台后再停:
         * 此时直接 stopService, 系统会抛 ForegroundServiceDidNotStartInTimeException 让应用崩溃。
         */
        fun stop(context: Context) {
            synchronized(startLock) {
                if (deliveredStart == requestedStart) {
                    context.stopService<UpdateBookService>()
                } else {
                    stopOnDelivery = true
                }
            }
        }
    }

    private val notificationBuilder by lazy {
        NotificationCompat.Builder(this, AppConst.channelIdDownload)
            .setSmallIcon(R.drawable.ic_update)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(androidAppString("update_toc"))
            .addAction(
                R.drawable.ic_stop_black_24dp,
                androidAppString("cancel"),
                servicePendingIntent<UpdateBookService>(IntentAction.stop)
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // 进度由 MainViewModel 持有并实时刷写同一通知 ID, 这里的前台占位通知
            // 先标记为实时进行中, 避免提升前后样式跳变。
            .setLiveOngoing()
    }

    override fun onCreate() {
        super.onCreate()
        isRun = true
    }

    override fun onDestroy() {
        super.onDestroy()
        isRun = false
        NotificationManagerCompat.from(this).cancel(NotificationId.UpdateBookService)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            IntentAction.stop -> {
                postEvent(EventBus.STOP_UP_BOOK, "")
                stopSelf()
            }
        }
        val result = super.onStartCommand(intent, flags, startId)
        onStartDelivered(intent)
        return result
    }

    private fun onStartDelivered(intent: Intent?) {
        val start = intent?.getIntExtra(EXTRA_START, 0)
        synchronized(startLock) {
            // 只认最近一次启动: 更早的送达时, 后一次启动的服务可能还没进入前台
            if (start != requestedStart) return
            deliveredStart = start
            if (stopOnDelivery) {
                stopOnDelivery = false
                stopSelf()
            }
        }
    }

    override fun startForegroundNotification() {
        startForeground(NotificationId.UpdateBookService, notificationBuilder.build())
    }
}
