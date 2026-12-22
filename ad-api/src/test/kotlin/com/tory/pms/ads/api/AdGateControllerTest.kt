package com.tory.pms.ads.api

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdGateControllerTest {

    @Test
    fun fallsBackToHouseAdOnTimeout() = runBlocking {
        var houseAdShown = false
        val slowProvider = object : AdProvider {
            override val id = "slow"
            override val displayName = "Slow"
            override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit
            override suspend fun show(activityContext: Any, preferredFormat: AdFormat, config: AdRuntimeConfig): AdResult {
                delay(1_000)
                return AdResult.RewardEarned
            }
        }
        val gate = AdGateController(slowProvider)
        val result = gate.requestGate(
            activityContext = Unit,
            config = AdRuntimeConfig(showAds = true, timeoutMs = 100L, houseAdEnabled = true),
            onHouseAdFallback = { houseAdShown = true }
        )
        assertTrue(result is AdResult.SkippedTimeout)
        assertTrue(houseAdShown)
    }

    @Test
    fun enforcesFrequencyCap() = runBlocking {
        var now = 100_000L
        var calls = 0
        val provider = object : AdProvider {
            override val id = "ok"
            override val displayName = "OK"
            override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit
            override suspend fun show(activityContext: Any, preferredFormat: AdFormat, config: AdRuntimeConfig): AdResult {
                calls++
                return AdResult.RewardEarned
            }
        }
        val gate = AdGateController(provider, clockMs = { now })
        val cfg = AdRuntimeConfig(showAds = true, minIntervalBetweenAdsSeconds = 90L)

        assertEquals(AdResult.RewardEarned, gate.requestGate(Unit, cfg))
        now += 30_000L
        val second = gate.requestGate(Unit, cfg)
        assertEquals(AdResult.Unavailable("frequency_capped"), second)
        assertEquals(1, calls)

        now += 70_000L
        assertEquals(AdResult.RewardEarned, gate.requestGate(Unit, cfg))
        assertEquals(2, calls)
    }

    @Test
    fun fallsBackFromRewardedToInterstitial() = runBlocking {
        val requested = mutableListOf<AdFormat>()
        val provider = object : AdProvider {
            override val id = "fallback"
            override val displayName = "Fallback"
            override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit
            override suspend fun show(activityContext: Any, preferredFormat: AdFormat, config: AdRuntimeConfig): AdResult {
                requested.add(preferredFormat)
                return if (preferredFormat == AdFormat.REWARDED) {
                    AdResult.Unavailable("no_rewarded_fill")
                } else {
                    AdResult.Shown
                }
            }
        }
        val gate = AdGateController(provider)
        val res = gate.requestGate(
            Unit,
            AdRuntimeConfig(showAds = true, interstitialUnitId = "test_interstitial"),
            AdFormat.REWARDED
        )
        assertEquals(AdResult.Shown, res)
        assertEquals(listOf(AdFormat.REWARDED, AdFormat.INTERSTITIAL), requested)
    }
}
