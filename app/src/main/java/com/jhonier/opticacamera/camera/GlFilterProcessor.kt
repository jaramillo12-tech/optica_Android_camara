package com.jhonier.opticacamera.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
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

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var pbufferSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId: Int = 0
    private var oesTextureId: Int = 0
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
    private var uBrightnessLoc = -1
    private var uContrastLoc = -1
    private var uSaturationLoc = -1
    private var uTemperatureLoc = -1
    private var uTintLoc = -1
    private var uFadeLoc = -1
    private var uVignetteLoc = -1
    private var uGrainLoc = -1
    private var uSepiaLoc = -1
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

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        oesTextureId = texIds[0]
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

        val filter = activeFilter
        val elapsedSec = ((System.currentTimeMillis() - startTimeMs) % 60_000L) / 1000f

        val entries = outputSurfaces.entries.toList()
        for ((surfaceOutput, eglSurface) in entries) {
            if (!makeCurrent(eglSurface)) continue
            surfaceOutput.updateTransformMatrix(outputTransform, textureTransform)
            if (isFrontCamera) {
                android.opengl.Matrix.translateM(outputTransform, 0, 1f, 0f, 0f)
                android.opengl.Matrix.scaleM(outputTransform, 0, -1f, 1f, 1f)
            }
            val size = surfaceOutput.size
            GLES20.glViewport(0, 0, size.width, size.height)

            GLES20.glUseProgram(programId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glUniform1i(uTextureLoc, 0)
            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, outputTransform, 0)

            GLES20.glUniform1f(uBrightnessLoc, filter.brightness)
            GLES20.glUniform1f(uContrastLoc, filter.contrast)
            GLES20.glUniform1f(uSaturationLoc, filter.saturation)
            GLES20.glUniform1f(uTemperatureLoc, filter.temperature)
            GLES20.glUniform1f(uTintLoc, filter.tint)
            GLES20.glUniform1f(uFadeLoc, filter.fade)
            GLES20.glUniform1f(uVignetteLoc, filter.vignette)
            GLES20.glUniform1f(uGrainLoc, filter.grain)
            GLES20.glUniform1f(uSepiaLoc, filter.sepia)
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
            uBrightnessLoc = GLES20.glGetUniformLocation(programId, "uBrightness")
            uContrastLoc = GLES20.glGetUniformLocation(programId, "uContrast")
            uSaturationLoc = GLES20.glGetUniformLocation(programId, "uSaturation")
            uTemperatureLoc = GLES20.glGetUniformLocation(programId, "uTemperature")
            uTintLoc = GLES20.glGetUniformLocation(programId, "uTint")
            uFadeLoc = GLES20.glGetUniformLocation(programId, "uFade")
            uVignetteLoc = GLES20.glGetUniformLocation(programId, "uVignette")
            uGrainLoc = GLES20.glGetUniformLocation(programId, "uGrain")
            uSepiaLoc = GLES20.glGetUniformLocation(programId, "uSepia")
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
            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uTint;
            uniform float uFade;
            uniform float uVignette;
            uniform float uGrain;
            uniform float uSepia;
            uniform float uTime;

            float rand(vec2 co) {
                return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453);
            }

            void main() {
                vec4 tex = texture2D(uTexture, vTexCoord);
                vec3 col = tex.rgb;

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

                // Fade (lifted matte blacks)
                if (uFade > 0.001) {
                    col = mix(col, vec3(uFade * 0.9 + 0.05), uFade * 0.65);
                    col = max(col, vec3(uFade * 0.35));
                }

                // Vignette
                if (uVignette > 0.001) {
                    float dist = distance(vScreenUv, vec2(0.5, 0.5));
                    float vig = smoothstep(0.85, 0.25, dist * (1.0 + uVignette * 0.55));
                    col *= mix(1.0, vig, uVignette);
                }

                // Film grain
                if (uGrain > 0.001) {
                    float noise = (rand(vScreenUv * 320.0 + vec2(uTime * 13.7, uTime * 7.3)) - 0.5) * uGrain * 0.32;
                    col += vec3(noise);
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), tex.a);
            }
        """
    }
}
