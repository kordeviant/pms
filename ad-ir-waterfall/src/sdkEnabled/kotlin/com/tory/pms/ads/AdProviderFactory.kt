package com.tory.pms.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.util.Log
import com.adivery.sdk.Adivery
import com.adivery.sdk.AdiveryListener
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig
import com.tory.pms.ads.api.WaterfallNetwork
import com.tory.pms.ads.api.WaterfallOrder
import com.tory.pms.ads.waterfall.BuildConfig
import ir.tapsell.plus.AdRequestCallback
import ir.tapsell.plus.AdShowListener
import ir.tapsell.plus.TapsellPlus
import ir.tapsell.plus.TapsellPlusInitListener
import ir.tapsell.plus.model.AdNetworkError
import ir.tapsell.plus.model.AdNetworks
import ir.tapsell.plus.model.TapsellPlusAdModel
import ir.tapsell.plus.model.TapsellPlusErrorModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * Single-APK Iran Waterfall Monetization:
 *   1. Adivery 4.10.0 (fast preload, lightweight)
 *   2. Tapsell Plus 2.3.3 (fallback when Adivery has no fill or times out)
 *   3. AdGateController triggers Tory House-Ad Sponsor Dialog if both fail (e.g. VPN on)
 */
class IranWaterfallAdProvider : AdProvider {
    override val id: String = "ir-waterfall"
    override val displayName: String = "Adivery ⇄ Tapsell Plus (A/B)"

    private val telemetryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var adiveryConfigured = false
    @Volatile private var tapsellInitialized = false

    override fun initialize(appContext: Any, config: AdRuntimeConfig) {
        val app = appContext as? Application ?: return
        val ctx: Context = app.applicationContext

        // 1. Configure Adivery once
        val adiveryAppId = BuildConfig.ADIVERY_APP_ID
        if (adiveryAppId.isNotBlank() && !adiveryConfigured) {
            Adivery.configure(app, adiveryAppId)
            adiveryConfigured = true
            Log.i(TAG, "Adivery configured")
        }
        if (adiveryConfigured) {
            val rew = config.adiveryRewardedPlacementId.ifBlank { BuildConfig.ADIVERY_REWARDED_PLACEMENT_ID }
            if (rew.isNotBlank()) Adivery.prepareRewardedAd(ctx, rew)
            val inter = BuildConfig.ADIVERY_INTERSTITIAL_PLACEMENT_ID
            if (inter.isNotBlank()) Adivery.prepareInterstitialAd(ctx, inter)
        }

        // 2. Initialize Tapsell Plus once
        val tapsellKey = BuildConfig.TAPSELL_APP_ID
        if (tapsellKey.isNotBlank() && !tapsellInitialized) {
            tapsellInitialized = true
            TapsellPlus.initialize(ctx, tapsellKey, object : TapsellPlusInitListener {
                override fun onInitializeSuccess(adNetworks: AdNetworks) {
                    Log.i(TAG, "TapsellPlus initialized network=${adNetworks.name}")
                }

                override fun onInitializeFailed(adNetworks: AdNetworks, adNetworkError: AdNetworkError) {
                    Log.w(TAG, "TapsellPlus init failed (${adNetworks.name}): ${adNetworkError.errorMessage}")
                }
            })
        }
    }

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        val activity = activityContext as? Activity ?: return AdResult.Unavailable("no_activity")
        val decision = WaterfallOrder.decide(config.adBucket, config.adiveryFirstPercent)
        val order = listOf(decision.primary, decision.secondary)
        Log.i(TAG, "Waterfall start group=${decision.groupName} bucket=${config.adBucket} pct=${config.adiveryFirstPercent}")

        var lastResult: AdResult = AdResult.Unavailable("waterfall_no_provider_ready")
        for ((idx, network) in order.withIndex()) {
            val t0 = System.currentTimeMillis()
            val res = when (network) {
                WaterfallNetwork.ADIVERY -> if (adiveryConfigured) tryAdivery(activity, preferredFormat, config) else continue
                WaterfallNetwork.TAPSELL_PLUS -> if (tapsellInitialized) tryTapsellPlus(activity, preferredFormat, config) else continue
            }
            val latencyMs = System.currentTimeMillis() - t0
            val filled = res is AdResult.RewardEarned || res is AdResult.Shown
            val outcome = outcomeLabel(res)
            Log.i(TAG, "Waterfall step=${idx + 1} group=${decision.groupName} net=${network.wireName} outcome=$outcome latencyMs=$latencyMs")
            reportTelemetry(config, decision.groupName, network.wireName, preferredFormat, outcome, latencyMs, idx == 0)

            if (filled) return res
            lastResult = res
        }
        return lastResult
    }

    private fun outcomeLabel(res: AdResult): String = when (res) {
        AdResult.RewardEarned -> "rewarded"
        AdResult.Shown -> "shown"
        is AdResult.SkippedTimeout -> res.reason
        is AdResult.Unavailable -> res.reason
    }

    /**
     * Anonymous aggregate A/B telemetry (HTTPS only, opt-in via remote adTelemetryUrl).
     * Sends ZERO SMS data, ZERO user identifiers, ZERO device IDs.
     */
    private fun reportTelemetry(
        config: AdRuntimeConfig,
        group: String,
        network: String,
        format: AdFormat,
        outcome: String,
        latencyMs: Long,
        isPrimary: Boolean
    ) {
        val urlStr = config.adTelemetryUrl.trim()
        if (!urlStr.startsWith("https://")) return
        telemetryScope.launch {
            runCatching {
                val payload = """{"group":"$group","network":"$network","primary":$isPrimary,"format":"${format.name.lowercase()}","outcome":"${outcome.take(40)}","latencyMs":$latencyMs}"""
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 2_000
                    readTimeout = 2_000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                try {
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    private suspend fun tryAdivery(
        activity: Activity,
        format: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        val placementId = when (format) {
            AdFormat.REWARDED -> config.adiveryRewardedPlacementId.ifBlank { BuildConfig.ADIVERY_REWARDED_PLACEMENT_ID }
            AdFormat.INTERSTITIAL -> BuildConfig.ADIVERY_INTERSTITIAL_PLACEMENT_ID
            AdFormat.NATIVE -> ""
        }
        if (placementId.isBlank()) return AdResult.Unavailable("adivery_missing_placement")

        if (format == AdFormat.REWARDED) Adivery.prepareRewardedAd(activity.applicationContext, placementId)
        else if (format == AdFormat.INTERSTITIAL) Adivery.prepareInterstitialAd(activity.applicationContext, placementId)

        val waitMs = config.timeoutMs.coerceAtLeast(3_000L)
        val deadline = System.currentTimeMillis() + waitMs
        while (!Adivery.isLoaded(placementId) && System.currentTimeMillis() < deadline) {
            delay(150L)
        }
        if (!Adivery.isLoaded(placementId)) {
            return AdResult.SkippedTimeout("adivery_load_timeout")
        }

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val listener = object : AdiveryListener() {
                    override fun onRewardedAdClosed(id: String, isRewarded: Boolean) {
                        Adivery.removePlacementListener(placementId)
                        Adivery.prepareRewardedAd(activity.applicationContext, placementId)
                        if (cont.isActive) {
                            cont.resume(if (isRewarded) AdResult.RewardEarned else AdResult.Unavailable("adivery_reward_incomplete"))
                        }
                    }

                    override fun onInterstitialAdClosed(id: String) {
                        Adivery.removePlacementListener(placementId)
                        Adivery.prepareInterstitialAd(activity.applicationContext, placementId)
                        if (cont.isActive) cont.resume(AdResult.Shown)
                    }

                    override fun log(id: String, message: String) {
                        Log.d(TAG, "Adivery [$id]: $message")
                    }
                }
                Adivery.addPlacementListener(placementId, listener)
                cont.invokeOnCancellation { Adivery.removePlacementListener(placementId) }
                Adivery.showAd(placementId)
            }
        }
    }

    private suspend fun tryTapsellPlus(
        activity: Activity,
        format: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        val zoneId = when (format) {
            AdFormat.REWARDED -> config.tapsellRewardedZoneId.ifBlank { BuildConfig.TAPSELL_REWARDED_ZONE_ID }
            AdFormat.INTERSTITIAL -> BuildConfig.TAPSELL_INTERSTITIAL_ZONE_ID
            AdFormat.NATIVE -> ""
        }
        if (zoneId.isBlank()) return AdResult.Unavailable("tapsell_missing_zone")

        val loadTimeoutMs = config.timeoutMs.coerceAtLeast(3_500L)
        val responseId = withTimeoutOrNull(loadTimeoutMs) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<String?> { cont ->
                    val cb = object : AdRequestCallback() {
                        override fun response(model: TapsellPlusAdModel) {
                            if (cont.isActive) cont.resume(model.responseId)
                        }

                        override fun error(message: String) {
                            Log.w(TAG, "TapsellPlus request error ($format): $message")
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    when (format) {
                        AdFormat.REWARDED -> TapsellPlus.requestRewardedVideoAd(activity, zoneId, cb)
                        AdFormat.INTERSTITIAL -> TapsellPlus.requestInterstitialAd(activity, zoneId, cb)
                        AdFormat.NATIVE -> if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } ?: return AdResult.SkippedTimeout("tapsell_load_timeout")

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                var earned = false
                val listener = object : AdShowListener() {
                    override fun onRewarded(model: TapsellPlusAdModel) {
                        earned = true
                    }

                    override fun onClosed(model: TapsellPlusAdModel) {
                        if (!cont.isActive) return
                        cont.resume(
                            when {
                                format == AdFormat.REWARDED && earned -> AdResult.RewardEarned
                                format == AdFormat.INTERSTITIAL -> AdResult.Shown
                                else -> AdResult.Unavailable("tapsell_reward_incomplete")
                            }
                        )
                    }

                    override fun onError(error: TapsellPlusErrorModel) {
                        Log.w(TAG, "TapsellPlus show error: $error")
                        if (cont.isActive) cont.resume(AdResult.Unavailable("tapsell_show_error"))
                    }
                }
                when (format) {
                    AdFormat.REWARDED -> TapsellPlus.showRewardedVideoAd(activity, responseId, listener)
                    AdFormat.INTERSTITIAL -> TapsellPlus.showInterstitialAd(activity, responseId, listener)
                    AdFormat.NATIVE -> if (cont.isActive) cont.resume(AdResult.Unavailable("unsupported_format"))
                }
            }
        }
    }

    companion object {
        private const val TAG = "PmsWaterfall"
    }
}

object AdProviderFactory {
    fun create(): AdProvider = IranWaterfallAdProvider()
}
