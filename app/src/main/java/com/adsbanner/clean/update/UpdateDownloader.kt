package com.adsbanner.clean.update

import android.content.Context
import android.util.Log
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
                check(!BuildConfig.DEBUG) { "调试版不支持应用内更新" }
                var versionCode = 0L
                val file = ReleaseAssetDownloader(ReleaseUpdates.http).downloadWithFallback(
                    asset, { ReleaseUpdates.catalog.assetForTag(asset.source.other, tag, handle.cancellation) },
                    ApkInstaller.updateDirectory(app), "AdsBanner-$version.apk", handle.cancellation, onProgress
                ) { part ->
                    versionCode = ApkInstaller.validatePackage(app, part, version)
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

}
