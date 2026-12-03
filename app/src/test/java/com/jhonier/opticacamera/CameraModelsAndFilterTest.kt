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
        assertFalse(FilterConfig(id = "c2", name = "Flash", flashPop = 0.5f).isIdentity())
        assertFalse(FilterConfig(id = "c3", name = "Halo", halation = 0.4f).isIdentity())
    }

    @Test
    fun dirtyFlashPresetIsPresentAndConfigured() {
        val dirtyFlash = BuiltInFilters.DIRTY_FLASH
        assertTrue(BuiltInFilters.PRESETS.contains(dirtyFlash))
        assertFalse(dirtyFlash.isIdentity())
        assertTrue(dirtyFlash.flashPop > 0.5f)
        assertTrue(dirtyFlash.halation > 0.3f)
        assertTrue(dirtyFlash.grain > 0.1f)
    }

    @Test
    fun telemetryShutterFormatIgnoresDeviceLocale() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("es", "CO"))
            assertEquals("0.5s", CameraTelemetry(exposureTimeNs = 500_000_000L).formatShutter())
            assertEquals("0.5s", com.jhonier.opticacamera.ui.components.formatShutterNs(500_000_000L))
            assertEquals("1/60", com.jhonier.opticacamera.ui.components.formatShutterNs(16_666_666L))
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
