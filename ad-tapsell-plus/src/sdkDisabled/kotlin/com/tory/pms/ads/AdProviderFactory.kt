package com.tory.pms.ads

import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig

/** Open-source stub compiled when enableTapsellSdk=false (zero external SDK, zero secrets). */
class TapsellPlusAdProvider : AdProvider {
    override val id: String = "tapsell-plus"
    override val displayName: String = "Tapsell Plus (stub)"

    override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult = AdResult.Unavailable("tapsell_plus_sdk_disabled")
}

object AdProviderFactory {
    fun create(): AdProvider = TapsellPlusAdProvider()
}
