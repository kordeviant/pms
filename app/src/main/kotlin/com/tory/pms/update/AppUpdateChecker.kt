package com.tory.pms.update

import com.tory.pms.BuildConfig
import com.tory.pms.parser.MiniJson
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String,
    val minSupportedVersionCode: Int = 1,
    val forceUpdate: Boolean = false
)

/**
 * Self-hosted update checker for irDirect (reads static apps.json from tory.ir).
 * Disabled cleanly on globalStore (BuildConfig.ALLOW_SELF_UPDATE == false).
 */
object AppUpdateChecker {

    @Suppress("UNCHECKED_CAST")
    fun checkForUpdate(
        manifestUrl: String = BuildConfig.UPDATE_MANIFEST_URL,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateInfo? {
        if (!BuildConfig.ALLOW_SELF_UPDATE || manifestUrl.isBlank()) return null
        val json = runCatching {
            val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            try {
                if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return null

        return parseManifest(json, currentVersionCode)
    }

    @Suppress("UNCHECKED_CAST")
    fun parseManifest(
        json: String,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        appId: String = BuildConfig.APPLICATION_ID,
        channel: String = BuildConfig.FLAVOR
    ): UpdateInfo? = runCatching {
        val root = MiniJson.parseObject(json)
        val apps = root["apps"] as? List<Map<String, Any?>> ?: return@runCatching null
        val entry = apps.firstOrNull {
            it["id"] == appId && it["channel"] == channel
        } ?: return@runCatching null
        val remoteCode = (entry["versionCode"] as? Number)?.toInt() ?: return@runCatching null
        if (remoteCode <= currentVersionCode) return@runCatching null
        val apkUrl = (entry["apkUrl"] as? String).orEmpty().trim()
        if (!apkUrl.startsWith("https://")) return@runCatching null
        val minSupported = (entry["minSupportedVersionCode"] as? Number)?.toInt() ?: 1
        UpdateInfo(
            versionCode = remoteCode,
            versionName = (entry["versionName"] as? String).orEmpty(),
            apkUrl = apkUrl,
            sha256 = (entry["sha256"] as? String).orEmpty().trim(),
            changelog = (entry["changelog"] as? String).orEmpty(),
            minSupportedVersionCode = minSupported,
            forceUpdate = currentVersionCode < minSupported
        )
    }.getOrNull()

    /** Downloads an HTTPS APK to [destFile] atomically via a `.part` temp file. */
    fun downloadApk(
        apkUrl: String,
        destFile: File,
        onProgress: (percent: Int) -> Unit = {}
    ): Boolean {
        if (!apkUrl.startsWith("https://")) return false
        destFile.parentFile?.mkdirs()
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        return runCatching {
            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching false
                val totalBytes = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (destFile.exists()) destFile.delete()
                tempFile.renameTo(destFile)
            } finally {
                conn.disconnect()
            }
        }.getOrElse {
            tempFile.delete()
            false
        }
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        if (expectedHex.isBlank() || !file.exists()) return false
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val actual = md.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedHex.trim(), ignoreCase = true)
    }
}
