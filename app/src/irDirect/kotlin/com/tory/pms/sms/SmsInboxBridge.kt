package com.tory.pms.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.tory.pms.PmsApplication
import com.tory.pms.parser.ParsedPromo

/**
 * irDirect implementation: full READ_SMS inbox scan (isolated strictly outside globalStore).
 */
object SmsInboxBridge {
    const val READ_SMS_PERMISSION: String = Manifest.permission.READ_SMS
    const val isInboxScanSupported: Boolean = true

    fun hasReadSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, READ_SMS_PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun scanInbox(app: PmsApplication, maxMessages: Int = 500): Int {
        if (!hasReadSmsPermission(app)) return 0
        val parsed = ArrayList<ParsedPromo>()
        val projection = arrayOf(
            Telephony.Sms.Inbox.ADDRESS,
            Telephony.Sms.Inbox.BODY,
            Telephony.Sms.Inbox.DATE
        )
        runCatching {
            app.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.Inbox.DATE} DESC"
            )?.use { cursor ->
                var count = 0
                while (cursor.moveToNext() && count < maxMessages) {
                    val sender = cursor.getString(0).orEmpty()
                    val body = cursor.getString(1).orEmpty()
                    val dateMs = cursor.getLong(2)
                    app.parser.parse(sender, body, dateMs)?.let { parsed.add(it) }
                    count++
                }
            }
        }
        app.prefs.lastInboxScanAtMs = System.currentTimeMillis()
        return app.repository.upsertAll(parsed)
    }
}
