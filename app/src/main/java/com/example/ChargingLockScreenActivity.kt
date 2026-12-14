package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class ChargingLockScreenActivity : AppCompatActivity() {

    private lateinit var animView: SuperVoocAnimationView
    private lateinit var telemetryExtractor: ChargingOverlayManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isTestPreview = false
    private var isReceiverRegistered = false

    private val liveTick = object : Runnable {
        override fun run() {
            refreshTelemetry()
            mainHandler.postDelayed(this, ChargingOverlayManager.TELEMETRY_REFRESH_MS)
        }
    }

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_DISCONNECTED,
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_USER_PRESENT,
                ACTION_DISMISS -> finishCleanly()
                Intent.ACTION_BATTERY_CHANGED -> {
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    if (!plugged && !isTestPreview) {
                        finishCleanly()
                    } else {
                        animView.updateTelemetry(
                            telemetryExtractor.extractTelemetry(intent, isTestPreview)
                        )
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureLockScreenWindow()
        isTestPreview = intent.getBooleanExtra(EXTRA_TEST_PREVIEW, false)
        telemetryExtractor = ChargingOverlayManager(this)

        val prefs = AppPreferences(this)
        animView = SuperVoocAnimationView(this).apply {
            setAnimationStyle(
                SuperVoocAnimationView.AnimationStyle.fromId(prefs.chargingAnimationStyle)
            )
            setOnClickListener { finishCleanly() }
        }
        setContentView(animView)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishCleanly()
            }
        })

        registerReceivers()
        refreshTelemetry()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        isTestPreview = intent.getBooleanExtra(EXTRA_TEST_PREVIEW, false)
        animView.setAnimationStyle(
            SuperVoocAnimationView.AnimationStyle.fromId(AppPreferences(this).chargingAnimationStyle)
        )
        refreshTelemetry()
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        animView.startAnimation()
        mainHandler.removeCallbacks(liveTick)
        mainHandler.postDelayed(liveTick, ChargingOverlayManager.TELEMETRY_REFRESH_MS)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(liveTick)
        super.onPause()
    }

    override fun onDestroy() {
        isActive = false
        mainHandler.removeCallbacks(liveTick)
        if (isReceiverRegistered) {
            try {
                unregisterReceiver(eventReceiver)
            } catch (_: Exception) {
            }
            isReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun configureLockScreenWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun registerReceivers() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(ACTION_DISMISS)
        }
        ContextCompat.registerReceiver(
            this,
            eventReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    private fun refreshTelemetry() {
        val stickyBattery = ContextCompat.registerReceiver(
            this,
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        animView.updateTelemetry(telemetryExtractor.extractTelemetry(stickyBattery, isTestPreview))
    }

    private fun finishCleanly() {
        mainHandler.removeCallbacks(liveTick)
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_TEST_PREVIEW = "extra_test_preview"
        const val ACTION_DISMISS = "com.example.action.DISMISS_LOCK_CHARGING"

        @Volatile
        var isActive: Boolean = false
            private set

        fun launch(context: Context, isTestPreview: Boolean) {
            val intent = Intent(context, ChargingLockScreenActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                putExtra(EXTRA_TEST_PREVIEW, isTestPreview)
            }
            context.startActivity(intent)
        }

        fun dismiss(context: Context) {
            if (!isActive) return
            val intent = Intent(ACTION_DISMISS).apply {
                setPackage(context.packageName)
            }
            context.sendBroadcast(intent)
        }
    }
}
