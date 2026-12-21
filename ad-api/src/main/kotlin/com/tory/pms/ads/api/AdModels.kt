package com.tory.pms.ads.api

enum class AdFormat {
    REWARDED,
    INTERSTITIAL,
    NATIVE
}

sealed interface AdResult {
    data object RewardEarned : AdResult
    data object Shown : AdResult
    data class SkippedTimeout(val reason: String) : AdResult
    data class Unavailable(val reason: String) : AdResult
}

data class AdRuntimeConfig(
    val showAds: Boolean = true,
    val timeoutMs: Long = 2_500L,
    val minIntervalBetweenAdsSeconds: Long = 0L,
    val rewardedUnitId: String = "",
    val interstitialUnitId: String = "",
    val nativeUnitId: String = "",
    val houseAdEnabled: Boolean = true,
    val houseAdTitle: String = "Tory Super App",
    val houseAdSubtitle: String = "More privacy-first tools at tory.ir",
    val houseAdUrl: String = "https://tory.ir",
    val houseAdCountdownSeconds: Int = 2
)

/**
 * Isolated monetization contract implemented by :ad-noop, :ad-tapsell-plus, :ad-adivery, and :ad-admob.
 * Host context is passed as Any to keep :ad-api pure Kotlin JVM (zero Android coupling).
 */
interface AdProvider {
    val id: String
    val displayName: String

    fun initialize(appContext: Any, config: AdRuntimeConfig)
    suspend fun show(activityContext: Any, preferredFormat: AdFormat, config: AdRuntimeConfig): AdResult
}
