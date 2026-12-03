package com.jhonier.opticacamera.camera

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Matemática de la corrección de fotos sobreexpuestas por el flash (sin dependencias de Android,
 * para poder probarla en JVM).
 *
 * Una foto con flash demasiado fuerte queda "pálida": luminosidad media alta, muchas zonas
 * quemadas y colores lavados. La corrección es adaptativa: mide la foto y solo actúa si está
 * realmente sobreexpuesta; nunca aclara.
 */
object FlashRecoveryMath {

    /** Luminosidad media y fracción de píxeles casi quemados, ambas en 0..1. */
    data class Analysis(val meanLuma: Float, val clippedFraction: Float)

    /** Tabla de ganancia por nivel de luma (0..255), saturación a aplicar y severidad (0..1). */
    class Correction(val gainLut: FloatArray, val saturation: Float, val severity: Float)

    /** Luma (0..255) desde la cual un píxel se considera quemado. */
    const val CLIP_LEVEL = 240

    private const val TARGET_MEAN = 0.46f
    private const val GAMMA = 2.2f
    private const val LN2 = 0.6931472f
    private const val MIN_EV = 0.12f
    private const val MAX_EV = 1.25f

    fun analyzeHistogram(histogram: IntArray): Analysis {
        var total = 0L
        var sum = 0L
        var clipped = 0L
        for (v in 0..255) {
            val count = histogram[v]
            total += count
            sum += count.toLong() * v
            if (v >= CLIP_LEVEL) clipped += count
        }
        if (total == 0L) return Analysis(0f, 0f)
        return Analysis(
            meanLuma = sum.toFloat() / (total * 255f),
            clippedFraction = clipped.toFloat() / total
        )
    }

    /** Reducción de exposición (en pasos/EV) que necesita la foto; 0 = no necesita nada. */
    fun exposureReductionEv(analysis: Analysis): Float {
        val mean = analysis.meanLuma.coerceIn(0.01f, 0.99f)
        val meanLin = mean.pow(GAMMA)
        val targetLin = TARGET_MEAN.pow(GAMMA)
        var ev = max(0f, ln(meanLin / targetLin) / LN2) * 0.55f
        if (mean >= 0.45f) {
            // Zonas quemadas en una foto clara: refuerzo (en escenas oscuras no se toca)
            ev += 0.5f * ((analysis.clippedFraction - 0.03f) / 0.25f).coerceIn(0f, 1f)
        }
        return ev.coerceAtMost(MAX_EV)
    }

    /** 0 = foto normal, 1 = sobreexposición severa. */
    fun severity(analysis: Analysis): Float = exposureReductionEv(analysis).coerceIn(0f, 1f)

    /** Devuelve null si la foto no necesita corrección. */
    fun buildCorrection(analysis: Analysis): Correction? {
        val ev = exposureReductionEv(analysis)
        if (ev < MIN_EV) return null
        val severity = ev.coerceIn(0f, 1f)
        val contrast = 0.12f * severity

        val lut = FloatArray(256)
        lut[0] = 1f
        for (y in 1..255) {
            val x = y / 255f
            val lin = x.pow(GAMMA)
            // Las sombras se protegen: la reducción de exposición crece con la luminosidad
            val evAtX = ev * (0.4f + 0.6f * smoothstep(0.15f, 0.60f, x))
            val reduced = lin * 2f.pow(-evAtX)
            // Ancla de blancos: lo que estaba quemado vuelve parcialmente hacia el blanco,
            // para que no quede como un parche gris plano.
            val anchor = 0.35f * smoothstep(0.93f, 1.0f, x)
            val linOut = reduced + (lin - reduced) * anchor
            var v = linOut.pow(1f / GAMMA)
            // Curva en S leve para devolver cuerpo al contraste
            v += contrast * (v * v * (3f - 2f * v) - v)
            lut[y] = (v / x).coerceIn(0.2f, 1f)
        }
        return Correction(
            gainLut = lut,
            saturation = 1f + 0.25f * severity,
            severity = severity
        )
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
