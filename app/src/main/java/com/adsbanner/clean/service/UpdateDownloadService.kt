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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.adsbanner.clean.R
import com.adsbanner.clean.core.AppForeground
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
 * 用前台服务而不是普通线程，是为了让下载在用户切出应用后也能跑完；
 * 下载完成时如果应用还在前台，直接拉起系统安装器，否则发一条通知，点通知回来再装
 * —— Android 10 起后台应用不允许启动 Activity，这是系统限制，绕不过去。
 */
class UpdateDownloadService : Service() {

    companion object {
        private const val TAG = "AdsBanner"
        private const val CHANNEL_ID = "adsbanner_update"
        private const val PROGRESS_ID = 3001
        private const val READY_ID = 3002

        private const val EXTRA_URL = "url"
        private const val EXTRA_TAG = "tag"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_ASSET = "asset_id"
        private const val EXTRA_SIZE = "asset_size"
        private const val EXTRA_DIGEST = "asset_digest"
        @Volatile var isDownloading = false
            private set

        /** MainActivity 读取：下载完成后待安装的文件路径 */
        const val EXTRA_INSTALL_PATH = "install_path"

        internal fun start(context: Context, update: ReleaseCatalog.Result.New) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, UpdateDownloadService::class.java).apply {
                putExtra(EXTRA_URL, update.asset.browserUrl)
                putExtra(EXTRA_TAG, update.tag)
                putExtra(EXTRA_SOURCE, update.asset.source.name)
                putExtra(EXTRA_ASSET, update.asset.id)
                putExtra(EXTRA_SIZE, update.asset.size)
                putExtra(EXTRA_DIGEST, update.asset.sha256)
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }.onFailure { Log.w(TAG, "启动下载服务失败: ${it.message}") }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var handle: UpdateDownloader.Handle? = null
    private var version = ""
    private var generation = 0
    private var lastNotificationAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A second tap must not start another writer or replace the active task's version.
        if (handle != null) return START_NOT_STICKY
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
            stopSelf()
            return START_NOT_STICKY
        }
        val ticket = ++generation
        isDownloading = true
        lastNotificationAt = 0L

        handle = UpdateDownloader.download(
            context = this,
            asset = asset,
            tag = tag,
            onProgress = { percent -> handler.post { if (generation == ticket) updateProgress(percent) } },
            onComplete = { file -> handler.post { if (generation == ticket) onDownloaded(file) } },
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
        generation++
        handle?.cancel()
        onFailed("下载耗时过长，请重新下载")
    }

    // ------------------------------------------------------------------ 下载结果

    private fun onDownloaded(file: File) {
        isDownloading = false
        handle = null
        stopForeground(STOP_FOREGROUND_REMOVE)

        val hasPermission = ApkInstaller.hasInstallPermission(this)
        // 只有应用还在前台时才能直接拉起安装器
        val launched = hasPermission &&
            AppForeground.visible &&
            ApkInstaller.launch(this, file)

        if (!launched) postReadyNotification(file, hasPermission)
        stopSelf()
    }

    private fun onFailed(reason: String) {
        isDownloading = false
        handle = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        postNotification(
            READY_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("更新下载失败")
                .setContentText(reason)
                .setAutoCancel(true)
                .build()
        )
        stopSelf()
    }

    private fun postReadyNotification(file: File, hasPermission: Boolean) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_INSTALL_PATH, file.absolutePath)
        }
        val pending = PendingIntent.getActivity(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("更新已下载")
            .setContentText(
                if (hasPermission) "点击安装 AdsBanner $version"
                else "点击继续，需要先允许 AdsBanner 安装应用"
            )
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        postNotification(READY_ID, notification)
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
        val now = SystemClock.elapsedRealtime()
        if (percent < 100 && now - lastNotificationAt < 600L) return
        lastNotificationAt = now
        postNotification(PROGRESS_ID, buildProgressNotification(percent))
    }

    private fun postNotification(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(this).notify(id, notification) }
    }

    private fun buildProgressNotification(percent: Int): Notification {
        val title = if (version.isBlank()) "正在下载更新" else "正在下载 AdsBanner $version"
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText("$percent%")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "应用更新", NotificationManager.IMPORTANCE_LOW).apply {
                description = "下载更新时的进度与完成提示"
                setShowBadge(false)
            }
        )
    }
}
