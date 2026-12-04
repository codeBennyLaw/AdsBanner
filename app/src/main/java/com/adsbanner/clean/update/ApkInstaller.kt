package com.adsbanner.clean.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.adsbanner.clean.BuildConfig
import java.io.File

/** 把下载好的 APK 交给系统安装器，并处理「安装未知应用」授权。 */
object ApkInstaller {
    private const val PENDING_FILE = "file"
    private const val PENDING_CODE = "version_code"

    internal fun updateDirectory(context: Context) = File(context.filesDir, "updates")

    internal fun pendingPreferences(context: Context): SharedPreferences =
        context.getSharedPreferences("adsbanner_pending_update", Context.MODE_PRIVATE)

    internal fun remember(context: Context, file: File, versionCode: Long) {
        val preferences = pendingPreferences(context)
        val previous = pendingFile(context, preferences)
        preferences.edit().putString(PENDING_FILE, file.name).putLong(PENDING_CODE, versionCode).apply()
        if (previous != file) previous?.delete()
    }

    internal fun pending(context: Context): File? {
        if (BuildConfig.DEBUG) return null
        val preferences = pendingPreferences(context)
        val file = pendingFile(context, preferences)
        return file?.takeIf { it.isFile && it.length() > 0 && preferences.getLong(PENDING_CODE, 0) > BuildConfig.VERSION_CODE }
    }

    internal fun clearStale(context: Context): Boolean {
        val preferences = pendingPreferences(context)
        if (!preferences.contains(PENDING_FILE) || pending(context) != null) return false
        pendingFile(context, preferences)?.delete()
        preferences.edit().clear().apply()
        return true
    }

    private fun pendingFile(context: Context, preferences: SharedPreferences): File? {
        val name = preferences.getString(PENDING_FILE, null) ?: return null
        if (!name.startsWith("AdsBanner-") || !name.endsWith(".apk") || name != File(name).name) return null
        return File(updateDirectory(context), name)
    }

    /** Android 8 起安装未知来源应用需要用户在系统设置里单独允许 */
    fun hasInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )

    /**
     * 拉起系统安装器。
     * 返回 false 表示没能启动，通常是没有安装权限或被系统拦下。
     */
    fun launch(context: Context, file: File): Boolean = runCatching {
        if (BuildConfig.DEBUG || !file.exists() || file.length() <= 0L) return false
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
