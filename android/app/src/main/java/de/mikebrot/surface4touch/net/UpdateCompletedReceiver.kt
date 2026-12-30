package de.mikebrot.surface4touch.net

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * Triggered by Android right after Surface 4 Touch finishes updating itself.
 * Attempts an immediate relaunch and posts a high-priority tap-to-open notification
 * in case Android's background activity launch restriction blocks silent auto-start.
 */
class UpdateCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: return

        try {
            context.startActivity(launchIntent)
        } catch (_: Throwable) {
        }

        try {
            val ver = try {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
            } catch (_: Throwable) {
                ""
            }
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                "surface_updates",
                "Surface 4 Touch Updates",
                NotificationManager.IMPORTANCE_HIGH
            )
            mgr.createNotificationChannel(ch)

            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val pending = PendingIntent.getActivity(context, 2001, launchIntent, piFlags)

            val title = if (ver.isNotBlank()) "Surface 4 Touch v$ver installiert" else "Surface 4 Touch aktualisiert"
            val notif = NotificationCompat.Builder(context, "surface_updates")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText("Tippen, um die neue Version direkt zu öffnen")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            mgr.notify(2001, notif)
        } catch (_: Throwable) {
        }
    }
}
