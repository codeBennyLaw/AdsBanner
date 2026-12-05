package com.adsbanner.clean.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.adsbanner.clean.BuildConfig
import java.io.File
import java.util.UUID

/** 把下载好的 APK 交给系统安装器，并处理「安装未知应用」授权。 */
object ApkInstaller {
    private const val PENDING_FILE = "file"
    private const val PENDING_CODE = "version_code"
    private const val PENDING_TOKEN = "install_token"
    private val updateFileName = Regex("AdsBanner-[0-9]+(?:\\.[0-9]+){0,3}\\.apk")

    internal enum class LaunchResult { STARTED, INVALID_PACKAGE, UNAVAILABLE }

    internal fun updateDirectory(context: Context) = File(context.filesDir, "updates")

    internal fun pendingPreferences(context: Context): SharedPreferences =
        context.getSharedPreferences("adsbanner_pending_update", Context.MODE_PRIVATE)

    internal fun remember(context: Context, file: File, versionCode: Long): String {
        val preferences = pendingPreferences(context)
        val previous = pendingFile(context, preferences)
        val token = UUID.randomUUID().toString()
        preferences.edit().putString(PENDING_FILE, file.name).putLong(PENDING_CODE, versionCode)
            .putString(PENDING_TOKEN, token).apply()
        if (previous != file) previous?.delete()
        return token
    }

    internal fun pending(context: Context): File? {
        if (BuildConfig.DEBUG) return null
        val preferences = pendingPreferences(context)
        val file = pendingFile(context, preferences)
        return file?.takeIf { it.isFile && it.length() > 0 && preferences.getLong(PENDING_CODE, 0) > BuildConfig.VERSION_CODE }
    }

    internal fun clearStale(context: Context) {
        val preferences = pendingPreferences(context)
        val retained = pending(context)
        if (retained == null && preferences.contains(PENDING_FILE)) clearPending(context, preferences)
        // A killed downloader cannot run its finally block or record the completed file.
        updateDirectory(context).listFiles()?.forEach { file ->
            if (file != retained && file.isFile && isDownloadFile(file.name)) file.delete()
        }
    }

    internal fun isDownloadFile(name: String): Boolean =
        updateFileName.matches(name) || (name.startsWith("release-") && name.endsWith(".part.apk"))

    internal fun tokenForPending(context: Context, file: File): String? {
        if (pending(context) != file) return null
        val preferences = pendingPreferences(context)
        return preferences.getString(PENDING_TOKEN, null) ?: UUID.randomUUID().toString().also {
            preferences.edit().putString(PENDING_TOKEN, it).apply()
        }
    }

    internal fun pendingForToken(context: Context, token: String?): File? =
        if (token != null && token == pendingPreferences(context).getString(PENDING_TOKEN, null)) pending(context) else null

    private fun clearPending(context: Context, preferences: SharedPreferences) {
        pendingFile(context, preferences)?.delete()
        preferences.edit().clear().apply()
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

    internal fun launch(context: Context, file: File): LaunchResult {
        if (pending(context) != file) return LaunchResult.INVALID_PACKAGE
        val preferences = pendingPreferences(context)
        val version = file.name.removePrefix("AdsBanner-").removeSuffix(".apk")
        val code = runCatching { validatePackage(context, file, version) }.getOrNull()
        if (code == null || code != preferences.getLong(PENDING_CODE, 0)) {
            clearPending(context, preferences)
            return LaunchResult.INVALID_PACKAGE
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            LaunchResult.STARTED
        }.getOrDefault(LaunchResult.UNAVAILABLE)
    }

    @Suppress("DEPRECATION")
    internal fun validatePackage(context: Context, apk: File, version: String): Long {
        check(!BuildConfig.DEBUG) { "调试版不支持应用内更新" }
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = manager.getPackageArchiveInfo(apk.absolutePath, flags)
        check(info != null && info.packageName == context.packageName && info.versionName == version &&
            PackageInfoCompat.getLongVersionCode(info) > BuildConfig.VERSION_CODE) { "安装包版本或包名不符" }
        check(info.applicationInfo?.let { it.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 } == true) {
            "只允许安装正式版更新包"
        }
        val installed = manager.getPackageInfo(context.packageName, flags)
        val installedSigners = currentSigners(installed)
        check(installedSigners.isNotEmpty() && installedSigners == currentSigners(info)) { "安装包签名不符" }
        return PackageInfoCompat.getLongVersionCode(info)
    }

    @Suppress("DEPRECATION")
    private fun currentSigners(info: PackageInfo) =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            .orEmpty().toSet()
}
