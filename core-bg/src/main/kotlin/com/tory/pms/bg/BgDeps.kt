package com.tory.pms.bg

import android.content.Context
import com.tory.pms.parser.DiscountParser
import com.tory.pms.parser.MerchantCatalog
import com.tory.pms.storage.AppPreferences
import com.tory.pms.storage.PromoRepository

/**
 * Lightweight dependency registry populated by PmsApplication.
 * Keeps :core-bg free of Hilt/Dagger overhead.
 */
object BgDeps {
    @Volatile var catalogProvider: ((Context) -> MerchantCatalog)? = null
    @Volatile var parserProvider: ((Context) -> DiscountParser)? = null
    @Volatile var repositoryProvider: ((Context) -> PromoRepository)? = null
    @Volatile var prefsProvider: ((Context) -> AppPreferences)? = null
    @Volatile var launchActivityClassName: String = "com.tory.pms.ui.MainActivity"
}
