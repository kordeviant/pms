package com.tory.pms

import android.app.Application
import com.tory.pms.ads.AdProviderFactory
import com.tory.pms.ads.api.AdGateController
import com.tory.pms.ads.api.AdRuntimeConfig
import com.tory.pms.ai.PromoAiEngine
import com.tory.pms.bg.BgDeps
import com.tory.pms.bg.PromoNotifier
import com.tory.pms.config.RemoteAdConfigLoader
import com.tory.pms.parser.DiscountParser
import com.tory.pms.parser.MerchantCatalog
import com.tory.pms.parser.OnDeviceAiModel
import com.tory.pms.storage.AppPreferences
import com.tory.pms.storage.EncryptedPromoStore
import com.tory.pms.storage.PromoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PmsApplication : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var catalog: MerchantCatalog
        private set
    var aiModel: OnDeviceAiModel? = null
        private set
    lateinit var parser: DiscountParser
        private set
    lateinit var repository: PromoRepository
        private set
    lateinit var prefs: AppPreferences
        private set
    lateinit var adGate: AdGateController
        private set
    var adConfig: AdRuntimeConfig = AdRuntimeConfig(showAds = true)
        private set

    override fun onCreate() {
        super.onCreate()
        val json = assets.open(BuildConfig.DEFAULT_MERCHANTS_ASSET).bufferedReader().use { it.readText() }
        catalog = MerchantCatalog.fromJson(json)
        aiModel = runCatching {
            assets.open("pms_ai_model.bin").use { PromoAiEngine.load(it) }
        }.getOrNull()
        parser = DiscountParser(catalog, aiModel = aiModel)
        repository = EncryptedPromoStore(this)
        prefs = AppPreferences(this)
        com.tory.pms.ui.LanguageManager.apply(this, prefs)

        adConfig = RemoteAdConfigLoader.loadCached(prefs)
        val adProvider = AdProviderFactory.create()
        adProvider.initialize(this, adConfig)
        adGate = AdGateController(adProvider).also {
            it.restoreLastShown(prefs.lastAdShownAtMs)
        }
        if (BuildConfig.AD_CONFIG_URL.isNotBlank()) {
            appScope.launch {
                val fresh = RemoteAdConfigLoader.fetchAndCache(BuildConfig.AD_CONFIG_URL, prefs)
                adConfig = fresh
                adProvider.initialize(this@PmsApplication, fresh)
            }
        }

        BgDeps.catalogProvider = { catalog }
        BgDeps.parserProvider = { parser }
        BgDeps.repositoryProvider = { repository }
        BgDeps.prefsProvider = { prefs }
        BgDeps.launchActivityClassName = "com.tory.pms.ui.MainActivity"

        PromoNotifier.ensureChannel(this)
        com.tory.pms.bg.PromoWatcherService.syncState(this)
    }
}
