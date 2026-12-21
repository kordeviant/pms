package com.tory.pms.ads

import com.tory.pms.ads.adivery.BuildConfig
import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig

/**
 * Standalone Adivery adapter (Iran).
 * Public builds ship with SDK_ENABLED=false; CI injects credentials via env vars.
 */
class AdiveryAdProvider : AdProvider {
    override val id: String = "adivery"
    override val displayName: String = "Adivery"

    private var initialized = false

    override fun initialize(appContext: Any, config: AdRuntimeConfig) {
        if (!BuildConfig.SDK_ENABLED || BuildConfig.ADIVERY_APP_ID.isBlank()) return
        // Hook real SDK initialization here when enableAdiverySdk=true:
        // Adivery.configure(application, BuildConfig.ADIVERY_APP_ID)
        initialized = true
    }

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult {
        if (!initialized || !BuildConfig.SDK_ENABLED) {
            return AdResult.Unavailable("adivery_not_configured")
        }
        val placementId = when (preferredFormat) {
            AdFormat.REWARDED -> config.rewardedUnitId.ifBlank { BuildConfig.ADIVERY_REWARDED_PLACEMENT_ID }
            AdFormat.INTERSTITIAL -> config.interstitialUnitId.ifBlank { BuildConfig.ADIVERY_INTERSTITIAL_PLACEMENT_ID }
            AdFormat.NATIVE -> config.nativeUnitId
        }
        if (placementId.isBlank()) return AdResult.Unavailable("missing_placement_id")

        // Real SDK request/show bridge wired when enableAdiverySdk=true
        return AdResult.Unavailable("adivery_sdk_stub")
    }
}

object AdProviderFactory {
    fun create(): AdProvider = AdiveryAdProvider()
}
