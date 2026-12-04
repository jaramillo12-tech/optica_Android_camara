package com.jhonier.opticacamera.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.exifinterface.media.ExifInterface
import com.jhonier.opticacamera.model.FilterConfig
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.exp
import kotlin.math.sqrt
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

        // Matte fade (linear lifted blacks matching GlFilterProcessor)
        if (filter.fade > 0.001f) {
            val f = filter.fade
            val scale = 1f - f * 0.50f
            val lift = f * 0.30f * 255f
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

        var working: Bitmap = source
        if (filter.flashPop > 0.005f) {
            working = applyDirectFlashHit(source, filter.flashPop)
        } else if (filter.halation > 0.005f) {
            working = source.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (filter.halation > 0.005f) {
            applyAnalogHalationInPlace(working, filter.halation)
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(filter))
        }
        canvas.drawBitmap(working, 0f, 0f, paint)
        if (working !== source) {
            working.recycle()
        }

        // Vignette (elliptical smoothstep falloff matching GlFilterProcessor)
        if (filter.vignette > 0.005f) {
            val edgeStart = (0.42f - filter.vignette * 0.14f).coerceIn(0.05f, 0.9f)
            val maxAlpha = (filter.vignette * 0.88f * 255f).toInt().coerceIn(0, 235)
            val stopMid = edgeStart + (1.0f - edgeStart) * 0.38f
            val stopOuter = edgeStart + (1.0f - edgeStart) * 0.72f
            val gradient = RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.argb((maxAlpha * 0.32f).toInt(), 0, 0, 0),
                    Color.argb((maxAlpha * 0.80f).toInt(), 0, 0, 0),
                    Color.argb(maxAlpha, 0, 0, 0)
                ),
                floatArrayOf(edgeStart, stopMid, stopOuter, 1.0f),
                Shader.TileMode.CLAMP
            )
            val vigMatrix = Matrix().apply {
                setScale(width * 0.5f * 1.4142135f, height * 0.5f * 1.4142135f)
                postTranslate(width * 0.5f, height * 0.5f)
            }
            gradient.setLocalMatrix(vigMatrix)
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = gradient
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vigPaint)
        }

        // Film grain overlay (scaled 256x256 patch matching preview film grain size & intensity)
        if (filter.grain > 0.005f) {
            val patchSize = 256
            val noisePatch = Bitmap.createBitmap(patchSize, patchSize, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(patchSize * patchSize)
            val rng = Random(42)
            val maxAlpha = (filter.grain * 72f).toInt().coerceIn(0, 90)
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
            val grainShader = android.graphics.BitmapShader(
                noisePatch,
                Shader.TileMode.REPEAT,
                Shader.TileMode.REPEAT
            )
            val grainScale = (maxOf(width, height) / 640f).coerceAtLeast(1f)
            if (grainScale > 1.01f) {
                grainShader.setLocalMatrix(Matrix().apply { setScale(grainScale, grainScale) })
            }
            val grainPaint = Paint().apply {
                shader = grainShader
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), grainPaint)
            noisePatch.recycle()
        }

        return output
    }

    /**
     * Simula el golpe de flash directo (estilo Dirty Flash / cámara compacta 35mm):
     * haz radial centrado en el sujeto, caída pronunciada hacia los bordes, brillo especular
     * en piel/superficies y compresión suave de altas luces para evitar recortes digitales.
     */
    private fun applyDirectFlashHit(source: Bitmap, flashPop: Float): Bitmap {
        val width = source.width
        val height = source.height
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (width <= 0 || height <= 0) return result

        val invW = 1f / width.toFloat()
        val invH = 1f / height.toFloat()
        val dx2 = FloatArray(width)
        for (x in 0 until width) {
            val dx = (x + 0.5f) * invW - 0.5f
            dx2[x] = dx * dx
        }

        val stripRows = 64.coerceAtMost(height)
        val buffer = IntArray(width * stripRows)
        val inv255 = 1f / 255f
        val invFalloffSpan = 1f / (0.92f - 0.28f)

        var yStart = 0
        while (yStart < height) {
            val rows = (height - yStart).coerceAtMost(stripRows)
            source.getPixels(buffer, 0, width, 0, yStart, width, rows)

            for (row in 0 until rows) {
                val y = yStart + row
                val dy = ((y + 0.5f) * invH - 0.46f) * 0.85f
                val dy2 = dy * dy
                val rowOffset = row * width

                for (x in 0 until width) {
                    val px = buffer[rowOffset + x]
                    val a = px ushr 24
                    var r = ((px ushr 16) and 0xFF) * inv255
                    var g = ((px ushr 8) and 0xFF) * inv255
                    var b = (px and 0xFF) * inv255

                    val d2 = dx2[x] + dy2
                    val beam = exp((-d2 * 4.2f).toDouble()).toFloat()
                    val d = sqrt(d2)
                    val tEdge = ((d - 0.28f) * invFalloffSpan).coerceIn(0f, 1f)
                    val edgeDrop = tEdge * tEdge * (3f - 2f * tEdge)

                    val gain = (1f + flashPop * 0.58f * beam) * (1f - edgeDrop * flashPop * 0.34f)
                    r *= gain
                    g *= gain
                    b *= gain

                    val lum = (r.coerceAtMost(1f) * 0.2126f +
                        g.coerceAtMost(1f) * 0.7152f +
                        b.coerceAtMost(1f) * 0.0722f)
                    val tSpec = ((lum - 0.28f) / 0.60f).coerceIn(0f, 1f)
                    val spec = (tSpec * tSpec * (3f - 2f * tSpec)) * beam * flashPop * 0.14f
                    r += spec * 0.98f
                    g += spec * 0.99f
                    b += spec * 1.03f

                    if (r > 0.65f) r = 0.65f + (r - 0.65f) / (1f + (r - 0.65f) * 1.45f)
                    if (g > 0.65f) g = 0.65f + (g - 0.65f) / (1f + (g - 0.65f) * 1.45f)
                    if (b > 0.65f) b = 0.65f + (b - 0.65f) / (1f + (b - 0.65f) * 1.45f)

                    val ir = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val ig = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
                    val ib = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
                    buffer[rowOffset + x] = (a shl 24) or (ir shl 16) or (ig shl 8) or ib
                }
            }

            result.setPixels(buffer, 0, width, 0, yStart, width, rows)
            yStart += rows
        }
        return result
    }

    /**
     * Genera un halo cálido alrededor de las altas luces (halación de película 35mm)
     * mediante extracción de brillos en baja resolución y fusión SCREEN suavizada.
     */
    private fun applyAnalogHalationInPlace(target: Bitmap, halation: Float) {
        val width = target.width
        val height = target.height
        val maxDim = maxOf(width, height)
        if (maxDim < 4) return

        val scale = (160f / maxDim.toFloat()).coerceAtMost(1f)
        val smallW = (width * scale).toInt().coerceAtLeast(1)
        val smallH = (height * scale).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(target, smallW, smallH, true)

        val pixels = IntArray(smallW * smallH)
        small.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
        val inv255 = 1f / 255f
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = ((px ushr 16) and 0xFF) * inv255
            val g = ((px ushr 8) and 0xFF) * inv255
            val b = (px and 0xFF) * inv255
            val lum = r * 0.2126f + g * 0.7152f + b * 0.0722f
            val t = ((lum - 0.62f) / 0.38f).coerceIn(0f, 1f)
            val w = t * t
            val hr = (r * w * 255f).toInt().coerceIn(0, 255)
            val hg = (g * w * 0.88f * 255f).toInt().coerceIn(0, 255)
            val hb = (b * w * 0.76f * 255f).toInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (hr shl 16) or (hg shl 8) or hb
        }
        small.setPixels(pixels, 0, smallW, 0, 0, smallW, smallH)

        val canvas = Canvas(target)
        val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            alpha = (halation * 184f).toInt().coerceIn(0, 220)
        }
        val srcRect = Rect(0, 0, smallW, smallH)
        val dstRect = Rect(0, 0, width, height)
        canvas.drawBitmap(small, srcRect, dstRect, bloomPaint)
        small.recycle()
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
            Rect(0, 0, scaledDown.width, scaledDown.height),
            Rect(0, 0, width, height),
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

    /**
     * Aplica desenfoque de profundidad fotográfico estilo Disk Bokeh (apertura f/1.4 - f/2.8)
     * en imágenes estáticas capturadas utilizando la máscara de segmentación de sujeto.
     */
    fun applyPortraitBokehToBitmap(
        source: Bitmap,
        maskBitmap: Bitmap?,
        blurIntensity: Float = 0.7f,
    ): Bitmap {
        if (maskBitmap == null || maskBitmap.isRecycled || blurIntensity <= 0.05f) return source


        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return source

        // Escalar máscara a las dimensiones de la imagen completa
        val scaledMask = if (maskBitmap.width != width || maskBitmap.height != height) {
            Bitmap.createScaledBitmap(maskBitmap, width, height, true)
        } else {
            maskBitmap
        }

        // Crear versión con desenfoque Disk Bokeh para el fondo
        val maxDim = maxOf(width, height)
        val scaleFactor = (0.25f * blurIntensity).coerceIn(0.12f, 0.40f)
        val smallW = (width * scaleFactor).toInt().coerceAtLeast(1)
        val smallH = (height * scaleFactor).toInt().coerceAtLeast(1)

        val smallSource = Bitmap.createScaledBitmap(source, smallW, smallH, true)
        val blurredSmall = Bitmap.createScaledBitmap(smallSource, smallW, smallH, true)

        // Resaltar círculos de confusión (luces especulares) en el fondo desenfocado
        val canvasBokeh = Canvas(blurredSmall)
        val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            alpha = (blurIntensity * 60f).toInt().coerceIn(10, 80)
        }
        canvasBokeh.drawBitmap(smallSource, 0f, 0f, specularPaint)
        smallSource.recycle()

        val blurredFull = Bitmap.createScaledBitmap(blurredSmall, width, height, true)
        blurredSmall.recycle()

        // Fusión guiada por la máscara de segmentación (sujeto nítido vs fondo bokeh)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvasOutput = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Dibujar primero el fondo desenfocado
        canvasOutput.drawBitmap(blurredFull, 0f, 0f, paint)
        blurredFull.recycle()

        // Recortar y dibujar el sujeto nítido encima según la máscara
        val subjectBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvasSubject = Canvas(subjectBitmap)

        canvasSubject.drawBitmap(source, 0f, 0f, paint)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvasSubject.drawBitmap(scaledMask, 0f, 0f, maskPaint)

        canvasOutput.drawBitmap(subjectBitmap, 0f, 0f, paint)
        subjectBitmap.recycle()

        if (scaledMask !== maskBitmap) {
            scaledMask.recycle()
        }

        return output
    }
}

