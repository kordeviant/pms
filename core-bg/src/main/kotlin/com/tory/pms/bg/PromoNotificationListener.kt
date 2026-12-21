package com.tory.pms.bg

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Store-safe SMS ingestion listener used by globalStore (Google Play compliant — no READ_SMS)
 * and optionally available on irDirect.
 * Processes only notifications from common messaging apps and discards raw text after parsing.
 */
class PromoNotificationListener : NotificationListenerService() {

    private val smsPackages = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.miui.sms",
        "org.thoughtcrime.securesms"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName !in smsPackages) return
        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (body.isBlank()) return

        val parser = BgDeps.parserProvider?.invoke(applicationContext) ?: return
        val repo = BgDeps.repositoryProvider?.invoke(applicationContext) ?: return
        val parsed = parser.parse(sender, body, sbn.postTime) ?: return
        if (repo.upsert(parsed)) {
            com.tory.pms.storage.PromoEvents.notifyDataChanged()
        }
    }

    companion object {
        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            val target = ComponentName(context, PromoNotificationListener::class.java).flattenToString()
            return flat.split(':').any { it.equals(target, ignoreCase = true) }
        }
    }
}
