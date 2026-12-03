package com.jhonier.opticacamera.camera

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.jhonier.opticacamera.model.FilterConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque

/**
 * Maintains a rolling circular buffer of recent camera frames via CameraX ImageAnalysis
 * so Motion Photos capture moments both BEFORE and AFTER the shutter tap, then muxes
 * the H.264 MP4 clip with official Google/Android Motion Photo XMP metadata.
 */
class MotionPhotoRecorder {

    private data class BufferedFrame(
        val bitmap: Bitmap,
        val rotationDegrees: Int,
        val timestampNs: Long,
    )

    private val lock = Any()
    private val preBuffer = ArrayDeque<BufferedFrame>(MAX_PRE_FRAMES + 2)
    private var postCaptureTarget: MutableList<BufferedFrame>? = null
    private var postFramesRemaining = 0
    private var onPostCaptureComplete: ((List<BufferedFrame>) -> Unit)? = null

    @Volatile
    var isEnabled: Boolean = true

    val analyzer = ImageAnalysis.Analyzer { image ->
        try {
            if (!isEnabled) {
                return@Analyzer // el bloque finally cierra la imagen
            }
            val bitmap = imageProxyToScaledBitmap(image)
            val frame = BufferedFrame(
                bitmap = bitmap,
                rotationDegrees = image.imageInfo.rotationDegrees,
                timestampNs = image.imageInfo.timestamp,
            )

            var callbackToInvoke: ((List<BufferedFrame>) -> Unit)? = null
            var collectedFrames: List<BufferedFrame>? = null

            synchronized(lock) {
                val activePost = postCaptureTarget
                if (activePost != null && postFramesRemaining > 0) {
                    activePost.add(frame)
                    postFramesRemaining--
                    if (postFramesRemaining == 0) {
                        callbackToInvoke = onPostCaptureComplete
                        collectedFrames = activePost.toList()
                        postCaptureTarget = null
                        onPostCaptureComplete = null
                    }
                } else {
                    if (preBuffer.size >= MAX_PRE_FRAMES) {
                        preBuffer.removeFirst().bitmap.recycle()
                    }
                    preBuffer.addLast(frame)
                }
            }

            val callback = callbackToInvoke
            val frames = collectedFrames
            if (callback != null && frames != null) {
                callback.invoke(frames)
            }
        } catch (e: Exception) {
            android.util.Log.w("MotionPhotoRecorder", "Error procesando un fotograma", e)
        } finally {
            image.close()
        }
    }

    /**
     * Snapshots the pre-shutter ring buffer and collects [POST_CAPTURE_FRAMES] more frames,
     * then invokes [onReady] with the ordered sequence of bitmaps to encode.
     */
    fun captureMotionBurst(onReady: (List<Bitmap>) -> Unit) {
        synchronized(lock) {
            // Cancel any stale collection
            postCaptureTarget = null
            onPostCaptureComplete = null

            val snapshot = preBuffer.map {
                BufferedFrame(
                    bitmap = it.bitmap.copy(Bitmap.Config.ARGB_8888, false),
                    rotationDegrees = it.rotationDegrees,
                    timestampNs = it.timestampNs,
                )
            }.toMutableList()

            if (snapshot.isEmpty()) {
                onReady(emptyList())
                return
            }

            postCaptureTarget = snapshot
            postFramesRemaining = POST_CAPTURE_FRAMES
            onPostCaptureComplete = { frames ->
                val rotated = frames.map { f ->
                    if (f.rotationDegrees != 0) {
                        val m = Matrix().apply { postRotate(f.rotationDegrees.toFloat()) }
                        val r = Bitmap.createBitmap(
                            f.bitmap,
                            0,
                            0,
                            f.bitmap.width,
                            f.bitmap.height,
                            m,
                            true
                        )
                        f.bitmap.recycle()
                        r
                    } else {
                        f.bitmap
                    }
                }
                onReady(rotated)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            preBuffer.forEach { it.bitmap.recycle() }
            preBuffer.clear()
            postCaptureTarget?.forEach { it.bitmap.recycle() }
            postCaptureTarget = null
            postFramesRemaining = 0
            onPostCaptureComplete = null
        }
    }

    private fun imageProxyToScaledBitmap(image: ImageProxy): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val full = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        buffer.rewind()
        full.copyPixelsFromBuffer(buffer)

        val strideCropped = if (rowPadding == 0) {
            full
        } else {
            val c = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
            full.recycle()
            c
        }

        val crop = image.cropRect
        val cropped = if (
            crop.left > 0 ||
            crop.top > 0 ||
            crop.width() < strideCropped.width ||
            crop.height() < strideCropped.height
        ) {
            val safeL = crop.left.coerceIn(0, (strideCropped.width - 1).coerceAtLeast(0))
            val safeT = crop.top.coerceIn(0, (strideCropped.height - 1).coerceAtLeast(0))
            val safeW = crop.width().coerceIn(1, strideCropped.width - safeL)
            val safeH = crop.height().coerceIn(1, strideCropped.height - safeT)
            val c = Bitmap.createBitmap(strideCropped, safeL, safeT, safeW, safeH)
            strideCropped.recycle()
            c
        } else {
            strideCropped
        }

        // Downscale gently to <= 720p for fast, smooth H.264 Motion Photo encoding
        val maxDim = maxOf(cropped.width, cropped.height)
        if (maxDim <= 720) return cropped
        val scale = 720f / maxDim.toFloat()
        val targetW = ((cropped.width * scale).toInt() / 2) * 2
        val targetH = ((cropped.height * scale).toInt() / 2) * 2
        val scaled = Bitmap.createScaledBitmap(cropped, targetW.coerceAtLeast(2), targetH.coerceAtLeast(2), true)
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    companion object {
        private const val MAX_PRE_FRAMES = 22
        private const val POST_CAPTURE_FRAMES = 14
    }
}

object MotionPhotoMuxer {

    /**
     * Encodes [frames] into an H.264 MP4 file applying [filter], then packages it into
     * [stillJpegBytes] with official Android Motion Photo XMP metadata.
     */
    fun encodeAndMuxMotionPhoto(
        stillJpegBytes: ByteArray,
        frames: List<Bitmap>,
        filter: FilterConfig,
        cacheDir: File,
    ): ByteArray {
        if (frames.size < 4) {
            frames.forEach { it.recycle() }
            return stillJpegBytes
        }

        val tempMp4 = File.createTempFile("optica_motion_", ".mp4", cacheDir)
        return try {
            val encoded = encodeFramesToMp4(frames, filter, tempMp4)
            frames.forEach { it.recycle() }
            if (!encoded || !tempMp4.exists() || tempMp4.length() < 512L) {
                return stillJpegBytes
            }
            val mp4Bytes = tempMp4.readBytes()
            val withXmp = injectMotionPhotoXmp(stillJpegBytes, mp4Bytes.size.toLong())
            ByteArrayOutputStream(withXmp.size + mp4Bytes.size).apply {
                write(withXmp)
                write(mp4Bytes)
            }.toByteArray()
        } catch (_: Exception) {
            frames.forEach { it.recycle() }
            stillJpegBytes
        } finally {
            tempMp4.delete()
        }
    }

    private fun encodeFramesToMp4(
        frames: List<Bitmap>,
        filter: FilterConfig,
        outputFile: File,
    ): Boolean {
        val first = frames.first()
        val width = (first.width / 2) * 2
        val height = (first.height / 2) * 2
        if (width < 16 || height < 16) return false

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 2_200_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 24)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var trackIndex = -1
        var muxerStarted = false
        var lastPtsUs = -1L

        val needsFullFilterPipeline = !filter.isIdentity() && (
            filter.flashPop > 0.005f ||
                filter.halation > 0.005f ||
                filter.vignette > 0.005f ||
                filter.grain > 0.005f
            )
        val paint = if (filter.isIdentity() || needsFullFilterPipeline) {
            Paint(Paint.FILTER_BITMAP_FLAG)
        } else {
            Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ImageFilterRenderer.buildColorMatrix(filter))
            }
        }

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()

            fun drain(endOfStream: Boolean) {
                if (endOfStream) {
                    codec.signalEndOfInputStream()
                }
                while (true) {
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(codec.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIndex >= 0 -> {
                            val encodedData = codec.getOutputBuffer(outIndex)
                            if (encodedData != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                if (bufferInfo.presentationTimeUs <= lastPtsUs) {
                                    bufferInfo.presentationTimeUs = lastPtsUs + 41_666L
                                }
                                lastPtsUs = bufferInfo.presentationTimeUs
                                muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            for (frame in frames) {
                val rendered = if (needsFullFilterPipeline) {
                    ImageFilterRenderer.applyFilterToBitmap(frame, filter)
                } else {
                    frame
                }
                val canvas = inputSurface.lockCanvas(null)
                try {
                    val dst = android.graphics.Rect(0, 0, width, height)
                    canvas.drawBitmap(rendered, null, dst, paint)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                    if (rendered !== frame) {
                        rendered.recycle()
                    }
                }
                Thread.sleep(24L)
                drain(false)
            }

            drain(true)
            inputSurface.release()
            return muxerStarted
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            try {
                codec.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) muxer.stop()
            } catch (_: Exception) {
            }
            try {
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun injectMotionPhotoXmp(jpegBytes: ByteArray, mp4LengthBytes: Long): ByteArray {
        if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return jpegBytes
        }

        val xmpBody = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                  xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                  xmlns:Container="http://ns.google.com/photos/1.0/container/"
                  xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                  GCamera:MotionPhoto="1"
                  GCamera:MotionPhotoVersion="1"
                  GCamera:MotionPhotoPresentationTimestampUs="900000">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item
                          Item:Semantic="Primary"
                          Item:Mime="image/jpeg" />
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item
                          Item:Semantic="MotionPhoto"
                          Item:Mime="video/mp4"
                          Item:Length="$mp4LengthBytes" />
                      </rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val header = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)
        val bodyBytes = xmpBody.toByteArray(Charsets.UTF_8)
        val segmentLength = 2 + header.size + bodyBytes.size
        if (segmentLength > 65535) return jpegBytes

        val app1 = ByteBuffer.allocate(2 + segmentLength).order(ByteOrder.BIG_ENDIAN).apply {
            put(0xFF.toByte())
            put(0xE1.toByte())
            putShort(segmentLength.toShort())
            put(header)
            put(bodyBytes)
        }.array()

        return ByteArrayOutputStream(jpegBytes.size + app1.size).apply {
            write(jpegBytes, 0, 2) // SOI
            write(app1)
            write(jpegBytes, 2, jpegBytes.size - 2)
        }.toByteArray()
    }
}
