package com.jhonier.opticacamera.ui

import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.jhonier.opticacamera.R
import com.jhonier.opticacamera.camera.ImageFilterRenderer
import com.jhonier.opticacamera.model.BuiltInFilters
import com.jhonier.opticacamera.model.CapturedMediaItem
import com.jhonier.opticacamera.model.FilterConfig
import com.jhonier.opticacamera.ui.components.FilterSliderRow
import com.jhonier.opticacamera.ui.theme.CarbonSurface
import com.jhonier.opticacamera.ui.theme.CrispWhite
import com.jhonier.opticacamera.ui.theme.GraphitePanel
import com.jhonier.opticacamera.ui.theme.HairlineBorder
import com.jhonier.opticacamera.ui.theme.ObsidianVoid
import com.jhonier.opticacamera.ui.theme.OpticalCyan
import com.jhonier.opticacamera.ui.theme.SignalCoral
import com.jhonier.opticacamera.ui.theme.SoftSilver
import com.jhonier.opticacamera.ui.theme.TungstenGold
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    viewModel: CameraViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var selectedItem by remember { mutableStateOf<CapturedMediaItem?>(null) }
    var pickedExternalUri by remember { mutableStateOf<Uri?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedExternalUri = uri
            selectedItem = CapturedMediaItem(
                uri = uri,
                displayName = "Imagen importada",
                dateAddedSec = System.currentTimeMillis() / 1000L,
                mimeType = "image/jpeg",
                isVideo = false,
                isMotionPhoto = false,
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshMedia()
    }

    val currentItem = selectedItem
    if (currentItem != null) {
        BackHandler {
            selectedItem = null
            pickedExternalUri = null
        }
        MediaDetailViewer(
            item = currentItem,
            isExternalImported = pickedExternalUri != null,
            allFilters = state.allFilters,
            onBack = {
                selectedItem = null
                pickedExternalUri = null
            },
            onSaveEditedCopy = { uri, filter ->
                viewModel.applyFilterToExistingPhoto(uri, filter) { newUri ->
                    if (newUri != null) {
                        selectedItem = null
                        pickedExternalUri = null
                    }
                }
            },
            onShare = { uri, mimeType ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Compartir captura"))
            },
            onDelete = { item ->
                viewModel.deleteMediaItem(item)
                selectedItem = null
            }
        )
        return
    }

    Scaffold(
        containerColor = ObsidianVoid,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.gallery_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("gallery_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = CrispWhite
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("import_photo_picker_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = null,
                            tint = TungstenGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Importar",
                            style = MaterialTheme.typography.labelMedium,
                            color = TungstenGold
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CarbonSurface)
            )
        }
    ) { innerPadding ->
        if (state.mediaItems.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(28.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(GraphitePanel)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = TungstenGold,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.gallery_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                    Text(
                        text = stringResource(R.string.gallery_empty_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SoftSilver,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.gallery_import_picker),
                            color = TungstenGold
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                items(state.mediaItems, key = { it.uri.toString() }) { item ->
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(GraphitePanel)
                            .clickable { selectedItem = item }
                            .testTag("gallery_item_${item.displayName}")
                    ) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (item.isMotionPhoto) {
                            Surface(
                                color = ObsidianVoid.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MotionPhotosOn,
                                    contentDescription = stringResource(R.string.gallery_motion_badge),
                                    tint = OpticalCyan,
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .size(16.dp)
                                )
                            }
                        } else if (item.isVideo) {
                            Surface(
                                color = ObsidianVoid.copy(alpha = 0.72f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.Center)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayCircle,
                                    contentDescription = "Video",
                                    tint = CrispWhite,
                                    modifier = Modifier
                                        .padding(6.dp)
                                        .size(28.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaDetailViewer(
    item: CapturedMediaItem,
    isExternalImported: Boolean,
    allFilters: List<FilterConfig>,
    onBack: () -> Unit,
    onSaveEditedCopy: (Uri, FilterConfig) -> Unit,
    onShare: (Uri, String) -> Unit,
    onDelete: (CapturedMediaItem) -> Unit,
) {
    var isPlayingMotionOrVideo by remember(item.uri) { mutableStateOf(item.isVideo) }
    var hasPlaybackError by remember(item.uri) { mutableStateOf(false) }
    var isEditingFilter by remember(item.uri) { mutableStateOf(false) }
    var editFilter by remember(item.uri) { mutableStateOf(BuiltInFilters.ORIGINAL) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val colorFilter = remember(editFilter, isEditingFilter) {
        if (!isEditingFilter || editFilter.isIdentity()) {
            null
        } else {
            val cm = ImageFilterRenderer.buildColorMatrix(editFilter)
            ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(cm.array))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        // Media Display (Still Image OR TextureView Video / Embedded Motion Photo Player)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isEditingFilter) 260.dp else 96.dp)
        ) {
            if (!item.isVideo || !isPlayingMotionOrVideo || hasPlaybackError) {
                AsyncImage(
                    model = item.uri,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if ((item.isVideo || (item.isMotionPhoto && isPlayingMotionOrVideo)) && !hasPlaybackError) {
                EmbeddedVideoPlayer(
                    item = item,
                    isPlaying = isPlayingMotionOrVideo,
                    onPlaybackCompleted = {
                        if (item.isMotionPhoto) isPlayingMotionOrVideo = false
                    },
                    onPlaybackError = {
                        hasPlaybackError = true
                        isPlayingMotionOrVideo = false
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (item.isVideo) {
                                Modifier.clickable { isPlayingMotionOrVideo = !isPlayingMotionOrVideo }
                            } else {
                                Modifier
                            }
                        )
                )
            }
            if (item.isVideo && !isPlayingMotionOrVideo && !hasPlaybackError) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(ObsidianVoid.copy(alpha = 0.65f))
                        .clickable { isPlayingMotionOrVideo = true }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Reproducir",
                        tint = CrispWhite,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            if (isEditingFilter && !item.isVideo && (editFilter.flashPop > 0.005f || editFilter.vignette > 0.005f)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                0.0f to Color(0xFFFFF8EC).copy(alpha = (editFilter.flashPop * 0.20f).coerceIn(0f, 0.25f)),
                                0.42f to Color.Transparent,
                                1.0f to Color.Black.copy(
                                    alpha = (editFilter.vignette * 0.65f + editFilter.flashPop * 0.18f).coerceIn(0f, 0.85f)
                                ),
                            )
                        )
                )
            }
        }

        // Top Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ObsidianVoid.copy(alpha = 0.6f))
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = CrispWhite
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            if (item.isMotionPhoto || item.isVideo) {
                Surface(
                    onClick = {
                        hasPlaybackError = false
                        isPlayingMotionOrVideo = !isPlayingMotionOrVideo
                    },
                    color = if (isPlayingMotionOrVideo) OpticalCyan else ObsidianVoid.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .border(1.dp, OpticalCyan, RoundedCornerShape(20.dp))
                        .testTag("toggle_motion_playback_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isPlayingMotionOrVideo -> Icons.Rounded.Pause
                                item.isMotionPhoto -> Icons.Rounded.MotionPhotosOn
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = null,
                            tint = if (isPlayingMotionOrVideo) ObsidianVoid else OpticalCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isPlayingMotionOrVideo) "Pausar"
                            else if (item.isMotionPhoto) stringResource(R.string.gallery_motion_badge)
                            else "Reproducir",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isPlayingMotionOrVideo) ObsidianVoid else CrispWhite,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Bottom Filter Editor OR Action Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(CarbonSurface.copy(alpha = 0.94f))
                .navigationBarsPadding()
        ) {
            if (isEditingFilter && !item.isVideo) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Ajustar filtro",
                            style = MaterialTheme.typography.titleSmall,
                            color = CrispWhite,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { isEditingFilter = false }) {
                            Text(stringResource(R.string.filters_cancel_action), color = SoftSilver)
                        }
                        Button(
                            onClick = { onSaveEditedCopy(item.uri, editFilter) },
                            enabled = !editFilter.isIdentity(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TungstenGold,
                                contentColor = ObsidianVoid
                            )
                        ) {
                            Text(stringResource(R.string.gallery_save_copy), fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp)
                    ) {
                        allFilters.forEach { preset ->
                            Surface(
                                onClick = { editFilter = preset },
                                color = if (editFilter.id == preset.id) TungstenGold else GraphitePanel,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (editFilter.id == preset.id) ObsidianVoid else CrispWhite,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(155.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        FilterSliderRow(
                            label = "Flash",
                            value = editFilter.flashPop,
                            valueRange = 0.0f..1.0f,
                            valueDisplay = "${(editFilter.flashPop * 100).toInt()}%",
                            onValueChange = { v -> editFilter = editFilter.copy(flashPop = v) }
                        )
                        FilterSliderRow(
                            label = "Halación",
                            value = editFilter.halation,
                            valueRange = 0.0f..1.0f,
                            valueDisplay = "${(editFilter.halation * 100).toInt()}%",
                            onValueChange = { v -> editFilter = editFilter.copy(halation = v) }
                        )
                        FilterSliderRow(
                            label = "Brillo",
                            value = editFilter.brightness,
                            valueRange = -0.45f..0.45f,
                            valueDisplay = String.format(Locale.US, "%+.2f", editFilter.brightness),
                            onValueChange = { v -> editFilter = editFilter.copy(brightness = v) }
                        )
                        FilterSliderRow(
                            label = "Contraste",
                            value = editFilter.contrast,
                            valueRange = 0.60f..1.70f,
                            valueDisplay = String.format(Locale.US, "%.2fx", editFilter.contrast),
                            onValueChange = { v -> editFilter = editFilter.copy(contrast = v) }
                        )
                        FilterSliderRow(
                            label = "Saturación",
                            value = editFilter.saturation,
                            valueRange = 0.0f..1.90f,
                            valueDisplay = String.format(Locale.US, "%.2fx", editFilter.saturation),
                            onValueChange = { v -> editFilter = editFilter.copy(saturation = v) }
                        )
                        FilterSliderRow(
                            label = "Temperatura",
                            value = editFilter.temperature,
                            valueRange = -0.80f..0.80f,
                            valueDisplay = String.format(Locale.US, "%+.2f", editFilter.temperature),
                            onValueChange = { v -> editFilter = editFilter.copy(temperature = v) }
                        )
                        FilterSliderRow(
                            label = "Viñeta",
                            value = editFilter.vignette,
                            valueRange = 0.0f..0.85f,
                            valueDisplay = "${(editFilter.vignette * 115).toInt()}%",
                            onValueChange = { v -> editFilter = editFilter.copy(vignette = v) }
                        )
                        FilterSliderRow(
                            label = "Grano",
                            value = editFilter.grain,
                            valueRange = 0.0f..0.50f,
                            valueDisplay = "${(editFilter.grain * 200).toInt()}%",
                            onValueChange = { v -> editFilter = editFilter.copy(grain = v) }
                        )
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                ) {
                    if (!item.isVideo) {
                        DetailActionButton(
                            icon = Icons.Rounded.AutoFixHigh,
                            label = stringResource(R.string.gallery_edit_filter),
                            onClick = {
                                isPlayingMotionOrVideo = false
                                isEditingFilter = true
                            }
                        )
                    }
                    DetailActionButton(
                        icon = Icons.Rounded.Info,
                        label = "Sensor EXIF",
                        onClick = { showInfoSheet = true }
                    )
                    DetailActionButton(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.gallery_share),
                        onClick = { onShare(item.uri, item.mimeType) }
                    )
                    if (!isExternalImported) {
                        DetailActionButton(
                            icon = Icons.Rounded.Delete,
                            label = stringResource(R.string.gallery_delete),
                            tint = SignalCoral,
                            onClick = { showDeleteConfirm = true }
                        )
                    }
                }
            }
        }
    }

    if (showInfoSheet) {
        ModalBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            containerColor = CarbonSurface,
            contentColor = CrispWhite,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.gallery_info),
                    style = MaterialTheme.typography.titleMedium,
                    color = TungstenGold
                )
                InfoRow("Archivo", item.displayName)
                InfoRow(
                    "Tipo",
                    when {
                        item.isMotionPhoto -> "Foto en movimiento (JPEG + MP4 XMP)"
                        item.isVideo -> "Video MP4"
                        else -> "Fotografía JPEG"
                    }
                )
                item.processingMode?.let { InfoRow("Post-procesado", it) }
                item.filterUsed?.let { InfoRow("Filtro aplicado", it) }
                if (item.width > 0 && item.height > 0) {
                    InfoRow("Resolución", "${item.width} × ${item.height}")
                }
                val exposureParts = listOfNotNull(
                    item.apertureLabel,
                    item.iso?.let { "ISO $it" },
                    item.shutterLabel
                ).joinToString("  •  ")
                if (exposureParts.isNotBlank()) {
                    InfoRow("Parámetros ópticos", exposureParts)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = CarbonSurface,
            title = { Text("Eliminar archivo", color = CrispWhite) },
            text = { Text(stringResource(R.string.gallery_delete_confirm), color = SoftSilver) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete(item)
                }) {
                    Text(stringResource(R.string.gallery_delete), color = SignalCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.filters_cancel_action), color = SoftSilver)
                }
            }
        )
    }
}

@Composable
private fun EmbeddedVideoPlayer(
    item: CapturedMediaItem,
    isPlaying: Boolean,
    onPlaybackCompleted: () -> Unit,
    onPlaybackError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mediaPlayer = remember(item.uri) { MediaPlayer() }
    var isPrepared by remember(item.uri) { mutableStateOf(false) }
    var isDisposed by remember(item.uri) { mutableStateOf(false) }
    var activeSurface by remember(item.uri) { mutableStateOf<Surface?>(null) }
    var videoAspectRatio by remember(item.uri) {
        mutableStateOf<Float?>(
            if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height.toFloat() else null
        )
    }

    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentOnCompleted by rememberUpdatedState(onPlaybackCompleted)
    val currentOnError by rememberUpdatedState(onPlaybackError)

    LaunchedEffect(item.uri) {
        val detectedRatio = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                if (item.isMotionPhoto && item.motionVideoOffsetBytes >= 0 && item.motionVideoLengthBytes > 0) {
                    context.contentResolver.openFileDescriptor(item.uri, "r")?.use { pfd ->
                        retriever.setDataSource(
                            pfd.fileDescriptor,
                            item.motionVideoOffsetBytes,
                            item.motionVideoLengthBytes
                        )
                    }
                } else {
                    retriever.setDataSource(context, item.uri)
                }
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (w > 0 && h > 0) {
                    if (rot == 90 || rot == 270) h.toFloat() / w.toFloat() else w.toFloat() / h.toFloat()
                } else null
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
        if (detectedRatio != null) {
            videoAspectRatio = detectedRatio
        }
    }

    LaunchedEffect(isPlaying, isPrepared) {
        if (isPrepared && !isDisposed) {
            runCatching {
                if (isPlaying && !mediaPlayer.isPlaying) {
                    mediaPlayer.start()
                } else if (!isPlaying && mediaPlayer.isPlaying) {
                    mediaPlayer.pause()
                }
            }
        }
    }

    DisposableEffect(item.uri) {
        onDispose {
            isDisposed = true
            isPrepared = false
            runCatching {
                mediaPlayer.setSurface(null)
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
            }
            runCatching { mediaPlayer.release() }
            activeSurface?.release()
            activeSurface = null
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
    ) {
        val ratioModifier = videoAspectRatio?.takeIf { it > 0.05f }?.let { ratio ->
            Modifier.aspectRatio(ratio)
        } ?: Modifier.fillMaxSize()

        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surfaceTexture: SurfaceTexture,
                            width: Int,
                            height: Int,
                        ) {
                            if (isDisposed) return
                            activeSurface?.release()
                            val surface = Surface(surfaceTexture)
                            activeSurface = surface
                            isPrepared = false
                            runCatching {
                                mediaPlayer.reset()
                                mediaPlayer.setSurface(surface)
                                if (item.isMotionPhoto && item.motionVideoOffsetBytes >= 0 && item.motionVideoLengthBytes > 0) {
                                    context.contentResolver.openFileDescriptor(item.uri, "r")?.use { pfd ->
                                        mediaPlayer.setDataSource(
                                            pfd.fileDescriptor,
                                            item.motionVideoOffsetBytes,
                                            item.motionVideoLengthBytes
                                        )
                                    } ?: error("No se pudo abrir el descriptor del Motion Photo")
                                    mediaPlayer.isLooping = false
                                } else {
                                    mediaPlayer.setDataSource(context, item.uri)
                                    mediaPlayer.isLooping = !item.isMotionPhoto
                                }
                                mediaPlayer.setOnVideoSizeChangedListener { _, w, h ->
                                    if (w > 0 && h > 0 && videoAspectRatio == null) {
                                        videoAspectRatio = w.toFloat() / h.toFloat()
                                    }
                                }
                                mediaPlayer.setOnPreparedListener { mp ->
                                    if (isDisposed) return@setOnPreparedListener
                                    isPrepared = true
                                    if (currentIsPlaying) {
                                        runCatching { mp.start() }
                                    }
                                }
                                mediaPlayer.setOnCompletionListener {
                                    if (!isDisposed) {
                                        currentOnCompleted()
                                    }
                                }
                                mediaPlayer.setOnErrorListener { _, _, _ ->
                                    isPrepared = false
                                    if (!isDisposed) {
                                        currentOnError()
                                    }
                                    true
                                }
                                mediaPlayer.prepareAsync()
                            }.onFailure {
                                isPrepared = false
                                currentOnError()
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            isPrepared = false
                            runCatching {
                                if (!isDisposed) {
                                    if (mediaPlayer.isPlaying) mediaPlayer.pause()
                                    mediaPlayer.setSurface(null)
                                }
                            }
                            activeSurface?.release()
                            activeSurface = null
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = ratioModifier
        )
    }
}

@Composable
private fun DetailActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = CrispWhite,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = SoftSilver)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = CrispWhite,
            fontWeight = FontWeight.Medium
        )
    }
}
