package com.example

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale

class NetworkSpeedManager(
    private val context: Context,
    private val prefs: AppPreferences,
    private val useAccessibilityOverlay: Boolean = false
) {
    data class SpeedDisplay(
        val fullText: String,
        val valueText: String,
        val unitText: String
    ) {
        val stackedText: String
            get() = "$valueText\n$unitText"
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val wallpaperManager = WallpaperManager.getInstance(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var statusView: TextView? = null
    private var statusParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    private var wallpaperListenerRegistered = false

    private var lastTotalBytes: Long = -1L
    private var lastSampleTimeNs: Long = -1L
    private var lastDisplayText: String = ""
    private var lastOffsetXPx: Int = -1
    private var lastOffsetYPx: Int = -1
    private var lastUseWhiteText: Boolean? = null
    private var networkCallbackRegistered = false

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post { updateAutoPositionIfNeeded() }
        }

        override fun onLost(network: Network) {
            mainHandler.post { updateAutoPositionIfNeeded() }
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            mainHandler.post { updateAutoPositionIfNeeded() }
        }
    }

    private val wallpaperColorsListener =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            WallpaperManager.OnColorsChangedListener { _, which ->
                if ((which and WallpaperManager.FLAG_SYSTEM) != 0) {
                    updateContrast()
                }
            }
        } else {
            null
        }

    fun resetTrafficBaseline() {
        lastTotalBytes = readTotalRxTxBytes()
        lastSampleTimeNs = SystemClock.elapsedRealtimeNanos()
    }

    fun sampleBytesPerSecond(): Long {
        val currentTotal = readTotalRxTxBytes()
        val nowNs = SystemClock.elapsedRealtimeNanos()

        if (currentTotal < 0L) {
            lastTotalBytes = -1L
            lastSampleTimeNs = nowNs
            return 0L
        }

        if (lastTotalBytes < 0L || lastSampleTimeNs < 0L) {
            lastTotalBytes = currentTotal
            lastSampleTimeNs = nowNs
            return 0L
        }

        val elapsedNs = (nowNs - lastSampleTimeNs).coerceAtLeast(1_000_000L)
        val deltaBytes = (currentTotal - lastTotalBytes).coerceAtLeast(0L)

        lastTotalBytes = currentTotal
        lastSampleTimeNs = nowNs

        return ((deltaBytes.toDouble() * 1_000_000_000.0) / elapsedNs.toDouble()).toLong()
    }

    private fun readTotalRxTxBytes(): Long {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val validRx = if (rx == TrafficStats.UNSUPPORTED.toLong() || rx < 0L) -1L else rx
        val validTx = if (tx == TrafficStats.UNSUPPORTED.toLong() || tx < 0L) -1L else tx
        return when {
            validRx >= 0L && validTx >= 0L -> validRx + validTx
            validRx >= 0L -> validRx
            validTx >= 0L -> validTx
            else -> -1L
        }
    }

    private fun canDraw(): Boolean = useAccessibilityOverlay || Settings.canDrawOverlays(context)

    private val overlayWindowType: Int
        get() = if (useAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

    fun syncStatusVisibility(shouldShow: Boolean, currentSpeed: SpeedDisplay) {
        if (shouldShow && canDraw()) {
            if (!isAttached) {
                attachStatusView(currentSpeed)
            } else {
                updateStatusText(currentSpeed.stackedText)
                updateAutoPositionIfNeeded()
                updateContrast()
            }
        } else {
            detachStatusView()
        }
    }

    fun updateAutoPositionIfNeeded() {
        val view = statusView ?: return
        val params = statusParams ?: return
        if (!isAttached) return

        val (xPx, yPx) = computeAutoStatusBarOffsetPx()
        if (xPx == lastOffsetXPx && yPx == lastOffsetYPx) return

        lastOffsetXPx = xPx
        lastOffsetYPx = yPx
        params.x = xPx
        params.y = yPx
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
            // Safe ignore if view was detached concurrently
        }
    }

    fun updateContrast() {
        val view = statusView ?: return
        applyAutoContrastStyle(view)
    }

    private fun attachStatusView(initialSpeed: SpeedDisplay) {
        if (isAttached || !canDraw()) return

        val textView = TextView(context).apply {
            text = initialSpeed.stackedText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
            setLineSpacing(0f, 0.86f)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            background = null
            setPadding(dpToPx(2), 0, dpToPx(2), 0)
            applyAutoContrastStyle(this)
        }

        val (xPx, yPx) = computeAutoStatusBarOffsetPx()
        lastOffsetXPx = xPx
        lastOffsetYPx = yPx

        val flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = xPx
            y = yPx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(textView, params)
            statusView = textView
            statusParams = params
            lastDisplayText = initialSpeed.stackedText
            isAttached = true
            registerWallpaperListener()
            registerNetworkCallback()
        } catch (_: Exception) {
            statusView = null
            statusParams = null
            isAttached = false
        }
    }

    private fun updateStatusText(stackedText: String) {
        if (stackedText == lastDisplayText && statusView?.text?.toString() == stackedText) return
        lastDisplayText = stackedText
        statusView?.text = stackedText
    }

    fun detachStatusView() {
        unregisterWallpaperListener()
        unregisterNetworkCallback()
        val view = statusView ?: return
        try {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            }
        } catch (_: Exception) {
            // Safe ignore
        } finally {
            statusView = null
            statusParams = null
            isAttached = false
            lastDisplayText = ""
            lastOffsetXPx = -1
            lastOffsetYPx = -1
            lastUseWhiteText = null
        }
    }

    private fun computeAutoStatusBarOffsetPx(): Pair<Int, Int> {
        val isWifiConnected = isWifiActive()
        val activeSims = getActiveSimCount()
        val autoOffsetXDp = computeRightOffsetDp(activeSims = activeSims, wifiConnected = isWifiConnected)
        val totalOffsetXDp = (autoOffsetXDp + prefs.manualAdjustXDp).coerceAtLeast(24)

        val statusBarHeightPx = getStatusBarHeightPx()
        val speedViewHeightPx = dpToPx(20)
        val autoOffsetYPx = ((statusBarHeightPx - speedViewHeightPx) / 2).coerceAtLeast(dpToPx(2))
        val totalOffsetYPx = (autoOffsetYPx + dpToPx(prefs.manualAdjustYDp)).coerceAtLeast(0)

        return dpToPx(totalOffsetXDp) to totalOffsetYPx
    }

    private fun getActiveSimCount(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                telephonyManager.activeModemCount.coerceIn(1, 2)
            } else {
                @Suppress("DEPRECATION")
                telephonyManager.phoneCount.coerceIn(1, 2)
            }
        } catch (_: Exception) {
            1
        }
    }

    private fun isWifiActive(): Boolean {
        return try {
            val activeNetwork = connectivityManager.activeNetwork ?: return false
            val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Exception) {
            false
        }
    }

    private fun getStatusBarHeightPx(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windowManager.currentWindowMetrics.windowInsets
            val barInsets = insets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.statusBars()
            )
            if (barInsets.top > 0) return barInsets.top
        }
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dpToPx(28)
    }

    private fun applyAutoContrastStyle(textView: TextView) {
        val nightFlags =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isSystemDarkMode = nightFlags == Configuration.UI_MODE_NIGHT_YES

        val wallpaperSupportsDarkText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                val colors = wallpaperManager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                colors != null && (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }

        // White text on dark/black backgrounds; black text on light/white backgrounds
        val useWhiteText = isSystemDarkMode || !wallpaperSupportsDarkText
        val resolvedWhite = if (useWhiteText && isSystemDarkMode) {
            true
        } else if (!isSystemDarkMode && wallpaperSupportsDarkText) {
            false
        } else {
            isSystemDarkMode
        }

        if (lastUseWhiteText == resolvedWhite) return
        lastUseWhiteText = resolvedWhite

        if (resolvedWhite) {
            textView.setTextColor(Color.parseColor("#F5FFFFFF"))
            textView.setShadowLayer(1.5f, 0f, 0.5f, Color.parseColor("#66000000"))
        } else {
            textView.setTextColor(Color.parseColor("#EB000000"))
            textView.setShadowLayer(0.8f, 0f, 0.5f, Color.parseColor("#33FFFFFF"))
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        try {
            connectivityManager.registerDefaultNetworkCallback(defaultNetworkCallback)
            networkCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        try {
            connectivityManager.unregisterNetworkCallback(defaultNetworkCallback)
        } catch (_: Exception) {
        }
        networkCallbackRegistered = false
    }

    private fun registerWallpaperListener() {
        if (wallpaperListenerRegistered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && wallpaperColorsListener != null) {
            try {
                wallpaperManager.addOnColorsChangedListener(wallpaperColorsListener, mainHandler)
                wallpaperListenerRegistered = true
            } catch (_: Exception) {
            }
        }
    }

    private fun unregisterWallpaperListener() {
        if (!wallpaperListenerRegistered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && wallpaperColorsListener != null) {
            try {
                wallpaperManager.removeOnColorsChangedListener(wallpaperColorsListener)
            } catch (_: Exception) {
            }
        }
        wallpaperListenerRegistered = false
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val KB = 1_024L
        private const val MB = 1_048_576L
        private const val GB = 1_073_741_824L

        fun computeRightOffsetDp(activeSims: Int, wifiConnected: Boolean): Int {
            val baseRightBatteryDp = 56
            val wifiIconDp = if (wifiConnected) 20 else 0
            val simClusterDp = if (activeSims >= 2) 56 else 34
            return baseRightBatteryDp + wifiIconDp + simClusterDp
        }

        fun formatSpeed(bytesPerSec: Long): SpeedDisplay {
            val safeBytes = bytesPerSec.coerceAtLeast(0L)
            return when {
                safeBytes < KB -> SpeedDisplay(
                    fullText = "0 KB/s",
                    valueText = "0",
                    unitText = "KB/s"
                )
                safeBytes < MB -> {
                    val kb = safeBytes / KB
                    SpeedDisplay(
                        fullText = "$kb KB/s",
                        valueText = kb.toString(),
                        unitText = "KB/s"
                    )
                }
                safeBytes < GB -> {
                    val mb = safeBytes / MB.toDouble()
                    val numStr = if (mb < 10.0) {
                        String.format(Locale.US, "%.2f", mb)
                    } else {
                        String.format(Locale.US, "%.1f", mb)
                    }
                    SpeedDisplay(
                        fullText = "$numStr MB/s",
                        valueText = numStr,
                        unitText = "MB/s"
                    )
                }
                else -> {
                    val gb = safeBytes / GB.toDouble()
                    val numStr = if (gb < 10.0) {
                        String.format(Locale.US, "%.2f", gb)
                    } else {
                        String.format(Locale.US, "%.1f", gb)
                    }
                    SpeedDisplay(
                        fullText = "$numStr GB/s",
                        valueText = numStr,
                        unitText = "GB/s"
                    )
                }
            }
        }
    }
}
