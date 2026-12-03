package com.jhonier.opticacamera

import com.jhonier.opticacamera.model.BuiltInFilters
import com.jhonier.opticacamera.model.CameraTelemetry
import com.jhonier.opticacamera.model.FilterConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraModelsAndFilterTest {

    @Test
    fun originalFilterIsIdentity_andPresetsAreNot() {
        assertTrue(BuiltInFilters.ORIGINAL.isIdentity())
        BuiltInFilters.PRESETS.filter { it.id != "original" }.forEach { preset ->
            assertFalse("Expected ${preset.name} to be non-identity", preset.isIdentity())
        }
    }

    @Test
    fun customFilterModificationBreaksIdentity() {
        val custom = FilterConfig(id = "c1", name = "Warm", temperature = 0.25f)
        assertFalse(custom.isIdentity())
    }

    @Test
    fun telemetryShutterFormatIgnoresDeviceLocale() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("es", "CO"))
            assertEquals("0.5s", CameraTelemetry(exposureTimeNs = 500_000_000L).formatShutter())
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun telemetryFormatsShutterSpeedAccurately() {
        assertEquals("Auto", CameraTelemetry(exposureTimeNs = null).formatShutter())
        assertEquals("1/1000s", CameraTelemetry(exposureTimeNs = 1_000_000L).formatShutter())
        assertEquals("1/60s", CameraTelemetry(exposureTimeNs = 16_666_666L).formatShutter())
        assertEquals("0.5s", CameraTelemetry(exposureTimeNs = 500_000_000L).formatShutter())
    }
}
