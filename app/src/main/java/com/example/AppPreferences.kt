package com.example

import android.content.Context
import android.content.SharedPreferences

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var chargingOverlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHARGING_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_CHARGING_ENABLED, value).apply()

    var networkSpeedEnabled: Boolean
        get() = prefs.getBoolean(KEY_NETWORK_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_NETWORK_ENABLED, value).apply()

    var manualAdjustXDp: Int
        get() = prefs.getInt(KEY_ADJUST_X_DP, DEFAULT_ADJUST_DP).coerceIn(-60, 80)
        set(value) = prefs.edit().putInt(KEY_ADJUST_X_DP, value.coerceIn(-60, 80)).apply()

    var manualAdjustYDp: Int
        get() = prefs.getInt(KEY_ADJUST_Y_DP, DEFAULT_ADJUST_DP).coerceIn(-16, 24)
        set(value) = prefs.edit().putInt(KEY_ADJUST_Y_DP, value.coerceIn(-16, 24)).apply()

    fun resetPosition() {
        prefs.edit()
            .putInt(KEY_ADJUST_X_DP, DEFAULT_ADJUST_DP)
            .putInt(KEY_ADJUST_Y_DP, DEFAULT_ADJUST_DP)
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
        const val KEY_NETWORK_ENABLED = "network_speed_enabled"
        const val KEY_ADJUST_X_DP = "status_bar_adjust_x_dp"
        const val KEY_ADJUST_Y_DP = "status_bar_adjust_y_dp"
        const val DEFAULT_ADJUST_DP = 0
    }
}
