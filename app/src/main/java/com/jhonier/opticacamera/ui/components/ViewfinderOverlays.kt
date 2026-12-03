package com.jhonier.opticacamera.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhonier.opticacamera.model.CameraTelemetry
import com.jhonier.opticacamera.model.GridOverlayMode
import com.jhonier.opticacamera.model.SensorProcessingMode
import com.jhonier.opticacamera.ui.FocusReticleState
import com.jhonier.opticacamera.ui.theme.CrispWhite
import com.jhonier.opticacamera.ui.theme.ObsidianVoid
import com.jhonier.opticacamera.ui.theme.OpticalCyan
import com.jhonier.opticacamera.ui.theme.SignalEmerald
import com.jhonier.opticacamera.ui.theme.TungstenGold
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CompositionGridOverlay(
    mode: GridOverlayMode,
    modifier: Modifier = Modifier,
) {
    if (mode == GridOverlayMode.OFF) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val lineColor = Color.White.copy(alpha = 0.28f)
        val stroke = 1.dp.toPx()

        when (mode) {
            GridOverlayMode.RULE_OF_THIRDS -> {
                drawLine(lineColor, Offset(w / 3f, 0f), Offset(w / 3f, h), stroke)
                drawLine(lineColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), stroke)
                drawLine(lineColor, Offset(0f, h / 3f), Offset(w, h / 3f), stroke)
                drawLine(lineColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), stroke)
            }
            GridOverlayMode.GOLDEN_RATIO -> {
                val phi1 = 0.382f
                val phi2 = 0.618f
                drawLine(lineColor, Offset(w * phi1, 0f), Offset(w * phi1, h), stroke)
                drawLine(lineColor, Offset(w * phi2, 0f), Offset(w * phi2, h), stroke)
                drawLine(lineColor, Offset(0f, h * phi1), Offset(w, h * phi1), stroke)
                drawLine(lineColor, Offset(0f, h * phi2), Offset(w, h * phi2), stroke)
            }
            GridOverlayMode.DIAGONAL -> {
                drawLine(lineColor, Offset(0f, 0f), Offset(w, h), stroke)
                drawLine(lineColor, Offset(w, 0f), Offset(0f, h), stroke)
            }
            GridOverlayMode.OFF -> Unit
        }
    }
}

@Composable
fun HorizonLevelOverlay(
    rollDegrees: Float,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val isLevel = abs(rollDegrees) < 1.3f
    val color = if (isLevel) SignalEmerald else CrispWhite.copy(alpha = 0.65f)

    Canvas(modifier = modifier.size(140.dp, 40.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val stroke = if (isLevel) 2.2.dp.toPx() else 1.4.dp.toPx()

        // Fixed reference ticks left & right
        drawLine(
            color = CrispWhite.copy(alpha = 0.4f),
            start = Offset(cx - 56.dp.toPx(), cy),
            end = Offset(cx - 42.dp.toPx(), cy),
            strokeWidth = 1.4.dp.toPx()
        )
        drawLine(
            color = CrispWhite.copy(alpha = 0.4f),
            start = Offset(cx + 42.dp.toPx(), cy),
            end = Offset(cx + 56.dp.toPx(), cy),
            strokeWidth = 1.4.dp.toPx()
        )

        // Rotating live horizon line
        rotate(degrees = -rollDegrees.coerceIn(-45f, 45f), pivot = Offset(cx, cy)) {
            drawLine(
                color = color,
                start = Offset(cx - 32.dp.toPx(), cy),
                end = Offset(cx - 8.dp.toPx(), cy),
                strokeWidth = stroke
            )
            drawLine(
                color = color,
                start = Offset(cx + 8.dp.toPx(), cy),
                end = Offset(cx + 32.dp.toPx(), cy),
                strokeWidth = stroke
            )
            drawCircle(
                color = color,
                radius = 2.5.dp.toPx(),
                center = Offset(cx, cy)
            )
        }
    }
}

@Composable
fun TapFocusReticleOverlay(
    reticle: FocusReticleState?,
    evIndex: Int,
    evMin: Int,
    evMax: Int,
    onEvChanged: (Int) -> Unit,
    onUnlockFocus: () -> Unit,
) {
    AnimatedVisibility(
        visible = reticle != null && reticle.visible,
        enter = fadeIn() + scaleIn(initialScale = 1.25f),
        exit = fadeOut() + scaleOut(targetScale = 0.9f),
    ) {
        if (reticle != null) {
            val density = LocalDensity.current
            val reticleSizePx = with(density) { 74.dp.toPx() }
            val offsetX = (reticle.x - reticleSizePx / 2f).roundToInt()
            val offsetY = (reticle.y - reticleSizePx / 2f).roundToInt()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.offset { IntOffset(offsetX, offsetY) }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(74.dp)
                        .border(
                            width = 1.8.dp,
                            color = TungstenGold,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = reticle.isLocked) { onUnlockFocus() }
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(TungstenGold.copy(alpha = 0.85f))
                    )
                    if (reticle.isLocked) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset(y = (-24).dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(TungstenGold)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Bloqueo AE/AF",
                                tint = ObsidianVoid,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "AE/AF",
                                style = MaterialTheme.typography.labelSmall,
                                color = ObsidianVoid,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                // Vertical EV exposure slider beside focus reticle
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianVoid.copy(alpha = 0.55f))
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WbSunny,
                        contentDescription = "Compensación de exposición",
                        tint = TungstenGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(28.dp)
                            .height(110.dp)
                    ) {
                        Slider(
                            value = evIndex.toFloat(),
                            onValueChange = { onEvChanged(it.roundToInt()) },
                            valueRange = evMin.toFloat()..evMax.coerceAtLeast(evMin + 1).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = TungstenGold,
                                activeTrackColor = TungstenGold,
                                inactiveTrackColor = CrispWhite.copy(alpha = 0.3f)
                            ),
                            modifier = Modifier
                                .width(104.dp)
                                .graphicsLayer {
                                    rotationZ = 270f
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SensorTelemetryPill(
    telemetry: CameraTelemetry,
    processingMode: SensorProcessingMode,
    motionActive: Boolean,
    activeFilterName: String,
    isFilterActive: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = ObsidianVoid.copy(alpha = 0.62f),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.border(
            width = 1.dp,
            color = Color.White.copy(alpha = 0.12f),
            shape = RoundedCornerShape(20.dp)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = processingMode.shortLabel.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = TungstenGold,
                fontWeight = FontWeight.SemiBold,
            )

            if (telemetry.iso != null || telemetry.exposureTimeNs != null) {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.labelSmall,
                    color = CrispWhite.copy(alpha = 0.4f)
                )
                val isoText = telemetry.iso?.let { "ISO $it" } ?: "ISO Auto"
                val shutterText = telemetry.formatShutter()
                val fText = telemetry.aperture?.let { String.format(java.util.Locale.US, "f/%.1f", it) }
                val parts = listOfNotNull(fText, isoText, shutterText).joinToString("  ")
                Text(
                    text = parts,
                    style = MaterialTheme.typography.labelSmall,
                    color = CrispWhite.copy(alpha = 0.9f),
                )
            }

            if (motionActive) {
                Icon(
                    imageVector = Icons.Rounded.MotionPhotosOn,
                    contentDescription = "Foto en movimiento activa",
                    tint = OpticalCyan,
                    modifier = Modifier.size(13.dp)
                )
            }

            if (isFilterActive) {
                Text(
                    text = activeFilterName,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpticalCyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(OpticalCyan.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun CountdownOverlay(
    secondsRemaining: Int,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = secondsRemaining > 0,
        enter = fadeIn() + scaleIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(ObsidianVoid.copy(alpha = 0.55f))
                .clickable { onCancel() }
                .padding(horizontal = 32.dp, vertical = 20.dp)
        ) {
            Text(
                text = secondsRemaining.toString(),
                fontSize = 76.sp,
                fontWeight = FontWeight.Bold,
                color = TungstenGold,
            )
            Text(
                text = "Toca para cancelar",
                style = MaterialTheme.typography.labelMedium,
                color = CrispWhite.copy(alpha = 0.8f)
            )
        }
    }
}
