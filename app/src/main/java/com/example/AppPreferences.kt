package com.example

import android.content.Context
import android.content.SharedPreferences

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var chargingOverlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHARGING_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_CHARGING_ENABLED, value).apply()

    var chargingTimeoutSeconds: Int
        get() = prefs.getInt(KEY_CHARGING_TIMEOUT_SEC, DEFAULT_TIMEOUT_SEC).coerceIn(5, 30)
        set(value) = prefs.edit().putInt(KEY_CHARGING_TIMEOUT_SEC, value.coerceIn(5, 30)).apply()

    var networkSpeedEnabled: Boolean
        get() = prefs.getBoolean(KEY_NETWORK_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_NETWORK_ENABLED, value).apply()

    // Distance in dp from the right edge of the status bar (to sit just left of signal/network towers)
    var statusBarOffsetX: Int
        get() = prefs.getInt(KEY_OFFSET_X_DP, DEFAULT_OFFSET_X_DP).coerceIn(40, 240)
        set(value) = prefs.edit().putInt(KEY_OFFSET_X_DP, value.coerceIn(40, 240)).apply()

    var statusBarOffsetY: Int
        get() = prefs.getInt(KEY_OFFSET_Y_DP, DEFAULT_OFFSET_Y_DP).coerceIn(0, 48)
        set(value) = prefs.edit().putInt(KEY_OFFSET_Y_DP, value.coerceIn(0, 48)).apply()

    // 0 = Auto (follows system dark/light mode), 1 = Always White, 2 = Always Dark
    var statusBarContrastMode: Int
        get() = prefs.getInt(KEY_CONTRAST_MODE, CONTRAST_AUTO).coerceIn(0, 2)
        set(value) = prefs.edit().putInt(KEY_CONTRAST_MODE, value.coerceIn(0, 2)).apply()

    fun resetPosition() {
        prefs.edit()
            .putInt(KEY_OFFSET_X_DP, DEFAULT_OFFSET_X_DP)
            .putInt(KEY_OFFSET_Y_DP, DEFAULT_OFFSET_Y_DP)
            .apply()
    }

    fun shouldRunService(): Boolean = chargingOverlayEnabled || networkSpeedEnabled

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "voltpulse_prefs"
        const val KEY_CHARGING_ENABLED = "charging_overlay_enabled"
        const val KEY_CHARGING_TIMEOUT_SEC = "charging_timeout_seconds"
        const val KEY_NETWORK_ENABLED = "network_speed_enabled"
        const val KEY_OFFSET_X_DP = "status_bar_offset_x_dp"
        const val KEY_OFFSET_Y_DP = "status_bar_offset_y_dp"
        const val KEY_CONTRAST_MODE = "status_bar_contrast_mode"

        const val DEFAULT_TIMEOUT_SEC = 10
        const val DEFAULT_OFFSET_X_DP = 108
        const val DEFAULT_OFFSET_Y_DP = 4

        const val CONTRAST_AUTO = 0
        const val CONTRAST_LIGHT = 1
        const val CONTRAST_DARK = 2
    }
}
