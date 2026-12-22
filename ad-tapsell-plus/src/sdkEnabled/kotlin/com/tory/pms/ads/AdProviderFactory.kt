package com.tory.pms.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.util.Log
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig
import com.tory.pms.ads.tapsellplus.BuildConfig
import ir.tapsell.plus.AdRequestCallback
import ir.tapsell.plus.AdShowListener
import ir.tapsell.plus.TapsellPlus
import ir.tapsell.plus.TapsellPlusInitListener
import ir.tapsell.plus.model.AdNetworkError
import ir.tapsell.plus.model.AdNetworks
import ir.tapsell.plus.model.TapsellPlusAdModel
import ir.tapsell.plus.model.TapsellPlusErrorModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Real Tapsell Plus 2.3.3 adapter (compiled only when -PenableTapsellSdk=true).
 * Uses TAPSELL_APP_ID (70-char AppKey) + TAPSELL_REWARDED_ZONE_ID (24-hex Zone ID)
 * injected from untracked ad-secrets.properties or CI environment variables.
 */
class TapsellPlusAdProvider : AdProvider {
    override val id: String = "tapsell-plus"
    override val displayName: String = "Tapsell Plus"

    @Volatile private var initialized = false
    @Volatile private var cachedResponseId: String? = null
    @Volatile private var cachedZoneId: String? = null

    override fun initialize(appContext: Any, config: AdRuntimeConfig) {
        val ctx = (appContext as? Application) ?: (appContext as? Context)?.applicationContext ?: return
        val appKey = BuildConfig.TAPSELL_APP_ID
        if (appKey.isBlank()) {
            Log.w(TAG, "TAPSELL_APP_ID is empty — skipping TapsellPlus init")
            return
        }
        if (initialized) return
        TapsellPlus.initialize(ctx, appKey, object : TapsellPlusInitListener {
            override fun onInitializeSuccess(adNetworks: AdNetworks) {
                initialized = true
                Log.i(TAG, "Initialized TapsellPlus network=${adNetworks.name}")
            }

            override fun onInitializeFailed(adNetworks: AdNetworks, adNetworkError: AdNetworkError) {
                Log.w(TAG, "Init failed network=${adNetworks.name}: ${adNetworkError.errorMessage}")
            }
        })
        initialized = true
    }

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        val activity = activityContext as? Activity ?: return AdResult.Unavailable("no_activity")
        if (!initialized) return AdResult.Unavailable("tapsell_not_initialized")

        val zoneId = when (preferredFormat) {
            AdFormat.REWARDED -> config.rewardedUnitId.ifBlank { BuildConfig.TAPSELL_REWARDED_ZONE_ID }
            AdFormat.INTERSTITIAL -> config.interstitialUnitId.ifBlank { BuildConfig.TAPSELL_INTERSTITIAL_ZONE_ID }
            AdFormat.NATIVE -> config.nativeUnitId
        }
        if (zoneId.isBlank()) return AdResult.Unavailable("missing_zone_id")

        // Phase 1: load ad with strict timeout (prevents blocking user on VPN / no-fill)
        val loadTimeoutMs = config.timeoutMs.coerceAtLeast(4_000L)
        val responseId = if (cachedZoneId == zoneId && !cachedResponseId.isNullOrBlank()) {
            cachedResponseId.also { cachedResponseId = null }
        } else {
            withTimeoutOrNull(loadTimeoutMs) {
                requestAd(activity, zoneId, preferredFormat)
            }
        } ?: return AdResult.SkippedTimeout("tapsell_load_timeout")

        // Phase 2: show full-screen video (no short load timeout while user watches!)
        return withContext(Dispatchers.Main) {
            showLoadedAd(activity, responseId, preferredFormat)
        }
    }

    private suspend fun requestAd(activity: Activity, zoneId: String, format: AdFormat): String? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val callback = object : AdRequestCallback() {
                    override fun response(model: TapsellPlusAdModel) {
                        if (cont.isActive) cont.resume(model.responseId)
                    }

                    override fun error(message: String) {
                        Log.w(TAG, "requestAd failed ($format): $message")
                        if (cont.isActive) cont.resume(null)
                    }
                }
                when (format) {
                    AdFormat.REWARDED -> TapsellPlus.requestRewardedVideoAd(activity, zoneId, callback)
                    AdFormat.INTERSTITIAL -> TapsellPlus.requestInterstitialAd(activity, zoneId, callback)
                    AdFormat.NATIVE -> if (cont.isActive) cont.resume(null)
                }
            }
        }

    private suspend fun showLoadedAd(activity: Activity, responseId: String, format: AdFormat): AdResult =
        suspendCancellableCoroutine { cont ->
            var earned = false
            val listener = object : AdShowListener() {
                override fun onRewarded(model: TapsellPlusAdModel) {
                    earned = true
                }

                override fun onClosed(model: TapsellPlusAdModel) {
                    if (!cont.isActive) return
                    val result = when {
                        format == AdFormat.REWARDED && earned -> AdResult.RewardEarned
                        format == AdFormat.INTERSTITIAL -> AdResult.Shown
                        else -> AdResult.Unavailable("reward_not_completed")
                    }
                    cont.resume(result)
                }

                override fun onError(error: TapsellPlusErrorModel) {
                    Log.w(TAG, "showAd error: $error")
                    if (cont.isActive) cont.resume(AdResult.Unavailable("tapsell_show_error"))
                }
            }
            when (format) {
                AdFormat.REWARDED -> TapsellPlus.showRewardedVideoAd(activity, responseId, listener)
                AdFormat.INTERSTITIAL -> TapsellPlus.showInterstitialAd(activity, responseId, listener)
                AdFormat.NATIVE -> if (cont.isActive) cont.resume(AdResult.Unavailable("unsupported_format"))
            }
        }

    companion object {
        private const val TAG = "PmsTapsellPlus"
    }
}

object AdProviderFactory {
    fun create(): AdProvider = TapsellPlusAdProvider()
}
