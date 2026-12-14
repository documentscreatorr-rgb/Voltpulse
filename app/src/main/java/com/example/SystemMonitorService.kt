package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SystemMonitorService : Service() {

    private lateinit var prefs: AppPreferences
    private lateinit var chargingOverlayManager: ChargingOverlayManager
    private lateinit var networkSpeedManager: NetworkSpeedManager
    private lateinit var notificationManager: NotificationManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speedJob: Job? = null
    private var isReceiverRegistered = false
    private var lastWasPlugged: Boolean? = null
    private var lastNotifSpeedText: String = ""
    private var lastNotifIconEnabled: Boolean? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            AppPreferences.KEY_OFFSET_X_DP,
            AppPreferences.KEY_OFFSET_Y_DP -> networkSpeedManager.updatePillPosition()
            AppPreferences.KEY_CHARGING_ENABLED,
            AppPreferences.KEY_NETWORK_ENABLED,
            AppPreferences.KEY_STATUS_BAR_PILL_ENABLED,
            AppPreferences.KEY_NOTIF_ICON_ENABLED -> syncFeatureStates()
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    lastWasPlugged = true
                    if (prefs.chargingOverlayEnabled) {
                        val stickyBattery = registerStickyBatteryIntent()
                        chargingOverlayManager.showOverlay(stickyBattery, isTestPreview = false)
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    lastWasPlugged = false
                    chargingOverlayManager.dismiss(immediate = true)
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    val prevPlugged = lastWasPlugged
                    lastWasPlugged = plugged
                    if (prevPlugged == false && plugged && prefs.chargingOverlayEnabled) {
                        chargingOverlayManager.showOverlay(intent, isTestPreview = false)
                    } else if (!plugged) {
                        chargingOverlayManager.dismiss(immediate = true)
                    } else {
                        chargingOverlayManager.updateBatteryIfVisible(intent)
                    }
                }
                Intent.ACTION_CONFIGURATION_CHANGED -> {
                    networkSpeedManager.updatePillContrast()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = AppPreferences(this)
        chargingOverlayManager = ChargingOverlayManager(this)
        networkSpeedManager = NetworkSpeedManager(this, prefs)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        createNotificationChannel()
        prefs.registerListener(prefsListener)
        registerSystemReceivers()
        _isServiceRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()

        when (intent?.action) {
            ACTION_STOP -> {
                stopAllAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TEST_CHARGING_OVERLAY -> {
                val stickyBattery = registerStickyBatteryIntent()
                chargingOverlayManager.showOverlay(stickyBattery, isTestPreview = true)
            }
            ACTION_UPDATE_OVERLAY_POSITION -> {
                networkSpeedManager.updatePillPosition()
            }
        }

        syncFeatureStates()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        prefs.unregisterListener(prefsListener)
        unregisterSystemReceivers()
        speedJob?.cancel()
        networkSpeedManager.detachPill()
        chargingOverlayManager.dismiss(immediate = true)
        serviceScope.cancel()
        _isServiceRunning.value = false
        _currentSpeedText.value = "0 KB/s"
        super.onDestroy()
    }

    private fun ensureForeground() {
        val initialNotification = buildNotification(
            speedDisplay = NetworkSpeedManager.formatSpeed(0L),
            useDynamicSpeedIcon = prefs.networkSpeedEnabled && prefs.notificationIconEnabled
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }
    }

    private fun syncFeatureStates() {
        if (!prefs.shouldRunService()) {
            stopAllAndSelf()
            return
        }

        if (!prefs.chargingOverlayEnabled) {
            chargingOverlayManager.dismiss(immediate = true)
        }

        if (prefs.networkSpeedEnabled) {
            startSpeedLoopIfNeeded()
        } else {
            stopSpeedLoop()
            networkSpeedManager.detachPill()
            _currentSpeedText.value = "0 KB/s"
            updateNotification(NetworkSpeedManager.formatSpeed(0L), force = true)
        }
    }

    private fun startSpeedLoopIfNeeded() {
        if (speedJob?.isActive == true) {
            // Immediately apply pill/icon mode toggles without waiting 1s
            val current = NetworkSpeedManager.formatSpeed(0L)
            networkSpeedManager.syncPillVisibility(prefs.statusBarOverlayEnabled, current)
            updateNotification(current, force = true)
            return
        }

        networkSpeedManager.resetTrafficBaseline()
        val initial = NetworkSpeedManager.formatSpeed(0L)
        networkSpeedManager.syncPillVisibility(prefs.statusBarOverlayEnabled, initial)
        updateNotification(initial, force = true)

        speedJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                if (!prefs.networkSpeedEnabled) break
                val bytesPerSec = networkSpeedManager.sampleBytesPerSecond()
                val formatted = NetworkSpeedManager.formatSpeed(bytesPerSec)
                _currentSpeedText.value = formatted.fullText
                networkSpeedManager.syncPillVisibility(prefs.statusBarOverlayEnabled, formatted)
                updateNotification(formatted, force = false)
            }
        }
    }

    private fun stopSpeedLoop() {
        speedJob?.cancel()
        speedJob = null
    }

    private fun updateNotification(speedDisplay: NetworkSpeedManager.SpeedDisplay, force: Boolean) {
        val dynamicIconEnabled = prefs.networkSpeedEnabled && prefs.notificationIconEnabled
        if (!force &&
            speedDisplay.fullText == lastNotifSpeedText &&
            dynamicIconEnabled == lastNotifIconEnabled
        ) {
            return
        }
        lastNotifSpeedText = speedDisplay.fullText
        lastNotifIconEnabled = dynamicIconEnabled

        val notification = buildNotification(speedDisplay, dynamicIconEnabled)
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(
        speedDisplay: NetworkSpeedManager.SpeedDisplay,
        useDynamicSpeedIcon: Boolean
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (prefs.networkSpeedEnabled) {
            getString(R.string.notif_title_speed, speedDisplay.fullText)
        } else {
            getString(R.string.notif_title_ready)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(getString(R.string.notif_body_active))
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (useDynamicSpeedIcon) {
            val iconCompat = networkSpeedManager.createSpeedNotificationIcon(speedDisplay)
            builder.setSmallIcon(iconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_bolt_status)
        }

        return builder.build()
    }

    private fun registerSystemReceivers() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            systemReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true

        // Initialize current plugged state without triggering overlay on service startup
        val sticky = registerStickyBatteryIntent()
        lastWasPlugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 }
    }

    private fun unregisterSystemReceivers() {
        if (!isReceiverRegistered) return
        try {
            unregisterReceiver(systemReceiver)
        } catch (_: Exception) {
            // Safe ignore
        } finally {
            isReceiverRegistered = false
        }
    }

    private fun registerStickyBatteryIntent(): Intent? {
        return ContextCompat.registerReceiver(
            this,
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun stopAllAndSelf() {
        stopSpeedLoop()
        networkSpeedManager.detachPill()
        chargingOverlayManager.dismiss(immediate = true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val CHANNEL_ID = "voltpulse_monitor_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_OR_SYNC = "com.example.action.START_OR_SYNC"
        const val ACTION_TEST_CHARGING_OVERLAY = "com.example.action.TEST_CHARGING_OVERLAY"
        const val ACTION_UPDATE_OVERLAY_POSITION = "com.example.action.UPDATE_OVERLAY_POSITION"
        const val ACTION_STOP = "com.example.action.STOP"

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

        private val _currentSpeedText = MutableStateFlow("0 KB/s")
        val currentSpeedText: StateFlow<String> = _currentSpeedText.asStateFlow()

        fun startOrSync(context: Context) {
            val prefs = AppPreferences(context)
            if (!prefs.shouldRunService()) {
                if (_isServiceRunning.value) {
                    val stopIntent = Intent(context, SystemMonitorService::class.java).apply {
                        action = ACTION_STOP
                    }
                    context.startService(stopIntent)
                }
                return
            }
            val intent = Intent(context, SystemMonitorService::class.java).apply {
                action = ACTION_START_OR_SYNC
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun triggerTestOverlay(context: Context) {
            val intent = Intent(context, SystemMonitorService::class.java).apply {
                action = ACTION_TEST_CHARGING_OVERLAY
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
