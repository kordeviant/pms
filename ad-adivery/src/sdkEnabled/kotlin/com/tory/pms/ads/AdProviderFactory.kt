package com.tory.pms.ads

import android.app.Activity
import android.app.Application
import android.util.Log
import com.adivery.sdk.Adivery
import com.adivery.sdk.AdiveryListener
import com.tory.pms.ads.adivery.BuildConfig
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Real Adivery 4.10.0 adapter (compiled only when -PenableAdiverySdk=true).
 * Preloads rewarded/interstitial placements immediately so tapping "Reveal & Copy" plays instantly.
 */
class AdiveryAdProvider : AdProvider {
    override val id: String = "adivery"
    override val displayName: String = "Adivery"

    @Volatile private var configured = false

    override fun initialize(appContext: Any, config: AdRuntimeConfig) {
        val app = appContext as? Application ?: return
        val appId = BuildConfig.ADIVERY_APP_ID
        if (appId.isBlank()) {
            Log.w(TAG, "ADIVERY_APP_ID is empty — skipping Adivery configure")
            return
        }
        if (!configured) {
            Adivery.configure(app, appId)
            configured = true
        }

        val rew = config.rewardedUnitId.ifBlank { BuildConfig.ADIVERY_REWARDED_PLACEMENT_ID }
        if (rew.isNotBlank()) Adivery.prepareRewardedAd(app, rew)
        val inter = config.interstitialUnitId.ifBlank { BuildConfig.ADIVERY_INTERSTITIAL_PLACEMENT_ID }
        if (inter.isNotBlank()) Adivery.prepareInterstitialAd(app, inter)
        Log.i(TAG, "Adivery configured & preloading placements")
    }

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        val activity = activityContext as? Activity ?: return AdResult.Unavailable("no_activity")
        if (!configured) return AdResult.Unavailable("adivery_not_configured")

        val placementId = when (preferredFormat) {
            AdFormat.REWARDED -> config.rewardedUnitId.ifBlank { BuildConfig.ADIVERY_REWARDED_PLACEMENT_ID }
            AdFormat.INTERSTITIAL -> config.interstitialUnitId.ifBlank { BuildConfig.ADIVERY_INTERSTITIAL_PLACEMENT_ID }
            AdFormat.NATIVE -> config.nativeUnitId
        }
        if (placementId.isBlank()) return AdResult.Unavailable("missing_placement_id")

        if (preferredFormat == AdFormat.REWARDED) Adivery.prepareRewardedAd(activity.applicationContext, placementId)
        else if (preferredFormat == AdFormat.INTERSTITIAL) Adivery.prepareInterstitialAd(activity.applicationContext, placementId)

        // Phase 1: wait briefly for ad readiness (strict timeout -> House Ad fallback on VPN/no-fill)
        val waitMs = config.timeoutMs.coerceAtLeast(3_500L)
        val deadline = System.currentTimeMillis() + waitMs
        while (!Adivery.isLoaded(placementId) && System.currentTimeMillis() < deadline) {
            delay(150L)
        }
        if (!Adivery.isLoaded(placementId)) {
            Log.w(TAG, "Adivery placement not loaded within ${waitMs}ms")
            return AdResult.SkippedTimeout("adivery_load_timeout")
        }

        // Phase 2: show full-screen ad cleanly without cutting it off mid-playback
        return withContext(Dispatchers.Main) {
            showLoadedPlacement(activity, placementId)
        }
    }

    private suspend fun showLoadedPlacement(
        activity: Activity,
        placementId: String
    ): AdResult = suspendCancellableCoroutine { cont ->
        val listener = object : AdiveryListener() {
            override fun onRewardedAdClosed(id: String, isRewarded: Boolean) {
                Adivery.removePlacementListener(placementId)
                Adivery.prepareRewardedAd(activity.applicationContext, placementId)
                if (cont.isActive) {
                    cont.resume(if (isRewarded) AdResult.RewardEarned else AdResult.Unavailable("reward_not_completed"))
                }
            }

            override fun onInterstitialAdClosed(id: String) {
                Adivery.removePlacementListener(placementId)
                Adivery.prepareInterstitialAd(activity.applicationContext, placementId)
                if (cont.isActive) cont.resume(AdResult.Shown)
            }

            override fun log(id: String, message: String) {
                Log.d(TAG, "[$id] $message")
            }
        }
        Adivery.addPlacementListener(placementId, listener)
        cont.invokeOnCancellation { Adivery.removePlacementListener(placementId) }
        Adivery.showAd(placementId)
    }

    companion object {
        private const val TAG = "PmsAdivery"
    }
}

object AdProviderFactory {
    fun create(): AdProvider = AdiveryAdProvider()
}
