package com.example

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SuperVoocAnimationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class ChargingTier(val label: String) {
        SUPERVOOC("SUPERVOOC"),
        FAST_CHARGING("FAST CHARGING"),
        CHARGING("CHARGING")
    }

    data class Telemetry(
        val batteryPercent: Int = 50,
        val tier: ChargingTier = ChargingTier.SUPERVOOC,
        val wattage: Float = 0f,
        val currentMa: Int = 0,
        val voltageVolts: Float = 0f,
        val etaText: String = "Calculating...",
        val isTestPreview: Boolean = false
    )

    private data class EnergyParticle(
        val laneOffset: Float,
        val speedFactor: Float,
        val phaseOffset: Float,
        val radiusDp: Float,
        val isCyan: Boolean
    )

    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private var telemetry = Telemetry()
    private var displayPercent = 50.0
    private var lastTickMs = SystemClock.elapsedRealtime()
    private var startTimeMs = SystemClock.elapsedRealtime()
    private var animPhase = 0f

    private var animator: ValueAnimator? = null

    private val particles = List(22) { index ->
        val spread = ((index % 11) - 5) / 5f
        EnergyParticle(
            laneOffset = spread * 0.95f,
            speedFactor = 0.75f + (index % 5) * 0.16f,
            phaseOffset = (index * 0.137f) % 1f,
            radiusDp = 2.2f + (index % 4) * 1.1f,
            isCyan = index % 3 == 0
        )
    }

    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val portGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val coreFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E6070D0B")
    }
    private val coreRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = Color.parseColor("#5500E676")
    }
    private val streamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shockwavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val percentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }
    private val decimalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF00E5FF")
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF00E676")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        letterSpacing = 0.14f
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2A00E676")
    }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = Color.parseColor("#9900E676")
    }
    private val etaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8E6F2EC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val metricsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF8FB3A4")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#88A7BDB3")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FF00E5FF")
    }

    private val outerRect = RectF()
    private val innerRect = RectF()
    private val badgeRect = RectF()
    private val streamPath = Path()
    private val boltPath = Path()
    private val outerMatrix = Matrix()
    private val innerMatrix = Matrix()

    private var outerSweep: SweepGradient? = null
    private var innerSweep: SweepGradient? = null
    private var streamGradient: LinearGradient? = null
    private var lastWidth = 0
    private var lastHeight = 0

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        isClickable = true
        isFocusable = false
        percentPaint.textSize = sp(40f)
        decimalPaint.textSize = sp(22f)
        badgeTextPaint.textSize = sp(13f)
        etaPaint.textSize = sp(15f)
        metricsPaint.textSize = sp(13f)
        hintPaint.textSize = sp(12f)
        particlePaint.maskFilter = BlurMaskFilter(dp(4f), BlurMaskFilter.Blur.NORMAL)
    }

    fun updateTelemetry(newTelemetry: Telemetry) {
        val prevLevel = telemetry.batteryPercent
        telemetry = newTelemetry
        val targetMin = newTelemetry.batteryPercent.toDouble()
        if (newTelemetry.batteryPercent > prevLevel) {
            if (displayPercent < targetMin) {
                displayPercent = targetMin
            }
        } else if (newTelemetry.batteryPercent < prevLevel || displayPercent < targetMin) {
            displayPercent = targetMin
        } else if (!newTelemetry.isTestPreview && displayPercent >= targetMin + 1.0) {
            displayPercent = targetMin
        }
        invalidate()
    }

    fun startAnimation() {
        startTimeMs = SystemClock.elapsedRealtime()
        lastTickMs = startTimeMs
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener { va ->
                animPhase = va.animatedValue as Float
                advanceDecimalProgress()
                invalidate()
            }
            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    private fun advanceDecimalProgress() {
        val now = SystemClock.elapsedRealtime()
        val dtSec = ((now - lastTickMs).coerceIn(0L, 250L)) / 1000.0
        lastTickMs = now

        val floorPct = telemetry.batteryPercent.toDouble()
        if (floorPct >= 100.0) {
            displayPercent = 100.0
            return
        }

        // Smooth hundredths progression (e.g., 48.23% -> 48.24% -> 48.25%)
        val ratePerSec = when {
            telemetry.isTestPreview -> 0.045
            telemetry.wattage >= 30f -> 0.038
            telemetry.wattage >= 15f -> 0.028
            else -> 0.020
        }
        val maxPct = if (telemetry.isTestPreview) 100.0 else (floorPct + 0.99)
        displayPercent = (displayPercent + ratePerSec * dtSec).coerceAtMost(maxPct)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        lastWidth = w
        lastHeight = h

        val cx = w * 0.5f
        val cy = h * 0.44f
        val turbineRadius = min(w, h) * 0.27f

        backdropPaint.shader = RadialGradient(
            cx,
            cy,
            maxOf(w, h) * 0.85f,
            intArrayOf(
                Color.parseColor("#EB061611"),
                Color.parseColor("#F5030807"),
                Color.parseColor("#FA010303")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        auraPaint.shader = RadialGradient(
            cx,
            cy,
            turbineRadius * 1.65f,
            intArrayOf(
                Color.parseColor("#4400E676"),
                Color.parseColor("#2400E5FF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.2f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )

        portGlowPaint.shader = RadialGradient(
            cx,
            h.toFloat(),
            w * 0.42f,
            intArrayOf(
                Color.parseColor("#AA00E676"),
                Color.parseColor("#4400E5FF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )

        outerSweep = SweepGradient(
            cx,
            cy,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor("#FF00E676"),
                Color.parseColor("#FF00E5FF"),
                Color.parseColor("#6600E676"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.25f, 0.55f, 0.8f, 1f)
        )

        innerSweep = SweepGradient(
            cx,
            cy,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor("#FF00E5FF"),
                Color.parseColor("#FF69F0AE"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f)
        )

        streamGradient = LinearGradient(
            cx,
            h.toFloat(),
            cx,
            cy + turbineRadius * 0.75f,
            intArrayOf(
                Color.parseColor("#CC00E676"),
                Color.parseColor("#AA00E5FF"),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.44f
        val turbineRadius = min(w, h) * 0.27f
        val innerRadius = turbineRadius * 0.84f

        // 1. Deep obsidian ambient backdrop + turbine & USB-C port glow
        canvas.drawRect(0f, 0f, w, h, backdropPaint)
        canvas.drawCircle(cx, cy, turbineRadius * 1.65f, auraPaint)
        canvas.drawCircle(cx, h, w * 0.42f, portGlowPaint)

        // 2. Entry shockwave pulse during first 900ms
        val elapsedMs = SystemClock.elapsedRealtime() - startTimeMs
        if (elapsedMs in 0..950) {
            val t = elapsedMs / 950f
            val waveRadius = turbineRadius * (0.7f + t * 1.45f)
            shockwavePaint.strokeWidth = dp(4f * (1f - t) + 1f)
            shockwavePaint.color = Color.argb(((1f - t) * 180).toInt(), 0, 229, 255)
            canvas.drawCircle(cx, cy, waveRadius, shockwavePaint)
        }

        // 3. Rising emerald & cyan energy streams from bottom USB port into turbine ring
        drawEnergyStreams(canvas, cx, cy, w, h, turbineRadius)

        // 4. Central rotating turbine rings
        outerRect.set(cx - turbineRadius, cy - turbineRadius, cx + turbineRadius, cy + turbineRadius)
        innerRect.set(cx - innerRadius, cy - innerRadius, cx + innerRadius, cy + innerRadius)

        val outerAngle = animPhase * 360f
        val innerAngle = -animPhase * 540f

        outerSweep?.let { shader ->
            outerMatrix.setRotate(outerAngle, cx, cy)
            shader.setLocalMatrix(outerMatrix)
            outerRingPaint.shader = shader
            outerRingPaint.strokeWidth = dp(8f)
            canvas.drawArc(outerRect, 0f, 360f, false, outerRingPaint)
        }

        innerSweep?.let { shader ->
            innerMatrix.setRotate(innerAngle, cx, cy)
            shader.setLocalMatrix(innerMatrix)
            innerRingPaint.shader = shader
            innerRingPaint.strokeWidth = dp(4f)
            canvas.drawArc(innerRect, 0f, 360f, false, innerRingPaint)
        }

        // 5. Precision radial turbine tick marks
        drawTurbineTicks(canvas, cx, cy, turbineRadius * 0.92f, outerAngle * 0.5f)

        // 6. Central dark core + rim
        val coreRadius = turbineRadius * 0.76f
        canvas.drawCircle(cx, cy, coreRadius, coreFillPaint)
        canvas.drawCircle(cx, cy, coreRadius, coreRimPaint)

        // 7. Crisp lightning bolt above percentage
        drawBoltIcon(canvas, cx, cy - coreRadius * 0.50f, dp(13f))

        // 8. Smooth decimal percentage readout (e.g., 74.38%)
        val intPart = displayPercent.toInt().coerceIn(0, 100)
        val fracPart = ((displayPercent - intPart) * 100).toInt().coerceIn(0, 99)
        val intStr = intPart.toString()
        val fracStr = if (intPart >= 100) ".00%" else String.format(".%02d%%", fracPart)

        val intWidth = percentPaint.measureText(intStr)
        val fracWidth = decimalPaint.measureText(fracStr)
        val totalWidth = intWidth + fracWidth
        val textCenterY = cy + dp(12f)
        val intCenterX = cx - (totalWidth * 0.5f) + (intWidth * 0.5f)
        val fracStartX = cx - (totalWidth * 0.5f) + intWidth

        canvas.drawText(intStr, intCenterX, textCenterY, percentPaint)
        canvas.drawText(fracStr, fracStartX, textCenterY, decimalPaint)

        // 9. Dynamic charging tier badge inside/below core
        val tierTitle = if (telemetry.isTestPreview) {
            "${telemetry.tier.label} • PREVIEW"
        } else {
            telemetry.tier.label
        }
        when (telemetry.tier) {
            ChargingTier.SUPERVOOC -> {
                badgeTextPaint.color = Color.parseColor("#FF00E676")
                badgeBgPaint.color = Color.parseColor("#2A00E676")
                badgeBorderPaint.color = Color.parseColor("#AA00E676")
            }
            ChargingTier.FAST_CHARGING -> {
                badgeTextPaint.color = Color.parseColor("#FF00E5FF")
                badgeBgPaint.color = Color.parseColor("#2A00E5FF")
                badgeBorderPaint.color = Color.parseColor("#AA00E5FF")
            }
            ChargingTier.CHARGING -> {
                badgeTextPaint.color = Color.parseColor("#FFB9F6CA")
                badgeBgPaint.color = Color.parseColor("#24B9F6CA")
                badgeBorderPaint.color = Color.parseColor("#77B9F6CA")
            }
        }

        val badgeTextWidth = badgeTextPaint.measureText(tierTitle)
        val badgePadH = dp(18f)
        val badgeH = dp(30f)
        val badgeY = cy + turbineRadius + dp(34f)
        badgeRect.set(
            cx - badgeTextWidth * 0.5f - badgePadH,
            badgeY - badgeH * 0.5f,
            cx + badgeTextWidth * 0.5f + badgePadH,
            badgeY + badgeH * 0.5f
        )
        canvas.drawRoundRect(badgeRect, badgeH * 0.5f, badgeH * 0.5f, badgeBgPaint)
        canvas.drawRoundRect(badgeRect, badgeH * 0.5f, badgeH * 0.5f, badgeBorderPaint)
        val badgeBaseline = badgeY - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText(tierTitle, cx, badgeBaseline, badgeTextPaint)

        // 10. Estimated time remaining + live wattage & mA current telemetry
        canvas.drawText(telemetry.etaText, cx, badgeY + dp(44f), etaPaint)

        val metricsLine = buildString {
            append(String.format("%.1f W", telemetry.wattage))
            append("  •  ")
            append("${telemetry.currentMa} mA")
            if (telemetry.voltageVolts > 0f) {
                append(String.format("  •  %.2f V", telemetry.voltageVolts))
            }
        }
        canvas.drawText(metricsLine, cx, badgeY + dp(70f), metricsPaint)

        // 11. Subtle dismiss hint above nav bar
        canvas.drawText("Tap anywhere or unplug to dismiss", cx, h - dp(44f), hintPaint)
    }

    private fun drawEnergyStreams(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        turbineRadius: Float
    ) {
        val targetY = cy + turbineRadius * 0.88f
        streamPaint.shader = streamGradient

        // 5 flowing spline ribbons converging from USB-C port into turbine
        for (i in -2..2) {
            val offset = i * w * 0.085f
            val wave = sin(animPhase * 2f * PI + i * 0.9).toFloat() * dp(12f)
            streamPath.reset()
            streamPath.moveTo(cx + offset * 0.18f, h)
            streamPath.cubicTo(
                cx + offset * 0.9f + wave,
                h * 0.82f,
                cx + offset * 0.75f - wave,
                h * 0.66f,
                cx + offset * 0.42f,
                targetY
            )
            streamPaint.strokeWidth = dp(2.2f - kotlin.math.abs(i) * 0.3f)
            streamPaint.alpha = 145 - kotlin.math.abs(i) * 28
            canvas.drawPath(streamPath, streamPaint)
        }

        // 22 luminous upward-flowing energy particles
        for (p in particles) {
            val progress = (animPhase * p.speedFactor + p.phaseOffset) % 1f
            val py = h - progress * (h - targetY + dp(18f))
            val spreadScale = (1f - progress * 0.68f)
            val px = cx + p.laneOffset * (w * 0.24f) * spreadScale +
                sin((progress * 6.28f + p.phaseOffset * 6.28f).toDouble()).toFloat() * dp(6f)
            val alpha = (sin(progress * PI) * 235).toInt().coerceIn(0, 255)
            particlePaint.color = if (p.isCyan) {
                Color.argb(alpha, 0, 229, 255)
            } else {
                Color.argb(alpha, 0, 230, 118)
            }
            canvas.drawCircle(px, py, dp(p.radiusDp * (1f - progress * 0.35f)), particlePaint)
        }
    }

    private fun drawTurbineTicks(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        rotationDeg: Float
    ) {
        val count = 36
        for (i in 0 until count) {
            val deg = rotationDeg + i * (360f / count)
            val rad = Math.toRadians(deg.toDouble())
            val isMajor = i % 3 == 0
            val len = if (isMajor) dp(7f) else dp(4f)
            val rOuter = radius
            val rInner = radius - len
            val x1 = cx + (cos(rad) * rInner).toFloat()
            val y1 = cy + (sin(rad) * rInner).toFloat()
            val x2 = cx + (cos(rad) * rOuter).toFloat()
            val y2 = cy + (sin(rad) * rOuter).toFloat()
            tickPaint.strokeWidth = if (isMajor) dp(2f) else dp(1.2f)
            tickPaint.color = if (isMajor) Color.parseColor("#AA00E5FF") else Color.parseColor("#5500E676")
            canvas.drawLine(x1, y1, x2, y2, tickPaint)
        }
    }

    private fun drawBoltIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        boltPath.reset()
        boltPath.moveTo(cx + size * 0.15f, cy - size)
        boltPath.lineTo(cx - size * 0.55f, cy + size * 0.12f)
        boltPath.lineTo(cx - size * 0.02f, cy + size * 0.12f)
        boltPath.lineTo(cx - size * 0.18f, cy + size)
        boltPath.lineTo(cx + size * 0.55f, cy - size * 0.12f)
        boltPath.lineTo(cx + size * 0.02f, cy - size * 0.12f)
        boltPath.close()
        canvas.drawPath(boltPath, boltPaint)
    }
}
