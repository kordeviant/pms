package com.tory.pms.sms

import android.content.Context
import com.tory.pms.PmsApplication

/**
 * globalStore (Google Play compliant) implementation: NO READ_SMS access.
 * Relies on PromoNotificationListener from :core-bg instead.
 */
object SmsInboxBridge {
    const val READ_SMS_PERMISSION: String = ""
    const val isInboxScanSupported: Boolean = false

    fun hasReadSmsPermission(context: Context): Boolean = false

    fun scanInbox(app: PmsApplication, maxMessages: Int = 0): Int = 0
}
