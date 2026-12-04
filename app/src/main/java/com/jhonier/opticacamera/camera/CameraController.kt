package com.jhonier.opticacamera.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.MediaActionSound
import android.net.Uri
import android.provider.MediaStore
import android.view.MotionEvent
import androidx.annotation.OptIn
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.jhonier.opticacamera.data.MediaStoreRepository
import com.jhonier.opticacamera.model.AspectRatioMode
import com.jhonier.opticacamera.model.CameraTelemetry
import com.jhonier.opticacamera.model.CaptureMode
import com.jhonier.opticacamera.model.CaptureSpeedMode
import com.jhonier.opticacamera.model.FilterConfig
import com.jhonier.opticacamera.model.FlashMode
import com.jhonier.opticacamera.model.MotionPhotoMode
import com.jhonier.opticacamera.model.ProSettings
import com.jhonier.opticacamera.model.SensorProcessingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCamera2Interop::class)
class CameraController(
    private val context: Context,
    private val mediaStoreRepo: MediaStoreRepository,
    private val scope: CoroutineScope,
    private val onTelemetryUpdated: (CameraTelemetry) -> Unit,
    private val onZoomUpdated: (Float) -> Unit,
    private val onGlEffectFallback: (Boolean) -> Unit,
    private val onPhotoSaved: (Uri?, Boolean, String?) -> Unit,
    private val onVideoEvent: (isRecording: Boolean, isPaused: Boolean, durationSec: Long, savedUri: Uri?, errorMsg: String?) -> Unit,
    private val onCameraError: (String) -> Unit = {},
) {
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cachedStaticTelemetry: CameraTelemetry = CameraTelemetry()
    private var isFilterEffectNeeded: Boolean = false

    val glFilterProcessor = GlFilterProcessor {
        onGlEffectFallback(true)
    }
    val motionRecorder = MotionPhotoRecorder()
    val portraitSegmenter = PortraitSegmenter()

    @Volatile
    private var isUsingVendorExtension: Boolean = false

    private var cameraProvider: ProcessCameraProvider? = null

    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var previewViewRef: PreviewView? = null
    private var lastLifecycleOwner: LifecycleOwner? = null

    private var shutterSound: MediaActionSound? = try {
        MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) }
    } catch (_: Exception) {
        null
    }

    private var lastTelemetryUpdateMs = 0L
    private var currentLensFacing = CameraSelector.LENS_FACING_BACK
    private var currentMode = CaptureMode.PHOTO
    private var currentProcessing = SensorProcessingMode.ORIGINAL_ISP
    private var currentAspect = AspectRatioMode.RATIO_4_3
    private var currentFlash = FlashMode.OFF
    private var currentProSettings = ProSettings()
    private var currentMotionEnabled = true
    private var currentCaptureSpeed = CaptureSpeedMode.FAST
    private var currentSaveMirrored = true
    private var currentFilter: FilterConfig = com.jhonier.opticacamera.model.BuiltInFilters.ORIGINAL

    private var observedZoomLiveData: LiveData<ZoomState>? = null
    private val zoomObserver = Observer<ZoomState> { state ->
        onZoomUpdated(state.zoomRatio)
    }

    fun setFilter(filter: FilterConfig) {
        currentFilter = filter
        glFilterProcessor.activeFilter = filter
    }

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CaptureMode,
        lensFacingBack: Boolean,
        processingMode: SensorProcessingMode,
        aspectRatio: AspectRatioMode,
        flashMode: FlashMode,
        motionPhotoMode: MotionPhotoMode,
        proSettings: ProSettings,
        captureSpeedMode: CaptureSpeedMode,
        saveMirrored: Boolean,
        filterEffectNeeded: Boolean = !currentFilter.isIdentity(),
    ) {
        lastLifecycleOwner = lifecycleOwner
        previewViewRef = previewView
        currentMode = mode
        currentLensFacing = if (lensFacingBack) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        glFilterProcessor.isFrontCamera = (currentLensFacing == CameraSelector.LENS_FACING_FRONT)
        currentProcessing = processingMode
        currentAspect = aspectRatio
        currentFlash = flashMode
        currentProSettings = proSettings
        currentCaptureSpeed = captureSpeedMode
        currentSaveMirrored = saveMirrored
        isFilterEffectNeeded = filterEffectNeeded
        currentMotionEnabled = mode == CaptureMode.PHOTO && motionPhotoMode != MotionPhotoMode.OFF
        motionRecorder.isEnabled = currentMotionEnabled

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val extFuture = ExtensionsManager.getInstanceAsync(context, provider)
                extFuture.addListener({
                    try {
                        extensionsManager = extFuture.get()
                    } catch (e: Exception) {
                        android.util.Log.w("CameraController", "Extensiones de cámara no disponibles", e)
                        extensionsManager = null
                    }
                    try {
                        bindUseCasesInternal(lifecycleOwner, previewView)
                    } catch (e: Exception) {
                        android.util.Log.e("CameraController", "Error enlazando los casos de uso", e)
                        onCameraError("No se pudo iniciar la cámara")
                    }
                }, ContextCompat.getMainExecutor(context))
            } catch (e: Exception) {
                android.util.Log.e("CameraController", "No se pudo inicializar la cámara", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindUseCasesInternal(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
    ) {
        val provider = cameraProvider ?: return
        val baseSelector = CameraSelector.Builder()
            .requireLensFacing(currentLensFacing)
            .build()
        if (!runCatching { provider.hasCamera(baseSelector) }.getOrDefault(true)) {
            onCameraError("Este dispositivo no tiene la cámara seleccionada")
            return
        }

        // Choose Vendor Extension only when appropriate (never for front camera portrait due to lack of vendor support) and NOT using custom GL filter
        val requestedExtMode = when {
            currentMode == CaptureMode.NIGHT -> ExtensionMode.NIGHT
            currentMode == CaptureMode.PORTRAIT && currentLensFacing == CameraSelector.LENS_FACING_BACK -> ExtensionMode.BOKEH
            currentMode == CaptureMode.PHOTO && currentProcessing == SensorProcessingMode.HDR_SHARP -> ExtensionMode.HDR
            else -> ExtensionMode.NONE
        }


        val extManager = extensionsManager
        val effectiveSelector = if (
            requestedExtMode != ExtensionMode.NONE &&
            extManager != null &&
            extManager.isExtensionAvailable(baseSelector, requestedExtMode) &&
            currentFilter.isIdentity()
        ) {
            extManager.getExtensionEnabledCameraSelector(baseSelector, requestedExtMode)
        } else {
            baseSelector
        }

        val isUsingExtension = effectiveSelector !== baseSelector
        isUsingVendorExtension = isUsingExtension
        glFilterProcessor.isPortraitMode = (currentMode == CaptureMode.PORTRAIT && !isUsingExtension)

        val targetAspect = when (currentAspect) {
            AspectRatioMode.RATIO_16_9,
            AspectRatioMode.RATIO_FULL -> AspectRatio.RATIO_16_9
            AspectRatioMode.RATIO_4_3,
            AspectRatioMode.RATIO_1_1 -> AspectRatio.RATIO_4_3
        }
        val aspectResolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(targetAspect, AspectRatioStrategy.FALLBACK_RULE_AUTO)
            )
            .build()

        val previewBuilder = Preview.Builder()
            .setResolutionSelector(aspectResolutionSelector)

        // Attach Camera2 live telemetry listener to Preview
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession,
                    request: CaptureRequest,
                    result: TotalCaptureResult,
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastTelemetryUpdateMs < 300L) return
                    lastTelemetryUpdateMs = now
                    val iso = result.get(TotalCaptureResult.SENSOR_SENSITIVITY)
                    val exp = result.get(TotalCaptureResult.SENSOR_EXPOSURE_TIME)
                    onTelemetryUpdated(
                        cachedStaticTelemetry.copy(
                            iso = iso,
                            exposureTimeNs = exp,
                        )
                    )
                }
            }
        )

        val builtPreview = previewBuilder.build().apply {
            surfaceProvider = previewView.surfaceProvider
        }
        preview = builtPreview

        provider.unbindAll()

        if (currentMode == CaptureMode.VIDEO) {
            motionRecorder.isEnabled = false
            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.fromOrderedList(
                        listOf(Quality.FHD, Quality.HD, Quality.SD)
                    )
                )
                .build()
            val builtVideoCapture = VideoCapture.Builder(recorder)
                .setMirrorMode(
                    if (currentSaveMirrored) MirrorMode.MIRROR_MODE_ON_FRONT_ONLY
                    else MirrorMode.MIRROR_MODE_OFF
                )
                .build()
            videoCapture = builtVideoCapture
            imageCapture = null
            imageAnalysis = null

            val useEffect = isFilterEffectNeeded
            val groupWithEffect = buildUseCaseGroup(
                previewView = previewView,
                useEffect = useEffect,
                previewUseCase = builtPreview,
                videoUseCase = builtVideoCapture,
            )

            camera = try {
                onGlEffectFallback(false)
                provider.bindToLifecycle(lifecycleOwner, effectiveSelector, groupWithEffect)
            } catch (e: Exception) {
                android.util.Log.w("CameraController", "Reintentando sin efecto GL (video)", e)
                onGlEffectFallback(true)
                val fallbackGroup = buildUseCaseGroup(
                    previewView = previewView,
                    useEffect = false,
                    previewUseCase = builtPreview,
                    videoUseCase = builtVideoCapture,
                )
                bindOrReport(provider, lifecycleOwner, effectiveSelector, fallbackGroup)
            }
        } else {
            videoCapture = null
            val captureMode = when (currentCaptureSpeed) {
                CaptureSpeedMode.FAST -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                CaptureSpeedMode.QUALITY -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            }

            val imgBuilder = ImageCapture.Builder()
                .setCaptureMode(captureMode)
                .setFlashMode(mapFlashMode(currentFlash))
                .setResolutionSelector(aspectResolutionSelector)

            // Configure RAW+JPEG if supported and selected (only without Vendor Extension)
            val preCheckInfo = provider.availableCameraInfos.firstOrNull { info ->
                runCatching {
                    val facing = Camera2CameraInfo.from(info)
                        .getCameraCharacteristic(CameraCharacteristics.LENS_FACING)
                    facing == currentLensFacing
                }.getOrDefault(false)
            }
            if (currentProcessing == SensorProcessingMode.RAW_PLUS_JPEG && !isUsingExtension && preCheckInfo != null) {
                val caps = ImageCapture.getImageCaptureCapabilities(preCheckInfo)
                if (caps.supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)) {
                    imgBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                }
            }

            val builtImageCapture = imgBuilder.build()
            imageCapture = builtImageCapture

            val builtAnalysis = if (currentMotionEnabled && !isUsingExtension) {
                ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build().apply {
                        setAnalyzer(analysisExecutor, motionRecorder.analyzer)
                    }
            } else if (currentMode == CaptureMode.PORTRAIT && !isUsingExtension) {
                ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build().apply {
                        setAnalyzer(analysisExecutor) { imageProxy ->
                            portraitSegmenter.processImageProxy(
                                imageProxy = imageProxy,
                                isFrontCamera = currentLensFacing == CameraSelector.LENS_FACING_FRONT,
                                onMaskUpdated = { maskBmp ->
                                    glFilterProcessor.updateSegmentationMask(maskBmp)
                                }
                            )
                        }
                    }
            } else {
                null
            }
            imageAnalysis = builtAnalysis

            val isPortraitSoftwareNeeded = currentMode == CaptureMode.PORTRAIT && !isUsingExtension
            val useEffect = (isFilterEffectNeeded || isPortraitSoftwareNeeded) && !isUsingExtension

            val groupWithEffect = buildUseCaseGroup(
                previewView = previewView,
                useEffect = useEffect,
                previewUseCase = builtPreview,
                imageUseCase = builtImageCapture,
                analysisUseCase = builtAnalysis,
            )

            camera = try {
                onGlEffectFallback(!useEffect && isFilterEffectNeeded)
                provider.bindToLifecycle(lifecycleOwner, effectiveSelector, groupWithEffect)
            } catch (e: Exception) {
                android.util.Log.w("CameraController", "Reintentando sin análisis/efecto", e)
                // Retry without ImageAnalysis or without CameraEffect if device has stream limits
                onGlEffectFallback(isFilterEffectNeeded)
                val fallbackGroup = buildUseCaseGroup(
                    previewView = previewView,
                    useEffect = false,
                    previewUseCase = builtPreview,
                    imageUseCase = builtImageCapture,
                    analysisUseCase = null,
                )
                imageAnalysis = null
                bindOrReport(provider, lifecycleOwner, effectiveSelector, fallbackGroup)
            }
        }

        camera?.let { cam ->
            cachedStaticTelemetry = readStaticTelemetry(cam.cameraInfo)
            onTelemetryUpdated(cachedStaticTelemetry)
            applyTorchIfNeeded()
            applyManualAndProcessingControls()
            observedZoomLiveData?.removeObserver(zoomObserver)
            observedZoomLiveData = cam.cameraInfo.zoomState
            cam.cameraInfo.zoomState.observe(lifecycleOwner, zoomObserver)
        }
    }

    /** Último intento de enlace: si falla, avisa al usuario en vez de cerrar la app. */
    private fun bindOrReport(
        provider: ProcessCameraProvider,
        owner: LifecycleOwner,
        selector: CameraSelector,
        group: UseCaseGroup,
    ): Camera? = try {
        provider.bindToLifecycle(owner, selector, group)
    } catch (e: Exception) {
        android.util.Log.e("CameraController", "No se pudo enlazar la cámara", e)
        onCameraError("No se pudo iniciar la cámara")
        null
    }

    private fun buildUseCaseGroup(
        previewView: PreviewView,
        useEffect: Boolean,
        previewUseCase: Preview,
        imageUseCase: ImageCapture? = null,
        analysisUseCase: ImageAnalysis? = null,
        videoUseCase: VideoCapture<Recorder>? = null,
    ): UseCaseGroup {
        val builder = UseCaseGroup.Builder()
            .addUseCase(previewUseCase)
        imageUseCase?.let { builder.addUseCase(it) }
        analysisUseCase?.let { builder.addUseCase(it) }
        videoUseCase?.let { builder.addUseCase(it) }
        previewView.viewPort?.let { builder.setViewPort(it) }
        if (useEffect) {
            val targets = if (videoUseCase != null) {
                androidx.camera.core.CameraEffect.PREVIEW or androidx.camera.core.CameraEffect.VIDEO_CAPTURE
            } else {
                androidx.camera.core.CameraEffect.PREVIEW
            }
            val effect = LiveFilterCameraEffect(
                targets = targets,
                executor = glFilterProcessor.glExecutor,
                surfaceProcessor = glFilterProcessor,
                errorListener = {
                    onGlEffectFallback(true)
                }
            )
            builder.addEffect(effect)
        }
        return builder.build()
    }

    fun updateFlashMode(flashMode: FlashMode) {
        currentFlash = flashMode
        imageCapture?.flashMode = mapFlashMode(flashMode)
        applyTorchIfNeeded()
    }

    private fun applyTorchIfNeeded() {
        val cam = camera ?: return
        if (cam.cameraInfo.hasFlashUnit()) {
            cam.cameraControl.enableTorch(currentFlash == FlashMode.TORCH)
        }
    }

    fun updateProSettings(
        proSettings: ProSettings,
        processingMode: SensorProcessingMode,
        mode: CaptureMode,
    ) {
        currentProSettings = proSettings
        currentProcessing = processingMode
        currentMode = mode
        applyManualAndProcessingControls()
    }

    private fun applyManualAndProcessingControls() {
        val cam = camera ?: return
        val cam2Control = try {
            Camera2CameraControl.from(cam.cameraControl)
        } catch (_: Exception) {
            return
        }

        val optionsBuilder = CaptureRequestOptions.Builder()

        if (currentLensFacing == CameraSelector.LENS_FACING_FRONT) {
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.NOISE_REDUCTION_MODE,
                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
            )
            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.EDGE_MODE,
                CaptureRequest.EDGE_MODE_HIGH_QUALITY
            )
        }

        // Sensor post-processing tuning via Camera2
        when (currentProcessing) {
            SensorProcessingMode.PURE_SENSOR -> {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_MINIMAL
                )
            }
            SensorProcessingMode.HDR_SHARP -> {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_HIGH_QUALITY
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                )
            }
            SensorProcessingMode.ORIGINAL_ISP,
            SensorProcessingMode.RAW_PLUS_JPEG -> {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_FAST
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST
                )
            }
        }

        if (currentMode == CaptureMode.PRO) {
            val isManualAe = currentProSettings.iso != null || currentProSettings.shutterSpeedNs != null
            if (isManualAe) {
                val effectiveIso = (currentProSettings.iso ?: cachedStaticTelemetry.iso ?: 200)
                    .coerceIn(cachedStaticTelemetry.isoRange)
                val effectiveExp = (currentProSettings.shutterSpeedNs ?: cachedStaticTelemetry.exposureTimeNs ?: 16_666_666L)
                    .coerceIn(cachedStaticTelemetry.exposureRangeNs)
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, effectiveIso)
                optionsBuilder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, effectiveExp)
            }
            // Si AE es automático, no sobrescribimos CONTROL_AE_MODE para que CameraX gestione
            // el flash (ON / AUTO / OFF) normalmente también en modo Pro.

            val manualFocus = currentProSettings.focusDistance
            if (manualFocus != null && cachedStaticTelemetry.minFocusDistance > 0f) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_OFF
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    manualFocus.coerceIn(0f, cachedStaticTelemetry.minFocusDistance)
                )
            }

            if (currentProSettings.whiteBalance != com.jhonier.opticacamera.model.WhiteBalancePreset.AUTO) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_MODE,
                    currentProSettings.whiteBalance.awbMode
                )
            }
        }

        cam2Control.setCaptureRequestOptions(optionsBuilder.build())
        cam.cameraControl.setExposureCompensationIndex(
            currentProSettings.exposureCompensationIndex.coerceIn(
                cachedStaticTelemetry.evMin,
                cachedStaticTelemetry.evMax.coerceAtLeast(cachedStaticTelemetry.evMin)
            )
        )
    }

    fun setZoomRatio(ratio: Float) {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value
        val clamped = if (state != null) {
            ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        } else {
            ratio
        }
        cam.cameraControl.setZoomRatio(clamped)
    }

    fun setExposureIndex(index: Int) {
        val cam = camera ?: return
        val range = cam.cameraInfo.exposureState.exposureCompensationRange
        val clamped = index.coerceIn(range.lower, range.upper)
        cam.cameraControl.setExposureCompensationIndex(clamped)
    }

    fun focusAtPoint(x: Float, y: Float, previewView: PreviewView, lockAeAf: Boolean = false) {
        val cam = camera ?: return
        val factory = previewView.meteringPointFactory
        val point = factory.createPoint(x, y)
        val manualFocusActive = currentMode == CaptureMode.PRO && currentProSettings.focusDistance != null
        val flags = if (manualFocusActive) {
            FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
        } else {
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
        }
        val builder = FocusMeteringAction.Builder(point, flags)
        if (lockAeAf) {
            builder.disableAutoCancel()
        } else {
            builder.setAutoCancelDuration(4, TimeUnit.SECONDS)
        }
        cam.cameraControl.startFocusAndMetering(builder.build())
    }

    fun unlockFocusAndMetering() {
        camera?.cameraControl?.cancelFocusAndMetering()
    }

    fun takePhoto(
        filter: FilterConfig,
        processingMode: SensorProcessingMode,
        motionPhotoActive: Boolean,
        keepOriginalCopy: Boolean,
        shutterSoundEnabled: Boolean,
        selfieSmoothing: Boolean = false,
    ) {
        val capture = imageCapture ?: run {
            onPhotoSaved(null, false, "La cámara aún no está lista")
            return
        }
        // En modo Pro con AE manual (ISO o shutter manuales), CONTROL_AE_MODE está en OFF y el HAL
        // no dispara precapture de flash automático; pulsamos el LED brevemente si el flash está en ON.
        val cam = camera
        val isProManualAe = currentMode == CaptureMode.PRO &&
            (currentProSettings.iso != null || currentProSettings.shutterSpeedNs != null)
        val needsManualTorchFlash = isProManualAe &&
            currentFlash == FlashMode.ON &&
            currentLensFacing == CameraSelector.LENS_FACING_BACK &&
            cam?.cameraInfo?.hasFlashUnit() == true

        val doTakePicture = {
            if (shutterSoundEnabled) {
                runCatching { shutterSound?.play(MediaActionSound.SHUTTER_CLICK) }
            }

            val timestamp = MediaStoreRepository.buildTimestamp()

            // If RAW+JPEG is supported and selected without filter/motion conflict, try dual capture first
            val camInfo = camera?.cameraInfo
            val canRaw = camInfo != null &&
                processingMode == SensorProcessingMode.RAW_PLUS_JPEG &&
                capture.outputFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG

            if (canRaw) {
                val dngValues = mediaStoreRepo.createPhotoOutputValues("OPT_RAW_$timestamp.dng", "image/x-adobe-dng")
                val rawOptions = ImageCapture.OutputFileOptions.Builder(
                    context.contentResolver,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    dngValues
                ).build()
                val tempJpeg = File.createTempFile("optica_raw_jpg_", ".jpg", context.cacheDir)
                val jpegOptions = ImageCapture.OutputFileOptions.Builder(tempJpeg).build()

                capture.takePicture(
                    rawOptions,
                    jpegOptions,
                    cameraExecutor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            if (needsManualTorchFlash) applyTorchIfNeeded()
                            scope.launch {
                                val jpegUri = processAndSaveCapturedJpeg(
                                    tempJpeg = tempJpeg,
                                    timestamp = timestamp,
                                    filter = filter,
                                    processingMode = processingMode,
                                    motionFrames = null,
                                    keepOriginalCopy = keepOriginalCopy,
                                    selfieSmoothing = selfieSmoothing,
                                )
                                onPhotoSaved(jpegUri ?: outputFileResults.savedUri, false, null)
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (needsManualTorchFlash) applyTorchIfNeeded()
                            tempJpeg.delete()
                            onPhotoSaved(null, false, exception.message)
                        }
                    }
                )
            } else {
                // Standard / Motion Photo / Filtered capture preserving original sensor post-processing
                val tempJpeg = File.createTempFile("optica_still_", ".jpg", context.cacheDir)
                val fileOptions = ImageCapture.OutputFileOptions.Builder(tempJpeg).build()

                val shouldCaptureMotion = motionPhotoActive && currentMotionEnabled && imageAnalysis != null
                var capturedJpegDone = false
                var capturedFrames: List<android.graphics.Bitmap>? = null
                var captureError: String? = null
                val mergeLock = Any()

                fun tryFinalize() {
                    val readyFrames: List<android.graphics.Bitmap>?
                    val done: Boolean
                    val err: String?
                    synchronized(mergeLock) {
                        done = capturedJpegDone
                        readyFrames = capturedFrames
                        err = captureError
                    }
                    if (!done) return
                    if (err != null) {
                        tempJpeg.delete()
                        readyFrames?.forEach { it.recycle() }
                        onPhotoSaved(null, false, err)
                        return
                    }
                    if (shouldCaptureMotion && readyFrames == null) return

                    scope.launch {
                        val uri = processAndSaveCapturedJpeg(
                            tempJpeg = tempJpeg,
                            timestamp = timestamp,
                            filter = filter,
                            processingMode = processingMode,
                            motionFrames = readyFrames,
                            keepOriginalCopy = keepOriginalCopy,
                            selfieSmoothing = selfieSmoothing,
                        )
                        onPhotoSaved(uri, !readyFrames.isNullOrEmpty(), null)
                    }
                }

                if (shouldCaptureMotion) {
                    motionRecorder.captureMotionBurst { frames ->
                        synchronized(mergeLock) {
                            capturedFrames = frames
                        }
                        tryFinalize()
                    }
                }

                capture.takePicture(
                    fileOptions,
                    cameraExecutor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            if (needsManualTorchFlash) applyTorchIfNeeded()
                            synchronized(mergeLock) {
                                capturedJpegDone = true
                            }
                            tryFinalize()
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (needsManualTorchFlash) applyTorchIfNeeded()
                            synchronized(mergeLock) {
                                capturedJpegDone = true
                                captureError = exception.message ?: "Error al capturar foto"
                            }
                            tryFinalize()
                        }
                    }
                )
            }
        }

        if (needsManualTorchFlash && cam != null) {
            scope.launch {
                runCatching { cam.cameraControl.enableTorch(true) }
                kotlinx.coroutines.delay(160L)
                doTakePicture()
            }
        } else {
            doTakePicture()
        }
    }

    private suspend fun processAndSaveCapturedJpeg(
        tempJpeg: File,
        timestamp: String,
        filter: FilterConfig,
        processingMode: SensorProcessingMode,
        motionFrames: List<android.graphics.Bitmap>?,
        keepOriginalCopy: Boolean,
        selfieSmoothing: Boolean,
    ): Uri? = withContext(Dispatchers.IO) {
        try {
            val isFiltered = !filter.isIdentity()
            val hasMotion = !motionFrames.isNullOrEmpty()

            // Save untouched original sensor-processed photo if user opted in & a filter is active
            if (isFiltered && keepOriginalCopy) {
                val origBytes = tempJpeg.readBytes()
                mediaStoreRepo.saveJpegBytesToMediaStore(
                    bytes = origBytes,
                    displayName = "OPT_ORIG_${timestamp}.jpg",
                    sourceExifFile = tempJpeg,
                    filterName = "Original",
                    processingModeLabel = processingMode.title,
                    isMotionPhoto = false,
                )
            }

            val isPortraitSoftware = currentMode == CaptureMode.PORTRAIT && !isUsingVendorExtension
            val isFront = currentLensFacing == CameraSelector.LENS_FACING_FRONT
            val shouldMirror = isFront && currentSaveMirrored
            val shouldSmooth = isFront && selfieSmoothing
            // Solo se re-codifica cuando hay algo que aplicar; si no, se conserva el JPEG original
            // del sensor (sin pérdida de calidad y con su orientación EXIF intacta).
            val needsReencode = hasMotion || isFiltered || shouldMirror || shouldSmooth || isPortraitSoftware
            val stillBytes = if (needsReencode) {
                prepareProcessedJpegBytes(tempJpeg, filter, shouldMirror, shouldSmooth, isPortraitSoftware)
            } else {
                tempJpeg.readBytes()
            }

            if (hasMotion && motionFrames != null) {
                val motionBytes = MotionPhotoMuxer.encodeAndMuxMotionPhoto(
                    stillJpegBytes = stillBytes,
                    frames = motionFrames,
                    filter = filter,
                    cacheDir = context.cacheDir,
                )
                mediaStoreRepo.saveJpegBytesToMediaStore(
                    bytes = motionBytes,
                    displayName = "OPT_MP_${timestamp}.jpg",
                    sourceExifFile = tempJpeg,
                    filterName = filter.name,
                    processingModeLabel = processingMode.title,
                    isMotionPhoto = true,
                    forceNormalOrientation = true,
                )
            } else {
                mediaStoreRepo.saveJpegBytesToMediaStore(
                    bytes = stillBytes,
                    displayName = "OPT_${timestamp}.jpg",
                    sourceExifFile = tempJpeg,
                    filterName = filter.name,
                    processingModeLabel = processingMode.title,
                    isMotionPhoto = false,
                    forceNormalOrientation = needsReencode,
                )
            }
        } finally {
            tempJpeg.delete()
        }
    }

    private fun prepareProcessedJpegBytes(
        jpegFile: File,
        filter: FilterConfig,
        mirror: Boolean,
        smoothSelfie: Boolean,
        isPortraitSoftware: Boolean,
    ): ByteArray {
        val rawBytes = jpegFile.readBytes()
        val orientation = try {
            ExifInterface(jpegFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes
        var currentBmp = ImageFilterRenderer.rotateBitmapIfNeeded(decoded, orientation)
        if (currentBmp !== decoded) decoded.recycle()

        // Aplicar pipeline de postprocesado profesional de imagen (Reducción de ruido YCbCr y Color Grading editorial)
        val enhancedBmp = ProfessionalImageProcessor.enhanceCapturedBitmap(currentBmp, jpegFile, cachedStaticTelemetry.iso)
        if (enhancedBmp !== currentBmp) currentBmp.recycle()
        currentBmp = enhancedBmp

        if (isPortraitSoftware) {
            val mask = portraitSegmenter.lastMaskBitmap
            val portraitBmp = ImageFilterRenderer.applyPortraitBokehToBitmap(currentBmp, mask)
            if (portraitBmp !== currentBmp) currentBmp.recycle()
            currentBmp = portraitBmp
        }


        if (smoothSelfie) {
            val smoothed = ImageFilterRenderer.applySelfieInstagramSmoothing(currentBmp)
            if (smoothed !== currentBmp) currentBmp.recycle()
            currentBmp = smoothed
        }

        if (!filter.isIdentity()) {
            val filtered = ImageFilterRenderer.applyFilterToBitmap(currentBmp, filter)
            if (filtered !== currentBmp) currentBmp.recycle()
            currentBmp = filtered
        }

        if (mirror) {
            val matrix = android.graphics.Matrix().apply { preScale(-1f, 1f) }
            val flipped = Bitmap.createBitmap(currentBmp, 0, 0, currentBmp.width, currentBmp.height, matrix, true)
            if (flipped !== currentBmp) currentBmp.recycle()
            currentBmp = flipped
        }

        val outStream = ByteArrayOutputStream()
        currentBmp.compress(Bitmap.CompressFormat.JPEG, 95, outStream)
        currentBmp.recycle()
        return outStream.toByteArray()
    }


    fun startVideoRecording() {
        val vc = videoCapture ?: return
        if (activeRecording != null) return

        val name = "VID_${MediaStoreRepository.buildTimestamp()}.mp4"
        val mediaStoreOutput = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(mediaStoreRepo.createVideoOutputValues(name))
            .build()

        var pending = vc.output.prepareRecording(context, mediaStoreOutput)
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasAudio) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    onVideoEvent(true, false, 0L, null, null)
                }
                is VideoRecordEvent.Pause -> {
                    val sec = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    onVideoEvent(true, true, sec, null, null)
                }
                is VideoRecordEvent.Resume -> {
                    val sec = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    onVideoEvent(true, false, sec, null, null)
                }
                is VideoRecordEvent.Status -> {
                    val sec = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    onVideoEvent(true, false, sec, null, null)
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    if (event.hasError()) {
                        onVideoEvent(false, false, 0L, null, "Error al grabar video (${event.error})")
                    } else {
                        onVideoEvent(false, false, 0L, event.outputResults.outputUri, null)
                    }
                }
            }
        }
    }

    fun pauseOrResumeVideo(currentlyPaused: Boolean) {
        val rec = activeRecording ?: return
        if (currentlyPaused) rec.resume() else rec.pause()
    }

    fun stopVideoRecording() {
        activeRecording?.stop()
    }

    private fun readStaticTelemetry(cameraInfo: CameraInfo): CameraTelemetry {
        val cam2 = runCatching { Camera2CameraInfo.from(cameraInfo) }.getOrNull()
        val apertures = cam2?.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
        val focals = cam2?.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val isoRangeAndroid = cam2?.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRangeAndroid = cam2?.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocus = cam2?.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f
        val caps = cam2?.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val supportsRawCap = caps?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true
        val supportsRawOutput = runCatching {
            ImageCapture.getImageCaptureCapabilities(cameraInfo)
                .supportedOutputFormats
                .contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
        }.getOrDefault(false)

        val zoomState = cameraInfo.zoomState.value
        val minZ = zoomState?.minZoomRatio ?: 1f
        val maxZ = zoomState?.maxZoomRatio ?: 4f

        val discreteZooms = buildList {
            if (minZ < 0.85f) add((kotlin.math.round(minZ * 10f) / 10f))
            add(1f)
            if (maxZ >= 2f) add(2f)
            if (maxZ >= 5f) add(5f)
        }

        val evRange = cameraInfo.exposureState.exposureCompensationRange
        val evStep = cameraInfo.exposureState.exposureCompensationStep.toFloat()

        val selector = CameraSelector.Builder().requireLensFacing(currentLensFacing).build()
        val nightExt = extensionsManager?.isExtensionAvailable(selector, ExtensionMode.NIGHT) == true
        val portraitExt = extensionsManager?.isExtensionAvailable(selector, ExtensionMode.BOKEH) == true
        val hdrExt = extensionsManager?.isExtensionAvailable(selector, ExtensionMode.HDR) == true

        return CameraTelemetry(
            aperture = apertures?.firstOrNull(),
            focalLengthMm = focals?.firstOrNull(),
            lensFacingBack = currentLensFacing == CameraSelector.LENS_FACING_BACK,
            supportsRaw = supportsRawCap && supportsRawOutput,
            supportsNightExt = nightExt,
            supportsPortraitExt = portraitExt,
            supportsHdrExt = hdrExt,
            hasFlashUnit = cameraInfo.hasFlashUnit(),
            availableZoomRatios = discreteZooms,
            minZoom = minZ,
            maxZoom = maxZ,
            evMin = evRange.lower,
            evMax = evRange.upper,
            evStep = evStep,
            isoRange = if (isoRangeAndroid != null) isoRangeAndroid.lower..isoRangeAndroid.upper else 50..3200,
            exposureRangeNs = if (expRangeAndroid != null) expRangeAndroid.lower..expRangeAndroid.upper else 125_000L..500_000_000L,
            minFocusDistance = minFocus.coerceAtLeast(0f),
        )
    }

    private fun mapFlashMode(mode: FlashMode): Int {
        return when (mode) {
            FlashMode.OFF, FlashMode.TORCH -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
        }
    }

    fun release() {
        observedZoomLiveData?.removeObserver(zoomObserver)
        observedZoomLiveData = null
        motionRecorder.clear()
        portraitSegmenter.close()
        glFilterProcessor.release()
        shutterSound?.release()
        cameraExecutor.shutdown()
        analysisExecutor.shutdown()
    }

}
