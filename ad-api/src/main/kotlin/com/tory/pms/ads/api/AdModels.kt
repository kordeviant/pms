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
    val adiveryFirstPercent: Int = 50,
    val adBucket: Int = -1,
    val adTelemetryUrl: String = "",
    val adiveryRewardedPlacementId: String = "",
    val tapsellRewardedZoneId: String = "",
    val houseAdEnabled: Boolean = true,
    val houseAdTitle: String = "Tory Super App",
    val houseAdSubtitle: String = "More privacy-first tools at tory.ir",
    val houseAdUrl: String = "https://tory.ir",
    val houseAdCountdownSeconds: Int = 2
)

enum class WaterfallNetwork(val wireName: String) {
    ADIVERY("adivery"),
    TAPSELL_PLUS("tapsell_plus")
}

data class WaterfallDecision(
    val primary: WaterfallNetwork,
    val secondary: WaterfallNetwork,
    val groupName: String
)

/**
 * Pure-JVM deterministic A/B waterfall selector.
 * A stable device bucket (0..99) splits traffic according to remote [adiveryFirstPercent] (0..100).
 */
object WaterfallOrder {
    fun decide(bucket: Int, adiveryFirstPercent: Int): WaterfallDecision {
        val pct = adiveryFirstPercent.coerceIn(0, 100)
        val safeBucket = if (bucket in 0..99) bucket else 0
        return when {
            pct >= 100 -> WaterfallDecision(WaterfallNetwork.ADIVERY, WaterfallNetwork.TAPSELL_PLUS, "adivery_first")
            pct <= 0 -> WaterfallDecision(WaterfallNetwork.TAPSELL_PLUS, WaterfallNetwork.ADIVERY, "tapsell_first")
            safeBucket < pct -> WaterfallDecision(WaterfallNetwork.ADIVERY, WaterfallNetwork.TAPSELL_PLUS, "adivery_first")
            else -> WaterfallDecision(WaterfallNetwork.TAPSELL_PLUS, WaterfallNetwork.ADIVERY, "tapsell_first")
        }
    }
}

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
