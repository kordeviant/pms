package com.tory.pms.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.tory.pms.bg.BgDeps

/**
 * Real-time SMS receiver isolated strictly to the irDirect flavor.
 * Discards raw SMS text immediately after parsing.
 */
class LiveSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val parser = BgDeps.parserProvider?.invoke(context) ?: return
        val repo = BgDeps.repositoryProvider?.invoke(context) ?: return

        val grouped = LinkedHashMap<String, StringBuilder>()
        var timestamp = System.currentTimeMillis()
        for (sms in messages) {
            val sender = sms.originatingAddress.orEmpty()
            timestamp = sms.timestampMillis
            grouped.getOrPut(sender) { StringBuilder() }.append(sms.messageBody.orEmpty())
        }
        var added = false
        for ((sender, bodyBuilder) in grouped) {
            parser.parse(sender, bodyBuilder.toString(), timestamp)?.let {
                if (repo.upsert(it)) added = true
            }
        }
        if (added) {
            com.tory.pms.storage.PromoEvents.notifyDataChanged()
        }
    }
}
