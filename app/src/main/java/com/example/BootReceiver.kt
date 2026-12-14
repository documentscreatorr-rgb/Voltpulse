package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = AppPreferences(context)
            if (prefs.shouldRunService()) {
                try {
                    SystemMonitorService.startOrSync(context)
                } catch (_: Exception) {
                    // Safely ignore if OEM restricts background FGS start on boot
                }
            }
        }
    }
}
