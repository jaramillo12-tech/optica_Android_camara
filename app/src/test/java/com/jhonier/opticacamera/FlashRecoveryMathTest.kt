package com.jhonier.opticacamera

import com.jhonier.opticacamera.camera.FlashRecoveryMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashRecoveryMathTest {

    private fun histogram(vararg levels: Pair<Int, Int>): IntArray {
        val h = IntArray(256)
        levels.forEach { (level, count) -> h[level] += count }
        return h
    }

    @Test
    fun wellExposedPhotoNeedsNoCorrection() {
        val h = histogram(40 to 300, 110 to 400, 160 to 250, 220 to 50)
        val analysis = FlashRecoveryMath.analyzeHistogram(h)
        assertNull(FlashRecoveryMath.buildCorrection(analysis))
    }

    @Test
    fun overexposedPhotoGetsCorrection() {
        val h = histogram(150 to 200, 200 to 300, 235 to 200, 250 to 300)
        val analysis = FlashRecoveryMath.analyzeHistogram(h)
        val correction = FlashRecoveryMath.buildCorrection(analysis)
        assertNotNull(correction)
        assertTrue(correction!!.severity > 0.5f)
        assertTrue(correction.saturation > 1f)
    }

    @Test
    fun correctionOnlyDarkensAndStaysMonotonic() {
        val h = histogram(180 to 300, 220 to 300, 250 to 400)
        val lut = FlashRecoveryMath.buildCorrection(FlashRecoveryMath.analyzeHistogram(h))!!.gainLut
        assertEquals(256, lut.size)
        var previous = 0f
        for (y in 0..255) {
            assertTrue("la ganancia nunca debe aclarar (y=$y)", lut[y] <= 1f)
            val mapped = y * lut[y]
            assertTrue("la curva debe ser monótona (y=$y)", mapped + 0.01f >= previous)
            previous = mapped
        }
        assertTrue("las altas luces deben bajar", 230 * lut[230] < 230f)
    }

    @Test
    fun emptyHistogramIsSafe() {
        val analysis = FlashRecoveryMath.analyzeHistogram(IntArray(256))
        assertEquals(0f, analysis.meanLuma, 0f)
        assertNull(FlashRecoveryMath.buildCorrection(analysis))
    }
}
