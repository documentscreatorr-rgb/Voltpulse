package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.StateFlow

class SystemMonitorService : Service() {

    private lateinit var notificationManager: NotificationManager
    private lateinit var engine: VoltPulseMonitorEngine

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
        engine = VoltPulseMonitorEngine(
            serviceContext = this,
            useAccessibilityOverlay = false,
            onStopRequested = { stopAllAndSelfImmediate() }
        )
        engine.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()

        if (VoltPulseAccessibilityService.isConnected ||
            VoltPulseAccessibilityService.isEnabledInSettings(this)
        ) {
            stopAllAndSelfImmediate()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopAllAndSelfImmediate()
                return START_NOT_STICKY
            }
            ACTION_TEST_CHARGING_OVERLAY -> {
                engine.triggerTestOverlay()
            }
            ACTION_UPDATE_OVERLAY_POSITION -> {
                engine.updateOverlayPosition()
            }
        }

        engine.syncFeatureStates()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        engine.stop()
        super.onDestroy()
    }

    private fun ensureForeground() {
        val staticNotification = buildStaticServiceNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                staticNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, staticNotification)
        }
    }

    private fun stopAllAndSelfImmediate() {
        engine.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildStaticServiceNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title_ready))
            .setContentText(getString(R.string.notif_body_active))
            .setSmallIcon(R.drawable.ic_bolt_status)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "voltpulse_monitor_v2"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_OR_SYNC = "com.example.action.START_OR_SYNC"
        const val ACTION_TEST_CHARGING_OVERLAY = "com.example.action.TEST_CHARGING_OVERLAY"
        const val ACTION_UPDATE_OVERLAY_POSITION = "com.example.action.UPDATE_OVERLAY_POSITION"
        const val ACTION_STOP = "com.example.action.STOP"

        @Volatile
        private var activeInstance: SystemMonitorService? = null

        val isServiceRunning: StateFlow<Boolean>
            get() = VoltPulseMonitorEngine.isMonitoringActive

        val isZeroNotificationMode: StateFlow<Boolean>
            get() = VoltPulseMonitorEngine.isZeroNotificationMode

        val currentSpeedText: StateFlow<String>
            get() = VoltPulseMonitorEngine.currentSpeedText

        fun stopBecauseAccessibilityActive(context: Context) {
            activeInstance?.stopAllAndSelfImmediate()
        }

        fun startOrSync(context: Context) {
            if (VoltPulseAccessibilityService.isConnected ||
                VoltPulseAccessibilityService.isEnabledInSettings(context)
            ) {
                stopBecauseAccessibilityActive(context)
                VoltPulseAccessibilityService.syncNow()
                return
            }

            val prefs = AppPreferences(context)
            if (!prefs.shouldRunService() || !Settings.canDrawOverlays(context)) {
                activeInstance?.stopAllAndSelfImmediate()
                return
            }

            val intent = Intent(context, SystemMonitorService::class.java).apply {
                action = ACTION_START_OR_SYNC
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun triggerTestOverlay(context: Context) {
            if (VoltPulseAccessibilityService.triggerTestOverlay()) {
                return
            }
            if (!Settings.canDrawOverlays(context)) {
                return
            }
            val intent = Intent(context, SystemMonitorService::class.java).apply {
                action = ACTION_TEST_CHARGING_OVERLAY
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
