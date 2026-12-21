package com.tory.pms.update

import com.tory.pms.BuildConfig
import com.tory.pms.parser.MiniJson
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String
)

/**
 * Self-hosted update checker for irDirect (reads static apps.json from tory.ir).
 * Disabled cleanly on globalStore (BuildConfig.ALLOW_SELF_UPDATE == false).
 */
object AppUpdateChecker {

    @Suppress("UNCHECKED_CAST")
    fun checkForUpdate(manifestUrl: String = BuildConfig.UPDATE_MANIFEST_URL): UpdateInfo? {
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

        return runCatching {
            val root = MiniJson.parseObject(json)
            val apps = root["apps"] as? List<Map<String, Any?>> ?: return@runCatching null
            val entry = apps.firstOrNull {
                it["id"] == BuildConfig.APPLICATION_ID && it["channel"] == BuildConfig.FLAVOR
            } ?: return@runCatching null
            val remoteCode = (entry["versionCode"] as? Number)?.toInt() ?: return@runCatching null
            if (remoteCode <= BuildConfig.VERSION_CODE) return@runCatching null
            UpdateInfo(
                versionCode = remoteCode,
                versionName = (entry["versionName"] as? String).orEmpty(),
                apkUrl = (entry["apkUrl"] as? String).orEmpty(),
                sha256 = (entry["sha256"] as? String).orEmpty(),
                changelog = (entry["changelog"] as? String).orEmpty()
            )
        }.getOrNull()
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
