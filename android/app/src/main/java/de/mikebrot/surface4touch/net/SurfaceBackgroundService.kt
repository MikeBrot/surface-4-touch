package de.mikebrot.surface4touch.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.mikebrot.surface4touch.MainActivity

/**
 * Foreground service that keeps SSH, Linux audio streaming, file transfers and
 * connection monitoring alive while Surface 4 Touch is in the background.
 */
class SurfaceBackgroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "surface_bg_service"
        private const val NOTIF_ID = 4102
        const val ACTION_START_OR_UPDATE = "de.mikebrot.surface4touch.action.BG_START"
        const val ACTION_STOP = "de.mikebrot.surface4touch.action.BG_STOP"
        const val EXTRA_STATUS_TEXT = "status_text"
        const val EXTRA_BRIDGE_ENABLED = "bridge_enabled"

        @Volatile
        var running: Boolean = false
            private set

        @Volatile
        var onUserStopped: (() -> Unit)? = null

        fun startOrUpdate(context: Context, statusText: String, bridgeEnabled: Boolean = true) {
            try {
                val intent = Intent(context, SurfaceBackgroundService::class.java).apply {
                    action = ACTION_START_OR_UPDATE
                    putExtra(EXTRA_STATUS_TEXT, statusText)
                    putExtra(EXTRA_BRIDGE_ENABLED, bridgeEnabled)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Throwable) {
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, SurfaceBackgroundService::class.java).apply {
                    action = ACTION_STOP
                }
                context.stopService(intent)
            } catch (_: Throwable) {
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var agentBridge: LocalAgentBridge? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        acquireLocks()
        agentBridge = LocalAgentBridge(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            running = false
            agentBridge?.stop()
            try {
                onUserStopped?.invoke()
            } catch (_: Throwable) {
            }
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val prefs = getSharedPreferences("surface4touch", Context.MODE_PRIVATE)
        val bridgeEnabled = if (intent != null && intent.hasExtra(EXTRA_BRIDGE_ENABLED)) {
            intent.getBooleanExtra(EXTRA_BRIDGE_ENABLED, true)
        } else {
            prefs.getBoolean("agentBridgeEnabled", true)
        }

        if (bridgeEnabled) {
            agentBridge?.start()
        } else {
            agentBridge?.stop()
        }

        val baseText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?.takeIf { it.isNotBlank() }
            ?: "Hintergrundverbindung aktiv"
        val text = if (bridgeEnabled) "$baseText · KI-Bridge :${LocalAgentBridge.PORT}" else baseText

        val notif = buildNotification(text)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
            running = true
        } catch (_: Throwable) {
            running = false
            stopSelf()
            return START_NOT_STICKY
        }

        refreshWakeLock()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        running = false
        agentBridge?.stop()
        releaseLocks()
        stopForegroundCompat()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        agentBridge?.stop()
        agentBridge = null
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Surface Hintergrundbetrieb",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Hält Verbindung, Linux-Audio und Dateiübertragungen im Hintergrund aktiv"
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, SurfaceBackgroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Surface 4 Touch aktiv")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stoppen", stopPending)
            .build()
    }

    private fun acquireLocks() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Surface4Touch:BgWakeLock").apply {
                setReferenceCounted(false)
                acquire(6L * 60L * 60L * 1000L)
            }
        } catch (_: Throwable) {
        }
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "Surface4Touch:BgWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Throwable) {
        }
    }

    private fun refreshWakeLock() {
        try {
            wakeLock?.let { wl ->
                if (!wl.isHeld) {
                    wl.acquire(6L * 60L * 60L * 1000L)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        wakeLock = null
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        wifiLock = null
    }

    private fun stopForegroundCompat() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
    }
}
