package com.example

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.TrafficStats
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.graphics.drawable.IconCompat
import java.util.Locale

class NetworkSpeedManager(
    private val context: Context,
    private val prefs: AppPreferences
) {
    data class SpeedDisplay(
        val fullText: String,
        val valueText: String,
        val unitText: String
    )

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var pillView: TextView? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var isPillAttached = false

    private var lastTotalBytes: Long = -1L
    private var lastSampleTimeMs: Long = -1L
    private var lastDisplayText: String = ""

    private val iconValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private val iconUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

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

    fun syncPillVisibility(shouldShow: Boolean, currentSpeed: SpeedDisplay) {
        if (shouldShow && Settings.canDrawOverlays(context)) {
            if (!isPillAttached) {
                attachPill(currentSpeed)
            } else {
                updatePillText(currentSpeed.fullText)
            }
        } else {
            detachPill()
        }
    }

    fun updatePillPosition() {
        val view = pillView ?: return
        val params = pillParams ?: return
        if (!isPillAttached) return

        params.x = dpToPx(prefs.statusBarOffsetX)
        params.y = dpToPx(prefs.statusBarOffsetY)
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
            // Safe ignore if view was detached concurrently
        }
    }

    fun updatePillContrast() {
        val view = pillView ?: return
        applyContrastStyle(view)
    }

    private fun attachPill(initialSpeed: SpeedDisplay) {
        if (isPillAttached || !Settings.canDrawOverlays(context)) return

        val textView = TextView(context).apply {
            text = initialSpeed.fullText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            val padH = dpToPx(7)
            val padV = dpToPx(2)
            setPadding(padH, padV, padH, padV)
            applyContrastStyle(this)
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
            gravity = Gravity.TOP or Gravity.START
            x = dpToPx(prefs.statusBarOffsetX)
            y = dpToPx(prefs.statusBarOffsetY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(textView, params)
            pillView = textView
            pillParams = params
            isPillAttached = true
        } catch (_: Exception) {
            pillView = null
            pillParams = null
            isPillAttached = false
        }
    }

    private fun updatePillText(text: String) {
        if (text == lastDisplayText && pillView?.text?.toString() == text) return
        lastDisplayText = text
        pillView?.text = text
    }

    fun detachPill() {
        val view = pillView ?: return
        try {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            }
        } catch (_: Exception) {
            // Safe ignore
        } finally {
            pillView = null
            pillParams = null
            isPillAttached = false
        }
    }

    private fun applyContrastStyle(textView: TextView) {
        val nightModeFlags =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isNight = nightModeFlags == Configuration.UI_MODE_NIGHT_YES

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(10).toFloat()
            if (isNight) {
                setColor(Color.parseColor("#880B1310"))
                setStroke(dpToPx(1).coerceAtLeast(1), Color.parseColor("#5500E676"))
            } else {
                setColor(Color.parseColor("#B8FFFFFF"))
                setStroke(dpToPx(1).coerceAtLeast(1), Color.parseColor("#4400695C"))
            }
        }
        textView.background = bg
        if (isNight) {
            textView.setTextColor(Color.parseColor("#FFF2FAF6"))
            textView.setShadowLayer(2f, 0f, 1f, Color.parseColor("#AA000000"))
        } else {
            textView.setTextColor(Color.parseColor("#FF0A1411"))
            textView.setShadowLayer(1f, 0f, 0.5f, Color.parseColor("#55FFFFFF"))
        }
    }

    fun createSpeedNotificationIcon(speed: SpeedDisplay): IconCompat {
        val size = 72
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val valStr = speed.valueText
        iconValuePaint.textSize = when {
            valStr.length >= 4 -> 26f
            valStr.length == 3 -> 32f
            else -> 36f
        }
        iconUnitPaint.textSize = 20f

        val cx = size * 0.5f
        canvas.drawText(valStr, cx, 36f, iconValuePaint)
        canvas.drawText(speed.unitText, cx, 62f, iconUnitPaint)

        val nativeIcon = Icon.createWithBitmap(bitmap)
        return IconCompat.createFromIcon(context, nativeIcon)
            ?: IconCompat.createWithBitmap(bitmap)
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
