package com.jhonier.opticacamera.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timer10
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.jhonier.opticacamera.R
import com.jhonier.opticacamera.model.AspectRatioMode
import com.jhonier.opticacamera.model.CaptureMode
import com.jhonier.opticacamera.model.FlashMode
import com.jhonier.opticacamera.model.GridOverlayMode
import com.jhonier.opticacamera.model.MotionPhotoMode
import com.jhonier.opticacamera.ui.components.CameraSettingsSheet
import com.jhonier.opticacamera.ui.components.CompositionGridOverlay
import com.jhonier.opticacamera.ui.components.CountdownOverlay
import com.jhonier.opticacamera.ui.components.CustomFilterStudioPanel
import com.jhonier.opticacamera.ui.components.HorizonLevelOverlay
import com.jhonier.opticacamera.ui.components.ProControlsPanel
import com.jhonier.opticacamera.ui.components.RealTimeFilterStrip
import com.jhonier.opticacamera.ui.components.SensorTelemetryPill
import com.jhonier.opticacamera.ui.components.TapFocusReticleOverlay
import com.jhonier.opticacamera.ui.theme.CrispWhite
import com.jhonier.opticacamera.ui.theme.GraphitePanel
import com.jhonier.opticacamera.ui.theme.HairlineBorder
import com.jhonier.opticacamera.ui.theme.ObsidianVoid
import com.jhonier.opticacamera.ui.theme.OpticalCyan
import com.jhonier.opticacamera.ui.theme.SignalCoral
import com.jhonier.opticacamera.ui.theme.SoftSilver
import com.jhonier.opticacamera.ui.theme.TungstenGold
import kotlinx.coroutines.delay

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val rollDegrees by viewModel.horizonSensor.rollDegrees.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(Unit) {
        viewModel.horizonSensor.start()
        onDispose { viewModel.horizonSensor.stop() }
    }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    BackHandler(
        enabled = state.isFilterStudioOpen || state.isFilterBarExpanded || state.isSettingsSheetOpen
    ) {
        when {
            state.isFilterStudioOpen -> viewModel.closeFilterStudio(lifecycleOwner, previewView)
            state.isFilterBarExpanded -> viewModel.toggleFilterBar()
            state.isSettingsSheetOpen -> viewModel.setSettingsSheetOpen(false)
        }
    }

    if (!hasCameraPermission) {
        CameraPermissionGate(
            onRequestPermission = {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        )
        return
    }

    LaunchedEffect(hasCameraPermission, state.preferences.aspectRatio) {
        if (hasCameraPermission) {
            previewView.post {
                viewModel.bindCamera(lifecycleOwner, previewView)
            }
        }
    }

    // Shutter visual flash animation
    var flashAlpha by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.shutterFlashTick) {
        if (state.shutterFlashTick > 0) {
            flashAlpha = 0.72f
            delay(85L)
            flashAlpha = 0f
        }
    }
    val animatedFlashAlpha by animateFloatAsState(
        targetValue = flashAlpha,
        animationSpec = tween(durationMillis = 120),
        label = "shutterFlash"
    )

    // Brillo de pantalla al máximo mientras dura el flash de pantalla (selfie) o la linterna frontal
    val screenLightOn = state.isScreenFlashActive || (state.isScreenTorchActive && !state.lensFacingBack)
    DisposableEffect(screenLightOn) {
        val window = (generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstOrNull { it is android.app.Activity } as? android.app.Activity)?.window
        val previousBrightness = window?.attributes?.screenBrightness
        if (screenLightOn && window != null) {
            window.attributes = window.attributes.also { it.screenBrightness = 1f }
        }
        onDispose {
            if (screenLightOn && window != null && previousBrightness != null) {
                window.attributes = window.attributes.also { it.screenBrightness = previousBrightness }
            }
        }
    }

    // Fundido del destello blanco de pantalla: entra rápido, sale suave
    val screenFlashAlpha by animateFloatAsState(
        targetValue = if (state.isScreenFlashActive) 1f else 0f,
        animationSpec = tween(durationMillis = if (state.isScreenFlashActive) 120 else 250),
        label = "screenFlash"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        if (state.isScreenTorchActive && !state.lensFacingBack) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFF8E7).copy(alpha = 0.55f))
                    .zIndex(150f)
            )
        }

        if (screenFlashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(200f)
                    .alpha(screenFlashAlpha)
                    .background(Color.White)
                    // Evita toques accidentales (doble disparo, cambiar de cámara) durante el destello
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
            )
        }

        val isWideLandscape = maxWidth > 640.dp && maxWidth > maxHeight
        val isFullAspect = state.preferences.aspectRatio == AspectRatioMode.RATIO_FULL
        val bottomPad = if (!isWideLandscape && !isFullAspect) 150.dp else 0.dp
        val endPad = if (isWideLandscape && !isFullAspect) 140.dp else 0.dp
        val availW = (maxWidth - endPad).coerceAtLeast(1.dp)
        val availH = (maxHeight - bottomPad).coerceAtLeast(1.dp)

        // 1. Live Camera Viewfinder Surface + Gestures + Composition Overlays
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    bottom = bottomPad,
                    end = endPad
                )
        ) {
            val targetRatio = when (state.preferences.aspectRatio) {
                AspectRatioMode.RATIO_1_1 -> 1f
                AspectRatioMode.RATIO_4_3 -> if (isWideLandscape) 4f / 3f else 3f / 4f
                AspectRatioMode.RATIO_16_9 -> if (isWideLandscape) 16f / 9f else 9f / 16f
                AspectRatioMode.RATIO_FULL -> null
            }
            val aspectModifier = if (targetRatio == null) {
                Modifier.fillMaxSize()
            } else {
                val containerRatio = availW / availH
                if (containerRatio > targetRatio) {
                    Modifier
                        .height(availH)
                        .aspectRatio(targetRatio, matchHeightConstraintsFirst = true)
                } else {
                    Modifier
                        .width(availW)
                        .aspectRatio(targetRatio, matchHeightConstraintsFirst = false)
                }
            }

            Box(
                modifier = aspectModifier
                    .clip(RoundedCornerShape(if (state.preferences.aspectRatio == AspectRatioMode.RATIO_FULL) 0.dp else 18.dp))
                    .pointerInput(previewView) {
                        detectTapGestures(
                            onTap = { offset ->
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                viewModel.onTapFocus(offset.x, offset.y, previewView, lock = false)
                            },
                            onDoubleTap = { _ ->
                                viewModel.onDoubleTapZoom(lifecycleOwner, previewView)
                            },
                            onLongPress = { offset ->
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                viewModel.onTapFocus(offset.x, offset.y, previewView, lock = true)
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom != 1f) {
                                viewModel.onPinchZoom(zoom)
                            }
                        }
                    }
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Grid Overlay
                CompositionGridOverlay(mode = state.preferences.gridMode)

                // Horizon Level Overlay
                HorizonLevelOverlay(
                    rollDegrees = rollDegrees,
                    visible = state.preferences.showLevelIndicator,
                    modifier = Modifier.align(Alignment.Center)
                )

                // Tap-to-focus reticle + vertical EV slider
                TapFocusReticleOverlay(
                    reticle = state.focusReticle,
                    evIndex = state.proSettings.exposureCompensationIndex,
                    evMin = state.telemetry.evMin,
                    evMax = state.telemetry.evMax,
                    onEvChanged = { viewModel.setExposureIndex(it) },
                    onUnlockFocus = { viewModel.unlockFocus() },
                )

                // Shutter blink feedback (warm flash burst when Dirty Flash / flashPop is active)
                if (animatedFlashAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(animatedFlashAlpha)
                            .background(
                                if (state.activeFilter.flashPop > 0.25f) Color(0xFFFFF8EC)
                                else ObsidianVoid
                            )
                    )
                }
            }

            // Countdown Overlay
            CountdownOverlay(
                secondsRemaining = state.countdownRemaining,
                onCancel = { viewModel.onShutterClicked() },
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 2. Top Controls & Live Telemetry Bar
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianVoid.copy(alpha = 0.78f),
                            ObsidianVoid.copy(alpha = 0.0f)
                        )
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Flash
                TopHudIconButton(
                    icon = when (state.flashMode) {
                        FlashMode.OFF -> Icons.Rounded.FlashOff
                        FlashMode.AUTO -> Icons.Rounded.FlashAuto
                        FlashMode.ON -> Icons.Rounded.FlashOn
                        FlashMode.TORCH -> Icons.Rounded.FlashlightOn
                    },
                    contentDescription = stringResource(R.string.cd_flash),
                    active = state.flashMode != FlashMode.OFF,
                    enabled = true,
                    tag = "flash_button",
                    onClick = { viewModel.cycleFlashMode() }
                )

                // Motion Photo Toggle
                val motionMode = state.preferences.motionPhotoMode
                TopHudIconButton(
                    icon = if (motionMode == MotionPhotoMode.OFF) {
                        Icons.Rounded.MotionPhotosOff
                    } else {
                        Icons.Rounded.MotionPhotosOn
                    },
                    contentDescription = stringResource(R.string.cd_motion_photo),
                    active = state.isMotionPhotoEffective,
                    activeColor = OpticalCyan,
                    enabled = state.captureMode == CaptureMode.PHOTO,
                    tag = "motion_photo_button",
                    onClick = { viewModel.cycleMotionPhotoMode(lifecycleOwner, previewView) }
                )

                // Timer
                TopHudIconButton(
                    icon = when (state.timerSeconds) {
                        3 -> Icons.Rounded.Timer3
                        10 -> Icons.Rounded.Timer10
                        else -> Icons.Rounded.Timer
                    },
                    contentDescription = stringResource(R.string.cd_timer),
                    active = state.timerSeconds > 0,
                    tag = "timer_button",
                    onClick = { viewModel.cycleTimer() }
                )

                // Aspect Ratio Chip
                Surface(
                    onClick = { viewModel.cycleAspectRatio(lifecycleOwner, previewView) },
                    color = GraphitePanel.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("aspect_ratio_button")
                ) {
                    Text(
                        text = state.preferences.aspectRatio.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = CrispWhite,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                // Grid Toggle
                TopHudIconButton(
                    icon = if (state.preferences.gridMode == GridOverlayMode.OFF) {
                        Icons.Rounded.GridOff
                    } else {
                        Icons.Rounded.GridOn
                    },
                    contentDescription = stringResource(R.string.cd_grid),
                    active = state.preferences.gridMode != GridOverlayMode.OFF,
                    tag = "grid_button",
                    onClick = { viewModel.cycleGridMode() }
                )

                // Settings
                TopHudIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    active = false,
                    tag = "settings_button",
                    onClick = { viewModel.setSettingsSheetOpen(true) }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (state.isRecordingVideo) {
                RecordingTimerBadge(
                    durationSec = state.videoDurationSec,
                    isPaused = state.isVideoPaused,
                )
            } else {
                SensorTelemetryPill(
                    telemetry = state.telemetry,
                    processingMode = state.preferences.processingMode,
                    motionActive = state.isMotionPhotoEffective,
                    activeFilterName = state.activeFilter.name,
                    isFilterActive = !state.activeFilter.isIdentity(),
                )
            }

            // Status toast banner
            AnimatedVisibility(
                visible = state.statusBanner != null,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
            ) {
                state.statusBanner?.let { msg ->
                    Surface(
                        color = ObsidianVoid.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .border(1.dp, TungstenGold.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = CrispWhite,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 3. Bottom Control Deck (Zoom, Filters, Pro Controls, Mode Carousel, Shutter Row)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianVoid.copy(alpha = 0.0f),
                            ObsidianVoid.copy(alpha = 0.88f),
                            ObsidianVoid,
                        )
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            // Zoom & Filter quick pills
            if (!state.isFilterStudioOpen) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    ZoomPillBar(
                        availableZooms = state.telemetry.availableZoomRatios,
                        currentZoom = state.zoomRatio,
                        onSelectZoom = { viewModel.setZoomRatio(it) }
                    )

                    // Filter Studio quick toggle button
                    Surface(
                        onClick = { viewModel.toggleFilterBar() },
                        color = if (state.isFilterBarExpanded || !state.activeFilter.isIdentity()) {
                            TungstenGold.copy(alpha = 0.22f)
                        } else {
                            ObsidianVoid.copy(alpha = 0.68f)
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (!state.activeFilter.isIdentity()) TungstenGold else HairlineBorder,
                                RoundedCornerShape(20.dp)
                            )
                            .semantics(mergeDescendants = true) {}
                            .testTag("toggle_filters_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = stringResource(R.string.cd_filters),
                                tint = if (!state.activeFilter.isIdentity()) TungstenGold else CrispWhite,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (state.activeFilter.isIdentity()) "Filtros" else state.activeFilter.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (!state.activeFilter.isIdentity()) TungstenGold else CrispWhite
                            )
                        }
                    }
                }
            }

            // Pro Manual Controls (shown in PRO mode when Filter Studio isn't covering it)
            AnimatedVisibility(
                visible = state.captureMode == CaptureMode.PRO && !state.isFilterStudioOpen && !state.isFilterBarExpanded
            ) {
                ProControlsPanel(
                    proSettings = state.proSettings,
                    telemetry = state.telemetry,
                    processingMode = state.preferences.processingMode,
                    onUpdatePro = { viewModel.updateProSettings(it) },
                    onSelectProcessingMode = { viewModel.setProcessingMode(it, lifecycleOwner, previewView) },
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Expandable Real-Time Filter Strip
            AnimatedVisibility(visible = state.isFilterBarExpanded) {
                RealTimeFilterStrip(
                    filters = state.allFilters,
                    activeFilterId = state.activeFilter.id,
                    isStudioOpen = state.isFilterStudioOpen,
                    onSelectFilter = { viewModel.selectFilter(it, lifecycleOwner, previewView) },
                    onToggleStudio = {
                        if (state.isFilterStudioOpen) viewModel.closeFilterStudio(lifecycleOwner, previewView)
                        else viewModel.openFilterStudio(lifecycleOwner, previewView)
                    },
                    onDeleteCustomFilter = { viewModel.deleteCustomFilter(it) },
                )
            }

            // Expandable Custom Filter Studio Sliders
            AnimatedVisibility(visible = state.isFilterStudioOpen) {
                CustomFilterStudioPanel(
                    draftFilter = state.draftFilter,
                    onUpdateDraft = { viewModel.updateDraftFilter(it) },
                    onSaveFilter = { viewModel.saveCustomFilter(it) },
                    onClose = { viewModel.closeFilterStudio(lifecycleOwner, previewView) },
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Mode Carousel
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                CaptureMode.entries.forEach { mode ->
                    val selected = state.captureMode == mode
                    Surface(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            if (mode == CaptureMode.VIDEO &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                            viewModel.setCaptureMode(mode, lifecycleOwner, previewView)
                        },
                        color = if (selected) TungstenGold.copy(alpha = 0.16f) else Color.Transparent,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.testTag("mode_${mode.name.lowercase()}")
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) TungstenGold else SoftSilver,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Primary Shutter Dock: Gallery Thumbnail — Shutter Button — Flip / Pause
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                // Gallery Thumbnail Button
                val latestItem = state.mediaItems.firstOrNull()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(GraphitePanel)
                        .border(1.5.dp, CrispWhite.copy(alpha = 0.35f), CircleShape)
                        .clickable { onOpenGallery() }
                        .testTag("gallery_button")
                ) {
                    if (latestItem != null) {
                        AsyncImage(
                            model = latestItem.uri,
                            contentDescription = stringResource(R.string.cd_gallery),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (latestItem.isMotionPhoto) {
                            Icon(
                                imageVector = Icons.Rounded.MotionPhotosOn,
                                contentDescription = null,
                                tint = OpticalCyan,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .size(14.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = stringResource(R.string.cd_gallery),
                            tint = CrispWhite,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Tactile Precision Shutter Button
                ShutterButton(
                    captureMode = state.captureMode,
                    isRecordingVideo = state.isRecordingVideo,
                    isCapturingPhoto = state.isCapturingPhoto,
                    motionPhotoActive = state.isMotionPhotoEffective,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        viewModel.onShutterClicked()
                    }
                )

                // Right Action: Flip Camera OR Pause/Resume Video
                if (state.isRecordingVideo) {
                    IconButton(
                        onClick = { viewModel.pauseOrResumeVideo() },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(GraphitePanel)
                            .border(1.dp, HairlineBorder, CircleShape)
                            .testTag("pause_resume_video_button")
                    ) {
                        Icon(
                            imageVector = if (state.isVideoPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = stringResource(
                                if (state.isVideoPaused) R.string.cd_record_resume else R.string.cd_record_pause
                            ),
                            tint = CrispWhite,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.flipCamera(lifecycleOwner, previewView)
                        },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(GraphitePanel)
                            .border(1.dp, HairlineBorder, CircleShape)
                            .testTag("flip_camera_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cameraswitch,
                            contentDescription = stringResource(R.string.cd_flip_camera),
                            tint = CrispWhite,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }

    if (state.isSettingsSheetOpen) {
        CameraSettingsSheet(
            preferences = state.preferences,
            telemetry = state.telemetry,
            onSelectProcessingMode = { viewModel.setProcessingMode(it, lifecycleOwner, previewView) },
            onToggleKeepOriginal = { viewModel.setKeepOriginalCopy(it) },
            onSelectGridMode = { mode -> viewModel.setGridMode(mode) },
            onToggleLevelIndicator = { viewModel.setShowLevelIndicator(it) },
            onToggleShutterSound = { viewModel.setShutterSoundEnabled(it) },
            onToggleSaveMirrored = { viewModel.setSaveMirrored(it, lifecycleOwner, previewView) },
            onToggleSelfieSmoothing = { viewModel.setSelfieSmoothing(it) },
            onSelectCaptureSpeedMode = { viewModel.setCaptureSpeedMode(it, lifecycleOwner, previewView) },
            onDismiss = { viewModel.setSettingsSheetOpen(false) },
        )
    }
}

@Composable
private fun TopHudIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    activeColor: Color = TungstenGold,
    enabled: Boolean = true,
    tag: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(tag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> CrispWhite.copy(alpha = 0.28f)
                active -> activeColor
                else -> CrispWhite
            },
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun ZoomPillBar(
    availableZooms: List<Float>,
    currentZoom: Float,
    onSelectZoom: (Float) -> Unit,
) {
    Surface(
        color = ObsidianVoid.copy(alpha = 0.68f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.border(1.dp, HairlineBorder, RoundedCornerShape(20.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp)
        ) {
            availableZooms.forEach { target ->
                val isClosest = availableZooms.minByOrNull { kotlin.math.abs(it - currentZoom) } == target
                val label = if (isClosest && kotlin.math.abs(currentZoom - target) > 0.12f) {
                    String.format(java.util.Locale.US, "%.1fx", currentZoom)
                } else if (target == target.toInt().toFloat()) {
                    "${target.toInt()}x"
                } else {
                    String.format(java.util.Locale.US, "%.1fx", target)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isClosest) TungstenGold else Color.Transparent)
                        .clickable { onSelectZoom(target) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isClosest) ObsidianVoid else CrispWhite,
                        fontWeight = if (isClosest) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(
    captureMode: CaptureMode,
    isRecordingVideo: Boolean,
    isCapturingPhoto: Boolean,
    motionPhotoActive: Boolean,
    onClick: () -> Unit,
) {
    val outerRingColor by animateColorAsState(
        targetValue = when {
            isRecordingVideo -> SignalCoral
            motionPhotoActive -> OpticalCyan
            captureMode == CaptureMode.PRO -> TungstenGold
            else -> CrispWhite
        },
        label = "shutterRing"
    )
    val innerSize by animateDpAsState(
        targetValue = when {
            isRecordingVideo -> 28.dp
            isCapturingPhoto -> 52.dp
            else -> 60.dp
        },
        label = "shutterInnerSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecordingVideo) 8.dp else 30.dp,
        label = "shutterCorner"
    )
    val innerColor = when {
        captureMode == CaptureMode.VIDEO -> SignalCoral
        captureMode == CaptureMode.PRO -> TungstenGold
        else -> CrispWhite
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(3.dp, outerRingColor, CircleShape)
            .clickable(onClick = onClick)
            .testTag("shutter_button")
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor)
        )
    }
}

@Composable
private fun RecordingTimerBadge(
    durationSec: Long,
    isPaused: Boolean,
) {
    val mins = durationSec / 60
    val secs = durationSec % 60
    Surface(
        color = ObsidianVoid.copy(alpha = 0.78f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.border(1.dp, SignalCoral.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isPaused) TungstenGold else SignalCoral)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isPaused) "PAUSA ${String.format(java.util.Locale.US, "%02d:%02d", mins, secs)}"
                else String.format(java.util.Locale.US, "REC  %02d:%02d", mins, secs),
                style = MaterialTheme.typography.labelMedium,
                color = CrispWhite,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun CameraPermissionGate(
    onRequestPermission: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .padding(28.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.width(360.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(TungstenGold.copy(alpha = 0.14f))
                    .border(1.5.dp, TungstenGold, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Camera,
                    contentDescription = null,
                    tint = TungstenGold,
                    modifier = Modifier.size(40.dp)
                )
            }

            Text(
                text = stringResource(R.string.permission_camera_title),
                style = MaterialTheme.typography.headlineSmall,
                color = CrispWhite,
                textAlign = TextAlign.Center
            )

            Text(
                text = stringResource(R.string.permission_camera_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = SoftSilver,
                textAlign = TextAlign.Center
            )

            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TungstenGold,
                    contentColor = ObsidianVoid
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(50.dp)
                    .testTag("grant_camera_permission_button")
            ) {
                Text(
                    text = stringResource(R.string.permission_camera_button),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
