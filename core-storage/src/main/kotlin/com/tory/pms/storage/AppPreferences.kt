package com.tory.pms.storage

import android.content.Context

class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var backgroundAlertsEnabled: Boolean
        get() = prefs.getBoolean(KEY_BG_ALERTS, true)
        set(value) = prefs.edit().putBoolean(KEY_BG_ALERTS, value).apply()

    /** Opt-in floating overlay bubble — OFF by default per UX & policy guidelines. */
    var overlayBubbleEnabled: Boolean
        get() = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, value).apply()

    var cooldownMinutes: Int
        get() = prefs.getInt(KEY_COOLDOWN_MINUTES, 30)
        set(value) = prefs.edit().putInt(KEY_COOLDOWN_MINUTES, value.coerceIn(5, 240)).apply()

    var mutedMerchantIds: Set<String>
        get() = prefs.getStringSet(KEY_MUTED_MERCHANTS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_MUTED_MERCHANTS, value).apply()

    var lastAdShownAtMs: Long
        get() = prefs.getLong(KEY_LAST_AD_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_AD_MS, value).apply()

    var lastInboxScanAtMs: Long
        get() = prefs.getLong(KEY_LAST_SCAN_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SCAN_MS, value).apply()

    /** "auto" | "fa" | "en" */
    var languageMode: String
        get() = prefs.getString(KEY_LANGUAGE_MODE, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_LANGUAGE_MODE, value).apply()

    var cachedAdConfigJson: String?
        get() = prefs.getString(KEY_CACHED_AD_CONFIG, null)
        set(value) = prefs.edit().putString(KEY_CACHED_AD_CONFIG, value).apply()

    var unlockedPromoHashes: Set<String>
        get() = prefs.getStringSet(KEY_UNLOCKED_HASHES, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_UNLOCKED_HASHES, value).apply()

    fun isPromoUnlocked(hash: String): Boolean = hash in unlockedPromoHashes

    fun markPromoUnlocked(hash: String) {
        val next = unlockedPromoHashes.toMutableSet().apply { add(hash) }
        unlockedPromoHashes = next
    }

    /** Stable 0..99 bucket used for remote-weighted A/B ad waterfall testing (device-local, zero PII). */
    fun getOrCreateAdBucket(): Int {
        val existing = prefs.getInt(KEY_AD_BUCKET, -1)
        if (existing in 0..99) return existing
        val created = kotlin.random.Random.nextInt(0, 100)
        prefs.edit().putInt(KEY_AD_BUCKET, created).apply()
        return created
    }

    fun getLastAlertAtMs(merchantId: String): Long =
        prefs.getLong(KEY_LAST_ALERT_PREFIX + merchantId, 0L)

    fun setLastAlertAtMs(merchantId: String, timestampMs: Long) {
        prefs.edit().putLong(KEY_LAST_ALERT_PREFIX + merchantId, timestampMs).apply()
    }

    fun isMerchantMuted(merchantId: String): Boolean = merchantId in mutedMerchantIds

    companion object {
        private const val PREFS_NAME = "pms_prefs"
        private const val KEY_BG_ALERTS = "bg_alerts_enabled"
        private const val KEY_OVERLAY_ENABLED = "overlay_bubble_enabled"
        private const val KEY_COOLDOWN_MINUTES = "alert_cooldown_minutes"
        private const val KEY_MUTED_MERCHANTS = "muted_merchants"
        private const val KEY_LAST_AD_MS = "last_ad_shown_ms"
        private const val KEY_LAST_SCAN_MS = "last_inbox_scan_ms"
        private const val KEY_LANGUAGE_MODE = "language_mode"
        private const val KEY_CACHED_AD_CONFIG = "cached_ad_config_json"
        private const val KEY_UNLOCKED_HASHES = "unlocked_promo_hashes"
        private const val KEY_AD_BUCKET = "ad_ab_bucket"
        private const val KEY_LAST_ALERT_PREFIX = "last_alert_"
    }
}
