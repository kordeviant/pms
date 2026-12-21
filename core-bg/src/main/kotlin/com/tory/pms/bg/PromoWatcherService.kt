package com.tory.pms.bg

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Battery-safe foreground watcher for detecting when the user opens Snapp/Digikala/Okala/etc.
 * - Polls UsageStatsManager every 4s ONLY while the screen is interactive (on).
 * - Automatically pauses polling on ACTION_SCREEN_OFF and resumes on ACTION_SCREEN_ON.
 * - Never displays ads from the background; tapping the promo notification opens PromoManagementSystem.
 */
class PromoWatcherService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var pollingActive = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!pollingActive) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isInteractive) {
                runCatching { ForegroundAppWatcher.checkAndAlert(applicationContext) }
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> stopPolling()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> startPolling()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureWatcherChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopPolling()
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildOngoingNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }

        startPolling()
        return START_STICKY
    }

    override fun onDestroy() {
        stopPolling()
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startPolling() {
        if (pollingActive) return
        pollingActive = true
        handler.post(pollRunnable)
    }

    private fun stopPolling() {
        pollingActive = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun ensureWatcherChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Background Watcher",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Lightweight local detector for active shopping apps"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildOngoingNotification(): Notification {
        val openIntent = Intent().apply {
            component = ComponentName(packageName, BgDeps.launchActivityClassName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val isFa = resources.configuration.locales.let { !it.isEmpty && it[0].language.equals("fa", ignoreCase = true) }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("PromoManagementSystem")
            .setContentText(
                if (isFa) "پایش محلی اپ‌های خرید برای پیشنهاد کد تخفیف"
                else "Watching for saved discount codes locally"
            )
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pms_watcher_silent"
        private const val NOTIFICATION_ID = 4201
        private const val POLL_INTERVAL_MS = 4_000L
        const val ACTION_START = "com.tory.pms.bg.START_WATCHER"
        const val ACTION_STOP = "com.tory.pms.bg.STOP_WATCHER"

        fun syncState(context: Context) {
            val prefs = BgDeps.prefsProvider?.invoke(context) ?: return
            if (prefs.backgroundAlertsEnabled && ForegroundAppWatcher.hasUsageAccess(context)) {
                start(context)
            } else {
                stop(context)
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, PromoWatcherService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, PromoWatcherService::class.java).setAction(ACTION_STOP)
            runCatching { context.stopService(intent) }
        }
    }
}
