package com.tory.pms.ads

import com.tory.pms.ads.admob.BuildConfig
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig

/**
 * Google AdMob + UMP consent adapter for globalStore (UAE/Oman/Global Play Store releases).
 * Supports dynamic remote unit IDs and showAds kill-switch via AdRuntimeConfig.
 * Do NOT enable inside sideloaded non-store builds without valid entity & app-ads.txt setup.
 */
class AdMobAdProvider : AdProvider {
    override val id: String = "admob"
    override val displayName: String = "Google AdMob (UMP)"

    private var initialized = false

    override fun initialize(appContext: Any, config: AdRuntimeConfig) {
        if (!BuildConfig.SDK_ENABLED || BuildConfig.ADMOB_APP_ID.isBlank()) return
        // Hook UMP consent + MobileAds.initialize(context) when enableAdmobSdk=true in private CI
        initialized = true
    }

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        if (!initialized || !BuildConfig.SDK_ENABLED) {
            return AdResult.Unavailable("admob_not_configured")
        }
        val unitId = when (preferredFormat) {
            AdFormat.REWARDED -> config.rewardedUnitId.ifBlank { BuildConfig.ADMOB_REWARDED_UNIT_ID }
            AdFormat.INTERSTITIAL -> config.interstitialUnitId.ifBlank { BuildConfig.ADMOB_INTERSTITIAL_UNIT_ID }
            AdFormat.NATIVE -> config.nativeUnitId
        }
        if (unitId.isBlank()) return AdResult.Unavailable("missing_ad_unit_id")

        // Real SDK request/show bridge wired when enableAdmobSdk=true
        return AdResult.Unavailable("admob_sdk_stub")
    }
}

object AdProviderFactory {
    fun create(): AdProvider = AdMobAdProvider()
}
