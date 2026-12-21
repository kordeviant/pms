package com.tory.pms.ads.api

import kotlinx.coroutines.withTimeoutOrNull

/**
 * Policy-safe ad gate:
 * - Never blocks the user's own SMS discount code behind a failed or slow ad (timeout fallback).
 * - Enforces frequency capping between ad impressions.
 * - Falls back cleanly from REWARDED -> INTERSTITIAL -> House Ad / passthrough.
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

        val result = withTimeoutOrNull(config.timeoutMs) {
            val first = provider.show(activityContext, preferredFormat, config)
            if (first is AdResult.Unavailable && preferredFormat == AdFormat.REWARDED) {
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
}
