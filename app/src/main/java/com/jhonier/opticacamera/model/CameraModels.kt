package com.jhonier.opticacamera.model

import android.net.Uri
import kotlin.math.abs

enum class CaptureMode(val label: String) {
    NIGHT("Noche"),
    PORTRAIT("Retrato"),
    PHOTO("Foto"),
    VIDEO("Video"),
    PRO("Pro"),
}

enum class SensorProcessingMode(
    val shortLabel: String,
    val title: String,
    val description: String,
) {
    ORIGINAL_ISP(
        shortLabel = "ISP Original",
        title = "Original ISP",
        description = "Post-procesado nativo del sensor y fabricante sin filtros artificiales."
    ),
    PURE_SENSOR(
        shortLabel = "Sensor Puro",
        title = "Sensor Puro",
        description = "Desactiva nitidez y reducción de ruido agresiva para conservar grano y detalle real."
    ),
    HDR_SHARP(
        shortLabel = "HDR+ Nítido",
        title = "Nítido HDR+",
        description = "Prioriza rango dinámico extendido y máxima calidad del ISP."
    ),
    RAW_PLUS_JPEG(
        shortLabel = "RAW + JPEG",
        title = "RAW + JPEG",
        description = "Guarda negativo digital DNG sin comprimir junto al JPEG procesado."
    ),
}

enum class MotionPhotoMode(val label: String) {
    OFF("Desactivado"),
    AUTO("Auto"),
    ON("Activo"),
}

enum class CaptureSpeedMode(val label: String, val description: String) {
    FAST(
        label = "Baja latencia (Rápida)",
        description = "Captura instantánea sin retraso de obturador."
    ),
    QUALITY(
        label = "Alta calidad (HDR)",
        description = "Fusión multi-fotograma avanzada (puede tardar más)."
    ),
}

enum class FlashMode(val label: String) {
    OFF("Desactivado"),
    AUTO("Auto"),
    ON("Encendido"),
    TORCH("Linterna"),
}

enum class GridOverlayMode(val label: String) {
    OFF("Sin cuadrícula"),
    RULE_OF_THIRDS("Tercios 3x3"),
    GOLDEN_RATIO("Proporción áurea"),
    DIAGONAL("Diagonales"),
}

enum class AspectRatioMode(val label: String, val ratioValue: Float?) {
    RATIO_4_3("4:3", 3f / 4f),
    RATIO_16_9("16:9", 9f / 16f),
    RATIO_1_1("1:1", 1f),
    RATIO_FULL("Full", null),
}

enum class WhiteBalancePreset(val label: String, val awbMode: Int) {
    AUTO("Auto", 1),
    DAYLIGHT("Luz día", 5),
    CLOUDY("Nublado", 6),
    TUNGSTEN("Tungsteno", 2),
    FLUORESCENT("Fluorescente", 3),
}

data class ProSettings(
    val iso: Int? = null, // null = Auto
    val shutterSpeedNs: Long? = null, // null = Auto
    val focusDistance: Float? = null, // null = Auto (diopters: 0f = infinity, max = macro)
    val whiteBalance: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val exposureCompensationIndex: Int = 0,
)

data class CameraTelemetry(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val lensFacingBack: Boolean = true,
    val supportsRaw: Boolean = false,
    val supportsNightExt: Boolean = false,
    val supportsPortraitExt: Boolean = false,
    val supportsHdrExt: Boolean = false,
    val hasFlashUnit: Boolean = true,
    val availableZoomRatios: List<Float> = listOf(1f, 2f),
    val minZoom: Float = 1f,
    val maxZoom: Float = 8f,
    val evMin: Int = -12,
    val evMax: Int = 12,
    val evStep: Float = 1f / 3f,
    val isoRange: IntRange = 50..3200,
    val exposureRangeNs: LongRange = 125_000L..500_000_000L,
    val minFocusDistance: Float = 10f,
) {
    fun formatShutter(): String {
        val ns = exposureTimeNs ?: return "Auto"
        val sec = ns / 1_000_000_000.0
        return if (sec >= 0.5) {
            String.format(java.util.Locale.US, "%.1fs", sec)
        } else {
            val denom = (1.0 / sec).toInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }
}

data class FilterConfig(
    val id: String,
    val name: String,
    val isCustom: Boolean = false,
    val brightness: Float = 0f,     // -0.45 .. 0.45
    val contrast: Float = 1f,       //  0.60 .. 1.70
    val saturation: Float = 1f,     //  0.00 .. 1.90
    val temperature: Float = 0f,    // -0.80 .. 0.80 (cool .. warm)
    val tint: Float = 0f,           // -0.60 .. 0.60 (green .. magenta)
    val fade: Float = 0f,           //  0.00 .. 0.40 (lifted blacks)
    val vignette: Float = 0f,       //  0.00 .. 0.85
    val grain: Float = 0f,          //  0.00 .. 0.50
    val sepia: Float = 0f,          //  0.00 .. 1.00
    val flashPop: Float = 0f,       //  0.00 .. 1.00 (direct flash burst + falloff)
    val halation: Float = 0f,       //  0.00 .. 1.00 (analog highlight bloom)
    val swatchHex: Long = 0xFF8A95A5,
) {
    fun isIdentity(): Boolean {
        return abs(brightness) < 0.005f &&
            abs(contrast - 1f) < 0.005f &&
            abs(saturation - 1f) < 0.005f &&
            abs(temperature) < 0.005f &&
            abs(tint) < 0.005f &&
            fade < 0.005f &&
            vignette < 0.005f &&
            grain < 0.005f &&
            sepia < 0.005f &&
            flashPop < 0.005f &&
            halation < 0.005f
    }
}

object BuiltInFilters {
    val ORIGINAL = FilterConfig(
        id = "original",
        name = "Original",
        swatchHex = 0xFF9AA3B2,
    )

    val DIRTY_FLASH = FilterConfig(
        id = "dirty_flash",
        name = "Dirty Flash",
        brightness = -0.02f,
        contrast = 1.24f,
        saturation = 0.92f,
        temperature = 0.10f,
        tint = -0.05f,
        fade = 0.10f,
        vignette = 0.42f,
        grain = 0.28f,
        sepia = 0.04f,
        flashPop = 0.82f,
        halation = 0.65f,
        swatchHex = 0xFFF4E6C8,
    )

    val CINE_AMBAR = FilterConfig(
        id = "cine_ambar",
        name = "Cine Ámbar",
        brightness = -0.02f,
        contrast = 1.18f,
        saturation = 1.08f,
        temperature = 0.28f,
        tint = -0.06f,
        fade = 0.07f,
        vignette = 0.35f,
        grain = 0.12f,
        swatchHex = 0xFFE69F3E,
    )

    val PELICULA_35MM = FilterConfig(
        id = "pelicula_35mm",
        name = "35mm",
        brightness = 0.02f,
        contrast = 1.12f,
        saturation = 0.88f,
        temperature = 0.14f,
        tint = 0.04f,
        fade = 0.14f,
        vignette = 0.28f,
        grain = 0.24f,
        swatchHex = 0xFFC79B74,
    )

    val NOIR_BN = FilterConfig(
        id = "noir_bn",
        name = "Noir B&N",
        brightness = -0.03f,
        contrast = 1.38f,
        saturation = 0f,
        fade = 0.05f,
        vignette = 0.45f,
        grain = 0.18f,
        swatchHex = 0xFF565C66,
    )

    val NEON_NOCTURNO = FilterConfig(
        id = "neon_nocturno",
        name = "Neón",
        brightness = 0.01f,
        contrast = 1.24f,
        saturation = 1.38f,
        temperature = -0.26f,
        tint = 0.24f,
        vignette = 0.30f,
        swatchHex = 0xFF5CE1E6,
    )

    val PORTRA_CALIDO = FilterConfig(
        id = "portra_calido",
        name = "Portra",
        brightness = 0.05f,
        contrast = 1.04f,
        saturation = 0.94f,
        temperature = 0.20f,
        tint = 0.07f,
        fade = 0.09f,
        vignette = 0.15f,
        grain = 0.08f,
        swatchHex = 0xFFF2B89B,
    )

    val CIANOTIPIA = FilterConfig(
        id = "cianotipia",
        name = "Ciano",
        brightness = -0.02f,
        contrast = 1.20f,
        saturation = 0.45f,
        temperature = -0.45f,
        tint = -0.10f,
        fade = 0.08f,
        vignette = 0.30f,
        swatchHex = 0xFF3E7CB1,
    )

    val VIVID_PRO = FilterConfig(
        id = "vivid_pro",
        name = "Vivid Pro",
        brightness = 0.03f,
        contrast = 1.22f,
        saturation = 1.42f,
        temperature = 0.06f,
        vignette = 0.12f,
        swatchHex = 0xFF4CD97B,
    )

    val PRESETS: List<FilterConfig> = listOf(
        ORIGINAL,
        DIRTY_FLASH,
        CINE_AMBAR,
        PELICULA_35MM,
        PORTRA_CALIDO,
        NOIR_BN,
        NEON_NOCTURNO,
        CIANOTIPIA,
        VIVID_PRO,
    )
}

data class CapturedMediaItem(
    val uri: Uri,
    val displayName: String,
    val dateAddedSec: Long,
    val mimeType: String,
    val isVideo: Boolean,
    val isMotionPhoto: Boolean = false,
    val motionVideoOffsetBytes: Long = -1L,
    val motionVideoLengthBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val filterUsed: String? = null,
    val processingMode: String? = null,
    val iso: Int? = null,
    val shutterLabel: String? = null,
    val apertureLabel: String? = null,
)
