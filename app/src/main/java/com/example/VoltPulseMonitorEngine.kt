package com.example

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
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

class VoltPulseMonitorEngine(
    private val serviceContext: Context,
    private val useAccessibilityOverlay: Boolean,
    private val onStopRequested: (() -> Unit)? = null
) {
    private val prefs = AppPreferences(serviceContext)
    private val chargingOverlayManager = ChargingOverlayManager(serviceContext, useAccessibilityOverlay)
    private val networkSpeedManager = NetworkSpeedManager(serviceContext, prefs, useAccessibilityOverlay)
    private val keyguardManager = serviceContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speedJob: Job? = null
    private var isReceiverRegistered = false
    private var isStarted = false
    private var lastWasPlugged: Boolean? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            AppPreferences.KEY_ADJUST_X_DP,
            AppPreferences.KEY_ADJUST_Y_DP -> networkSpeedManager.updateAutoPositionIfNeeded()
            AppPreferences.KEY_CHARGING_STYLE -> {
                if (chargingOverlayManager.isOverlayShown()) {
                    val sticky = registerStickyBatteryIntent()
                    chargingOverlayManager.showOverlay(sticky, isTestPreview = false)
                }
            }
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
                    dismissAllChargingAnimations()
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (prefs.chargingOverlayEnabled && isCurrentlyPlugged()) {
                        val stickyBattery = registerStickyBatteryIntent()
                        showChargingAnimation(stickyBattery, isTestPreview = false)
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    ChargingLockScreenActivity.dismiss(serviceContext)
                }
                Intent.ACTION_CONFIGURATION_CHANGED -> {
                    networkSpeedManager.updateContrast()
                    networkSpeedManager.updateAutoPositionIfNeeded()
                }
                ACTION_SIM_STATE_CHANGED -> {
                    networkSpeedManager.updateAutoPositionIfNeeded()
                }
            }
        }
    }

    fun start() {
        if (isStarted) return
        isStarted = true
        prefs.registerListener(prefsListener)
        registerSystemReceivers()
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        prefs.unregisterListener(prefsListener)
        unregisterSystemReceivers()
        stopSpeedLoop()
        networkSpeedManager.detachStatusView()
        dismissAllChargingAnimations()
        engineScope.cancel()
        _isMonitoringActive.value = false
        _currentSpeedText.value = "0 KB/s"
    }

    fun syncFeatureStates() {
        if (!useAccessibilityOverlay && VoltPulseAccessibilityService.isConnected) {
            onStopRequested?.invoke()
            return
        }

        if (!prefs.shouldRunService()) {
            stopSpeedLoop()
            networkSpeedManager.detachStatusView()
            dismissAllChargingAnimations()
            _isMonitoringActive.value = false
            _currentSpeedText.value = "0 KB/s"
            if (!useAccessibilityOverlay) {
                onStopRequested?.invoke()
            }
            return
        }

        _isMonitoringActive.value = true
        _isZeroNotificationMode.value = useAccessibilityOverlay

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

    fun triggerTestOverlay() {
        val stickyBattery = registerStickyBatteryIntent()
        showChargingAnimation(stickyBattery, isTestPreview = true)
    }

    fun updateOverlayPosition() {
        networkSpeedManager.updateAutoPositionIfNeeded()
    }

    fun onDisplayContextChanged() {
        networkSpeedManager.updateContrast()
    }

    private fun showChargingAnimation(batteryIntent: Intent?, isTestPreview: Boolean) {
        if (keyguardManager.isKeyguardLocked) {
            chargingOverlayManager.dismiss(immediate = true)
            ChargingLockScreenActivity.launch(serviceContext, isTestPreview)
        } else {
            ChargingLockScreenActivity.dismiss(serviceContext)
            chargingOverlayManager.showOverlay(batteryIntent, isTestPreview)
        }
    }

    private fun dismissAllChargingAnimations() {
        chargingOverlayManager.dismiss(immediate = true)
        ChargingLockScreenActivity.dismiss(serviceContext)
    }

    private fun isCurrentlyPlugged(): Boolean {
        val sticky = registerStickyBatteryIntent()
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0
    }

    private fun startSpeedLoopIfNeeded() {
        if (speedJob?.isActive == true) {
            return
        }

        networkSpeedManager.resetTrafficBaseline()
        val initial = NetworkSpeedManager.formatSpeed(0L)
        networkSpeedManager.syncStatusVisibility(true, initial)

        speedJob = engineScope.launch {
            var firstSample = true
            while (isActive) {
                delay(if (firstSample) INITIAL_SPEED_SAMPLE_MS else SPEED_SAMPLE_INTERVAL_MS)
                firstSample = false
                if (!prefs.networkSpeedEnabled) break
                val bytesPerSec = networkSpeedManager.sampleBytesPerSecond()
                val formatted = NetworkSpeedManager.formatSpeed(bytesPerSec)
                if (_currentSpeedText.value != formatted.fullText) {
                    _currentSpeedText.value = formatted.fullText
                }
                networkSpeedManager.syncStatusVisibility(true, formatted)
            }
        }
    }

    private fun stopSpeedLoop() {
        speedJob?.cancel()
        speedJob = null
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
            addAction(ACTION_SIM_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            serviceContext,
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
            serviceContext.unregisterReceiver(systemReceiver)
        } catch (_: Exception) {
            // Safe ignore
        } finally {
            isReceiverRegistered = false
        }
    }

    private fun registerStickyBatteryIntent(): Intent? {
        return ContextCompat.registerReceiver(
            serviceContext,
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    companion object {
        private const val INITIAL_SPEED_SAMPLE_MS = 250L
        private const val SPEED_SAMPLE_INTERVAL_MS = 500L
        private const val ACTION_SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED"

        private val _isMonitoringActive = MutableStateFlow(false)
        val isMonitoringActive: StateFlow<Boolean> = _isMonitoringActive.asStateFlow()

        private val _isZeroNotificationMode = MutableStateFlow(false)
        val isZeroNotificationMode: StateFlow<Boolean> = _isZeroNotificationMode.asStateFlow()

        private val _currentSpeedText = MutableStateFlow("0 KB/s")
        val currentSpeedText: StateFlow<String> = _currentSpeedText.asStateFlow()

        fun setZeroNotificationFlag(active: Boolean) {
            _isZeroNotificationMode.value = active
        }
    }
}
