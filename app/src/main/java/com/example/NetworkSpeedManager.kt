package com.example

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.net.TrafficStats
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale

class NetworkSpeedManager(
    private val context: Context,
    private val prefs: AppPreferences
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

    private var statusView: TextView? = null
    private var statusParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    private var lastTotalBytes: Long = -1L
    private var lastSampleTimeMs: Long = -1L
    private var lastDisplayText: String = ""

    fun resetTrafficBaseline() {
        lastTotalBytes = readTotalRxTxBytes()
        lastSampleTimeMs = SystemClock.elapsedRealtime()
    }

    fun sampleBytesPerSecond(): Long {
        val currentTotal = readTotalRxTxBytes()
        val now = SystemClock.elapsedRealtime()

        if (currentTotal < 0L) {
            lastTotalBytes = -1L
            lastSampleTimeMs = now
            return 0L
        }

        if (lastTotalBytes < 0L || lastSampleTimeMs < 0L) {
            lastTotalBytes = currentTotal
            lastSampleTimeMs = now
            return 0L
        }

        val elapsedMs = (now - lastSampleTimeMs).coerceAtLeast(1L)
        val deltaBytes = (currentTotal - lastTotalBytes).coerceAtLeast(0L)

        lastTotalBytes = currentTotal
        lastSampleTimeMs = now

        return (deltaBytes * 1000L) / elapsedMs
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

    fun syncStatusVisibility(shouldShow: Boolean, currentSpeed: SpeedDisplay) {
        if (shouldShow && Settings.canDrawOverlays(context)) {
            if (!isAttached) {
                attachStatusView(currentSpeed)
            } else {
                updateStatusText(currentSpeed.stackedText)
            }
        } else {
            detachStatusView()
        }
    }

    fun updatePosition() {
        val view = statusView ?: return
        val params = statusParams ?: return
        if (!isAttached) return

        params.x = dpToPx(prefs.statusBarOffsetX)
        params.y = dpToPx(prefs.statusBarOffsetY)
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
            // Safe ignore if view was detached concurrently
        }
    }

    fun updateContrast() {
        val view = statusView ?: return
        applyNativeStatusBarStyle(view)
    }

    private fun attachStatusView(initialSpeed: SpeedDisplay) {
        if (isAttached || !Settings.canDrawOverlays(context)) return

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
            applyNativeStatusBarStyle(this)
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Anchored on top-right so offsetX pushes it cleanly to the left of signal/network towers
            gravity = Gravity.TOP or Gravity.END
            x = dpToPx(prefs.statusBarOffsetX)
            y = dpToPx(prefs.statusBarOffsetY)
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
        }
    }

    private fun applyNativeStatusBarStyle(textView: TextView) {
        val useLightText = when (prefs.statusBarContrastMode) {
            AppPreferences.CONTRAST_LIGHT -> true
            AppPreferences.CONTRAST_DARK -> false
            else -> {
                val nightFlags =
                    context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightFlags == Configuration.UI_MODE_NIGHT_YES
            }
        }

        if (useLightText) {
            textView.setTextColor(Color.parseColor("#F2FFFFFF"))
            textView.setShadowLayer(1.5f, 0f, 0.5f, Color.parseColor("#66000000"))
        } else {
            textView.setTextColor(Color.parseColor("#E6111111"))
            textView.setShadowLayer(1f, 0f, 0.5f, Color.parseColor("#44FFFFFF"))
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val KB = 1_024L
        private const val MB = 1_048_576L
        private const val GB = 1_073_741_824L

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
