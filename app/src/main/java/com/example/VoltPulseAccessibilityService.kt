package com.example

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

class VoltPulseAccessibilityService : AccessibilityService() {

    private var engine: VoltPulseMonitorEngine? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Stop foreground overlay service synchronously first so no duplicate window or notification remains
        SystemMonitorService.stopBecauseAccessibilityActive(this)

        isConnected = true
        activeInstance = this
        VoltPulseMonitorEngine.setZeroNotificationFlag(true)

        val newEngine = VoltPulseMonitorEngine(
            serviceContext = this,
            useAccessibilityOverlay = true
        )
        engine = newEngine
        newEngine.start()
        newEngine.syncFeatureStates()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            engine?.onDisplayContextChanged()
        }
    }

    override fun onInterrupt() {
        // Keep running; system calls onInterrupt transiently when feedback is interrupted
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardownEngineAndFallback()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardownEngineAndFallback()
        super.onDestroy()
    }

    private fun teardownEngineAndFallback() {
        if (activeInstance === this) {
            activeInstance = null
        }
        isConnected = false
        VoltPulseMonitorEngine.setZeroNotificationFlag(false)
        engine?.stop()
        engine = null

        val prefs = AppPreferences(this)
        if (prefs.shouldRunService() && Settings.canDrawOverlays(this)) {
            try {
                SystemMonitorService.startOrSync(this)
            } catch (_: Exception) {
                // Safe ignore on OEM restrictions during service shutdown
            }
        }
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        private var activeInstance: VoltPulseAccessibilityService? = null

        fun syncNow() {
            activeInstance?.engine?.syncFeatureStates()
        }

        fun updatePositionNow() {
            activeInstance?.engine?.updateOverlayPosition()
        }

        fun triggerTestOverlay(): Boolean {
            val instance = activeInstance ?: return false
            instance.engine?.triggerTestOverlay()
            return true
        }

        fun isEnabledInSettings(context: Context): Boolean {
            if (isConnected) return true
            return try {
                val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
                val enabledList = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                val targetName = VoltPulseAccessibilityService::class.java.name
                enabledList.any { info ->
                    val svc = info.resolveInfo?.serviceInfo
                    svc != null && svc.packageName == context.packageName && svc.name == targetName
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}
