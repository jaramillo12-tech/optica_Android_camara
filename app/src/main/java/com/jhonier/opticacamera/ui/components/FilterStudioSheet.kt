package com.jhonier.opticacamera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jhonier.opticacamera.R
import com.jhonier.opticacamera.model.BuiltInFilters
import com.jhonier.opticacamera.model.FilterConfig
import com.jhonier.opticacamera.ui.theme.CarbonSurface
import com.jhonier.opticacamera.ui.theme.CrispWhite
import com.jhonier.opticacamera.ui.theme.GraphitePanel
import com.jhonier.opticacamera.ui.theme.HairlineBorder
import com.jhonier.opticacamera.ui.theme.ObsidianVoid
import com.jhonier.opticacamera.ui.theme.OpticalCyan
import com.jhonier.opticacamera.ui.theme.SignalCoral
import com.jhonier.opticacamera.ui.theme.SoftSilver
import com.jhonier.opticacamera.ui.theme.TungstenGold

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RealTimeFilterStrip(
    filters: List<FilterConfig>,
    activeFilterId: String,
    isStudioOpen: Boolean,
    onSelectFilter: (FilterConfig) -> Unit,
    onToggleStudio: () -> Unit,
    onDeleteCustomFilter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filterToDelete by remember { mutableStateOf<FilterConfig?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "customize_chip") {
                Surface(
                    onClick = onToggleStudio,
                    color = if (isStudioOpen) TungstenGold else GraphitePanel.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("customize_filter_button")
                        .border(
                            1.dp,
                            if (isStudioOpen) TungstenGold else HairlineBorder,
                            RoundedCornerShape(14.dp)
                        )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.filters_customize),
                            tint = if (isStudioOpen) ObsidianVoid else TungstenGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.filters_customize),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isStudioOpen) ObsidianVoid else CrispWhite,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            items(filters, key = { it.id }) { filter ->
                val isSelected = filter.id == activeFilterId
                val swatchColor = Color(filter.swatchHex)

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(62.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) ObsidianVoid.copy(alpha = 0.78f)
                            else Color.Transparent
                        )
                        .combinedClickable(
                            onClick = { onSelectFilter(filter) },
                            onLongClick = {
                                if (filter.isCustom) {
                                    filterToDelete = filter
                                }
                            }
                        )
                        .padding(vertical = 4.dp, horizontal = 3.dp)
                        .testTag("filter_preset_${filter.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        swatchColor,
                                        swatchColor.copy(alpha = 0.45f),
                                        ObsidianVoid
                                    )
                                )
                            )
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) TungstenGold else CrispWhite.copy(alpha = 0.3f),
                                shape = CircleShape
                            )
                    ) {
                        if (filter.isCustom) {
                            Text(
                                text = "★",
                                color = CrispWhite,
                                style = MaterialTheme.typography.labelSmall
                            )
                        } else if (filter.flashPop > 0.25f) {
                            Icon(
                                imageVector = Icons.Rounded.FlashOn,
                                contentDescription = null,
                                tint = ObsidianVoid.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = filter.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) TungstenGold else CrispWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    filterToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { filterToDelete = null },
            containerColor = CarbonSurface,
            title = { Text("Eliminar filtro '${target.name}'", color = CrispWhite) },
            text = {
                Text(
                    "Se quitará este filtro personalizado de tu lista.",
                    color = SoftSilver
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteCustomFilter(target.id)
                    filterToDelete = null
                }) {
                    Text(stringResource(R.string.filters_delete_action), color = SignalCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { filterToDelete = null }) {
                    Text(stringResource(R.string.filters_cancel_action), color = SoftSilver)
                }
            }
        )
    }
}

@Composable
fun CustomFilterStudioPanel(
    draftFilter: FilterConfig,
    onUpdateDraft: ((FilterConfig) -> FilterConfig) -> Unit,
    onSaveFilter: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var filterNameInput by remember(draftFilter.id) {
        mutableStateOf(if (draftFilter.isCustom) draftFilter.name else "")
    }

    Surface(
        color = CarbonSurface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, HairlineBorder, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Estudio de filtro en vivo",
                    style = MaterialTheme.typography.titleSmall,
                    color = CrispWhite,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        onUpdateDraft { BuiltInFilters.ORIGINAL }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.filters_reset_action),
                        tint = SoftSilver
                    )
                }
                Button(
                    onClick = { showSaveDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TungstenGold,
                        contentColor = ObsidianVoid
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("save_custom_filter_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.filters_save_action),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.filters_cancel_action),
                        tint = CrispWhite
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FilterSliderRow(
                    label = "Brillo",
                    value = draftFilter.brightness,
                    valueRange = -0.45f..0.45f,
                    valueDisplay = String.format(java.util.Locale.US, "%+.2f", draftFilter.brightness),
                    onValueChange = { v -> onUpdateDraft { it.copy(brightness = v) } }
                )
                FilterSliderRow(
                    label = "Contraste",
                    value = draftFilter.contrast,
                    valueRange = 0.60f..1.70f,
                    valueDisplay = String.format(java.util.Locale.US, "%.2fx", draftFilter.contrast),
                    onValueChange = { v -> onUpdateDraft { it.copy(contrast = v) } }
                )
                FilterSliderRow(
                    label = "Saturación",
                    value = draftFilter.saturation,
                    valueRange = 0.0f..1.90f,
                    valueDisplay = String.format(java.util.Locale.US, "%.2fx", draftFilter.saturation),
                    onValueChange = { v -> onUpdateDraft { it.copy(saturation = v) } }
                )
                FilterSliderRow(
                    label = "Temperatura",
                    value = draftFilter.temperature,
                    valueRange = -0.80f..0.80f,
                    valueDisplay = String.format(java.util.Locale.US, "%+.2f", draftFilter.temperature),
                    onValueChange = { v -> onUpdateDraft { it.copy(temperature = v) } }
                )
                FilterSliderRow(
                    label = "Matiz",
                    value = draftFilter.tint,
                    valueRange = -0.60f..0.60f,
                    valueDisplay = String.format(java.util.Locale.US, "%+.2f", draftFilter.tint),
                    onValueChange = { v -> onUpdateDraft { it.copy(tint = v) } }
                )
                FilterSliderRow(
                    label = "Desvanecido",
                    value = draftFilter.fade,
                    valueRange = 0.0f..0.40f,
                    valueDisplay = "${(draftFilter.fade * 250).toInt()}%",
                    onValueChange = { v -> onUpdateDraft { it.copy(fade = v) } }
                )
                FilterSliderRow(
                    label = "Viñeta",
                    value = draftFilter.vignette,
                    valueRange = 0.0f..0.85f,
                    valueDisplay = "${(draftFilter.vignette * 115).toInt()}%",
                    onValueChange = { v -> onUpdateDraft { it.copy(vignette = v) } }
                )
                FilterSliderRow(
                    label = "Grano",
                    value = draftFilter.grain,
                    valueRange = 0.0f..0.50f,
                    valueDisplay = "${(draftFilter.grain * 200).toInt()}%",
                    onValueChange = { v -> onUpdateDraft { it.copy(grain = v) } }
                )
                FilterSliderRow(
                    label = "Sepia",
                    value = draftFilter.sepia,
                    valueRange = 0.0f..1.0f,
                    valueDisplay = "${(draftFilter.sepia * 100).toInt()}%",
                    onValueChange = { v -> onUpdateDraft { it.copy(sepia = v) } }
                )
                FilterSliderRow(
                    label = "Flash",
                    value = draftFilter.flashPop,
                    valueRange = 0.0f..1.0f,
                    valueDisplay = "${(draftFilter.flashPop * 100).toInt()}%",
                    onValueChange = { v -> onUpdateDraft { it.copy(flashPop = v) } }
                )
                FilterSliderRow(
                    label = "Halación",
                    value = draftFilter.halation,
                    valueRange = 0.0f..1.0f,
                    valueDisplay = "${(draftFilter.halation * 100).toInt()}%",
                    onValueChange = { v -> onUpdateDraft { it.copy(halation = v) } }
                )
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = CarbonSurface,
            title = {
                Text(
                    stringResource(R.string.filters_save_custom),
                    color = CrispWhite
                )
            },
            text = {
                OutlinedTextField(
                    value = filterNameInput,
                    onValueChange = { filterNameInput = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.filters_new_name_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_filter_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveFilter(filterNameInput)
                        showSaveDialog = false
                    }
                ) {
                    Text(stringResource(R.string.filters_save_action), color = TungstenGold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(stringResource(R.string.filters_cancel_action), color = SoftSilver)
                }
            }
        )
    }
}

@Composable
fun FilterSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueDisplay: String,
    onValueChange: (Float) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = SoftSilver,
            modifier = Modifier.width(90.dp)
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = TungstenGold,
                activeTrackColor = TungstenGold,
                inactiveTrackColor = GraphitePanel
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueDisplay,
            style = MaterialTheme.typography.labelSmall,
            color = OpticalCyan,
            modifier = Modifier
                .width(52.dp)
                .padding(start = 6.dp)
        )
    }
}
