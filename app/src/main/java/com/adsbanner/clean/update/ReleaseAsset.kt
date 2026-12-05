package com.adsbanner.clean.update

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal data class ReleaseAsset(
    val id: Long,
    val size: Long,
    val sha256: String,
    val browserUrl: String,
    val source: ReleaseSource = ReleaseSource.GITHUB
) {
    init {
        val hasDigest = sha256.matches(SHA256)
        require(size in 0..MAX_SIZE && (sha256.isEmpty() || hasDigest) &&
            (source != ReleaseSource.GITHUB || (id > 0 && size > 0 && hasDigest))) { "安装包信息不完整" }
    }
    val apiUrl get() = "${source.api}/releases/assets/$id"
    companion object {
        const val MAX_SIZE = 100L * 1024 * 1024
        private val SHA256 = Regex("[a-fA-F0-9]{64}")
    }
}

/** Keep a partial download within its source and verify it before replacing the saved APK. */
internal class ReleaseAssetDownloader(private val http: ReleaseHttp, private val pause: (Long) -> Unit = Thread::sleep) {
    private class StorageFailure(message: String, cause: IOException? = null) : IOException(message, cause)

    fun downloadWithFallback(asset: ReleaseAsset, fallback: () -> ReleaseAsset, directory: File, fileName: String,
        cancellation: ReleaseHttp.Cancellation, progress: (Int) -> Unit, validate: (File) -> Unit): File {
        try {
            return download(asset, directory, fileName, cancellation, progress, validate)
        } catch (primary: Exception) {
            cancellation.check()
            if (primary is StorageFailure) throw primary
            try {
                val alternate = fallback()
                progress(0)
                return download(alternate, directory, fileName, cancellation, progress, validate)
            } catch (secondary: Exception) {
                cancellation.check()
                if (secondary is ReleaseHttp.Failure && secondary.status == 404) throw primary
                secondary.addSuppressed(primary)
                throw secondary
            }
        }
    }

    fun download(asset: ReleaseAsset, directory: File, fileName: String, cancellation: ReleaseHttp.Cancellation,
        progress: (Int) -> Unit, validate: (File) -> Unit): File {
        require(fileName == File(fileName).name && fileName.endsWith(".apk")) { "安装包文件名无效" }
        if (!directory.isDirectory && !directory.mkdirs()) throw StorageFailure("无法创建下载目录")
        val target = File(directory, fileName)
        val part = try {
            File.createTempFile("release-", ".part.apk", directory)
        } catch (error: IOException) {
            throw StorageFailure("无法创建下载文件", error)
        }
        var lastPercent = -1
        fun report(value: Int) {
            if (lastPercent != value) { lastPercent = value; progress(value) }
        }
        try {
            transfer(asset, part, cancellation) { received, total ->
                if (received == 0L) report(0)
                else if (total > 0) report((received * 100 / total).toInt().coerceAtMost(99))
            }
            cancellation.check()
            if (asset.sha256.isNotEmpty()) verifyDigest(part, asset.sha256, cancellation)
            validate(part)
            cancellation.check()
            try {
                Files.move(part.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (error: IOException) {
                throw StorageFailure("保存安装包失败", error)
            }
            report(100)
            return target
        } finally { part.delete() }
    }

    private fun transfer(asset: ReleaseAsset, part: File, cancellation: ReleaseHttp.Cancellation,
        progress: (Long, Long) -> Unit) {
        if (asset.source == ReleaseSource.GITEE) {
            try {
                receive(asset, asset.browserUrl, part, cancellation, progress)
            } catch (error: IOException) {
                cancellation.check()
                if (!ReleaseHttp.retryable(error)) throw error
                // The mirror may omit the APK size, so retry with a fresh transfer.
                RandomAccessFile(part, "rw").use { it.setLength(0L) }
                progress(0, asset.size)
                pause(250L)
                receive(asset, asset.browserUrl, part, cancellation, progress)
            }
            return
        }
        var attempt = 0
        while (true) {
            cancellation.check()
            val address = if (attempt < 2 || asset.browserUrl.isBlank()) asset.apiUrl else asset.browserUrl
            try {
                receive(asset, address, part, cancellation, progress)
                if (part.length() != asset.size) throw EOFException("安装包未下载完整")
                return
            } catch (error: IOException) {
                cancellation.check()
                // A final read can fail after all bytes arrive. The digest still has to match.
                if (part.length() == asset.size) return
                val denied = error is ReleaseHttp.Failure && error.status in setOf(401, 403, 404, 429)
                if (attempt >= 2 || (!denied && !ReleaseHttp.retryable(error))) throw error
                attempt = if (denied) 2 else attempt + 1
                pause(250L * attempt)
            }
        }
    }

    private fun verifyDigest(part: File, expected: String, cancellation: ReleaseHttp.Cancellation) {
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                cancellation.check()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        check(actual.equals(expected, true)) { "安装包校验失败，请重新下载" }
    }

    private fun receive(asset: ReleaseAsset, address: String, part: File, cancellation: ReleaseHttp.Cancellation,
        progress: (Long, Long) -> Unit) {
        val offset = part.length()
        val connection = http.open(address, ReleaseHttp.BINARY,
            if (offset > 0) mapOf("Range" to "bytes=$offset-") else emptyMap(), cancellation)
        try {
            val start = if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) {
                val range = RANGE.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?: throw IOException("下载续传信息无效")
                val first = range.groupValues[1].toLongOrNull()
                val last = range.groupValues[2].toLongOrNull()
                val total = range.groupValues[3].toLongOrNull()
                if (first != offset || last == null || last < offset || last >= asset.size || total != asset.size)
                    throw IOException("下载续传位置不匹配")
                offset
            } else {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("下载响应无效")
                0L // Servers which ignore Range must restart, never append a second copy.
            }
            val length = connection.contentLengthLong
            val limit = asset.size.takeIf { it > 0 } ?: ReleaseAsset.MAX_SIZE
            if (length > limit - start) throw IOException("安装包大小不符")
            val total = asset.size.takeIf { it > 0 } ?: (if (length >= 0) start + length else 0L)
            connection.inputStream.use { input ->
                RandomAccessFile(part, "rw").use { output ->
                    output.setLength(start)
                    output.seek(start)
                    var received = start
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        cancellation.check()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        if (received > limit) throw IOException("安装包大小不符")
                        output.write(buffer, 0, count)
                        progress(received, total)
                    }
                    if (received == 0L || (length >= 0 && received - start != length) ||
                        (total > 0 && received != total)) throw EOFException("安装包未下载完整")
                }
            }
        } finally {
            cancellation.detach(connection)
            connection.disconnect()
        }
    }
    companion object { private val RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)") }
}
