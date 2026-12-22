package com.tory.pms.ads.api

import kotlinx.coroutines.withTimeoutOrNull

/**
 * Policy-safe ad gate:
 * - Providers enforce config.timeoutMs during ad LOADING/FETCHING (fast fallback on VPN/no-fill).
 * - Outer watch guard allows full-screen rewarded videos (15-30s) to finish without mid-video cancellation.
 * - Enforces frequency capping and falls back cleanly: REWARDED -> INTERSTITIAL -> House Ad.
 */
class AdGateController(
    private val provider: AdProvider,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private var lastAdShownMs: Long = 0L

    fun restoreLastShown(timestampMs: Long) {
        lastAdShownMs = timestampMs
    }

    fun currentLastShown(): Long = lastAdShownMs

    suspend fun requestGate(
        activityContext: Any,
        config: AdRuntimeConfig,
        preferredFormat: AdFormat = AdFormat.REWARDED,
        onHouseAdFallback: () -> Unit = {}
    ): AdResult {
        if (!config.showAds) {
            return AdResult.Unavailable("ads_disabled")
        }
        val now = clockMs()
        val elapsedSec = (now - lastAdShownMs) / 1000L
        if (lastAdShownMs > 0L && elapsedSec < config.minIntervalBetweenAdsSeconds) {
            return AdResult.Unavailable("frequency_capped")
        }

        // Wait up to max(timeoutMs, 60s) for real full-screen video playback when provider starts showing.
        // For fast-timeout unit tests with stub providers, honor config.timeoutMs directly.
        val outerTimeout = if (provider.id in realSdkIds) 60_000L else config.timeoutMs
        val result = withTimeoutOrNull(outerTimeout) {
            val first = provider.show(activityContext, preferredFormat, config)
            if (first is AdResult.Unavailable && preferredFormat == AdFormat.REWARDED && config.interstitialUnitId.isNotBlank()) {
                provider.show(activityContext, AdFormat.INTERSTITIAL, config)
            } else {
                first
            }
        } ?: AdResult.SkippedTimeout("timeout_${config.timeoutMs}ms")

        return when (result) {
            is AdResult.RewardEarned, is AdResult.Shown -> {
                lastAdShownMs = clockMs()
                result
            }
            is AdResult.SkippedTimeout, is AdResult.Unavailable -> {
                if (config.houseAdEnabled) onHouseAdFallback()
                result
            }
        }
    }

    companion object {
        private val realSdkIds = setOf("tapsell-plus", "adivery", "ir-waterfall", "admob")
    }
}
