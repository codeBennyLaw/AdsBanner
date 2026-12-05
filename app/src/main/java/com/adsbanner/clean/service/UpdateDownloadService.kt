package com.adsbanner.clean.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.adsbanner.clean.BuildConfig
import com.adsbanner.clean.R
import com.adsbanner.clean.ui.MainActivity
import com.adsbanner.clean.update.ApkInstaller
import com.adsbanner.clean.update.ReleaseAsset
import com.adsbanner.clean.update.ReleaseCatalog
import com.adsbanner.clean.update.ReleaseSource
import com.adsbanner.clean.update.UpdateDownloader
import java.io.File

/**
 * 更新包下载服务。
 *
 * 下载期间显示前台服务进度，完成后由独立通知提供安装入口。
 */
class UpdateDownloadService : Service() {

    companion object {
        private const val TAG = "AdsBanner"
        private const val CHANNEL_ID = "adsbanner_update"
        private const val PROGRESS_ID = 3001
        private const val FAILURE_ID = 3002
        private const val READY_ID = 3003

        private const val EXTRA_URL = "url"
        private const val EXTRA_TAG = "tag"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_ASSET = "asset_id"
        private const val EXTRA_SIZE = "asset_size"
        private const val EXTRA_DIGEST = "asset_digest"
        @Volatile var isDownloading = false
            private set

        internal const val ACTION_INSTALL_UPDATE = "com.adsbanner.clean.action.INSTALL_UPDATE"
        internal const val INSTALL_UPDATE_SCHEME = "adsbanner-update"

        internal fun clearStaleUpdate(context: Context) {
            if (isDownloading) return
            ApkInstaller.clearStale(context)
            val notifications = NotificationManagerCompat.from(context)
            notifications.cancel(PROGRESS_ID)
            if (ApkInstaller.pending(context) == null) notifications.cancel(READY_ID)
            if (BuildConfig.DEBUG) notifications.cancel(FAILURE_ID)
        }

        @MainThread
        internal fun start(context: Context, update: ReleaseCatalog.Result.New): Boolean {
            if (BuildConfig.DEBUG || isDownloading || ApkInstaller.pending(context) != null) return false
            val appContext = context.applicationContext
            clearStaleUpdate(appContext)
            val intent = Intent(appContext, UpdateDownloadService::class.java).apply {
                putExtra(EXTRA_URL, update.asset.browserUrl)
                putExtra(EXTRA_TAG, update.tag)
                putExtra(EXTRA_SOURCE, update.asset.source.name)
                putExtra(EXTRA_ASSET, update.asset.id)
                putExtra(EXTRA_SIZE, update.asset.size)
                putExtra(EXTRA_DIGEST, update.asset.sha256)
            }
            isDownloading = true
            return runCatching {
                checkNotNull(ContextCompat.startForegroundService(appContext, intent))
            }.onFailure {
                isDownloading = false
                Log.w(TAG, "启动下载服务失败: ${it.message}")
            }.isSuccess
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var handle: UpdateDownloader.Handle? = null
    private var version = ""
    private var generation = 0
    private var lastNotificationAt = 0L
    private var finishing = false
    private var progressChannelId = CHANNEL_ID

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val updatesEnabled = ensureChannel()
        if (updatesEnabled && requiresSharedLiveUpdateChannel() && InterceptNotifier.ensureChannel(this)) {
            progressChannelId = InterceptNotifier.CHANNEL_ID
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (BuildConfig.DEBUG) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A second tap must not start another writer or replace the active task's version.
        if (handle != null || finishing) return START_NOT_STICKY
        val url = intent?.getStringExtra(EXTRA_URL)
        val tag = intent?.getStringExtra(EXTRA_TAG)
        val sourceName = intent?.getStringExtra(EXTRA_SOURCE)
        val source = ReleaseSource.entries.firstOrNull { it.name == sourceName }

        if (url.isNullOrBlank() || tag.isNullOrBlank() || source == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val asset = runCatching {
            ReleaseAsset(intent.getLongExtra(EXTRA_ASSET, 0L), intent.getLongExtra(EXTRA_SIZE, 0L),
                intent.getStringExtra(EXTRA_DIGEST).orEmpty(), url, source)
        }.getOrElse {
            stopSelf()
            return START_NOT_STICKY
        }
        version = tag.removePrefix("v")

        try { startForegroundWithProgress(0) } catch (error: Exception) {
            Log.w(TAG, "无法启动更新下载: ${error.javaClass.simpleName}")
            onFailed("无法启动下载，请重试")
            return START_NOT_STICKY
        }
        val ticket = ++generation
        isDownloading = true
        lastNotificationAt = 0L
        NotificationManagerCompat.from(this).cancel(FAILURE_ID)

        handle = UpdateDownloader.download(
            context = this,
            asset = asset,
            tag = tag,
            onProgress = { percent -> handler.post { if (generation == ticket) updateProgress(percent) } },
            onComplete = { file, code -> handler.post { if (generation == ticket) onDownloaded(file, code) } },
            onError = { reason -> handler.post { if (generation == ticket) onFailed(reason) } }
        )

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        generation++
        isDownloading = false
        handle?.cancel()
        handle = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        onFailed("下载耗时过长，请重新下载")
    }

    // ------------------------------------------------------------------ 下载结果

    private fun onDownloaded(file: File, versionCode: Long) {
        if (finishing) return
        val token = runCatching { ApkInstaller.remember(this, file, versionCode) }.getOrElse {
            onFailed("无法保存待安装更新，请重新下载")
            return
        }
        try {
            // Put the installation reminder in place before removing the foreground progress.
            postNotification(READY_ID, buildReadyNotification(token))
        } finally {
            finishProgress()
            stopSelf()
        }
    }

    private fun onFailed(reason: String) {
        if (finishing) return
        finishProgress()
        postNotification(
            FAILURE_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("更新下载失败")
                .setContentText(reason)
                .setAutoCancel(true)
                .build()
        )
        stopSelf()
    }

    private fun finishProgress() {
        finishing = true
        generation++
        handle?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun buildReadyNotification(token: String): Notification {
        val pending = updateIntent(READY_ID, ACTION_INSTALL_UPDATE, Uri.fromParts(INSTALL_UPDATE_SCHEME, token, null))
        val builder = Notification.Builder(this, progressChannelId)
            .setSmallIcon(R.drawable.ic_notify)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentTitle("AdsBanner $version 已下载")
            .setContentText("点击安装更新")
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "安装", pending).build())
        return buildLiveUpdate(builder, 100, "待安装")
    }

    // ------------------------------------------------------------------ 通知

    private fun startForegroundWithProgress(percent: Int) {
        val notification = buildProgressNotification(percent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(PROGRESS_ID, notification)
        }
    }

    private fun updateProgress(percent: Int) {
        if (percent >= 100) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotificationAt < 600L) return
        lastNotificationAt = now
        postNotification(PROGRESS_ID, buildProgressNotification(percent))
    }

    private fun postNotification(id: Int, notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return runCatching { NotificationManagerCompat.from(this).notify(id, notification) }.isSuccess
    }

    private fun buildProgressNotification(percent: Int): Notification {
        val title = if (version.isBlank()) "正在下载更新" else "正在下载 AdsBanner $version"
        val builder = updateNotification()
            .setContentTitle(title)
            .setContentText("$percent%")
            .setProgress(100, percent, false)
            .setContentIntent(updateIntent(PROGRESS_ID))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return buildLiveUpdate(builder, percent, "$percent%")
    }

    private fun updateNotification(): Notification.Builder = Notification.Builder(this, progressChannelId)
        .setSmallIcon(R.drawable.ic_notify)
        .setCategory(Notification.CATEGORY_PROGRESS)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)

    private fun buildLiveUpdate(builder: Notification.Builder, progress: Int, shortText: String): Notification {
        val liveUpdate = InterceptNotifier.LiveUpdate
        val manager = getSystemService(NotificationManager::class.java) ?: return builder.build()
        if (requiresSharedLiveUpdateChannel() && progressChannelId != InterceptNotifier.CHANNEL_ID) return builder.build()
        if (!liveUpdate.canPost(manager)) return builder.build()
        builder.setOngoing(true)
        liveUpdate.applyStyle(builder, progress, shortText)
        return liveUpdate.build(builder)
    }

    private fun requiresSharedLiveUpdateChannel(): Boolean =
        InterceptNotifier.LiveUpdate.requiresSharedChannel(Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.BRAND)

    private fun updateIntent(id: Int, action: String? = null, data: Uri? = null): PendingIntent = PendingIntent.getActivity(
        this, id,
        Intent(this, MainActivity::class.java).setAction(action).setData(data)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun ensureChannel(): Boolean {
        val manager = getSystemService(NotificationManager::class.java) ?: return false
        manager.getNotificationChannel(CHANNEL_ID)?.let { return it.importance != NotificationManager.IMPORTANCE_NONE }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "应用更新", NotificationManager.IMPORTANCE_LOW).apply {
                description = "下载更新时的进度与完成提示"
                setShowBadge(false)
            }
        )
        return true
    }
}
