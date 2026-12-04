package com.jhonier.opticacamera.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean

class PortraitSegmenter {

    private val segmenter: Segmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
        Segmentation.getClient(options)
    }

    private val isProcessing = AtomicBoolean(false)
    private var cachedMaskBitmap: Bitmap? = null

    val lastMaskBitmap: Bitmap?
        get() = synchronized(this) {
            val bmp = cachedMaskBitmap
            if (bmp != null && !bmp.isRecycled) {
                try {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        }

    @OptIn(ExperimentalGetImage::class)
    fun processImageProxy(
        imageProxy: ImageProxy,
        isFrontCamera: Boolean,
        onMaskUpdated: (Bitmap) -> Unit,
    ) {
        val mediaImage = runCatching { imageProxy.image }.getOrNull()
        if (mediaImage == null || isProcessing.get()) {
            runCatching { imageProxy.close() }
            return
        }

        isProcessing.set(true)
        val rotationDegrees = runCatching { imageProxy.imageInfo.rotationDegrees }.getOrDefault(0)

        val inputImage = try {
            InputImage.fromMediaImage(mediaImage, rotationDegrees)
        } catch (e: Exception) {
            isProcessing.set(false)
            runCatching { imageProxy.close() }
            return
        }

        segmenter.process(inputImage)
            .addOnSuccessListener { segmentationMask ->
                try {
                    val maskWidth = segmentationMask.width
                    val maskHeight = segmentationMask.height
                    val floatBuffer: FloatBuffer = segmentationMask.buffer.asFloatBuffer()
                    floatBuffer.rewind()

                    val rawMask = Bitmap.createBitmap(maskWidth, maskHeight, Bitmap.Config.ARGB_8888)
                    val pixels = IntArray(maskWidth * maskHeight)

                    var index = 0
                    while (floatBuffer.hasRemaining()) {
                        val confidence = floatBuffer.get().coerceIn(0f, 1f)
                        val alpha = (confidence * 255f).toInt()
                        pixels[index] = (alpha shl 24) or 0x00FFFFFF
                        index++
                    }
                    rawMask.setPixels(pixels, 0, maskWidth, 0, 0, maskWidth, maskHeight)

                    val matrix = Matrix()
                    if (isFrontCamera) {
                        matrix.postScale(-1f, 1f, maskWidth / 2f, maskHeight / 2f)
                    }

                    val orientedMask = if (!matrix.isIdentity) {
                        val transformed = Bitmap.createBitmap(
                            rawMask, 0, 0, maskWidth, maskHeight, matrix, true
                        )
                        if (transformed !== rawMask) rawMask.recycle()
                        transformed
                    } else {
                        rawMask
                    }

                    val safeCopy = orientedMask.copy(Bitmap.Config.ARGB_8888, false)
                    synchronized(this) {
                        val old = cachedMaskBitmap
                        cachedMaskBitmap = safeCopy
                        old?.recycle()
                    }
                    orientedMask.recycle()
                    rawMask.recycle()

                    onMaskUpdated(safeCopy)
                } catch (e: Exception) {
                    android.util.Log.e("PortraitSegmenter", "Error procesando máscara", e)
                } finally {
                    isProcessing.set(false)
                    runCatching { imageProxy.close() }
                }
            }
            .addOnFailureListener { e ->
                android.util.Log.w("PortraitSegmenter", "Fallo al procesar segmenter", e)
                isProcessing.set(false)
                runCatching { imageProxy.close() }
            }
    }

    fun close() {
        try {
            segmenter.close()
        } catch (_: Exception) {}
        synchronized(this) {
            cachedMaskBitmap?.recycle()
            cachedMaskBitmap = null
        }
    }
}
