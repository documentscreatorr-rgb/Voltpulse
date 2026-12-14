package com.example

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class ChargingOverlayManager(
    private val context: Context,
    private val useAccessibilityOverlay: Boolean = false
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val prefs = AppPreferences(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: SuperVoocAnimationView? = null
    private var isShowing = false
    private var lastTestPreview = false
    private var lastBatteryIntent: Intent? = null

    private val liveTelemetryTick = object : Runnable {
        override fun run() {
            if (!isShowing || overlayView == null) return
            val stickyIntent = ContextCompat.registerReceiver(
                context,
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            ) ?: lastBatteryIntent
            val telemetry = extractTelemetry(stickyIntent, lastTestPreview)
            overlayView?.updateTelemetry(telemetry)
            mainHandler.postDelayed(this, TELEMETRY_REFRESH_MS)
        }
    }

    private fun canDraw(): Boolean = useAccessibilityOverlay || Settings.canDrawOverlays(context)

    private val overlayWindowType: Int
        get() = if (useAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

    fun isOverlayShown(): Boolean = isShowing

    fun showOverlay(batteryIntent: Intent?, isTestPreview: Boolean = false) {
        if (!canDraw()) return

        lastTestPreview = isTestPreview
        lastBatteryIntent = batteryIntent
        val telemetry = extractTelemetry(batteryIntent, isTestPreview)

        val selectedStyle =
            SuperVoocAnimationView.AnimationStyle.fromId(prefs.chargingAnimationStyle)

        if (isShowing && overlayView != null) {
            overlayView?.setAnimationStyle(selectedStyle)
            overlayView?.updateTelemetry(telemetry)
            return
        }

        val view = SuperVoocAnimationView(context).apply {
            alpha = 0f
            setAnimationStyle(selectedStyle)
            updateTelemetry(telemetry)
            setOnClickListener { dismiss(immediate = false) }
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (keyguardManager.isKeyguardLocked) {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }

        try {
            windowManager.addView(view, params)
            overlayView = view
            isShowing = true
            view.animate()
                .alpha(1f)
                .setDuration(260L)
                .start()
            mainHandler.removeCallbacks(liveTelemetryTick)
            mainHandler.postDelayed(liveTelemetryTick, TELEMETRY_REFRESH_MS)
        } catch (_: Exception) {
            overlayView = null
            isShowing = false
        }
    }

    fun updateBatteryIfVisible(batteryIntent: Intent) {
        lastBatteryIntent = batteryIntent
        if (!isShowing || overlayView == null) return
        val telemetry = extractTelemetry(batteryIntent, lastTestPreview)
        overlayView?.updateTelemetry(telemetry)
    }

    fun dismiss(immediate: Boolean = false) {
        mainHandler.removeCallbacks(liveTelemetryTick)
        val view = overlayView ?: return
        if (!isShowing) return

        if (immediate) {
            removeOverlayView(view)
        } else {
            view.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction { removeOverlayView(view) }
                .start()
        }
    }

    private fun removeOverlayView(view: SuperVoocAnimationView) {
        mainHandler.removeCallbacks(liveTelemetryTick)
        try {
            view.stopAnimation()
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            }
        } catch (_: Exception) {
            // Safe ignore if already detached
        } finally {
            if (overlayView === view) {
                overlayView = null
                isShowing = false
            }
        }
    }

    fun extractTelemetry(batteryIntent: Intent?, isTestPreview: Boolean): SuperVoocAnimationView.Telemetry {
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
            batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }

        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isActuallyPlugged = plugged != 0
        val voltageRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageVolts = when {
            voltageRaw > 100_000 -> voltageRaw / 1_000_000f
            voltageRaw > 100 -> voltageRaw / 1000f
            voltageRaw in 1..100 -> voltageRaw.toFloat()
            else -> 0f
        }

        val rawCurrentNow = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val rawCurrentAvg = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        val chosenRawCurrent = when {
            rawCurrentNow != 0 && rawCurrentNow != Int.MIN_VALUE -> rawCurrentNow
            rawCurrentAvg != 0 && rawCurrentAvg != Int.MIN_VALUE -> rawCurrentAvg
            else -> 0
        }
        val absCurrent = abs(chosenRawCurrent)
        val measuredCurrentMa = when {
            absCurrent == 0 || absCurrent == Int.MIN_VALUE -> 0f
            absCurrent >= 20_000 -> absCurrent / 1000f
            else -> absCurrent.toFloat()
        }

        val useSimulatedPreview = isTestPreview && !isActuallyPlugged
        val effectiveCurrentMa = if (useSimulatedPreview && measuredCurrentMa <= 0f) {
            6500f
        } else {
            measuredCurrentMa
        }
        val effectiveVoltage = if (voltageVolts > 0f) {
            voltageVolts
        } else if (useSimulatedPreview) {
            10.0f
        } else {
            0f
        }

        val effectiveWattage = if (effectiveVoltage > 0f && effectiveCurrentMa > 0f) {
            effectiveVoltage * (effectiveCurrentMa / 1000f)
        } else if (useSimulatedPreview) {
            65.0f
        } else {
            0f
        }

        val tier = if (useSimulatedPreview) {
            SuperVoocAnimationView.ChargingTier.SUPERVOOC
        } else {
            classifyTier(
                wattage = effectiveWattage,
                currentMa = effectiveCurrentMa,
                voltageMv = if (voltageRaw > 100_000) voltageRaw / 1000 else voltageRaw,
                plugged = plugged
            )
        }

        val (etaText, estimatedMs) = computeEta(pct, effectiveCurrentMa, useSimulatedPreview)
        val ratePerSec = if (pct < 100 && estimatedMs > 0L) {
            ((100f - pct) / (estimatedMs / 1000f)).coerceIn(0.014f, 0.12f)
        } else {
            0f
        }

        return SuperVoocAnimationView.Telemetry(
            batteryPercent = pct,
            tier = tier,
            wattage = effectiveWattage,
            currentMa = effectiveCurrentMa.roundToInt(),
            voltageVolts = effectiveVoltage,
            etaText = etaText,
            isTestPreview = useSimulatedPreview,
            estimatedRatePerSec = ratePerSec
        )
    }

    private fun computeEta(percent: Int, currentMa: Float, isSimulatedPreview: Boolean): Pair<String, Long> {
        if (percent >= 100) return "Fully Charged" to 0L

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val remainingMs = batteryManager.computeChargeTimeRemaining()
            if (remainingMs > 0L) {
                return formatDurationMs(remainingMs) to remainingMs
            }
        }

        val chargeCounterUah = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val remainingMah = if (chargeCounterUah > 0 && percent in 1..99) {
            val currentMah = chargeCounterUah / 1000.0
            val fullMah = currentMah / (percent / 100.0)
            (fullMah - currentMah).coerceAtLeast(50.0)
        } else {
            4500.0 * ((100 - percent) / 100.0)
        }

        val effectiveMa = when {
            currentMa >= 300f -> currentMa.toDouble()
            isSimulatedPreview -> 5500.0
            else -> 1800.0
        }

        val hoursRemaining = remainingMah / effectiveMa
        val estimatedMs = (hoursRemaining * 3_600_000.0).roundToLong().coerceAtLeast(60_000L)
        return formatDurationMs(estimatedMs) to estimatedMs
    }

    companion object {
        const val TELEMETRY_REFRESH_MS = 400L
        fun classifyTier(
            wattage: Float,
            currentMa: Float,
            voltageMv: Int,
            plugged: Int
        ): SuperVoocAnimationView.ChargingTier {
            return when {
                wattage >= 30f || currentMa >= 4500f ||
                    (voltageMv >= 10_000 && plugged == BatteryManager.BATTERY_PLUGGED_AC) ->
                    SuperVoocAnimationView.ChargingTier.SUPERVOOC
                wattage >= 10f || currentMa >= 1500f ||
                    (voltageMv >= 7_000 && plugged == BatteryManager.BATTERY_PLUGGED_AC) ->
                    SuperVoocAnimationView.ChargingTier.FAST_CHARGING
                else -> SuperVoocAnimationView.ChargingTier.CHARGING
            }
        }

        fun formatDurationMs(ms: Long): String {
            val totalMinutes = (ms / 60_000L).coerceAtLeast(1L)
            val hours = totalMinutes / 60L
            val mins = totalMinutes % 60L
            return when {
                hours > 0 && mins > 0 -> "Full in ~${hours}h ${mins}m"
                hours > 0 -> "Full in ~${hours}h"
                else -> "Full in ~${mins} min"
            }
        }
    }
}
