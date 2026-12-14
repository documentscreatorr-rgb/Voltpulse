package com.example

import android.app.KeyguardManager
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
import android.os.PowerManager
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
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var powerManager: PowerManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speedJob: Job? = null
    private var isReceiverRegistered = false
    private var lastWasPlugged: Boolean? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            AppPreferences.KEY_OFFSET_X_DP,
            AppPreferences.KEY_OFFSET_Y_DP -> networkSpeedManager.updatePosition()
            AppPreferences.KEY_CONTRAST_MODE -> networkSpeedManager.updateContrast()
            AppPreferences.KEY_CHARGING_ENABLED,
            AppPreferences.KEY_NETWORK_ENABLED -> syncFeatureStates()
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    lastWasPlugged = true
                    if (prefs.chargingOverlayEnabled) {
                        val stickyBattery = registerStickyBatteryIntent()
                        showChargingAnimation(stickyBattery, isTestPreview = false)
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    lastWasPlugged = false
                    dismissAllChargingAnimations()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    val prevPlugged = lastWasPlugged
                    lastWasPlugged = plugged
                    if (prevPlugged == false && plugged && prefs.chargingOverlayEnabled) {
                        showChargingAnimation(intent, isTestPreview = false)
                    } else if (!plugged) {
                        dismissAllChargingAnimations()
                    } else {
                        chargingOverlayManager.updateBatteryIfVisible(intent)
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    // Dismiss while display is off so animation re-appears cleanly when display wakes
                    dismissAllChargingAnimations()
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (prefs.chargingOverlayEnabled && isCurrentlyPlugged()) {
                        val stickyBattery = registerStickyBatteryIntent()
                        showChargingAnimation(stickyBattery, isTestPreview = false)
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    // When user unlocks phone, close lock-screen activity cleanly
                    ChargingLockScreenActivity.dismiss(this@SystemMonitorService)
                }
                Intent.ACTION_CONFIGURATION_CHANGED -> {
                    networkSpeedManager.updateContrast()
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
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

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
                showChargingAnimation(stickyBattery, isTestPreview = true)
            }
            ACTION_UPDATE_OVERLAY_POSITION -> {
                networkSpeedManager.updatePosition()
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
        networkSpeedManager.detachStatusView()
        dismissAllChargingAnimations()
        serviceScope.cancel()
        _isServiceRunning.value = false
        _currentSpeedText.value = "0 KB/s"
        super.onDestroy()
    }

    private fun showChargingAnimation(batteryIntent: Intent?, isTestPreview: Boolean) {
        if (!powerManager.isInteractive && !isTestPreview) {
            // Wake screen cleanly if keyguard is locked or let lock activity turn screen on
        }
        if (keyguardManager.isKeyguardLocked) {
            chargingOverlayManager.dismiss(immediate = true)
            ChargingLockScreenActivity.launch(this, isTestPreview)
        } else {
            ChargingLockScreenActivity.dismiss(this)
            chargingOverlayManager.showOverlay(batteryIntent, isTestPreview)
        }
    }

    private fun dismissAllChargingAnimations() {
        chargingOverlayManager.dismiss(immediate = true)
        ChargingLockScreenActivity.dismiss(this)
    }

    private fun isCurrentlyPlugged(): Boolean {
        val sticky = registerStickyBatteryIntent()
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0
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

    private fun syncFeatureStates() {
        if (!prefs.shouldRunService()) {
            stopAllAndSelf()
            return
        }

        if (!prefs.chargingOverlayEnabled) {
            dismissAllChargingAnimations()
        }

        if (prefs.networkSpeedEnabled) {
            startSpeedLoopIfNeeded()
        } else {
            stopSpeedLoop()
            networkSpeedManager.detachStatusView()
            _currentSpeedText.value = "0 KB/s"
        }
    }

    private fun startSpeedLoopIfNeeded() {
        if (speedJob?.isActive == true) {
            val current = NetworkSpeedManager.formatSpeed(0L)
            networkSpeedManager.syncStatusVisibility(true, current)
            return
        }

        networkSpeedManager.resetTrafficBaseline()
        val initial = NetworkSpeedManager.formatSpeed(0L)
        networkSpeedManager.syncStatusVisibility(true, initial)

        speedJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                if (!prefs.networkSpeedEnabled) break
                val bytesPerSec = networkSpeedManager.sampleBytesPerSecond()
                val formatted = NetworkSpeedManager.formatSpeed(bytesPerSec)
                _currentSpeedText.value = formatted.fullText
                networkSpeedManager.syncStatusVisibility(true, formatted)
            }
        }
    }

    private fun stopSpeedLoop() {
        speedJob?.cancel()
        speedJob = null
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

    private fun registerSystemReceivers() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            systemReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true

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
            NotificationManager.IMPORTANCE_MIN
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
        networkSpeedManager.detachStatusView()
        dismissAllChargingAnimations()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val CHANNEL_ID = "voltpulse_monitor_v2"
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
