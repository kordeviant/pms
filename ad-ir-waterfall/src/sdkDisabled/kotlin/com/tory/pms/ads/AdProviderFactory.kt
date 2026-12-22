package com.tory.pms.ads

import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig

/** Open-source stub compiled when enableWaterfallSdks=false (zero external SDKs, zero secrets). */
class IranWaterfallAdProvider : AdProvider {
    override val id: String = "ir-waterfall"
    override val displayName: String = "Adivery → Tapsell Plus (stub)"

    override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult = AdResult.Unavailable("waterfall_sdks_disabled")
}

object AdProviderFactory {
    fun create(): AdProvider = IranWaterfallAdProvider()
}
