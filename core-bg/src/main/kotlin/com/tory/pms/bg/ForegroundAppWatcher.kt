package com.tory.pms.bg

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.tory.pms.parser.ParsedPromo

/**
 * Privacy-safe foreground merchant detector using UsageStatsManager.
 * Runs with explicit cooldowns and user mute list; never shows background ads.
 */
object ForegroundAppWatcher {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun getForegroundPackage(context: Context, lookbackMs: Long = 10_000L): String? {
        if (!hasUsageAccess(context)) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - lookbackMs, end)
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastPkg = event.packageName
            }
        }
        return lastPkg
    }

    /**
     * Checks the current foreground app and fires a notification (default) or opt-in overlay bubble.
     * Returns the matched promo if an alert was triggered.
     */
    fun checkAndAlert(context: Context, nowMs: Long = System.currentTimeMillis()): ParsedPromo? {
        val prefs = BgDeps.prefsProvider?.invoke(context) ?: return null
        if (!prefs.backgroundAlertsEnabled) return null
        val repo = BgDeps.repositoryProvider?.invoke(context) ?: return null

        val fgPkg = getForegroundPackage(context) ?: return null
        if (fgPkg == context.packageName) return null

        val promo = repo.findBestForPackage(fgPkg) ?: return null
        if (prefs.isMerchantMuted(promo.merchantId)) return null

        val cooldownMs = prefs.cooldownMinutes * 60_000L
        val lastAlert = prefs.getLastAlertAtMs(promo.merchantId)
        if (nowMs - lastAlert < cooldownMs) return null

        prefs.setLastAlertAtMs(promo.merchantId, nowMs)
        if (prefs.overlayBubbleEnabled && OverlayBubbleController.canDrawOverlays(context)) {
            OverlayBubbleController.showBubble(context, promo)
        } else {
            PromoNotifier.showMerchantMatchNotification(context, promo)
        }
        return promo
    }
}
