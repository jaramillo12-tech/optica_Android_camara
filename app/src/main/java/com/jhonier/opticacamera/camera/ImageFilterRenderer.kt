package com.jhonier.opticacamera.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.exifinterface.media.ExifInterface
import com.jhonier.opticacamera.model.FilterConfig
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.hypot
import kotlin.random.Random

object ImageFilterRenderer {

    fun buildColorMatrix(filter: FilterConfig): ColorMatrix {
        val result = ColorMatrix()

        // Brightness + Contrast
        val c = filter.contrast
        val b = filter.brightness * 255f
        val offset = 128f * (1f - c) + b
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, offset,
                0f, c, 0f, 0f, offset,
                0f, 0f, c, 0f, offset,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        result.postConcat(bcMatrix)

        // Temperature & Tint
        val rShift = (filter.temperature * 0.14f + filter.tint * 0.06f) * 255f
        val gShift = (-filter.tint * 0.10f) * 255f
        val bShift = (-filter.temperature * 0.16f + filter.tint * 0.06f) * 255f
        if (rShift != 0f || gShift != 0f || bShift != 0f) {
            result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, rShift,
                        0f, 1f, 0f, 0f, gShift,
                        0f, 0f, 1f, 0f, bShift,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }

        // Saturation
        if (filter.saturation != 1f) {
            val satMatrix = ColorMatrix().apply { setSaturation(filter.saturation) }
            result.postConcat(satMatrix)
        }

        // Sepia blend
        if (filter.sepia > 0.001f) {
            val s = filter.sepia
            val inv = 1f - s
            val sepiaMatrix = ColorMatrix(
                floatArrayOf(
                    inv + 0.393f * s, 0.769f * s, 0.189f * s, 0f, 0f,
                    0.349f * s, inv + 0.686f * s, 0.168f * s, 0f, 0f,
                    0.272f * s, 0.534f * s, inv + 0.131f * s, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            result.postConcat(sepiaMatrix)
        }

        // Matte fade (lift blacks)
        if (filter.fade > 0.001f) {
            val f = filter.fade
            val scale = 1f - f * 0.45f
            val lift = f * 70f
            result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        scale, 0f, 0f, 0f, lift,
                        0f, scale, 0f, 0f, lift,
                        0f, 0f, scale, 0f, lift,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }

        return result
    }

    fun applyFilterToBitmap(source: Bitmap, filter: FilterConfig): Bitmap {
        if (filter.isIdentity()) return source
        val width = source.width
        val height = source.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(filter))
        }
        canvas.drawBitmap(source, 0f, 0f, paint)

        // Vignette
        if (filter.vignette > 0.005f) {
            val radius = hypot(width * 0.5f, height * 0.5f) * (1.05f - filter.vignette * 0.25f)
            val edgeAlpha = (filter.vignette * 210f).toInt().coerceIn(0, 230)
            val gradient = RadialGradient(
                width * 0.5f,
                height * 0.5f,
                radius.coerceAtLeast(1f),
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb((edgeAlpha * 0.35f).toInt(), 0, 0, 0),
                    Color.argb(edgeAlpha, 0, 0, 0)
                ),
                floatArrayOf(0.45f, 0.78f, 1.0f),
                Shader.TileMode.CLAMP
            )
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = gradient
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vigPaint)
        }

        // Film grain overlay (tiling a 128x128 monochrome noise patch for fast performance)
        if (filter.grain > 0.005f) {
            val patchSize = 128
            val noisePatch = Bitmap.createBitmap(patchSize, patchSize, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(patchSize * patchSize)
            val rng = Random(42)
            val maxAlpha = (filter.grain * 68f).toInt().coerceIn(0, 80)
            for (i in pixels.indices) {
                val bright = rng.nextBoolean()
                val alpha = rng.nextInt(maxAlpha + 1)
                pixels[i] = if (bright) {
                    Color.argb(alpha, 255, 255, 255)
                } else {
                    Color.argb(alpha, 0, 0, 0)
                }
            }
            noisePatch.setPixels(pixels, 0, patchSize, 0, 0, patchSize, patchSize)
            val grainPaint = Paint().apply {
                shader = android.graphics.BitmapShader(
                    noisePatch,
                    Shader.TileMode.REPEAT,
                    Shader.TileMode.REPEAT
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), grainPaint)
            noisePatch.recycle()
        }

        return output
    }

    fun applyFilterToJpegFile(
        jpegFile: File,
        filter: FilterConfig,
        jpegQuality: Int = 95,
    ): ByteArray {
        val rawBytes = jpegFile.readBytes()
        if (filter.isIdentity()) return rawBytes

        val orientation = try {
            ExifInterface(jpegFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: return rawBytes
        val oriented = rotateBitmapIfNeeded(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()

        val filtered = applyFilterToBitmap(oriented, filter)
        if (filtered !== oriented) oriented.recycle()

        val outStream = ByteArrayOutputStream()
        filtered.compress(Bitmap.CompressFormat.JPEG, jpegQuality, outStream)
        filtered.recycle()
        return outStream.toByteArray()
    }

    fun rotateBitmapIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Recupera una foto sobreexpuesta por el flash (frontal o trasera): baja la exposición,
     * comprime las altas luces y devuelve color. Si la foto está bien expuesta, devuelve
     * el mismo bitmap sin tocarlo.
     */
    fun applyFlashRecovery(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return source

        // 1) Análisis rápido por muestreo (histograma de luma)
        val histogram = IntArray(256)
        val step = maxOf(1, minOf(width, height) / 160)
        var sy = 0
        while (sy < height) {
            var sx = 0
            while (sx < width) {
                val p = source.getPixel(sx, sy)
                val luma = (((p shr 16) and 0xFF) * 54 + ((p shr 8) and 0xFF) * 183 + (p and 0xFF) * 19) shr 8
                histogram[luma]++
                sx += step
            }
            sy += step
        }
        val correction = FlashRecoveryMath.buildCorrection(FlashRecoveryMath.analyzeHistogram(histogram))
            ?: return source

        // 2) Aplicación por bandas de filas para no duplicar toda la imagen en memoria
        val lut = correction.gainLut
        val sat = correction.saturation
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val bandRows = 64
        val buffer = IntArray(width * bandRows)
        var top = 0
        while (top < height) {
            val rows = minOf(bandRows, height - top)
            source.getPixels(buffer, 0, width, 0, top, width, rows)
            for (i in 0 until width * rows) {
                val p = buffer[i]
                val a = p ushr 24
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val luma = (r * 54 + g * 183 + b * 19) shr 8
                val gain = lut[luma]
                val newLuma = luma * gain
                val rf = newLuma + (r * gain - newLuma) * sat
                val gf = newLuma + (g * gain - newLuma) * sat
                val bf = newLuma + (b * gain - newLuma) * sat
                val ri = rf.toInt().coerceIn(0, 255)
                val gi = gf.toInt().coerceIn(0, 255)
                val bi = bf.toInt().coerceIn(0, 255)
                buffer[i] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
            output.setPixels(buffer, 0, width, 0, top, width, rows)
            top += rows
        }
        return output
    }

    fun applySelfieInstagramSmoothing(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        canvas.drawBitmap(source, 0f, 0f, paint)

        val scaledWidth = (width * 0.5f).toInt().coerceAtLeast(1)
        val scaledHeight = (height * 0.5f).toInt().coerceAtLeast(1)
        val scaledDown = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        val smoothPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 70
        }
        canvas.drawBitmap(
            scaledDown,
            android.graphics.Rect(0, 0, scaledDown.width, scaledDown.height),
            android.graphics.Rect(0, 0, width, height),
            smoothPaint
        )
        scaledDown.recycle()

        val colorMatrix = ColorMatrix().apply {
            set(
                floatArrayOf(
                    1.02f, 0.00f, 0.00f, 0f, 2f,
                    0.00f, 1.01f, 0.00f, 0f, 1f,
                    0.00f, 0.00f, 0.98f, 0f, 0f,
                    0.00f, 0.00f, 0.00f, 1f, 0f,
                )
            )
        }
        val finalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(colorMatrix)
        }
        val finalOutput = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val finalCanvas = Canvas(finalOutput)
        finalCanvas.drawBitmap(output, 0f, 0f, finalPaint)
        output.recycle()

        return finalOutput
    }
}
