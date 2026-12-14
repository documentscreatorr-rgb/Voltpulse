package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun appNameAndPreferencesDefaultsMatchSpec() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("VoltPulse", appName)

        val prefs = AppPreferences(context)
        assertTrue(prefs.chargingOverlayEnabled)
        assertTrue(prefs.networkSpeedEnabled)
        assertEquals(10, prefs.chargingTimeoutSeconds)
    }
}
