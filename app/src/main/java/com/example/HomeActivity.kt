package com.example

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class HomeActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemMonitorService.startOrSync(this)
        forwardToSystemLauncher()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        SystemMonitorService.startOrSync(this)
        forwardToSystemLauncher()
    }

    private fun forwardToSystemLauncher() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }

        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                homeIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.filter { resolveInfo ->
            val pkg = resolveInfo.activityInfo?.packageName
            pkg != null && pkg != packageName && pkg != "com.android.settings"
        }

        val target = candidates.firstOrNull { resolveInfo ->
            val flags = resolveInfo.activityInfo?.applicationInfo?.flags ?: 0
            (flags and ApplicationInfo.FLAG_SYSTEM) != 0
        } ?: candidates.firstOrNull()

        if (target?.activityInfo != null) {
            val launchIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                component = ComponentName(
                    target.activityInfo.packageName,
                    target.activityInfo.name
                )
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            try {
                startActivity(launchIntent)
            } catch (_: Exception) {
                openControlPanelFallback()
            }
        } else {
            openControlPanelFallback()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        finish()
    }

    private fun openControlPanelFallback() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
    }
}
