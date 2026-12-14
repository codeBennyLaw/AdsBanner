package com.adsbanner.clean.update

import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal enum class ReleaseSource(val api: String, val website: String) {
    GITHUB("https://api.github.com/repos/codeBennyLaw/AdsBanner", "https://github.com/codeBennyLaw/AdsBanner"),
    GITEE("https://gitee.com/api/v5/repos/BennyLaw/AdsBanner", "https://gitee.com/BennyLaw/AdsBanner");

    val other get() = if (this == GITEE) GITHUB else GITEE
}

internal class ReleaseCatalog(private val http: ReleaseHttp) {
    sealed interface Result {
        data class New(val tag: String, val notes: String, val asset: ReleaseAsset) : Result {
            val version get() = tag.removePrefix("v")
        }
        data object Current : Result
        data class Failed(val reason: String) : Result
    }

    private data class Cached(val body: JSONObject, val etag: String?)
    private val latest = ConcurrentHashMap<ReleaseSource, Cached>()

    fun check(currentVersion: String, preferred: ReleaseSource): Result {
        val cancellation = ReleaseHttp.Cancellation()
        var sawCurrent = false
        var olderSources = 0
        var failure: Exception? = null
        var unavailableUpdate: Exception? = null
        for (source in listOf(preferred, preferred.other)) {
            cancellation.check()
            try {
                val cached = latest[source]
                val response = http.text("${source.api}/releases/latest", cached?.etag, retry = false, timeoutMillis = 5_000)
                val body = if (response.notModified) checkNotNull(cached).body else JSONObject(checkNotNull(response.body))
                val tag = stableTag(body)
                latest[source] = Cached(body, response.etag ?: cached?.etag.takeIf { response.notModified })
                val comparison = compareVersions(tag, currentVersion)
                if (comparison > 0) {
                    try {
                        return Result.New(tag, body.optString("body"), asset(source, tag, body))
                    } catch (error: Exception) {
                        if (unavailableUpdate == null) unavailableUpdate = error
                    }
                } else if (comparison == 0) {
                    sawCurrent = true
                } else {
                    // A mirror can lag even when it answers successfully.
                    olderSources++
                }
            } catch (error: Exception) {
                cancellation.check()
                if (failure == null || (failure is ReleaseHttp.Failure && failure.status == 404)) failure = error
            }
        }
        unavailableUpdate?.let { return Result.Failed(ReleaseHttp.reason(it)) }
        return if (sawCurrent || olderSources == ReleaseSource.entries.size) Result.Current
        else Result.Failed(ReleaseHttp.reason(checkNotNull(failure)))
    }

    fun assetForTag(source: ReleaseSource, tag: String, cancellation: ReleaseHttp.Cancellation): ReleaseAsset {
        require(TAG.matches(tag)) { "更新标签无效" }
        val response = http.text("${source.api}/releases/tags/$tag", cancellation = cancellation,
            retry = false, timeoutMillis = 5_000)
        val body = JSONObject(checkNotNull(response.body))
        if (stableTag(body) != tag) throw IOException("备用来源的安装包版本不符")
        return asset(source, tag, body)
    }

    private fun stableTag(body: JSONObject): String =
        body.optString("tag_name").takeIf {
            TAG.matches(it) && !body.optBoolean("draft") && !body.optBoolean("prerelease")
        } ?: throw IOException("未取得有效的正式版本信息")

    private fun asset(source: ReleaseSource, tag: String, body: JSONObject): ReleaseAsset {
        val filename = "AdsBanner-release-v-${tag.removePrefix("v").replace('.', '-')}.apk"
        val assets = body.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val file = assets.optJSONObject(i) ?: continue
                if (file.optString("name") != filename || file.isNull("browser_download_url") ||
                    file.optString("browser_download_url").isBlank()) continue
                val url = "${source.website}/releases/download/$tag/$filename"
                val digest = if (file.isNull("digest")) "" else file.optString("digest").removePrefix("sha256:")
                return ReleaseAsset(file.optLong("id"), file.optLong("size"), digest, url, source)
            }
        }
        throw IOException("该版本没有提供安装包")
    }

    companion object {
        private val TAG = Regex("v?[0-9]+(?:\\.[0-9]+){0,3}")

        private fun compareVersions(remote: String, local: String): Int {
            val remoteParts = parts(remote)
            val localParts = parts(local)
            for (i in 0 until maxOf(remoteParts.size, localParts.size)) {
                val a = remoteParts.getOrElse(i) { 0 }
                val b = localParts.getOrElse(i) { 0 }
                if (a != b) return a.compareTo(b)
            }
            return 0
        }

        private fun parts(tag: String) = tag.trim().removePrefix("v").split('.').map {
            it.toIntOrNull() ?: throw IOException("更新版本号无效")
        }
    }
}
