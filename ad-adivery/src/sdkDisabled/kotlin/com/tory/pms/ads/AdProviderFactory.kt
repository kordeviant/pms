package com.tory.pms.ads

import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig

/** Open-source stub compiled when enableAdiverySdk=false (zero external SDK, zero secrets). */
class AdiveryAdProvider : AdProvider {
    override val id: String = "adivery"
    override val displayName: String = "Adivery (stub)"

    override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult = AdResult.Unavailable("adivery_sdk_disabled")
}

object AdProviderFactory {
    fun create(): AdProvider = AdiveryAdProvider()
}
