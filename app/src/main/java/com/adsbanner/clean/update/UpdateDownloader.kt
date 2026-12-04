package com.adsbanner.clean.update

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.adsbanner.clean.BuildConfig
import java.io.File

/** Front-end for the resumable asset download; cancellation disconnects pending network reads. */
object UpdateDownloader {
    class Handle internal constructor(internal val cancellation: ReleaseHttp.Cancellation = ReleaseHttp.Cancellation()) {
        internal val cancelled get() = cancellation.cancelled
        fun cancel() = cancellation.cancel()
    }

    internal fun download(context: Context, asset: ReleaseAsset, tag: String,
        onProgress: (Int) -> Unit, onComplete: (File, Long) -> Unit, onError: (String) -> Unit): Handle {
        val handle = Handle()
        val app = context.applicationContext
        val version = tag.removePrefix("v")
        Thread({
            try {
                var versionCode = 0L
                val file = ReleaseAssetDownloader(ReleaseUpdates.http).downloadWithFallback(
                    asset, { ReleaseUpdates.catalog.assetForTag(asset.source.other, tag, handle.cancellation) },
                    ApkInstaller.updateDirectory(app), "AdsBanner-$version.apk", handle.cancellation, onProgress
                ) { part ->
                    versionCode = validatePackage(app, part, version)
                }
                if (!handle.cancelled) onComplete(file, versionCode)
            } catch (error: Exception) {
                if (!handle.cancelled) {
                    Log.w("AdsBanner", "更新下载失败: ${error.javaClass.simpleName}")
                    onError(ReleaseHttp.reason(error))
                }
            }
        }, "AdsBanner-update").apply { isDaemon = true }.start()
        return handle
    }

    @Suppress("DEPRECATION")
    private fun validatePackage(context: Context, apk: File, version: String): Long {
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = manager.getPackageArchiveInfo(apk.absolutePath, flags)
        check(info != null && info.packageName == context.packageName && info.versionName == version &&
            PackageInfoCompat.getLongVersionCode(info) > BuildConfig.VERSION_CODE) { "安装包版本或包名不符" }
        check(BuildConfig.DEBUG.not() && info.applicationInfo?.let {
            it.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0
        } == true) { "只允许安装正式版更新包" }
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
