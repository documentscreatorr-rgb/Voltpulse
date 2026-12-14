package com.example

import android.animation.ValueAnimator
import android.content.Context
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SuperVoocAnimationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class AnimationStyle(val id: Int) {
        SUPERVOOC_TURBINE(0),
        HYPERWAVE_LIQUID(1),
        WARP_REACTOR(2),
        SOLAR_PULSE(3),
        DARK_CIRCLE(4);

        companion object {
            fun fromId(id: Int): AnimationStyle =
                entries.firstOrNull { it.id == id } ?: SUPERVOOC_TURBINE
        }
    }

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
        val isTestPreview: Boolean = false,
        val estimatedRatePerSec: Float = 0f
    )

    private data class EnergyParticle(
        val laneOffset: Float,
        val speedFactor: Float,
        val phaseOffset: Float,
        val radiusDp: Float,
        val isAccent: Boolean
    )

    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private var currentStyle = AnimationStyle.SUPERVOOC_TURBINE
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
            isAccent = index % 3 == 0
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
    private val waveFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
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
    private val wavePath = Path()
    private val clipPath = Path()
    private val boltPath = Path()
    private val outerMatrix = Matrix()
    private val innerMatrix = Matrix()

    private var outerSweep: SweepGradient? = null
    private var innerSweep: SweepGradient? = null
    private var streamGradient: LinearGradient? = null
    private var lastWidth = 0
    private var lastHeight = 0

    private var cachedIntPart = -1
    private var cachedIntStr = "50"
    private var cachedFracPart = -1
    private var cachedFracStr = ".00%"
    private var cachedMetricsLine = "0.0 W  •  0 mA"
    private var cachedTierTitle = ChargingTier.SUPERVOOC.label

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
    }

    fun setAnimationStyle(style: AnimationStyle) {
        if (currentStyle == style) return
        currentStyle = style
        if (lastWidth > 0 && lastHeight > 0) {
            rebuildShaders(lastWidth, lastHeight)
        }
        invalidate()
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
        cachedTierTitle = if (newTelemetry.isTestPreview) {
            "${newTelemetry.tier.label} • PREVIEW"
        } else {
            newTelemetry.tier.label
        }
        cachedMetricsLine = buildString(32) {
            append(String.format("%.1f W", newTelemetry.wattage))
            append("  •  ")
            append(newTelemetry.currentMa)
            append(" mA")
            if (newTelemetry.voltageVolts > 0f) {
                append(String.format("  •  %.2f V", newTelemetry.voltageVolts))
            }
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

        val ratePerSec = when {
            telemetry.isTestPreview -> 0.055
            telemetry.estimatedRatePerSec > 0f -> telemetry.estimatedRatePerSec.toDouble().coerceIn(0.014, 0.12)
            telemetry.wattage >= 30f -> 0.042
            telemetry.wattage >= 15f -> 0.028
            else -> 0.018
        }
        val maxPct = if (telemetry.isTestPreview) 100.0 else (floorPct + 0.99)
        displayPercent = (displayPercent + ratePerSec * dtSec).coerceAtMost(maxPct)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        lastWidth = w
        lastHeight = h
        rebuildShaders(w, h)
    }

    private fun rebuildShaders(w: Int, h: Int) {
        val cx = w * 0.5f
        val cy = h * 0.44f
        val turbineRadius = min(w, h) * 0.27f

        if (currentStyle == AnimationStyle.DARK_CIRCLE) {
            decimalPaint.color = Color.parseColor("#FFB0B6BC")
            boltPaint.color = Color.parseColor("#FFB8BFC7")
            coreFillPaint.color = Color.parseColor("#FF0B0D0F")
            coreRimPaint.color = Color.parseColor("#FF2E3338")
            etaPaint.color = Color.parseColor("#FFE4E7EB")
            metricsPaint.color = Color.parseColor("#FF9BA3AB")
            hintPaint.color = Color.parseColor("#778A929A")
            backdropPaint.shader = null
            backdropPaint.color = Color.parseColor("#F7040506")
            auraPaint.shader = null
            portGlowPaint.shader = null
            outerSweep = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    Color.parseColor("#FF262A2E"),
                    Color.parseColor("#FF4A5058"),
                    Color.parseColor("#FF2D3136"),
                    Color.parseColor("#FF1D2024"),
                    Color.parseColor("#FF262A2E")
                ),
                floatArrayOf(0f, 0.25f, 0.5f, 0.78f, 1f)
            )
            innerSweep = null
            streamGradient = null
            return
        }

        coreFillPaint.color = Color.parseColor("#E6070D0B")
        etaPaint.color = Color.parseColor("#D8E6F2EC")
        metricsPaint.color = Color.parseColor("#FF8FB3A4")
        hintPaint.color = Color.parseColor("#88A7BDB3")

        val (primaryColor, accentColor, bgTopColor) = when (currentStyle) {
            AnimationStyle.SUPERVOOC_TURBINE ->
                Triple(Color.parseColor("#FF00E676"), Color.parseColor("#FF00E5FF"), Color.parseColor("#EB061611"))
            AnimationStyle.HYPERWAVE_LIQUID ->
                Triple(Color.parseColor("#FF00E5FF"), Color.parseColor("#FF00E676"), Color.parseColor("#EB04121A"))
            AnimationStyle.WARP_REACTOR ->
                Triple(Color.parseColor("#FFFF2E93"), Color.parseColor("#FF7C4DFF"), Color.parseColor("#EB14061B"))
            AnimationStyle.SOLAR_PULSE ->
                Triple(Color.parseColor("#FFFFB300"), Color.parseColor("#FFFF6D00"), Color.parseColor("#EB170E04"))
            AnimationStyle.DARK_CIRCLE ->
                Triple(Color.parseColor("#FF4A5058"), Color.parseColor("#FFB0B6BC"), Color.parseColor("#F7040506"))
        }

        decimalPaint.color = accentColor
        boltPaint.color = accentColor
        coreRimPaint.color = Color.argb(95, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor))

        backdropPaint.shader = RadialGradient(
            cx,
            cy,
            maxOf(w, h) * 0.85f,
            intArrayOf(
                bgTopColor,
                Color.parseColor("#F5030507"),
                Color.parseColor("#FA010203")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        auraPaint.shader = RadialGradient(
            cx,
            cy,
            turbineRadius * 1.75f,
            intArrayOf(
                Color.argb(72, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(38, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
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
                Color.argb(170, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(68, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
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
                primaryColor,
                accentColor,
                Color.argb(110, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.25f, 0.55f, 0.8f, 1f)
        )

        innerSweep = SweepGradient(
            cx,
            cy,
            intArrayOf(
                Color.TRANSPARENT,
                accentColor,
                primaryColor,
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
                Color.argb(205, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(170, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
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

        // 1. Deep ambient backdrop + aura
        canvas.drawRect(0f, 0f, w, h, backdropPaint)
        if (currentStyle != AnimationStyle.DARK_CIRCLE) {
            canvas.drawCircle(cx, cy, turbineRadius * 1.75f, auraPaint)
            canvas.drawCircle(cx, h, w * 0.42f, portGlowPaint)

            // 2. Entry shockwave pulse
            val elapsedMs = SystemClock.elapsedRealtime() - startTimeMs
            if (elapsedMs in 0..950) {
                val t = elapsedMs / 950f
                val waveRadius = turbineRadius * (0.7f + t * 1.45f)
                shockwavePaint.strokeWidth = dp(4f * (1f - t) + 1f)
                val accent = decimalPaint.color
                shockwavePaint.color = Color.argb(
                    ((1f - t) * 180).toInt(),
                    Color.red(accent),
                    Color.green(accent),
                    Color.blue(accent)
                )
                canvas.drawCircle(cx, cy, waveRadius, shockwavePaint)
            }
        }

        // 3. Draw style-specific energy animation
        when (currentStyle) {
            AnimationStyle.SUPERVOOC_TURBINE -> drawSuperVoocTurbine(canvas, cx, cy, w, h, turbineRadius)
            AnimationStyle.HYPERWAVE_LIQUID -> drawHyperWaveLiquid(canvas, cx, cy, w, h, turbineRadius)
            AnimationStyle.WARP_REACTOR -> drawWarpReactor(canvas, cx, cy, w, h, turbineRadius)
            AnimationStyle.SOLAR_PULSE -> drawSolarPulse(canvas, cx, cy, w, h, turbineRadius)
            AnimationStyle.DARK_CIRCLE -> drawDarkCircle(canvas, cx, cy, turbineRadius)
        }

        // 4. Central HUD (bolt, decimal percentage, tier badge, ETA, W & mA)
        drawTelemetryHud(canvas, cx, cy, h, turbineRadius)
    }

    private fun drawSuperVoocTurbine(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        turbineRadius: Float
    ) {
        drawEnergyStreams(
            canvas, cx, cy, w, h, turbineRadius,
            primaryColor = Color.parseColor("#FF00E676"),
            accentColor = Color.parseColor("#FF00E5FF")
        )

        val innerRadius = turbineRadius * 0.84f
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

        drawRadialTicks(
            canvas, cx, cy, turbineRadius * 0.92f, outerAngle * 0.5f,
            count = 36,
            majorColor = Color.parseColor("#AA00E5FF"),
            minorColor = Color.parseColor("#5500E676")
        )

        val coreRadius = turbineRadius * 0.76f
        canvas.drawCircle(cx, cy, coreRadius, coreFillPaint)
        canvas.drawCircle(cx, cy, coreRadius, coreRimPaint)
    }

    private fun drawHyperWaveLiquid(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        turbineRadius: Float
    ) {
        // Gentle rising bubbles from bottom port
        drawEnergyStreams(
            canvas, cx, cy, w, h, turbineRadius,
            primaryColor = Color.parseColor("#FF00E5FF"),
            accentColor = Color.parseColor("#FF00E676")
        )

        val orbRadius = turbineRadius * 0.90f
        outerRect.set(cx - orbRadius, cy - orbRadius, cx + orbRadius, cy + orbRadius)

        // Outer luminous glass orb rim
        outerSweep?.let { shader ->
            outerMatrix.setRotate(animPhase * 180f, cx, cy)
            shader.setLocalMatrix(outerMatrix)
            outerRingPaint.shader = shader
            outerRingPaint.strokeWidth = dp(5f)
            canvas.drawArc(outerRect, 0f, 360f, false, outerRingPaint)
        }

        val coreRadius = orbRadius * 0.92f
        canvas.drawCircle(cx, cy, coreRadius, coreFillPaint)

        // Liquid wave clipped inside circular orb
        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, coreRadius - dp(2f), Path.Direction.CW)
        canvas.clipPath(clipPath)

        val fillFraction = (displayPercent / 100.0).toFloat().coerceIn(0.08f, 0.96f)
        val waterTopY = cy + coreRadius - (coreRadius * 2f * fillFraction)
        val leftX = cx - coreRadius
        val rightX = cx + coreRadius
        val bottomY = cy + coreRadius + dp(8f)

        // Back wave (emerald translucent)
        wavePath.reset()
        wavePath.moveTo(leftX, bottomY)
        var x = leftX
        while (x <= rightX + dp(6f)) {
            val norm = (x - leftX) / (coreRadius * 2f)
            val y = waterTopY + sin(norm * 2.4 * PI - animPhase * 2.0 * PI).toFloat() * dp(7f)
            wavePath.lineTo(x, y)
            x += dp(6f)
        }
        wavePath.lineTo(rightX, bottomY)
        wavePath.close()
        waveFillPaint.color = Color.parseColor("#4400E676")
        canvas.drawPath(wavePath, waveFillPaint)

        // Front wave (electric cyan)
        wavePath.reset()
        wavePath.moveTo(leftX, bottomY)
        x = leftX
        while (x <= rightX + dp(6f)) {
            val norm = (x - leftX) / (coreRadius * 2f)
            val y = waterTopY + sin(norm * 2.0 * PI + animPhase * 2.0 * PI).toFloat() * dp(9f)
            wavePath.lineTo(x, y)
            x += dp(6f)
        }
        wavePath.lineTo(rightX, bottomY)
        wavePath.close()
        waveFillPaint.color = Color.parseColor("#6600E5FF")
        canvas.drawPath(wavePath, waveFillPaint)

        canvas.restore()
        canvas.drawCircle(cx, cy, coreRadius, coreRimPaint)
    }

    private fun drawWarpReactor(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        turbineRadius: Float
    ) {
        drawEnergyStreams(
            canvas, cx, cy, w, h, turbineRadius,
            primaryColor = Color.parseColor("#FFFF2E93"),
            accentColor = Color.parseColor("#FF7C4DFF")
        )

        val midRadius = turbineRadius * 0.88f
        val innerRadius = turbineRadius * 0.77f
        outerRect.set(cx - turbineRadius, cy - turbineRadius, cx + turbineRadius, cy + turbineRadius)
        innerRect.set(cx - midRadius, cy - midRadius, cx + midRadius, cy + midRadius)

        // Segmented counter-rotating plasma arcs
        val angleA = animPhase * 360f
        val angleB = -animPhase * 720f

        outerRingPaint.shader = null
        outerRingPaint.strokeWidth = dp(6f)
        outerRingPaint.color = Color.parseColor("#EEFF2E93")
        for (i in 0 until 4) {
            canvas.drawArc(outerRect, angleA + i * 90f, 52f, false, outerRingPaint)
        }

        innerRingPaint.shader = null
        innerRingPaint.strokeWidth = dp(4f)
        innerRingPaint.color = Color.parseColor("#DD7C4DFF")
        for (i in 0 until 6) {
            canvas.drawArc(innerRect, angleB + i * 60f, 34f, false, innerRingPaint)
        }

        drawRadialTicks(
            canvas, cx, cy, turbineRadius * 1.08f, angleA * 0.3f,
            count = 24,
            majorColor = Color.parseColor("#AA00E5FF"),
            minorColor = Color.parseColor("#66FF2E93")
        )

        canvas.drawCircle(cx, cy, innerRadius, coreFillPaint)
        canvas.drawCircle(cx, cy, innerRadius, coreRimPaint)
    }

    private fun drawSolarPulse(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        turbineRadius: Float
    ) {
        drawEnergyStreams(
            canvas, cx, cy, w, h, turbineRadius,
            primaryColor = Color.parseColor("#FFFFB300"),
            accentColor = Color.parseColor("#FFFF6D00")
        )

        // 3 expanding concentric solar pulse halos
        for (i in 0 until 3) {
            val pulseT = (animPhase + i / 3f) % 1f
            val r = turbineRadius * (0.78f + pulseT * 0.65f)
            val alpha = ((1f - pulseT) * 190).toInt().coerceIn(0, 255)
            shockwavePaint.strokeWidth = dp(3.5f * (1f - pulseT) + 1f)
            shockwavePaint.color = Color.argb(alpha, 255, 179, 0)
            canvas.drawCircle(cx, cy, r, shockwavePaint)
        }

        val ringRadius = turbineRadius * 0.86f
        outerRect.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius)
        outerSweep?.let { shader ->
            outerMatrix.setRotate(animPhase * 360f, cx, cy)
            shader.setLocalMatrix(outerMatrix)
            outerRingPaint.shader = shader
            outerRingPaint.strokeWidth = dp(7f)
            canvas.drawArc(outerRect, 0f, 360f, false, outerRingPaint)
        }

        val coreRadius = turbineRadius * 0.76f
        canvas.drawCircle(cx, cy, coreRadius, coreFillPaint)
        canvas.drawCircle(cx, cy, coreRadius, coreRimPaint)
    }

    private fun drawDarkCircle(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        turbineRadius: Float
    ) {
        val coreRadius = turbineRadius * 0.84f
        val boundaryRadius = turbineRadius * 0.88f
        outerRect.set(
            cx - boundaryRadius,
            cy - boundaryRadius,
            cx + boundaryRadius,
            cy + boundaryRadius
        )

        canvas.drawCircle(cx, cy, coreRadius, coreFillPaint)

        outerSweep?.let { shader ->
            outerMatrix.setRotate(animPhase * 360f, cx, cy)
            shader.setLocalMatrix(outerMatrix)
            outerRingPaint.shader = shader
            outerRingPaint.strokeWidth = dp(2.4f)
            canvas.drawArc(outerRect, 0f, 360f, false, outerRingPaint)
        }

        canvas.drawCircle(cx, cy, coreRadius, coreRimPaint)
    }

    private fun drawTelemetryHud(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        h: Float,
        turbineRadius: Float
    ) {
        val coreRadius = turbineRadius * 0.76f

        // Crisp lightning bolt above percentage
        drawBoltIcon(canvas, cx, cy - coreRadius * 0.50f, dp(13f))

        // Smooth decimal percentage readout (e.g., 48.23%)
        val intPart = displayPercent.toInt().coerceIn(0, 100)
        val fracPart = if (intPart >= 100) 0 else ((displayPercent - intPart) * 100).toInt().coerceIn(0, 99)
        if (intPart != cachedIntPart) {
            cachedIntPart = intPart
            cachedIntStr = intPart.toString()
        }
        if (fracPart != cachedFracPart) {
            cachedFracPart = fracPart
            cachedFracStr = String.format(".%02d%%", fracPart)
        }
        val intStr = cachedIntStr
        val fracStr = cachedFracStr

        val intWidth = percentPaint.measureText(intStr)
        val fracWidth = decimalPaint.measureText(fracStr)
        val totalWidth = intWidth + fracWidth
        val textCenterY = cy + dp(12f)
        val intCenterX = cx - (totalWidth * 0.5f) + (intWidth * 0.5f)
        val fracStartX = cx - (totalWidth * 0.5f) + intWidth

        canvas.drawText(intStr, intCenterX, textCenterY, percentPaint)
        canvas.drawText(fracStr, fracStartX, textCenterY, decimalPaint)

        // Dynamic charging tier badge
        val tierTitle = cachedTierTitle
        if (currentStyle == AnimationStyle.DARK_CIRCLE) {
            badgeTextPaint.color = Color.parseColor("#FFD2D6DB")
            badgeBgPaint.color = Color.parseColor("#FF14171A")
            badgeBorderPaint.color = Color.parseColor("#FF2E3338")
        } else {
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

        // Estimated time remaining + live wattage & mA current telemetry
        canvas.drawText(telemetry.etaText, cx, badgeY + dp(44f), etaPaint)
        canvas.drawText(cachedMetricsLine, cx, badgeY + dp(70f), metricsPaint)

        canvas.drawText("Tap anywhere or unplug to dismiss", cx, h - dp(44f), hintPaint)
    }

    private fun drawEnergyStreams(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        turbineRadius: Float,
        primaryColor: Int,
        accentColor: Int
    ) {
        val targetY = cy + turbineRadius * 0.88f
        streamPaint.shader = streamGradient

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
            streamPaint.strokeWidth = dp(2.2f - abs(i) * 0.3f)
            streamPaint.alpha = 145 - abs(i) * 28
            canvas.drawPath(streamPath, streamPaint)
        }

        for (p in particles) {
            val progress = (animPhase * p.speedFactor + p.phaseOffset) % 1f
            val py = h - progress * (h - targetY + dp(18f))
            val spreadScale = (1f - progress * 0.68f)
            val px = cx + p.laneOffset * (w * 0.24f) * spreadScale +
                sin((progress * 6.28f + p.phaseOffset * 6.28f).toDouble()).toFloat() * dp(6f)
            val alpha = (sin(progress * PI) * 235).toInt().coerceIn(0, 255)
            val baseColor = if (p.isAccent) accentColor else primaryColor
            val coreRadius = dp(p.radiusDp * (1f - progress * 0.35f))
            particlePaint.color = Color.argb(
                alpha / 4,
                Color.red(baseColor),
                Color.green(baseColor),
                Color.blue(baseColor)
            )
            canvas.drawCircle(px, py, coreRadius * 2.1f, particlePaint)
            particlePaint.color = Color.argb(
                alpha,
                Color.red(baseColor),
                Color.green(baseColor),
                Color.blue(baseColor)
            )
            canvas.drawCircle(px, py, coreRadius, particlePaint)
        }
    }

    private fun drawRadialTicks(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        rotationDeg: Float,
        count: Int,
        majorColor: Int,
        minorColor: Int
    ) {
        for (i in 0 until count) {
            val deg = rotationDeg + i * (360f / count)
            val rad = Math.toRadians(deg.toDouble())
            val isMajor = i % 3 == 0
            val len = if (isMajor) dp(7f) else dp(4f)
            val rInner = radius - len
            val x1 = cx + (cos(rad) * rInner).toFloat()
            val y1 = cy + (sin(rad) * rInner).toFloat()
            val x2 = cx + (cos(rad) * radius).toFloat()
            val y2 = cy + (sin(rad) * radius).toFloat()
            tickPaint.strokeWidth = if (isMajor) dp(2f) else dp(1.2f)
            tickPaint.color = if (isMajor) majorColor else minorColor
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
