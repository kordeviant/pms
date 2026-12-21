package com.tory.pms.config

import com.tory.pms.ads.api.AdRuntimeConfig
import com.tory.pms.parser.MiniJson
import com.tory.pms.storage.AppPreferences
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches read-only remote ad configuration JSON (showAds kill-switch, unit IDs, timeouts, house-ad).
 * Zero SMS or user data is ever sent in this request.
 */
object RemoteAdConfigLoader {

    fun loadCached(prefs: AppPreferences): AdRuntimeConfig {
        val cached = prefs.cachedAdConfigJson ?: return AdRuntimeConfig()
        return parseOrDefault(cached)
    }

    fun fetchAndCache(urlStr: String, prefs: AppPreferences): AdRuntimeConfig {
        if (urlStr.isBlank()) return loadCached(prefs)
        val json = runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 3_000
                useCaches = true
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        return if (!json.isNullOrBlank()) {
            val parsed = parseOrDefault(json)
            prefs.cachedAdConfigJson = json
            parsed
        } else {
            loadCached(prefs)
        }
    }

    fun parseOrDefault(json: String): AdRuntimeConfig = runCatching {
        val obj = MiniJson.parseObject(json)
        AdRuntimeConfig(
            showAds = (obj["showAds"] as? Boolean) ?: true,
            timeoutMs = (obj["timeoutMs"] as? Number)?.toLong()?.coerceIn(500L, 10_000L) ?: 2_500L,
            minIntervalBetweenAdsSeconds = (obj["minIntervalBetweenAdsSeconds"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            rewardedUnitId = (obj["rewardedUnitId"] as? String).orEmpty(),
            interstitialUnitId = (obj["interstitialUnitId"] as? String).orEmpty(),
            nativeUnitId = (obj["nativeUnitId"] as? String).orEmpty(),
            houseAdEnabled = (obj["houseAdEnabled"] as? Boolean) ?: true,
            houseAdTitle = (obj["houseAdTitle"] as? String).takeUnless { it.isNullOrBlank() } ?: "Tory Super App",
            houseAdSubtitle = (obj["houseAdSubtitle"] as? String).takeUnless { it.isNullOrBlank() } ?: "More privacy-first tools at tory.ir",
            houseAdUrl = (obj["houseAdUrl"] as? String).takeUnless { it.isNullOrBlank() } ?: "https://tory.ir",
            houseAdCountdownSeconds = (obj["houseAdCountdownSeconds"] as? Number)?.toInt()?.coerceIn(0, 5) ?: 2
        )
    }.getOrDefault(AdRuntimeConfig())
}
