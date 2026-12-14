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

    var statusBarOverlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_STATUS_BAR_PILL_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_STATUS_BAR_PILL_ENABLED, value).apply()

    var notificationIconEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIF_ICON_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIF_ICON_ENABLED, value).apply()

    var statusBarOffsetX: Int
        get() = prefs.getInt(KEY_OFFSET_X_DP, DEFAULT_OFFSET_X_DP).coerceIn(0, 320)
        set(value) = prefs.edit().putInt(KEY_OFFSET_X_DP, value.coerceIn(0, 320)).apply()

    var statusBarOffsetY: Int
        get() = prefs.getInt(KEY_OFFSET_Y_DP, DEFAULT_OFFSET_Y_DP).coerceIn(0, 56)
        set(value) = prefs.edit().putInt(KEY_OFFSET_Y_DP, value.coerceIn(0, 56)).apply()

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
        const val KEY_STATUS_BAR_PILL_ENABLED = "status_bar_pill_enabled"
        const val KEY_NOTIF_ICON_ENABLED = "notif_icon_enabled"
        const val KEY_OFFSET_X_DP = "status_bar_offset_x_dp"
        const val KEY_OFFSET_Y_DP = "status_bar_offset_y_dp"

        const val DEFAULT_TIMEOUT_SEC = 10
        const val DEFAULT_OFFSET_X_DP = 88
        const val DEFAULT_OFFSET_Y_DP = 8
    }
}
