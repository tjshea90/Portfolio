package com.tj.portfolio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * KEEPS A USER-STARTED OFFLINE REFRESH ALIVE WHILE THE APP IS IN THE BACKGROUND (2026-11-01).
 *
 * Tj: "make the app still properly download and refresh even if it is in the background. When I
 * pull down to refresh and switch apps ... it says interrupted." Cancelling the work was one
 * half; the other is that a backgrounded process with no foreground component is frozen and
 * loses network within moments. A `dataSync` foreground service (with its ongoing notification)
 * is the platform's sanctioned way to finish a download the user asked for.
 *
 * It does NO work itself: [com.tj.portfolio.ui.OfflineSync] runs as before. The service is
 * started when a pass begins (the app is in the foreground then, which is what Android 12+
 * requires for starting one) and stopped the moment the pass ends, so nothing lingers.
 */
class SyncService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Offline refresh", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        // The wording follows the refresh level the user chose (2026-11-20): a prices-only pass
        // must not claim to be fetching news and reports.
        val (title, text) = when (intent?.getStringExtra(EXTRA_MODE)) {
            "PRICES" -> "Refreshing prices and charts" to "Updating your holdings and watch list…"
            "LIGHT" -> "Refreshing your portfolio" to "Prices, charts and headlines…"
            else -> "Saving your portfolio for offline" to "Refreshing prices, charts, news and reports…"
        }
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
        } catch (_: Exception) {
            // Not allowed to run as a foreground service right now: the refresh simply carries on
            // as an ordinary foreground-only pass.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "offline_refresh"
        private const val ID = 4107
        private const val EXTRA_MODE = "mode"

        /**
         * True once, on the first offline refresh, when Android 13+ has not been given the
         * notification permission (audit 2026-12-16): the manifest declared it but nothing ever
         * asked, so on the phone the refresh's progress notification never showed. MainActivity
         * asks when this turns true; it is never raised again after that first time.
         */
        val askNotifications = kotlinx.coroutines.flow.MutableStateFlow(false)

        private fun maybeAskNotifications(ctx: Context) {
            if (Build.VERSION.SDK_INT < 33) return
            if (ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val prefs = ctx.getSharedPreferences("sync_service", Context.MODE_PRIVATE)
            if (prefs.getBoolean("asked_notifications", false)) return
            prefs.edit().putBoolean("asked_notifications", true).apply()
            askNotifications.value = true
        }

        /** [mode] is the `OfflineSync.Mode` name, used only to word the notification. */
        fun start(ctx: Context, mode: com.tj.portfolio.ui.OfflineSync.Mode) {
            runCatching { maybeAskNotifications(ctx) }
            runCatching {
                ctx.startForegroundService(Intent(ctx, SyncService::class.java).putExtra(EXTRA_MODE, mode.name))
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, SyncService::class.java)) }
        }
    }
}
