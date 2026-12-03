package com.jhonier.opticacamera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jhonier.opticacamera.model.CameraTelemetry
import com.jhonier.opticacamera.model.ProSettings
import com.jhonier.opticacamera.model.SensorProcessingMode
import com.jhonier.opticacamera.model.WhiteBalancePreset
import com.jhonier.opticacamera.ui.theme.CarbonSurface
import com.jhonier.opticacamera.ui.theme.CrispWhite
import com.jhonier.opticacamera.ui.theme.GraphitePanel
import com.jhonier.opticacamera.ui.theme.HairlineBorder
import com.jhonier.opticacamera.ui.theme.ObsidianVoid
import com.jhonier.opticacamera.ui.theme.OpticalCyan
import com.jhonier.opticacamera.ui.theme.SoftSilver
import com.jhonier.opticacamera.ui.theme.TungstenGold

private enum class ProControlTab(val label: String) {
    ISO("ISO"),
    SHUTTER("Obturación"),
    FOCUS("Enfoque"),
    WB("WB"),
    SENSOR("Sensor"),
}

@Composable
fun ProControlsPanel(
    proSettings: ProSettings,
    telemetry: CameraTelemetry,
    processingMode: SensorProcessingMode,
    onUpdatePro: ((ProSettings) -> ProSettings) -> Unit,
    onSelectProcessingMode: (SensorProcessingMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf(ProControlTab.ISO) }

    val shutterStepsNs = remember(telemetry.exposureRangeNs) {
        val candidates = listOf(
            250_000L,      // 1/4000
            500_000L,      // 1/2000
            1_000_000L,    // 1/1000
            2_000_000L,    // 1/500
            4_000_000L,    // 1/250
            8_333_333L,    // 1/120
            16_666_666L,   // 1/60
            33_333_333L,   // 1/30
            66_666_666L,   // 1/15
            125_000_000L,  // 1/8
            250_000_000L,  // 1/4
            500_000_000L,  // 1/2
        )
        candidates.filter { it in telemetry.exposureRangeNs }.ifEmpty {
            listOf(1_000_000L, 8_333_333L, 33_333_333L, 125_000_000L)
        }
    }

    Surface(
        color = CarbonSurface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                ProControlTab.entries.forEach { tab ->
                    val isSelected = tab == selectedTab
                    val subValue = when (tab) {
                        ProControlTab.ISO -> proSettings.iso?.toString() ?: "Auto"
                        ProControlTab.SHUTTER -> proSettings.shutterSpeedNs?.let { formatShutterNs(it) } ?: "Auto"
                        ProControlTab.FOCUS -> proSettings.focusDistance?.let {
                            if (it < 0.2f) "∞" else String.format(java.util.Locale.US, "%.1fD", it)
                        } ?: "Auto"
                        ProControlTab.WB -> proSettings.whiteBalance.label
                        ProControlTab.SENSOR -> processingMode.shortLabel
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) TungstenGold.copy(alpha = 0.16f) else GraphitePanel.copy(alpha = 0.45f))
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) TungstenGold else SoftSilver,
                        )
                        Text(
                            text = subValue,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) CrispWhite else OpticalCyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            when (selectedTab) {
                ProControlTab.ISO -> {
                    val isoList = remember(telemetry.isoRange) {
                        listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)
                            .filter { it in telemetry.isoRange }
                            .ifEmpty { listOf(100, 200, 400, 800, 1600) }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProChip(
                            label = "Auto",
                            selected = proSettings.iso == null,
                            onClick = { onUpdatePro { it.copy(iso = null) } }
                        )
                        isoList.forEach { isoVal ->
                            ProChip(
                                label = "$isoVal",
                                selected = proSettings.iso == isoVal,
                                onClick = { onUpdatePro { it.copy(iso = isoVal) } }
                            )
                        }
                    }
                }

                ProControlTab.SHUTTER -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProChip(
                            label = "Auto",
                            selected = proSettings.shutterSpeedNs == null,
                            onClick = { onUpdatePro { it.copy(shutterSpeedNs = null) } }
                        )
                        shutterStepsNs.forEach { ns ->
                            ProChip(
                                label = formatShutterNs(ns),
                                selected = proSettings.shutterSpeedNs == ns,
                                onClick = { onUpdatePro { it.copy(shutterSpeedNs = ns) } }
                            )
                        }
                    }
                }

                ProControlTab.FOCUS -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ProChip(
                            label = "AF",
                            selected = proSettings.focusDistance == null,
                            onClick = { onUpdatePro { it.copy(focusDistance = null) } }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("∞", color = SoftSilver, style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = proSettings.focusDistance ?: 0f,
                            onValueChange = { d -> onUpdatePro { it.copy(focusDistance = d) } },
                            valueRange = 0f..telemetry.minFocusDistance.coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = TungstenGold,
                                activeTrackColor = TungstenGold,
                                inactiveTrackColor = GraphitePanel,
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text("Macro", color = SoftSilver, style = MaterialTheme.typography.labelSmall)
                    }
                }

                ProControlTab.WB -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WhiteBalancePreset.entries.forEach { preset ->
                            ProChip(
                                label = preset.label,
                                selected = proSettings.whiteBalance == preset,
                                onClick = { onUpdatePro { it.copy(whiteBalance = preset) } }
                            )
                        }
                    }
                }

                ProControlTab.SENSOR -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SensorProcessingMode.entries.forEach { mode ->
                            val enabled = mode != SensorProcessingMode.RAW_PLUS_JPEG || telemetry.supportsRaw
                            ProChip(
                                label = if (enabled) mode.shortLabel else "${mode.shortLabel} (N/D)",
                                selected = processingMode == mode,
                                onClick = { onSelectProcessingMode(mode) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) TungstenGold else GraphitePanel,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) ObsidianVoid else CrispWhite,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

internal fun formatShutterNs(ns: Long): String {
    val sec = ns / 1_000_000_000.0
    return if (sec >= 0.5) {
        String.format(java.util.Locale.US, "%.1fs", sec)
    } else {
        val denom = (1.0 / sec).toInt().coerceAtLeast(1)
        "1/$denom"
    }
}
