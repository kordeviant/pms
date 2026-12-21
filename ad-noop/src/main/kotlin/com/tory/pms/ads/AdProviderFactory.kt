package com.tory.pms.ads

import com.tory.pms.ads.api.AdFormat
import com.tory.pms.ads.api.AdProvider
import com.tory.pms.ads.api.AdResult
import com.tory.pms.ads.api.AdRuntimeConfig

/**
 * Open-source default adapter: zero SDKs, zero network calls, zero secrets.
 */
class NoopAdProvider : AdProvider {
    override val id: String = "noop"
    override val displayName: String = "No-Op (Open Source)"

    override fun initialize(appContext: Any, config: AdRuntimeConfig) = Unit

    override suspend fun show(
        activityContext: Any,
        preferredFormat: AdFormat,
        config: AdRuntimeConfig
    ): AdResult = AdResult.Unavailable("noop_provider")
}

object AdProviderFactory {
    fun create(): AdProvider = NoopAdProvider()
}
