package com.tory.pms.bg

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tory.pms.parser.DiscountType
import com.tory.pms.parser.ParsedPromo

object PromoNotifier {
    const val CHANNEL_ID = "pms_promo_alerts"
    const val EXTRA_PROMO_HASH = "extra_promo_hash"
    const val ACTION_REVEAL_PROMO = "com.tory.pms.action.REVEAL_PROMO"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Promo Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when a saved SMS discount matches the active app"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun showMerchantMatchNotification(context: Context, promo: ParsedPromo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannel(context)

        val intent = Intent(ACTION_REVEAL_PROMO).apply {
            component = ComponentName(context.packageName, BgDeps.launchActivityClassName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PROMO_HASH, promo.dedupHash)
        }
        val pi = PendingIntent.getActivity(
            context,
            promo.dedupHash.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val headline = when (promo.discountType) {
            DiscountType.PERCENT -> "${promo.discountValue}% off at ${promo.merchantName}"
            DiscountType.FIXED_AMOUNT -> "${promo.discountValue} ${promo.currency} off at ${promo.merchantName}"
            DiscountType.FREE_DELIVERY -> "Free delivery at ${promo.merchantName}"
            DiscountType.UNKNOWN -> "Promo available for ${promo.merchantName}"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(headline)
            .setContentText("Tap to reveal & copy your saved SMS discount code")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(promo.merchantId.hashCode(), notification)
        }
    }
}
