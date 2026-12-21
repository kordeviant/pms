package com.tory.pms.sms

import android.content.Context
import com.tory.pms.PmsApplication

/**
 * globalStore (Google Play compliant) implementation: NO READ_SMS access.
 * Incoming promo SMS are captured automatically via PromoNotificationListener in :core-bg.
 */
object SmsInboxBridge {
    const val READ_SMS_PERMISSION: String = ""
    const val isInboxScanSupported: Boolean = false

    fun hasReadSmsPermission(context: Context): Boolean = false

    fun syncInbox(app: PmsApplication, forceFull: Boolean = false): Int = 0

    fun lookupOriginalMessage(
        context: Context,
        receivedAtMs: Long,
        codeHint: String = ""
    ): Pair<String, String>? = null
}
