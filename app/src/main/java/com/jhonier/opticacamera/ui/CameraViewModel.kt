package com.jhonier.opticacamera.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.jhonier.opticacamera.camera.CameraController
import com.jhonier.opticacamera.camera.HorizonLevelSensor
import com.jhonier.opticacamera.camera.ImageFilterRenderer
import com.jhonier.opticacamera.data.MediaStoreRepository
import com.jhonier.opticacamera.data.SettingsRepository
import com.jhonier.opticacamera.data.UserCameraPreferences
import com.jhonier.opticacamera.model.AspectRatioMode
import com.jhonier.opticacamera.model.BuiltInFilters
import com.jhonier.opticacamera.model.CameraTelemetry
import com.jhonier.opticacamera.model.CaptureMode
import com.jhonier.opticacamera.model.CaptureSpeedMode
import com.jhonier.opticacamera.model.CapturedMediaItem
import com.jhonier.opticacamera.model.FilterConfig
import com.jhonier.opticacamera.model.FlashMode
import com.jhonier.opticacamera.model.GridOverlayMode
import com.jhonier.opticacamera.model.MotionPhotoMode
import com.jhonier.opticacamera.model.ProSettings
import com.jhonier.opticacamera.model.SensorProcessingMode
import com.jhonier.opticacamera.model.WhiteBalancePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

data class FocusReticleState(
    val x: Float,
    val y: Float,
    val isLocked: Boolean = false,
    val visible: Boolean = true,
)

data class CameraUiState(
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val lensFacingBack: Boolean = true,
    val flashMode: FlashMode = FlashMode.OFF,
    val timerSeconds: Int = 0, // 0, 3, 10
    val countdownRemaining: Int = 0,
    val isCapturingPhoto: Boolean = false,
    val shutterFlashTick: Int = 0,
    val isRecordingVideo: Boolean = false,
    val isVideoPaused: Boolean = false,
    val videoDurationSec: Long = 0L,
    val zoomRatio: Float = 1f,
    val telemetry: CameraTelemetry = CameraTelemetry(),
    val proSettings: ProSettings = ProSettings(),
    val preferences: UserCameraPreferences = UserCameraPreferences(),
    val draftFilter: FilterConfig = BuiltInFilters.ORIGINAL,
    val isFilterBarExpanded: Boolean = false,
    val isFilterStudioOpen: Boolean = false,
    val isSettingsSheetOpen: Boolean = false,
    val glEffectFallbackActive: Boolean = false,
    val focusReticle: FocusReticleState? = null,
    val statusBanner: String? = null,
    val mediaItems: List<CapturedMediaItem> = emptyList(),
    val isLoadingMedia: Boolean = false,
    val isScreenFlashActive: Boolean = false,
    val isScreenTorchActive: Boolean = false,
) {
    val allFilters: List<FilterConfig>
        get() = BuiltInFilters.PRESETS + preferences.customFilters

    val activeFilter: FilterConfig
        get() = if (isFilterStudioOpen) {
            draftFilter
        } else {
            allFilters.firstOrNull { it.id == preferences.activeFilterId } ?: BuiltInFilters.ORIGINAL
        }

    val isMotionPhotoEffective: Boolean
        get() = captureMode == CaptureMode.PHOTO &&
            preferences.motionPhotoMode != MotionPhotoMode.OFF &&
            preferences.processingMode != SensorProcessingMode.RAW_PLUS_JPEG
}

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val mediaStoreRepo = MediaStoreRepository(application)
    val horizonSensor = HorizonLevelSensor(application)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var focusHideJob: Job? = null
    private var bannerJob: Job? = null

    val cameraController = CameraController(
        context = application,
        mediaStoreRepo = mediaStoreRepo,
        scope = viewModelScope,
        onTelemetryUpdated = { telemetry ->
            _uiState.update { it.copy(telemetry = telemetry) }
        },
        onZoomUpdated = { zoom ->
            _uiState.update { it.copy(zoomRatio = zoom) }
        },
        onGlEffectFallback = { fallback ->
            _uiState.update { it.copy(glEffectFallbackActive = fallback) }
        },
        onPhotoSaved = { uri, isMotion, errorMsg ->
            _uiState.update { it.copy(isCapturingPhoto = false) }
            if (errorMsg != null) {
                showBanner(errorMsg)
            } else if (uri != null) {
                showBanner(if (isMotion) "Foto en movimiento guardada" else "Foto guardada")
                refreshMedia()
            }
        },
        onVideoEvent = { recording, paused, durationSec, savedUri, errorMsg ->
            _uiState.update {
                it.copy(
                    isRecordingVideo = recording,
                    isVideoPaused = paused,
                    videoDurationSec = durationSec,
                )
            }
            if (errorMsg != null) {
                showBanner(errorMsg)
            } else if (savedUri != null) {
                showBanner("Video guardado en galería")
                refreshMedia()
            }
        },
        onCameraError = { msg -> showBanner(msg) },
    )

    init {
        viewModelScope.launch {
            settingsRepo.preferencesFlow.collect { prefs ->
                _uiState.update { state ->
                    val updated = state.copy(preferences = prefs)
                    cameraController.setFilter(updated.activeFilter)
                    updated
                }
            }
        }
        refreshMedia()
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val s = _uiState.value
        cameraController.setFilter(s.activeFilter)
        cameraController.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            mode = s.captureMode,
            lensFacingBack = s.lensFacingBack,
            processingMode = s.preferences.processingMode,
            aspectRatio = s.preferences.aspectRatio,
            flashMode = s.flashMode,
            motionPhotoMode = s.preferences.motionPhotoMode,
            proSettings = s.proSettings,
            captureSpeedMode = s.preferences.captureSpeedMode,
            saveMirrored = s.preferences.saveMirrored,
            filterEffectNeeded = !s.activeFilter.isIdentity() || s.isFilterStudioOpen,
        )
    }

    fun refreshMedia() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMedia = true) }
            val items = mediaStoreRepo.loadOpticaMedia()
            _uiState.update { it.copy(mediaItems = items, isLoadingMedia = false) }
        }
    }

    fun setCaptureMode(mode: CaptureMode, lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        if (_uiState.value.isRecordingVideo) return
        _uiState.update { it.copy(captureMode = mode) }
        bindCamera(lifecycleOwner, previewView)
    }

    fun flipCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        if (_uiState.value.isRecordingVideo) return
        val newLensFacingBack = !_uiState.value.lensFacingBack
        _uiState.update {
            it.copy(
                lensFacingBack = newLensFacingBack,
                isScreenTorchActive = !newLensFacingBack && it.flashMode == FlashMode.TORCH
            )
        }
        bindCamera(lifecycleOwner, previewView)
    }

    fun cycleFlashMode() {
        val next = when (_uiState.value.flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.OFF
        }
        _uiState.update {
            it.copy(
                flashMode = next,
                isScreenTorchActive = !it.lensFacingBack && next == FlashMode.TORCH
            )
        }
        cameraController.updateFlashMode(next)
    }

    fun cycleMotionPhotoMode(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val next = when (_uiState.value.preferences.motionPhotoMode) {
            MotionPhotoMode.OFF -> MotionPhotoMode.AUTO
            MotionPhotoMode.AUTO -> MotionPhotoMode.ON
            MotionPhotoMode.ON -> MotionPhotoMode.OFF
        }
        _uiState.update { it.copy(preferences = it.preferences.copy(motionPhotoMode = next)) }
        viewModelScope.launch {
            settingsRepo.setMotionPhotoMode(next)
            bindCamera(lifecycleOwner, previewView)
            showBanner("Foto en movimiento: ${next.label}")
        }
    }

    fun cycleTimer() {
        val next = when (_uiState.value.timerSeconds) {
            0 -> 3
            3 -> 10
            else -> 0
        }
        _uiState.update { it.copy(timerSeconds = next) }
    }

    fun cycleAspectRatio(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val next = when (_uiState.value.preferences.aspectRatio) {
            AspectRatioMode.RATIO_4_3 -> AspectRatioMode.RATIO_16_9
            AspectRatioMode.RATIO_16_9 -> AspectRatioMode.RATIO_1_1
            AspectRatioMode.RATIO_1_1 -> AspectRatioMode.RATIO_FULL
            AspectRatioMode.RATIO_FULL -> AspectRatioMode.RATIO_4_3
        }
        _uiState.update { it.copy(preferences = it.preferences.copy(aspectRatio = next)) }
        viewModelScope.launch {
            settingsRepo.setAspectRatio(next)
            // La re-vinculación se ejecuta desde CameraScreen tras el layout para que previewView.viewPort ya tenga las dimensiones nuevas.
        }
    }

    fun cycleGridMode() {
        val entries = GridOverlayMode.entries
        val current = _uiState.value.preferences.gridMode
        val next = entries[(current.ordinal + 1) % entries.size]
        setGridMode(next)
    }

    fun setGridMode(mode: GridOverlayMode) {
        viewModelScope.launch {
            settingsRepo.setGridMode(mode)
            showBanner("Cuadrícula: ${mode.label}")
        }
    }

    fun setProcessingMode(
        mode: SensorProcessingMode,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
    ) {
        _uiState.update { it.copy(preferences = it.preferences.copy(processingMode = mode)) }
        viewModelScope.launch {
            settingsRepo.setProcessingMode(mode)
            if (mode == SensorProcessingMode.RAW_PLUS_JPEG && !_uiState.value.telemetry.supportsRaw) {
                showBanner("Este sensor no admite DNG; usando máxima calidad")
            }
            bindCamera(lifecycleOwner, previewView)
        }
    }

    fun setKeepOriginalCopy(keep: Boolean) {
        viewModelScope.launch { settingsRepo.setKeepOriginalCopy(keep) }
    }

    fun setShowLevelIndicator(show: Boolean) {
        viewModelScope.launch { settingsRepo.setShowLevelIndicator(show) }
    }

    fun setShutterSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShutterSoundEnabled(enabled) }
    }

    fun toggleFilterBar() {
        _uiState.update {
            val next = !it.isFilterBarExpanded
            it.copy(
                isFilterBarExpanded = next,
                isFilterStudioOpen = if (!next) false else it.isFilterStudioOpen
            )
        }
    }

    fun selectFilter(filter: FilterConfig, lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val wasNeeded = !_uiState.value.activeFilter.isIdentity() || _uiState.value.isFilterStudioOpen
        val nowNeeded = !filter.isIdentity()
        _uiState.update { it.copy(draftFilter = filter, isFilterStudioOpen = false) }
        cameraController.setFilter(filter)
        viewModelScope.launch {
            settingsRepo.setActiveFilterId(filter.id)
            if (wasNeeded != nowNeeded) {
                bindCamera(lifecycleOwner, previewView)
            }
        }
    }

    fun openFilterStudio(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val current = _uiState.value.activeFilter
        val wasNeeded = !current.isIdentity()
        _uiState.update {
            it.copy(
                isFilterBarExpanded = true,
                isFilterStudioOpen = true,
                draftFilter = current
            )
        }
        if (!wasNeeded) {
            bindCamera(lifecycleOwner, previewView)
        }
    }

    fun closeFilterStudio(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val saved = _uiState.value.allFilters.firstOrNull {
            it.id == _uiState.value.preferences.activeFilterId
        } ?: BuiltInFilters.ORIGINAL
        _uiState.update { it.copy(isFilterStudioOpen = false, draftFilter = saved) }
        cameraController.setFilter(saved)
        if (saved.isIdentity()) {
            bindCamera(lifecycleOwner, previewView)
        }
    }

    fun updateDraftFilter(transform: (FilterConfig) -> FilterConfig) {
        _uiState.update { state ->
            val updated = transform(state.draftFilter)
            cameraController.setFilter(updated)
            state.copy(draftFilter = updated)
        }
    }

    fun saveCustomFilter(name: String) {
        val trimmed = name.trim().ifEmpty { "Mi Filtro" }
        val draft = _uiState.value.draftFilter
        val id = if (draft.isCustom && draft.name == trimmed) {
            draft.id
        } else {
            "custom_${UUID.randomUUID().toString().take(8)}"
        }
        val toSave = draft.copy(
            id = id,
            name = trimmed,
            isCustom = true,
            swatchHex = computeSwatchColor(draft),
        )
        viewModelScope.launch {
            settingsRepo.saveCustomFilter(toSave)
            _uiState.update { it.copy(isFilterStudioOpen = false, draftFilter = toSave) }
            cameraController.setFilter(toSave)
            showBanner("Filtro '$trimmed' guardado")
        }
    }

    fun deleteCustomFilter(filterId: String) {
        viewModelScope.launch {
            settingsRepo.deleteCustomFilter(filterId)
            showBanner("Filtro eliminado")
        }
    }

    fun setSettingsSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isSettingsSheetOpen = open) }
    }

    fun setZoomRatio(ratio: Float) {
        cameraController.setZoomRatio(ratio)
    }

    fun setSelfieSmoothing(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSelfieSmoothing(enabled) }
    }

    fun setSaveMirrored(
        save: Boolean,
        lifecycleOwner: LifecycleOwner? = null,
        previewView: PreviewView? = null,
    ) {
        _uiState.update { it.copy(preferences = it.preferences.copy(saveMirrored = save)) }
        viewModelScope.launch {
            settingsRepo.setSaveMirrored(save)
            if (lifecycleOwner != null && previewView != null && _uiState.value.captureMode == CaptureMode.VIDEO && !_uiState.value.isRecordingVideo) {
                bindCamera(lifecycleOwner, previewView)
            }
        }
    }

    fun setCaptureSpeedMode(mode: CaptureSpeedMode, lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        _uiState.update { it.copy(preferences = it.preferences.copy(captureSpeedMode = mode)) }
        viewModelScope.launch {
            settingsRepo.setCaptureSpeedMode(mode)
            bindCamera(lifecycleOwner, previewView)
            showBanner("Velocidad de captura: ${mode.label}")
        }
    }

    fun onPinchZoom(zoomFactor: Float) {
        val current = _uiState.value.zoomRatio
        setZoomRatio(current * zoomFactor)
    }

    fun onDoubleTapZoom(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val available = _uiState.value.telemetry.availableZoomRatios
        val current = _uiState.value.zoomRatio
        val target = if (available.isNotEmpty()) {
            val nextIdx = (available.indexOfFirst { kotlin.math.abs(it - current) < 0.1f } + 1) % available.size
            available[nextIdx]
        } else {
            if (current < 1.9f) 2f else 1f
        }
        setZoomRatio(target)
    }

    fun onTapFocus(x: Float, y: Float, previewView: PreviewView, lock: Boolean = false) {
        cameraController.focusAtPoint(x, y, previewView, lockAeAf = lock)
        _uiState.update {
            it.copy(focusReticle = FocusReticleState(x = x, y = y, isLocked = lock, visible = true))
        }
        focusHideJob?.cancel()
        if (!lock) {
            focusHideJob = viewModelScope.launch {
                delay(3200L)
                _uiState.update { it.copy(focusReticle = null) }
            }
        }
    }

    fun unlockFocus() {
        cameraController.unlockFocusAndMetering()
        _uiState.update { it.copy(focusReticle = null) }
    }

    fun setExposureIndex(index: Int) {
        _uiState.update { state ->
            val newPro = state.proSettings.copy(exposureCompensationIndex = index)
            cameraController.setExposureIndex(index)
            state.copy(proSettings = newPro)
        }
    }

    fun updateProSettings(transform: (ProSettings) -> ProSettings) {
        _uiState.update { state ->
            val newPro = transform(state.proSettings)
            cameraController.updateProSettings(
                proSettings = newPro,
                processingMode = state.preferences.processingMode,
                mode = state.captureMode,
            )
            state.copy(proSettings = newPro)
        }
    }

    fun onShutterClicked() {
        val state = _uiState.value
        if (state.captureMode == CaptureMode.VIDEO) {
            if (state.isRecordingVideo) {
                cameraController.stopVideoRecording()
            } else {
                cameraController.startVideoRecording()
            }
            return
        }

        if (state.isCapturingPhoto) return

        if (state.countdownRemaining > 0) {
            // Cancel pending timer
            timerJob?.cancel()
            _uiState.update { it.copy(countdownRemaining = 0) }
            return
        }

        val delaySec = state.timerSeconds
        if (delaySec > 0) {
            timerJob?.cancel()
            timerJob = viewModelScope.launch {
                for (t in delaySec downTo 1) {
                    _uiState.update { it.copy(countdownRemaining = t) }
                    delay(1000L)
                }
                _uiState.update { it.copy(countdownRemaining = 0) }
                executePhotoCapture()
            }
        } else {
            executePhotoCapture()
        }
    }

    fun pauseOrResumeVideo() {
        cameraController.pauseOrResumeVideo(_uiState.value.isVideoPaused)
    }

    private fun executePhotoCapture() {
        val s = _uiState.value
        val isFront = !s.lensFacingBack
        val needsScreenFlash = isFront && s.flashMode != FlashMode.OFF

        viewModelScope.launch {
            val flashStartedAt = SystemClock.elapsedRealtime()
            if (needsScreenFlash) {
                // 1) Encender la pantalla (blanco + brillo máximo) y dar tiempo a que el sensor
                //    adapte la exposición a la luz de la pantalla antes de disparar.
                _uiState.update {
                    it.copy(
                        isScreenFlashActive = true,
                        isCapturingPhoto = true,
                        shutterFlashTick = it.shutterFlashTick + 1
                    )
                }
                delay(SCREEN_FLASH_WARMUP_MS)
            } else {
                _uiState.update {
                    it.copy(
                        isCapturingPhoto = true,
                        shutterFlashTick = it.shutterFlashTick + 1
                    )
                }
            }

            cameraController.takePhoto(
                filter = s.activeFilter,
                processingMode = s.preferences.processingMode,
                motionPhotoActive = s.isMotionPhotoEffective && !isFront,
                keepOriginalCopy = s.preferences.keepOriginalCopy,
                shutterSoundEnabled = s.preferences.shutterSoundEnabled,
                selfieSmoothing = s.preferences.selfieSmoothing,
            )

            if (needsScreenFlash) {
                // 2) Mantener el destello hasta que la foto termine de guardarse (con tope de seguridad)
                withTimeoutOrNull(SCREEN_FLASH_MAX_WAIT_MS) {
                    _uiState.first { !it.isCapturingPhoto }
                }
                // 3) Duración mínima total del destello, como en la cámara de Instagram
                val elapsed = SystemClock.elapsedRealtime() - flashStartedAt
                if (elapsed < SCREEN_FLASH_MIN_TOTAL_MS) {
                    delay(SCREEN_FLASH_MIN_TOTAL_MS - elapsed)
                }
                _uiState.update { it.copy(isScreenFlashActive = false) }
            }
        }
    }

    fun deleteMediaItem(item: CapturedMediaItem) {
        viewModelScope.launch {
            val ok = mediaStoreRepo.deleteMedia(item.uri)
            if (ok) {
                refreshMedia()
                showBanner("Elemento eliminado")
            }
        }
    }

    fun applyFilterToExistingPhoto(sourceUri: Uri, filter: FilterConfig, onDone: (Uri?) -> Unit) {
        viewModelScope.launch {
            val savedUri = withContext(Dispatchers.IO) {
                val resolver = getApplication<Application>().contentResolver
                val tempIn = File.createTempFile("optica_edit_in_", ".jpg", getApplication<Application>().cacheDir)
                try {
                    resolver.openInputStream(sourceUri)?.use { input ->
                        tempIn.outputStream().use { out -> input.copyTo(out) }
                    } ?: return@withContext null

                    val bytes = ImageFilterRenderer.applyFilterToJpegFile(tempIn, filter)
                    mediaStoreRepo.saveJpegBytesToMediaStore(
                        bytes = bytes,
                        displayName = "OPT_EDIT_${MediaStoreRepository.buildTimestamp()}.jpg",
                        sourceExifFile = tempIn,
                        filterName = filter.name,
                        processingModeLabel = "Edición posterior",
                        isMotionPhoto = false,
                        // Con filtro los píxeles ya salen rotados; sin filtro se conservan los bytes originales
                        forceNormalOrientation = !filter.isIdentity(),
                    )
                } finally {
                    tempIn.delete()
                }
            }
            if (savedUri != null) {
                refreshMedia()
                showBanner("Copia con filtro '${filter.name}' guardada")
            }
            onDone(savedUri)
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    private fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob?.cancel()
        bannerJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    private fun computeSwatchColor(filter: FilterConfig): Long {
        return when {
            filter.flashPop > 0.25f -> 0xFFF4E6C8
            filter.saturation < 0.25f -> 0xFF6B7280
            filter.temperature > 0.15f -> 0xFFE69F3E
            filter.temperature < -0.15f -> 0xFF4BA3E3
            filter.tint > 0.15f -> 0xFFD96BD6
            else -> 0xFFF5B731
        }
    }

    override fun onCleared() {
        super.onCleared()
        horizonSensor.stop()
        cameraController.release()
    }
}

// --- Flash de pantalla (cámara frontal / selfie) ---
/** Tiempo con la pantalla ya encendida antes de disparar (el sensor adapta la exposición). */
private const val SCREEN_FLASH_WARMUP_MS = 350L

/** Duración mínima total del destello blanco, desde que se pulsa el obturador. */
private const val SCREEN_FLASH_MIN_TOTAL_MS = 1000L

/** Tope de espera a que la foto termine de guardarse antes de apagar el destello igualmente. */
private const val SCREEN_FLASH_MAX_WAIT_MS = 6000L
