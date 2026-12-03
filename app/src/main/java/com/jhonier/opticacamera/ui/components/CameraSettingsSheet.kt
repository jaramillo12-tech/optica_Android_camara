package com.jhonier.opticacamera.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jhonier.opticacamera.R
import com.jhonier.opticacamera.data.UserCameraPreferences
import com.jhonier.opticacamera.model.CameraTelemetry
import com.jhonier.opticacamera.model.CaptureSpeedMode
import com.jhonier.opticacamera.model.GridOverlayMode
import com.jhonier.opticacamera.model.SensorProcessingMode
import com.jhonier.opticacamera.ui.theme.CarbonSurface
import com.jhonier.opticacamera.ui.theme.CrispWhite
import com.jhonier.opticacamera.ui.theme.GraphitePanel
import com.jhonier.opticacamera.ui.theme.HairlineBorder
import com.jhonier.opticacamera.ui.theme.ObsidianVoid
import com.jhonier.opticacamera.ui.theme.OpticalCyan
import com.jhonier.opticacamera.ui.theme.SoftSilver
import com.jhonier.opticacamera.ui.theme.TungstenGold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraSettingsSheet(
    preferences: UserCameraPreferences,
    telemetry: CameraTelemetry,
    onSelectProcessingMode: (SensorProcessingMode) -> Unit,
    onToggleKeepOriginal: (Boolean) -> Unit,
    onSelectGridMode: (GridOverlayMode) -> Unit,
    onToggleLevelIndicator: (Boolean) -> Unit,
    onToggleShutterSound: (Boolean) -> Unit,
    onToggleSaveMirrored: (Boolean) -> Unit,
    onToggleSelfieSmoothing: (Boolean) -> Unit,
    onToggleFlashRecovery: (Boolean) -> Unit,
    onSelectCaptureSpeedMode: (CaptureSpeedMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSurface,
        contentColor = CrispWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = CrispWhite
            )
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.settings_sensor_section),
                style = MaterialTheme.typography.labelLarge,
                color = TungstenGold
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SensorProcessingMode.entries.forEach { mode ->
                    val isSelected = preferences.processingMode == mode
                    val isRawUnsupported = mode == SensorProcessingMode.RAW_PLUS_JPEG && !telemetry.supportsRaw
                    Surface(
                        onClick = { onSelectProcessingMode(mode) },
                        color = if (isSelected) TungstenGold.copy(alpha = 0.14f) else GraphitePanel,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (isSelected) TungstenGold else HairlineBorder,
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelectProcessingMode(mode) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = TungstenGold,
                                    unselectedColor = SoftSilver
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = mode.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = CrispWhite,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (isRawUnsupported) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "JPEG máx.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OpticalCyan
                                        )
                                    }
                                }
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SoftSilver
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            SettingsSwitchRow(
                title = stringResource(R.string.settings_keep_original),
                subtitle = stringResource(R.string.settings_keep_original_desc),
                checked = preferences.keepOriginalCopy,
                onCheckedChange = onToggleKeepOriginal,
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Velocidad de Captura",
                style = MaterialTheme.typography.labelLarge,
                color = TungstenGold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptureSpeedMode.entries.forEach { speedMode ->
                    val isSelected = preferences.captureSpeedMode == speedMode
                    Surface(
                        onClick = { onSelectCaptureSpeedMode(speedMode) },
                        color = if (isSelected) TungstenGold.copy(alpha = 0.14f) else GraphitePanel,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (isSelected) TungstenGold else HairlineBorder,
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelectCaptureSpeedMode(speedMode) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = TungstenGold,
                                    unselectedColor = SoftSilver
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = speedMode.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CrispWhite,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = speedMode.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SoftSilver
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            SettingsSwitchRow(
                title = "Guardar foto espejada",
                subtitle = "Conserva la foto frontal tal y como se muestra en el visor.",
                checked = preferences.saveMirrored,
                onCheckedChange = onToggleSaveMirrored,
            )
            SettingsSwitchRow(
                title = "Suavizado de selfie",
                subtitle = "Aplica un suavizado ligero a las fotos de la cámara frontal. Desactivado conserva el resultado original del sensor.",
                checked = preferences.selfieSmoothing,
                onCheckedChange = onToggleSelfieSmoothing,
            )
            SettingsSwitchRow(
                title = "Corrección de flash",
                subtitle = "Reduce la sobreexposición y recupera el color en fotos con flash (frontal y trasera).",
                checked = preferences.flashRecovery,
                onCheckedChange = onToggleFlashRecovery,
            )

            HorizontalDivider(
                color = HairlineBorder,
                modifier = Modifier.padding(vertical = 12.dp)
            )

            Text(
                text = stringResource(R.string.settings_composition_section),
                style = MaterialTheme.typography.labelLarge,
                color = TungstenGold
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GridOverlayMode.entries.forEach { grid ->
                    val selected = preferences.gridMode == grid
                    Surface(
                        onClick = { onSelectGridMode(grid) },
                        color = if (selected) TungstenGold else GraphitePanel,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = grid.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) ObsidianVoid else CrispWhite,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            SettingsSwitchRow(
                title = stringResource(R.string.settings_level_indicator),
                subtitle = "Muestra una guía dinámica de nivel horizontal con el sensor del dispositivo.",
                checked = preferences.showLevelIndicator,
                onCheckedChange = onToggleLevelIndicator,
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_shutter_sound),
                subtitle = "Reproduce sonido mecánico al capturar una fotografía.",
                checked = preferences.shutterSoundEnabled,
                onCheckedChange = onToggleShutterSound,
            )

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = CrispWhite
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = SoftSilver
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianVoid,
                checkedTrackColor = TungstenGold,
                uncheckedThumbColor = SoftSilver,
                uncheckedTrackColor = GraphitePanel,
            )
        )
    }
}
