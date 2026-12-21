package com.tory.pms.ads

import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig
import com.tory.pms.ads.tapsellplus.BuildConfig

/**
 * Tapsell Plus mediation adapter (Iran: Tapsell + Adivery competition).
 * Public builds ship with SDK_ENABLED=false; CI injects real keys via env vars.
 * Confirm direct-APK whitelisting for com.tory.pms with Tapsell/Adivery support before release.
 */
class TapsellPlusAdProvider : AdProvider {
    override val id: String = "tapsell-plus"
    override val displayName: String = "Tapsell Plus Mediation"

    private var initialized = false

    override fun initialize(appContext: Any, config: AdRuntimeConfig) {
        if (!BuildConfig.SDK_ENABLED || BuildConfig.TAPSELL_APP_ID.isBlank()) return
        // Hook real SDK initialization here when enableTapsellSdk=true in private CI:
        // TapsellPlus.initialize(context, BuildConfig.TAPSELL_APP_ID, listener)
        initialized = true
    }

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        if (!initialized || !BuildConfig.SDK_ENABLED) {
            return AdResult.Unavailable("tapsell_plus_not_configured")
        }
        val zoneId = when (preferredFormat) {
            AdFormat.REWARDED -> config.rewardedUnitId.ifBlank { BuildConfig.TAPSELL_REWARDED_ZONE_ID }
            AdFormat.INTERSTITIAL -> config.interstitialUnitId.ifBlank { BuildConfig.TAPSELL_INTERSTITIAL_ZONE_ID }
            AdFormat.NATIVE -> config.nativeUnitId
        }
        if (zoneId.isBlank()) return AdResult.Unavailable("missing_zone_id")

        // Real SDK request/show bridge wired when enableTapsellSdk=true
        return AdResult.Unavailable("tapsell_plus_sdk_stub")
    }
}

object AdProviderFactory {
    fun create(): AdProvider = TapsellPlusAdProvider()
}
