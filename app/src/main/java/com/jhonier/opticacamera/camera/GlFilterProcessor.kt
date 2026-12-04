package com.jhonier.opticacamera.camera

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import com.jhonier.opticacamera.model.BuiltInFilters
import com.jhonier.opticacamera.model.FilterConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor

class HandlerExecutor(private val handler: Handler) : Executor {
    override fun execute(command: Runnable) {
        if (Thread.currentThread() == handler.looper.thread) {
            command.run()
        } else {
            handler.post(command)
        }
    }
}

class LiveFilterCameraEffect(
    targets: Int,
    executor: Executor,
    surfaceProcessor: SurfaceProcessor,
    errorListener: Consumer<Throwable>,
) : CameraEffect(targets, executor, surfaceProcessor, errorListener)

class GlFilterProcessor(
    private val onGlError: (Throwable) -> Unit = {},
) : SurfaceProcessor {

    private val glThread = HandlerThread("OpticaGlThread").apply { start() }
    private val glHandler = Handler(glThread.looper)
    val glExecutor: Executor = HandlerExecutor(glHandler)

    @Volatile
    var activeFilter: FilterConfig = BuiltInFilters.ORIGINAL

    @Volatile
    var isFrontCamera: Boolean = false

    @Volatile
    var isPortraitMode: Boolean = false

    @Volatile
    var portraitBlurRadius: Float = 0.65f

    private var pendingMaskBitmap: Bitmap? = null

    fun updateSegmentationMask(bitmap: Bitmap) {
        glHandler.post {
            if (isReleased) return@post
            val copy = try {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } catch (_: Exception) {
                null
            }
            if (copy != null) {
                val old = pendingMaskBitmap
                pendingMaskBitmap = copy
                old?.recycle()
            }
        }
    }

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var pbufferSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId: Int = 0
    private var oesTextureId: Int = 0
    private var maskTextureId: Int = 0
    private var inputSurfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null

    private val outputSurfaces = mutableMapOf<SurfaceOutput, EGLSurface>()
    private val textureTransform = FloatArray(16)
    private val outputTransform = FloatArray(16)
    private val startTimeMs = System.currentTimeMillis()
    private var isReleased = false
    private var glInitialized = false

    private val vertexCoords = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f,
    )
    private val texCoords = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f,
    )

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexCoords.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(vertexCoords)
        .apply { position(0) }

    private val texBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(texCoords.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(texCoords)
        .apply { position(0) }

    private var aPositionLoc = -1
    private var aTexCoordLoc = -1
    private var uTexMatrixLoc = -1
    private var uTextureLoc = -1
    private var uMaskTextureLoc = -1
    private var uIsPortraitLoc = -1
    private var uPortraitBlurLoc = -1
    private var uTexelSizeLoc = -1
    private var uBrightnessLoc = -1
    private var uContrastLoc = -1
    private var uSaturationLoc = -1
    private var uTemperatureLoc = -1
    private var uTintLoc = -1
    private var uFadeLoc = -1
    private var uVignetteLoc = -1
    private var uGrainLoc = -1
    private var uSepiaLoc = -1
    private var uFlashPopLoc = -1
    private var uHalationLoc = -1
    private var uTimeLoc = -1

    override fun onInputSurface(request: SurfaceRequest) {
        if (isReleased || !ensureGlInitialized()) {
            request.willNotProvideSurface()
            return
        }

        makeCurrent(pbufferSurface)
        inputSurface?.release()
        inputSurfaceTexture?.release()
        if (oesTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
            oesTextureId = 0
        }

        val texIds = IntArray(2)
        GLES20.glGenTextures(2, texIds, 0)
        oesTextureId = texIds[0]
        maskTextureId = texIds[1]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE
        )

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val st = SurfaceTexture(oesTextureId).apply {
            setDefaultBufferSize(request.resolution.width, request.resolution.height)
            setOnFrameAvailableListener({ surfaceTex ->
                renderFrame(surfaceTex)
            }, glHandler)
        }
        val surface = Surface(st)
        inputSurfaceTexture = st
        inputSurface = surface

        request.provideSurface(surface, glExecutor) {
            st.setOnFrameAvailableListener(null)
            st.release()
            surface.release()
            if (inputSurfaceTexture === st) {
                inputSurfaceTexture = null
                inputSurface = null
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (isReleased || !ensureGlInitialized()) {
            surfaceOutput.close()
            return
        }

        makeCurrent(pbufferSurface)
        val surface = surfaceOutput.getSurface(glExecutor) {
            removeOutputSurface(surfaceOutput)
        }
        val eglSurface = createWindowSurface(surface)
        if (eglSurface != EGL14.EGL_NO_SURFACE) {
            outputSurfaces[surfaceOutput] = eglSurface
        } else {
            surfaceOutput.close()
        }
    }

    private fun removeOutputSurface(surfaceOutput: SurfaceOutput) {
        val eglSurface = outputSurfaces.remove(surfaceOutput)
        if (eglSurface != null && eglSurface != EGL14.EGL_NO_SURFACE && eglDisplay != EGL14.EGL_NO_DISPLAY) {
            makeCurrent(pbufferSurface)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
        }
        surfaceOutput.close()
    }

    private fun renderFrame(surfaceTexture: SurfaceTexture) {
        if (isReleased || !glInitialized || eglDisplay == EGL14.EGL_NO_DISPLAY) return
        try {
            makeCurrent(pbufferSurface)
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(textureTransform)
        } catch (_: Exception) {
            return
        }

        if (outputSurfaces.isEmpty() || programId == 0 || oesTextureId == 0) return

        // Upload mask bitmap if pending
        val maskBmp = pendingMaskBitmap
        if (maskBmp != null && !maskBmp.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, maskBmp, 0)
            maskBmp.recycle()
            pendingMaskBitmap = null
        }

        val filter = activeFilter
        val elapsedSec = ((System.currentTimeMillis() - startTimeMs) % 60_000L) / 1000f

        val entries = outputSurfaces.entries.toList()
        for ((surfaceOutput, eglSurface) in entries) {
            if (!makeCurrent(eglSurface)) continue
            surfaceOutput.updateTransformMatrix(outputTransform, textureTransform)
            val size = surfaceOutput.size
            GLES20.glViewport(0, 0, size.width, size.height)

            GLES20.glUseProgram(programId)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glUniform1i(uTextureLoc, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId)
            GLES20.glUniform1i(uMaskTextureLoc, 1)

            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, outputTransform, 0)
            GLES20.glUniform1f(uIsPortraitLoc, if (isPortraitMode) 1f else 0f)
            GLES20.glUniform1f(uPortraitBlurLoc, portraitBlurRadius)
            GLES20.glUniform2f(uTexelSizeLoc, 1f / size.width.toFloat(), 1f / size.height.toFloat())

            GLES20.glUniform1f(uBrightnessLoc, filter.brightness)
            GLES20.glUniform1f(uContrastLoc, filter.contrast)
            GLES20.glUniform1f(uSaturationLoc, filter.saturation)
            GLES20.glUniform1f(uTemperatureLoc, filter.temperature)
            GLES20.glUniform1f(uTintLoc, filter.tint)
            GLES20.glUniform1f(uFadeLoc, filter.fade)
            GLES20.glUniform1f(uVignetteLoc, filter.vignette)
            GLES20.glUniform1f(uGrainLoc, filter.grain)
            GLES20.glUniform1f(uSepiaLoc, filter.sepia)
            GLES20.glUniform1f(uFlashPopLoc, filter.flashPop)
            GLES20.glUniform1f(uHalationLoc, filter.halation)
            GLES20.glUniform1f(uTimeLoc, elapsedSec)

            GLES20.glEnableVertexAttribArray(aPositionLoc)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

            GLES20.glEnableVertexAttribArray(aTexCoordLoc)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texBuffer)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(aPositionLoc)
            GLES20.glDisableVertexAttribArray(aTexCoordLoc)

            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }
    }

    private fun ensureGlInitialized(): Boolean {
        if (glInitialized) return true
        return try {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) {
                throw IllegalStateException("eglGetDisplay failed")
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                throw IllegalStateException("eglInitialize failed")
            }
            eglDisplay = display

            val config = chooseEglConfig(display, withRecordable = true)
                ?: chooseEglConfig(display, withRecordable = false)
                ?: throw IllegalStateException("No compatible EGLConfig found")
            eglConfig = config

            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            val context = EGL14.eglCreateContext(
                display,
                config,
                EGL14.EGL_NO_CONTEXT,
                contextAttribs,
                0
            )
            if (context == EGL14.EGL_NO_CONTEXT) {
                throw IllegalStateException("eglCreateContext failed: ${EGL14.eglGetError()}")
            }
            eglContext = context

            val pbufferAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            )
            val pbuffer = EGL14.eglCreatePbufferSurface(display, config, pbufferAttribs, 0)
            if (pbuffer == EGL14.EGL_NO_SURFACE) {
                throw IllegalStateException("eglCreatePbufferSurface failed")
            }
            pbufferSurface = pbuffer
            if (!makeCurrent(pbuffer)) {
                throw IllegalStateException("eglMakeCurrent(pbuffer) failed")
            }

            programId = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (programId == 0) {
                throw IllegalStateException("OpenGL shader program failed")
            }
            aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
            aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
            uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")
            uTextureLoc = GLES20.glGetUniformLocation(programId, "uTexture")
            uMaskTextureLoc = GLES20.glGetUniformLocation(programId, "uMaskTexture")
            uIsPortraitLoc = GLES20.glGetUniformLocation(programId, "uIsPortrait")
            uPortraitBlurLoc = GLES20.glGetUniformLocation(programId, "uPortraitBlur")
            uTexelSizeLoc = GLES20.glGetUniformLocation(programId, "uTexelSize")
            uBrightnessLoc = GLES20.glGetUniformLocation(programId, "uBrightness")
            uContrastLoc = GLES20.glGetUniformLocation(programId, "uContrast")
            uSaturationLoc = GLES20.glGetUniformLocation(programId, "uSaturation")
            uTemperatureLoc = GLES20.glGetUniformLocation(programId, "uTemperature")
            uTintLoc = GLES20.glGetUniformLocation(programId, "uTint")
            uFadeLoc = GLES20.glGetUniformLocation(programId, "uFade")
            uVignetteLoc = GLES20.glGetUniformLocation(programId, "uVignette")
            uGrainLoc = GLES20.glGetUniformLocation(programId, "uGrain")
            uSepiaLoc = GLES20.glGetUniformLocation(programId, "uSepia")
            uFlashPopLoc = GLES20.glGetUniformLocation(programId, "uFlashPop")
            uHalationLoc = GLES20.glGetUniformLocation(programId, "uHalation")
            uTimeLoc = GLES20.glGetUniformLocation(programId, "uTime")
            glInitialized = true
            true
        } catch (t: Throwable) {
            onGlError(t)
            false
        }
    }

    private fun chooseEglConfig(display: EGLDisplay, withRecordable: Boolean): EGLConfig? {
        val attribList = if (withRecordable) {
            intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1, // EGL_RECORDABLE_ANDROID
                EGL14.EGL_NONE
            )
        } else {
            intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
        }
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val ok = EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0)
        return if (ok && numConfigs[0] > 0) configs[0] else null
    }

    private fun createWindowSurface(surface: Surface): EGLSurface {
        val config = eglConfig ?: return EGL14.EGL_NO_SURFACE
        if (!surface.isValid) return EGL14.EGL_NO_SURFACE
        val attribs = intArrayOf(EGL14.EGL_NONE)
        return try {
            EGL14.eglCreateWindowSurface(eglDisplay, config, surface, attribs, 0)
        } catch (_: Exception) {
            EGL14.EGL_NO_SURFACE
        }
    }

    private fun makeCurrent(eglSurface: EGLSurface): Boolean {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglContext == EGL14.EGL_NO_CONTEXT || eglSurface == EGL14.EGL_NO_SURFACE) {
            return false
        }
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    fun release() {
        glHandler.post {
            isReleased = true
            outputSurfaces.keys.toList().forEach { removeOutputSurface(it) }
            inputSurface?.release()
            inputSurfaceTexture?.release()
            if (glInitialized && makeCurrent(pbufferSurface)) {
                if (oesTextureId != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                    oesTextureId = 0
                }
                if (maskTextureId != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(maskTextureId), 0)
                    maskTextureId = 0
                }
                if (programId != 0) {
                    GLES20.glDeleteProgram(programId)
                    programId = 0
                }
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    eglDisplay,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (pbufferSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, pbufferSurface)
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext)
                }
                EGL14.eglTerminate(eglDisplay)
            }
            glInitialized = false
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            pbufferSurface = EGL14.EGL_NO_SURFACE
            glThread.quitSafely()
        }
    }

    private fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (linkStatus[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = aPosition;
                vScreenUv = (aPosition.xy + 1.0) * 0.5;
                vTexCoord = (uTexMatrix * vec4(aTexCoord.x, aTexCoord.y, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            uniform samplerExternalOES uTexture;
            uniform sampler2D uMaskTexture;
            uniform float uIsPortrait;
            uniform float uPortraitBlur;
            uniform vec2 uTexelSize;

            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uTint;
            uniform float uFade;
            uniform float uVignette;
            uniform float uGrain;
            uniform float uSepia;
            uniform float uFlashPop;
            uniform float uHalation;
            uniform float uTime;

            float rand(vec2 co) {
                return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453);
            }

            float jointBilateralMask(vec2 uv, vec3 centerColor) {
                float rawMask = texture2D(uMaskTexture, vScreenUv).a;
                if (uIsPortrait < 0.5) return 1.0;

                float totalWeight = 1.0;
                float filteredMask = rawMask;
                vec2 off = uTexelSize * 2.5;

                vec2 offsets[4];
                offsets[0] = vec2(-off.x, -off.y);
                offsets[1] = vec2( off.x, -off.y);
                offsets[2] = vec2(-off.x,  off.y);
                offsets[3] = vec2( off.x,  off.y);

                for (int i = 0; i < 4; i++) {
                    vec2 sampleUv = clamp(uv + offsets[i], vec2(0.0), vec2(1.0));
                    vec3 sampleColor = texture2D(uTexture, sampleUv).rgb;
                    float sampleMask = texture2D(uMaskTexture, clamp(vScreenUv + offsets[i], vec2(0.0), vec2(1.0))).a;

                    float colorDiff = length(centerColor - sampleColor);
                    float colorWeight = exp(-colorDiff * 5.0);

                    filteredMask += sampleMask * colorWeight;
                    totalWeight += colorWeight;
                }

                return clamp(filteredMask / totalWeight, 0.0, 1.0);
            }

            vec3 dualKawaseBlur(vec2 uv, float radius) {
                vec2 d = uTexelSize * (radius * 3.5 + 1.0);
                vec3 col = texture2D(uTexture, uv).rgb * 4.0;

                col += texture2D(uTexture, uv + vec2(-d.x, -d.y)).rgb;
                col += texture2D(uTexture, uv + vec2( d.x, -d.y)).rgb;
                col += texture2D(uTexture, uv + vec2(-d.x,  d.y)).rgb;
                col += texture2D(uTexture, uv + vec2( d.x,  d.y)).rgb;

                return col / 8.0;
            }

            void main() {
                vec4 origTex = texture2D(uTexture, vTexCoord);
                vec3 col = origTex.rgb;

                if (uIsPortrait > 0.5) {
                    float maskVal = jointBilateralMask(vTexCoord, col);
                    if (maskVal < 0.99) {
                        vec3 blurred = dualKawaseBlur(vTexCoord, uPortraitBlur);
                        col = mix(blurred, col, maskVal);
                    }
                }

                // Direct Flash Hit
                if (uFlashPop > 0.001) {
                    vec2 flashCenter = vec2(0.5, 0.54);
                    vec2 delta = (vScreenUv - flashCenter) * vec2(1.0, 0.85);
                    float d2 = dot(delta, delta);
                    float d = sqrt(d2);
                    float beam = exp(-d2 * 4.2);
                    float edgeDrop = smoothstep(0.28, 0.92, d);

                    float gain = (1.0 + uFlashPop * 0.58 * beam) * (1.0 - edgeDrop * uFlashPop * 0.34);
                    col *= gain;

                    float lumFlash = dot(clamp(col, 0.0, 1.0), vec3(0.2126, 0.7152, 0.0722));
                    float spec = smoothstep(0.28, 0.88, lumFlash) * beam * uFlashPop * 0.14;
                    col += vec3(spec * 0.98, spec * 0.99, spec * 1.03);

                    vec3 over = max(col - 0.65, 0.0);
                    col = min(col, 0.65) + over / (1.0 + over * 1.45);
                }

                // Analog Film Halation
                if (uHalation > 0.001) {
                    vec2 off1 = vec2(0.0055, 0.0055);
                    vec2 off2 = vec2(0.0135, 0.0);
                    vec2 off3 = vec2(0.0, 0.0135);
                    vec3 s0 = texture2D(uTexture, vTexCoord + off1).rgb;
                    vec3 s1 = texture2D(uTexture, vTexCoord - off1).rgb;
                    vec3 s2 = texture2D(uTexture, vTexCoord + vec2(off1.x, -off1.y)).rgb;
                    vec3 s3 = texture2D(uTexture, vTexCoord + vec2(-off1.x, off1.y)).rgb;
                    vec3 s4 = texture2D(uTexture, vTexCoord + off2).rgb;
                    vec3 s5 = texture2D(uTexture, vTexCoord - off2).rgb;
                    vec3 s6 = texture2D(uTexture, vTexCoord + off3).rgb;
                    vec3 s7 = texture2D(uTexture, vTexCoord - off3).rgb;

                    vec3 bloom = vec3(0.0);
                    float w;
                    float l;
                    l = dot(s0, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s0 * (w * w);
                    l = dot(s1, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s1 * (w * w);
                    l = dot(s2, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s2 * (w * w);
                    l = dot(s3, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s3 * (w * w);
                    l = dot(s4, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s4 * (w * w);
                    l = dot(s5, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s5 * (w * w);
                    l = dot(s6, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s6 * (w * w);
                    l = dot(s7, vec3(0.2126, 0.7152, 0.0722)); w = clamp((l - 0.62) / 0.38, 0.0, 1.0); bloom += s7 * (w * w);

                    bloom *= 0.125;
                    vec3 halo = bloom * vec3(1.0, 0.88, 0.76) * uHalation * 0.72;
                    col = 1.0 - (1.0 - clamp(col, 0.0, 1.0)) * (1.0 - clamp(halo, 0.0, 0.85));
                }

                // Brightness
                col += vec3(uBrightness);

                // Contrast around midpoint
                col = (col - 0.5) * uContrast + 0.5;

                // Temperature (warm/cool) & Tint (green/magenta)
                col.r += uTemperature * 0.14 + uTint * 0.06;
                col.g -= uTint * 0.10;
                col.b -= uTemperature * 0.16 - uTint * 0.06;

                // Saturation
                float luma = dot(clamp(col, 0.0, 1.0), vec3(0.2126, 0.7152, 0.0722));
                col = mix(vec3(luma), col, uSaturation);

                // Sepia tone blend
                if (uSepia > 0.001) {
                    vec3 sep = vec3(
                        dot(col, vec3(0.393, 0.769, 0.189)),
                        dot(col, vec3(0.349, 0.686, 0.168)),
                        dot(col, vec3(0.272, 0.534, 0.131))
                    );
                    col = mix(col, sep, uSepia);
                }

                // Fade
                if (uFade > 0.001) {
                    float fadeScale = 1.0 - uFade * 0.50;
                    float fadeLift = uFade * 0.30;
                    col = col * fadeScale + vec3(fadeLift);
                }

                // Vignette
                if (uVignette > 0.001) {
                    float dist = distance(vScreenUv, vec2(0.5, 0.5)) * 1.4142135;
                    float edgeStart = 0.42 - uVignette * 0.14;
                    float vig = smoothstep(edgeStart, 1.02, dist);
                    col *= 1.0 - vig * (uVignette * 0.88);
                }

                // Film grain
                if (uGrain > 0.001) {
                    vec2 grainCell = floor(gl_FragCoord.xy / 2.0);
                    float noise = (rand(grainCell * 0.37 + vec2(uTime * 13.7, uTime * 7.3)) - 0.5) * uGrain * 0.28;
                    col += vec3(noise);
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), origTex.a);
            }
        """
    }
}
