package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.DeckAudioPlayer
import com.example.audio.DeviceAudioFile
import com.example.audio.DjAudioEngine
import com.example.audio.FolderBrowserSnapshot
import com.example.model.BuiltInTrackPreset
import com.example.model.CrossfaderCurve
import com.example.model.DeckId
import com.example.model.DeckUiState
import com.example.ui.theme.DeckACyan
import com.example.ui.theme.DeckBMagenta
import com.example.ui.theme.DeckSurface
import com.example.ui.theme.ElevatedControl
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LockBlue
import com.example.ui.theme.MixerPanel
import com.example.ui.theme.StudioChassis
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VuAmber
import com.example.ui.theme.VuGreen
import com.example.ui.theme.VuRed
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tactile Pro DJ Rotary EQ Knob with center detent (12 o'clock = 0 dB),
 * clockwise/right/up boost, counter-clockwise/left/down cut,
 * single-tap bypass/restore toggle, and instant frequency mute button.
 */
@Composable
fun RotaryEqKnob(
    label: String,
    valueDb: Float,
    isKilled: Boolean,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    onToggleKill: () -> Unit,
    onReset: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    knobSize: Dp = 48.dp,
    compact: Boolean = false,
    isBypassed: Boolean = false,
    onToggleBypass: () -> Unit = onReset,
    expandToFill: Boolean = false
) {
    val currentVal by rememberUpdatedState(valueDb)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnToggleBypass by rememberUpdatedState(onToggleBypass)
    val currentOnToggleKill by rememberUpdatedState(onToggleKill)
    val minDb = -24f
    val maxDb = 12f
    // Normalized [0..1] where 0dB sits cleanly at 0.5 (12 o'clock)
    val normalized = if (valueDb >= 0f) {
        0.5f + (valueDb / maxDb) * 0.5f
    } else {
        0.5f + (valueDb / abs(minDb)) * 0.5f
    }.coerceIn(0f, 1f)

    val isMutedOrDisabled = isKilled || isBypassed
    val currentMutedOrDisabled by rememberUpdatedState(isMutedOrDisabled)
    val statusBlinkTransition = rememberInfiniteTransition(label = "eq_status_blink_$testTag")
    val statusBlinkAlpha by statusBlinkTransition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 440, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq_status_alpha_$testTag"
    )
    val statusColor = if (isMutedOrDisabled) VuRed else VuGreen

    val cdFader = stringResource(R.string.cd_eq_band_fader, label)
    val cdMute = stringResource(R.string.cd_eq_band_mute_toggle, label)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val dialModifier = if (expandToFill) {
            Modifier
                .weight(1f)
                .fillMaxWidth()
        } else {
            Modifier
                .size(knobSize)
                .then(if (compact) Modifier else Modifier.minimumInteractiveComponentSize())
        }

        Box(
            modifier = dialModifier
                .testTag(testTag)
                .semantics { contentDescription = "$cdFader ${valueDb.roundToInt()} dB" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var prevPos = down.position
                        val slop = maxOf(viewConfiguration.touchSlop, 8.dp.toPx())
                        var isDragging = false
                        var dragNorm = if (currentVal >= 0f) {
                            0.5f + (currentVal / maxDb) * 0.5f
                        } else {
                            0.5f + (currentVal / abs(minDb)) * 0.5f
                        }.coerceIn(0f, 1f)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val deltaFromStart = change.position - startPos
                            val distFromStart = hypot(deltaFromStart.x, deltaFromStart.y)
                            if (!isDragging && distFromStart > slop) {
                                isDragging = true
                            }
                            if (!change.pressed) {
                                change.consume()
                                if (!isDragging) {
                                    currentOnToggleBypass()
                                }
                                break
                            }
                            if (isDragging) {
                                val step = change.position - prevPos
                                change.consume()
                                if (!currentMutedOrDisabled) {
                                    val delta = step.x - step.y
                                    dragNorm = (dragNorm + delta / 180f).coerceIn(0f, 1f)
                                    val mapped = if (dragNorm >= 0.5f) {
                                        ((dragNorm - 0.5f) / 0.5f) * maxDb
                                    } else {
                                        ((dragNorm - 0.5f) / 0.5f) * abs(minDb)
                                    }
                                    val snapped = if (abs(mapped) < 0.8f) 0f else mapped
                                    currentOnValueChange(snapped)
                                }
                            }
                            prevPos = change.position
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = (size.minDimension * 0.085f).coerceIn(2.2.dp.toPx(), 3.6.dp.toPx())
                val arcRadius = ((size.minDimension / 2f) - strokeW * 1.35f).coerceAtLeast(4f)
                val topLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

                // Outer blinking LED illumination halo (Red = muted/disabled, Green = normal active)
                drawCircle(
                    color = statusColor.copy(
                        alpha = if (isMutedOrDisabled) {
                            0.26f * statusBlinkAlpha + 0.05f
                        } else {
                            0.18f * statusBlinkAlpha + 0.03f
                        }
                    ),
                    radius = arcRadius + strokeW * 0.9f,
                    center = center
                )

                // Track arc (135° to 405°, i.e., 270° sweep) illuminated & blinking with status color
                drawArc(
                    color = if (isMutedOrDisabled) {
                        VuRed.copy(alpha = 0.72f * statusBlinkAlpha + 0.22f)
                    } else {
                        lerp(HairlineBorder, VuGreen, 0.70f * statusBlinkAlpha + 0.20f)
                    },
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Center neutral (12 o'clock = 270°) reference dot
                val notchRad = 270.0 * PI / 180.0
                drawCircle(
                    color = statusColor.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.45f)),
                    radius = if (compact) 1.4.dp.toPx() else 1.9.dp.toPx(),
                    center = Offset(
                        center.x + (cos(notchRad) * arcRadius).toFloat(),
                        center.y + (sin(notchRad) * arcRadius).toFloat()
                    )
                )

                // Active glow arc from 12 o'clock (270°) — hidden when muted or disabled
                val sweepFromCenter = (normalized - 0.5f) * 270f
                if (abs(sweepFromCenter) > 1f && !isMutedOrDisabled) {
                    drawArc(
                        color = accentColor,
                        startAngle = 270f,
                        sweepAngle = sweepFromCenter,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                } else if (isBypassed && !isKilled && abs(valueDb) >= 0.8f) {
                    // Memory marker on track showing saved gain while bypassed
                    val savedAngleRad = (135f + normalized * 270f) * PI / 180.0
                    drawCircle(
                        color = VuRed.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.45f)),
                        radius = if (compact) 1.7.dp.toPx() else 2.2.dp.toPx(),
                        center = Offset(
                            center.x + (cos(savedAngleRad) * arcRadius).toFloat(),
                            center.y + (sin(savedAngleRad) * arcRadius).toFloat()
                        )
                    )
                }

                // Brushed hardware cap illuminated subtly in Red (muted/disabled) or Green (normal)
                val capRadius = arcRadius * 0.74f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = if (isMutedOrDisabled) {
                            listOf(
                                lerp(Color(0xFF2B161C), VuRed, 0.34f * statusBlinkAlpha),
                                Color(0xFF190C11)
                            )
                        } else {
                            listOf(
                                lerp(Color(0xFF1F2F28), VuGreen, 0.24f * statusBlinkAlpha),
                                Color(0xFF131D19)
                            )
                        },
                        center = Offset(center.x - capRadius * 0.2f, center.y - capRadius * 0.2f),
                        radius = capRadius * 1.4f
                    ),
                    radius = capRadius,
                    center = center
                )
                drawCircle(
                    color = statusColor.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.38f)),
                    radius = capRadius,
                    center = center,
                    style = Stroke(width = if (isMutedOrDisabled) 1.5.dp.toPx() else 1.3.dp.toPx())
                )

                // Pointer line on knob cap (center 0 dB when disabled/muted)
                val displayNorm = if (isMutedOrDisabled) 0.5f else normalized
                val pointerAngleDeg = 135f + displayNorm * 270f
                val pointerRad = pointerAngleDeg * PI / 180.0
                val innerR = capRadius * 0.25f
                val outerR = capRadius * 0.85f
                val pointerW = (size.minDimension * 0.065f).coerceIn(1.8.dp.toPx(), 2.6.dp.toPx())
                drawLine(
                    color = when {
                        isMutedOrDisabled -> VuRed.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.55f))
                        abs(valueDb) < 0.8f -> VuGreen.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.6f))
                        else -> accentColor
                    },
                    start = Offset(
                        center.x + (cos(pointerRad) * innerR).toFloat(),
                        center.y + (sin(pointerRad) * innerR).toFloat()
                    ),
                    end = Offset(
                        center.x + (cos(pointerRad) * outerR).toFloat(),
                        center.y + (sin(pointerRad) * outerR).toFloat()
                    ),
                    strokeWidth = pointerW,
                    cap = StrokeCap.Round
                )
            }
        }

        Spacer(modifier = Modifier.height(if (compact) 1.dp else 2.dp))

        // Compact Instant Frequency Mute / Sound Toggle Button
        val statusSuffix = when {
            isKilled -> "OFF"
            isBypassed -> "BYP"
            abs(valueDb) >= 0.8f -> String.format(java.util.Locale.US, "%+.0f", valueDb)
            else -> ""
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(
                    if (isMutedOrDisabled) {
                        VuRed.copy(alpha = 0.24f * statusBlinkAlpha + 0.05f)
                    } else {
                        ElevatedControl
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (isMutedOrDisabled) {
                        VuRed.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.45f))
                    } else {
                        VuGreen.copy(alpha = 0.55f * statusBlinkAlpha + 0.2f)
                    },
                    shape = RoundedCornerShape(4.dp)
                )
                .clickable { currentOnToggleKill() }
                .testTag("${testTag}_mute")
                .semantics { contentDescription = cdMute }
                .padding(horizontal = if (compact) 5.dp else 6.dp, vertical = if (compact) 1.5.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(4.5.dp)
                    .clip(CircleShape)
                    .background(statusColor.copy(alpha = statusBlinkAlpha.coerceAtLeast(0.45f)))
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compact) 7.sp else 9.sp,
                    lineHeight = if (compact) 9.sp else 11.sp
                ),
                color = if (isMutedOrDisabled) VuRed else TextPrimary,
                maxLines = 1
            )
            if (statusSuffix.isNotEmpty()) {
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = statusSuffix,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (compact) 6.5.sp else 8.sp,
                        lineHeight = if (compact) 8.5.sp else 10.sp
                    ),
                    color = when {
                        isMutedOrDisabled -> VuRed
                        else -> accentColor
                    },
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Compact Pro DJ EQ Band Fader + Instant Frequency Mute Button:
 * - Horizontal fader: center = neutral (0 dB), right = boost (+12 dB), left = cut (-24 dB)
 * - Double-tap fader resets gain to 0 dB center
 * - Bottom pill button toggles instant frequency mute (silences / restores that band on press)
 */
@Composable
fun EqBandFaderControl(
    label: String,
    valueDb: Float,
    isKilled: Boolean,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    onToggleKill: () -> Unit,
    onReset: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val currentVal by rememberUpdatedState(valueDb)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnReset by rememberUpdatedState(onReset)
    val minDb = -24f
    val maxDb = 12f

    // Normalized [0..1]: 0.0 = -24dB (left), 0.5 = 0dB (center), 1.0 = +12dB (right)
    val normalized = if (valueDb >= 0f) {
        0.5f + (valueDb / maxDb) * 0.5f
    } else {
        0.5f + (valueDb / abs(minDb)) * 0.5f
    }.coerceIn(0f, 1f)

    fun normToDb(norm: Float): Float {
        val clamped = norm.coerceIn(0f, 1f)
        if (abs(clamped - 0.5f) < 0.035f) return 0f
        return if (clamped >= 0.5f) {
            ((clamped - 0.5f) / 0.5f) * maxDb
        } else {
            ((clamped - 0.5f) / 0.5f) * abs(minDb)
        }
    }

    val cdFader = stringResource(R.string.cd_eq_band_fader, label)
    val cdMute = stringResource(R.string.cd_eq_band_mute_toggle, label)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Horizontal Center-Detented Gain Fader
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .testTag(testTag)
                .semantics { contentDescription = "$cdFader ${valueDb.roundToInt()} dB" }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { currentOnReset() },
                        onTap = { offset ->
                            val padPx = 8.dp.toPx()
                            val usableW = (size.width - padPx * 2f).coerceAtLeast(16f)
                            val tappedNorm = ((offset.x - padPx) / usableW).coerceIn(0f, 1f)
                            currentOnValueChange(normToDb(tappedNorm))
                        }
                    )
                }
                .pointerInput(Unit) {
                    var dragNorm = normalized
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragNorm = if (currentVal >= 0f) {
                                0.5f + (currentVal / maxDb) * 0.5f
                            } else {
                                0.5f + (currentVal / abs(minDb)) * 0.5f
                            }.coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            val padPx = 8.dp.toPx()
                            val usableW = (size.width - padPx * 2f).coerceAtLeast(16f)
                            dragNorm = (dragNorm + dragAmount / usableW).coerceIn(0f, 1f)
                            currentOnValueChange(normToDb(dragNorm))
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val capW = 10.dp.toPx()
                val capH = 14.dp.toPx()
                val padH = capW / 2f + 2.dp.toPx()
                val travel = (size.width - padH * 2f).coerceAtLeast(12f)
                val trackH = 3.5.dp.toPx()
                val midX = padH + travel * 0.5f

                // Left (-) and Right (+) end ticks + Center Neutral (0 dB) tick
                drawLine(
                    color = HairlineBorder.copy(alpha = 0.7f),
                    start = Offset(padH, center.y - 4.5.dp.toPx()),
                    end = Offset(padH, center.y + 4.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = HairlineBorder.copy(alpha = 0.7f),
                    start = Offset(padH + travel, center.y - 4.5.dp.toPx()),
                    end = Offset(padH + travel, center.y + 4.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = TextPrimary.copy(alpha = 0.72f),
                    start = Offset(midX, center.y - 6.5.dp.toPx()),
                    end = Offset(midX, center.y + 6.5.dp.toPx()),
                    strokeWidth = 1.4.dp.toPx()
                )

                // Recessed fader slot
                drawRoundRect(
                    color = StudioChassis,
                    topLeft = Offset(padH, center.y - trackH / 2f),
                    size = Size(travel, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )

                val thumbX = padH + normalized * travel
                val activeFillColor = when {
                    isKilled -> VuRed.copy(alpha = 0.35f)
                    thumbX >= midX -> accentColor.copy(alpha = 0.90f)
                    else -> accentColor.copy(alpha = 0.52f)
                }

                // Bipolar fill from center neutral (0 dB): right = boost, left = cut
                val fillLeft = minOf(thumbX, midX)
                val fillWidth = abs(thumbX - midX)
                if (fillWidth > 0.5f) {
                    drawRect(
                        color = activeFillColor,
                        topLeft = Offset(fillLeft, center.y - trackH / 2f),
                        size = Size(fillWidth, trackH)
                    )
                }

                // Brushed hardware fader cap
                val capLeft = thumbX - capW / 2f
                val capTop = center.y - capH / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF3E4A63), Color(0xFF1E2434), Color(0xFF2D364A)),
                        startY = capTop,
                        endY = capTop + capH
                    ),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                drawRoundRect(
                    color = if (isKilled) VuRed.copy(alpha = 0.85f) else HairlineBorder,
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )

                // Center grip line on cap
                val gripColor = when {
                    isKilled -> VuRed
                    abs(valueDb) < 0.8f -> TextPrimary
                    else -> accentColor
                }
                drawLine(
                    color = gripColor,
                    start = Offset(thumbX, capTop + 2.5.dp.toPx()),
                    end = Offset(thumbX, capTop + capH - 2.5.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Spacer(modifier = Modifier.height(1.dp))

        // Instant Frequency Mute / Sound Toggle Button
        val statusSuffix = when {
            isKilled -> "OFF"
            abs(valueDb) >= 0.8f -> String.format(java.util.Locale.US, "%+.0f", valueDb)
            else -> ""
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (isKilled) VuRed.copy(alpha = 0.24f) else ElevatedControl)
                .border(
                    width = 1.dp,
                    color = if (isKilled) VuRed else HairlineBorder,
                    shape = RoundedCornerShape(4.dp)
                )
                .clickable { onToggleKill() }
                .testTag("${testTag}_mute")
                .semantics { contentDescription = cdMute }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(if (isKilled) VuRed else accentColor)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp),
                color = if (isKilled) VuRed else TextPrimary,
                maxLines = 1
            )
            if (statusSuffix.isNotEmpty()) {
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = statusSuffix,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 6.5.sp),
                    color = if (isKilled) VuRed else accentColor,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Heavy-duty vertical precision fader for Channel Volume, Tempo, and Pitch.
 */
@Composable
fun VerticalHardwareFader(
    label: String,
    valueText: String,
    normalizedValue: Float, // 0f (bottom) .. 1f (top)
    accentColor: Color,
    hasCenterDetent: Boolean,
    onNormalizedChange: (Float) -> Unit,
    onReset: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    faderHeight: Dp = 132.dp,
    faderWidth: Dp = 44.dp,
    isLocked: Boolean = false,
    lockBlinkAlpha: Float = 1f,
    fillFaderHeight: Boolean = false
) {
    val currentNorm by rememberUpdatedState(normalizedValue)
    val currentLocked by rememberUpdatedState(isLocked)
    val currentHasCenterDetent by rememberUpdatedState(hasCenterDetent)
    val currentOnNormalizedChange by rememberUpdatedState(onNormalizedChange)
    val currentOnReset by rememberUpdatedState(onReset)
    val glowAlpha = lockBlinkAlpha.coerceIn(0.22f, 1f)
    val activeAccent = if (isLocked) LockBlue.copy(alpha = glowAlpha.coerceAtLeast(0.45f)) else accentColor

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .then(
                if (isLocked) {
                    Modifier
                        .background(LockBlue.copy(alpha = 0.22f * glowAlpha + 0.06f))
                        .border(
                            width = 1.dp,
                            color = LockBlue.copy(alpha = 0.85f * glowAlpha + 0.1f),
                            shape = RoundedCornerShape(7.dp)
                        )
                } else {
                    Modifier
                }
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp, lineHeight = 9.5.sp),
            color = if (isLocked) LockBlue.copy(alpha = glowAlpha.coerceAtLeast(0.65f)) else TextSecondary
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 8.5.sp, lineHeight = 10.5.sp),
            color = activeAccent
        )
        Spacer(modifier = Modifier.height(1.dp))

        val trackSizeModifier = if (fillFaderHeight) {
            Modifier
                .width(faderWidth)
                .weight(1f)
        } else {
            Modifier
                .width(faderWidth)
                .height(faderHeight)
        }

        Box(
            modifier = trackSizeModifier
                .testTag(testTag)
                .semantics { contentDescription = "$label $valueText" }
                .pointerInput(Unit) {
                    var lastTapTime = -1L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startY = down.position.y
                        var prevY = startY
                        val slop = minOf(viewConfiguration.touchSlop, 6.dp.toPx())
                        var isDragging = false
                        var dragNorm = currentNorm

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                if (!isDragging) {
                                    val now = change.uptimeMillis
                                    if (lastTapTime >= 0L && (now - lastTapTime) < 350L) {
                                        if (!currentLocked) currentOnReset()
                                        lastTapTime = -1L
                                    } else {
                                        lastTapTime = now
                                    }
                                }
                                break
                            }
                            val totalDy = change.position.y - startY
                            if (!isDragging && abs(totalDy) > slop) {
                                isDragging = true
                                dragNorm = currentNorm
                            }
                            if (isDragging) {
                                val stepY = change.position.y - prevY
                                change.consume()
                                if (!currentLocked) {
                                    val usableH = (size.height - 20f).coerceAtLeast(36f)
                                    dragNorm = (dragNorm - stepY / usableH).coerceIn(0f, 1f)
                                    val out = if (currentHasCenterDetent && abs(dragNorm - 0.5f) < 0.025f) {
                                        0.5f
                                    } else dragNorm
                                    currentOnNormalizedChange(out)
                                }
                            }
                            prevY = change.position.y
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackW = 3.5.dp.toPx()
                val capH = if (size.height < 75.dp.toPx()) 14.dp.toPx() else 16.dp.toPx()
                val capW = (size.width * 0.72f).coerceIn(20.dp.toPx(), 29.dp.toPx())
                val padV = capH / 2f + 2.dp.toPx()
                val travel = (size.height - padV * 2f).coerceAtLeast(10f)

                // Tick marks
                val ticks = 9
                for (i in 0..ticks) {
                    val ty = padV + (i / ticks.toFloat()) * travel
                    val isCenter = hasCenterDetent && i == ticks / 2
                    val tickLen = if (isCenter) 14.dp.toPx() else 8.dp.toPx()
                    val tickColor = when {
                        isLocked && isCenter -> LockBlue.copy(alpha = (0.95f * glowAlpha).coerceAtLeast(0.55f))
                        isLocked -> LockBlue.copy(alpha = (0.65f * glowAlpha).coerceAtLeast(0.30f))
                        isCenter -> activeAccent.copy(alpha = 0.7f)
                        else -> HairlineBorder
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(center.x - capW * 0.55f, ty),
                        end = Offset(center.x - capW * 0.55f + tickLen, ty),
                        strokeWidth = if (isCenter) 1.5.dp.toPx() else 1.dp.toPx()
                    )
                    drawLine(
                        color = tickColor,
                        start = Offset(center.x + capW * 0.55f - tickLen, ty),
                        end = Offset(center.x + capW * 0.55f, ty),
                        strokeWidth = if (isCenter) 1.5.dp.toPx() else 1.dp.toPx()
                    )
                }

                // Recessed fader slot (or full illuminated blue bar when locked)
                if (isLocked) {
                    val haloW = trackW * 2.8f
                    drawRoundRect(
                        color = LockBlue.copy(alpha = 0.35f * glowAlpha + 0.08f),
                        topLeft = Offset(center.x - haloW / 2f, padV),
                        size = Size(haloW, travel),
                        cornerRadius = CornerRadius(haloW / 2f, haloW / 2f)
                    )
                    drawRoundRect(
                        color = LockBlue.copy(alpha = 0.78f * glowAlpha + 0.18f),
                        topLeft = Offset(center.x - trackW / 2f, padV),
                        size = Size(trackW, travel),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
                    )
                } else {
                    drawRoundRect(
                        color = StudioChassis,
                        topLeft = Offset(center.x - trackW / 2f, padV),
                        size = Size(trackW, travel),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
                    )
                }

                val thumbY = padV + (1f - normalizedValue.coerceIn(0f, 1f)) * travel

                // Active fill (standard unlocked partial fill; locked state already illuminates full bar)
                if (!isLocked) {
                    if (hasCenterDetent) {
                        val midY = padV + travel * 0.5f
                        val topY = minOf(thumbY, midY)
                        val h = abs(thumbY - midY)
                        drawRect(
                            color = activeAccent.copy(alpha = 0.85f),
                            topLeft = Offset(center.x - trackW / 2f, topY),
                            size = Size(trackW, h)
                        )
                    } else {
                        drawRoundRect(
                            color = activeAccent.copy(alpha = 0.85f),
                            topLeft = Offset(center.x - trackW / 2f, thumbY),
                            size = Size(trackW, (padV + travel - thumbY).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(trackW / 2f, trackW / 2f)
                        )
                    }
                }

                // Fader hardware cap
                val capTop = thumbY - capH / 2f
                val capLeft = center.x - capW / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = if (isLocked) {
                            listOf(
                                lerp(Color(0xFF28467A), LockBlue, 0.42f * glowAlpha),
                                Color(0xFF162B52),
                                lerp(Color(0xFF244070), LockBlue, 0.35f * glowAlpha)
                            )
                        } else {
                            listOf(Color(0xFF39445B), Color(0xFF1F2636), Color(0xFF2D364A))
                        },
                        startY = capTop,
                        endY = capTop + capH
                    ),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                drawRoundRect(
                    color = if (isLocked) LockBlue.copy(alpha = glowAlpha) else HairlineBorder,
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = if (isLocked) 1.5.dp.toPx() else 1.dp.toPx())
                )
                // Glowing center grip line
                drawLine(
                    color = if (isLocked) Color.White.copy(alpha = 0.88f * glowAlpha + 0.1f) else activeAccent,
                    start = Offset(capLeft + 4.dp.toPx(), thumbY),
                    end = Offset(capLeft + capW - 4.dp.toPx(), thumbY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * Central Crossfader module with Deck A / Deck B curve selector.
 */
@Composable
fun CrossfaderDock(
    crossfader: Float,
    curve: CrossfaderCurve,
    onCrossfaderChange: (Float) -> Unit,
    onResetCenter: () -> Unit,
    onToggleCurve: () -> Unit,
    modifier: Modifier = Modifier,
    compactMode: Boolean = false,
    isDeckAPlaying: Boolean = false,
    isDeckBPlaying: Boolean = false,
    deckAVolume: Float = 0.85f,
    deckBVolume: Float = 0.85f,
    deckAVu: Float = 0f,
    deckBVu: Float = 0f
) {
    val currentVal by rememberUpdatedState(crossfader)
    val currentOnCrossfaderChange by rememberUpdatedState(onCrossfaderChange)
    val currentOnResetCenter by rememberUpdatedState(onResetCenter)

    val clampedXf = crossfader.coerceIn(-1f, 1f)
    val (xfGainA, xfGainB) = DjAudioEngine.computeCrossfaderGains(clampedXf, curve)
    val deckASounding = isDeckAPlaying && deckAVolume > 0.01f && xfGainA > 0.001f
    val deckBSounding = isDeckBPlaying && deckBVolume > 0.01f && xfGainB > 0.001f
    val isLeftExtreme = clampedXf <= -0.92f
    val isRightExtreme = clampedXf >= 0.92f
    val isAnySounding = deckASounding || deckBSounding

    val blinkTransition = rememberInfiniteTransition(label = "crossfader_light_blink")
    val blinkAlpha by blinkTransition.animateFloat(
        initialValue = 0.20f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "crossfader_blink_alpha"
    )

    val lightStateDesc = when {
        !isAnySounding -> "APAGADO"
        isLeftExtreme && deckASounding -> "PLATO A COMPLETO"
        isRightExtreme && deckBSounding -> "PLATO B COMPLETO"
        deckASounding && deckBSounding -> "PARPADEO A+B"
        deckASounding -> "PARPADEO A"
        else -> "PARPADEO B"
    }

    Surface(
        modifier = modifier,
        color = MixerPanel,
        shape = RoundedCornerShape(if (compactMode) 9.dp else 12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compactMode) 7.dp else 14.dp,
                vertical = if (compactMode) 3.dp else 8.dp
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "A",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = if (compactMode) 11.sp else 14.sp
                    ),
                    color = if (deckASounding) DeckACyan else DeckACyan.copy(alpha = 0.45f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.label_crossfader),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (compactMode) 7.5.sp else 9.sp
                        ),
                        color = TextSecondary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(ElevatedControl)
                            .border(1.dp, HairlineBorder, RoundedCornerShape(4.dp))
                            .clickable { onToggleCurve() }
                            .testTag("crossfader_curve_button")
                            .padding(horizontal = 4.dp, vertical = 0.5.dp)
                    ) {
                        Text(
                            text = if (curve == CrossfaderCurve.SMOOTH) {
                                stringResource(R.string.curve_smooth)
                            } else {
                                stringResource(R.string.curve_sharp)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = if (compactMode) 7.5.sp else 9.sp
                            ),
                            color = TextPrimary
                        )
                    }
                }
                Text(
                    text = "B",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = if (compactMode) 11.sp else 14.sp
                    ),
                    color = if (deckBSounding) DeckBMagenta else DeckBMagenta.copy(alpha = 0.45f)
                )
            }

            val cdCrossfader = stringResource(R.string.cd_crossfader)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compactMode) 24.dp else 48.dp)
                    .testTag("crossfader_slider")
                    .semantics {
                        contentDescription = cdCrossfader
                        stateDescription = lightStateDesc
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { currentOnResetCenter() }
                        )
                    }
                    .pointerInput(Unit) {
                        var xf = currentVal
                        detectHorizontalDragGestures(
                            onDragStart = { xf = currentVal },
                            onHorizontalDrag = { _, dragAmount ->
                                val usableW = (size.width - 32f).coerceAtLeast(60f)
                                xf = (xf + (dragAmount / usableW) * 2f).coerceIn(-1f, 1f)
                                val snapped = when {
                                    abs(xf) < 0.04f -> 0f
                                    xf <= -0.96f -> -1f
                                    xf >= 0.96f -> 1f
                                    else -> xf
                                }
                                currentOnCrossfaderChange(snapped)
                            }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val capW = if (compactMode) 21.dp.toPx() else 34.dp.toPx()
                    val capH = if (compactMode) 20.dp.toPx() else 34.dp.toPx()
                    val padH = capW / 2f + 4.dp.toPx()
                    val travel = (size.width - padH * 2f).coerceAtLeast(20f)
                    val trackH = if (compactMode) 3.5.dp.toPx() else 5.dp.toPx()

                    for (i in 0..10) {
                        val tx = padH + (i / 10f) * travel
                        val isCenter = i == 5
                        val tickH = if (isCenter) 11.dp.toPx() else 6.dp.toPx()
                        val centerLineColor = when {
                            !isCenter -> HairlineBorder
                            isLeftExtreme && deckASounding -> DeckACyan
                            isRightExtreme && deckBSounding -> DeckBMagenta
                            deckASounding && deckBSounding -> lerp(DeckACyan, DeckBMagenta, 0.5f).copy(alpha = 0.45f + 0.55f * blinkAlpha)
                            deckASounding -> DeckACyan.copy(alpha = 0.45f + 0.55f * blinkAlpha)
                            deckBSounding -> DeckBMagenta.copy(alpha = 0.45f + 0.55f * blinkAlpha)
                            else -> TextPrimary.copy(alpha = 0.72f)
                        }
                        drawLine(
                            color = centerLineColor,
                            start = Offset(tx, center.y - tickH),
                            end = Offset(tx, center.y + tickH),
                            strokeWidth = if (isCenter) 2.8.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Recessed dark slot (stays off when no deck is playing/sounding)
                    drawRoundRect(
                        color = StudioChassis,
                        topLeft = Offset(padH, center.y - trackH / 2f),
                        size = Size(travel, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                    )

                    // Volume + playback synchronized illumination along the crossfader bar
                    if (isAnySounding) {
                        val volEnergyA = if (deckASounding) {
                            (0.35f + 0.65f * deckAVolume.coerceIn(0f, 1f) + deckAVu.coerceIn(0f, 1f) * 0.25f)
                                .coerceIn(0.25f, 1f) * xfGainA.coerceIn(0f, 1f)
                        } else 0f
                        val volEnergyB = if (deckBSounding) {
                            (0.35f + 0.65f * deckBVolume.coerceIn(0f, 1f) + deckBVu.coerceIn(0f, 1f) * 0.25f)
                                .coerceIn(0.25f, 1f) * xfGainB.coerceIn(0f, 1f)
                        } else 0f

                        // Center zone blinks active deck(s); moving toward either extreme expands that side across the full bar
                        val extremeMix = ((abs(clampedXf) - 0.12f) / 0.80f).coerceIn(0f, 1f)
                        val pulseFactor = blinkAlpha + (1.0f - blinkAlpha) * extremeMix

                        if (isLeftExtreme) {
                            if (deckASounding) {
                                val alphaA = volEnergyA.coerceIn(0.30f, 1f)
                                drawRoundRect(
                                    color = DeckACyan.copy(alpha = alphaA * 0.34f),
                                    topLeft = Offset(padH, center.y - trackH * 1.15f),
                                    size = Size(travel, trackH * 2.3f),
                                    cornerRadius = CornerRadius(trackH, trackH)
                                )
                                drawRoundRect(
                                    color = DeckACyan.copy(alpha = alphaA),
                                    topLeft = Offset(padH, center.y - trackH / 2f),
                                    size = Size(travel, trackH),
                                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                                )
                            }
                        } else if (isRightExtreme) {
                            if (deckBSounding) {
                                val alphaB = volEnergyB.coerceIn(0.30f, 1f)
                                drawRoundRect(
                                    color = DeckBMagenta.copy(alpha = alphaB * 0.34f),
                                    topLeft = Offset(padH, center.y - trackH * 1.15f),
                                    size = Size(travel, trackH * 2.3f),
                                    cornerRadius = CornerRadius(trackH, trackH)
                                )
                                drawRoundRect(
                                    color = DeckBMagenta.copy(alpha = alphaB),
                                    topLeft = Offset(padH, center.y - trackH / 2f),
                                    size = Size(travel, trackH),
                                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                                )
                            }
                        } else {
                            // Split point shifts smoothly from 50% at center toward 100% (moving left) or 0% (moving right)
                            val splitNorm = (0.5f - clampedXf * 0.5f).coerceIn(0f, 1f)
                            val splitW = travel * splitNorm
                            val rightW = (travel - splitW).coerceAtLeast(0f)

                            if (deckASounding && splitW > 1f) {
                                val alphaA = (volEnergyA * pulseFactor).coerceIn(0.15f, 1f)
                                drawRoundRect(
                                    color = DeckACyan.copy(alpha = alphaA * 0.32f),
                                    topLeft = Offset(padH, center.y - trackH * 1.1f),
                                    size = Size(splitW, trackH * 2.2f),
                                    cornerRadius = CornerRadius(trackH, trackH)
                                )
                                drawRoundRect(
                                    color = DeckACyan.copy(alpha = alphaA),
                                    topLeft = Offset(padH, center.y - trackH / 2f),
                                    size = Size(splitW, trackH),
                                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                                )
                            }
                            if (deckBSounding && rightW > 1f) {
                                val alphaB = (volEnergyB * pulseFactor).coerceIn(0.15f, 1f)
                                drawRoundRect(
                                    color = DeckBMagenta.copy(alpha = alphaB * 0.32f),
                                    topLeft = Offset(padH + splitW, center.y - trackH * 1.1f),
                                    size = Size(rightW, trackH * 2.2f),
                                    cornerRadius = CornerRadius(trackH, trackH)
                                )
                                drawRoundRect(
                                    color = DeckBMagenta.copy(alpha = alphaB),
                                    topLeft = Offset(padH + splitW, center.y - trackH / 2f),
                                    size = Size(rightW, trackH),
                                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                                )
                            }
                        }
                    }

                    val norm = ((clampedXf + 1f) * 0.5f).coerceIn(0f, 1f)
                    val thumbX = padH + norm * travel
                    val capLeft = thumbX - capW / 2f
                    val capTop = center.y - capH / 2f

                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF3E4A63), Color(0xFF1F2636), Color(0xFF3E4A63)),
                            startX = capLeft,
                            endX = capLeft + capW
                        ),
                        topLeft = Offset(capLeft, capTop),
                        size = Size(capW, capH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                    drawRoundRect(
                        color = HairlineBorder,
                        topLeft = Offset(capLeft, capTop),
                        size = Size(capW, capH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 1.2.dp.toPx())
                    )

                    val notchColor = when {
                        isLeftExtreme && deckASounding -> DeckACyan
                        isRightExtreme && deckBSounding -> DeckBMagenta
                        clampedXf < -0.15f -> if (deckASounding) DeckACyan else TextPrimary.copy(alpha = 0.55f)
                        clampedXf > 0.15f -> if (deckBSounding) DeckBMagenta else TextPrimary.copy(alpha = 0.55f)
                        deckASounding && deckBSounding -> Color.White.copy(alpha = 0.45f + 0.55f * blinkAlpha)
                        deckASounding -> DeckACyan.copy(alpha = 0.45f + 0.55f * blinkAlpha)
                        deckBSounding -> DeckBMagenta.copy(alpha = 0.45f + 0.55f * blinkAlpha)
                        else -> TextPrimary.copy(alpha = 0.75f)
                    }
                    val centerLightWidth = if (compactMode) 4.0.dp.toPx() else 5.0.dp.toPx()
                    if (isAnySounding) {
                        drawLine(
                            color = notchColor.copy(alpha = 0.35f),
                            start = Offset(thumbX, capTop + 3.dp.toPx()),
                            end = Offset(thumbX, capTop + capH - 3.dp.toPx()),
                            strokeWidth = centerLightWidth * 1.65f,
                            cap = StrokeCap.Round
                        )
                    }
                    drawLine(
                        color = notchColor,
                        start = Offset(thumbX, capTop + 3.5.dp.toPx()),
                        end = Offset(thumbX, capTop + capH - 3.5.dp.toPx()),
                        strokeWidth = centerLightWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

/**
 * Hardware PLAY/PAUSE pad:
 * - Blinks when paused (!isPlaying)
 * - Solid bright LED light when playing (isPlaying)
 * - Tapping toggles Play and Pause
 */
@Composable
fun PlayPauseLedButton(
    isPlaying: Boolean,
    hasTrack: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    compactMode: Boolean = false,
    padHeight: androidx.compose.ui.unit.Dp? = null
) {
    val infiniteTransition = rememberInfiniteTransition(label = "play_blink_$testTag")
    val blinkAlpha by infiniteTransition.animateFloat(
        initialValue = 0.22f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "blink_alpha"
    )

    // Solid bright light (1f) when playing; blinking when paused!
    val ledIntensity = when {
        isPlaying -> 1.0f
        hasTrack -> blinkAlpha
        else -> 0.45f
    }

    val cdPlayPause = stringResource(R.string.cd_play_pause)
    val cornerRadius = if (compactMode) 8.dp else 10.dp
    val resolvedVisualHeight = padHeight ?: if (compactMode) 39.dp else 48.dp
    Box(
        modifier = modifier
            .height(resolvedVisualHeight.coerceAtLeast(36.dp))
            .clickable { onClick() }
            .testTag(testTag)
            .semantics { contentDescription = cdPlayPause },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(resolvedVisualHeight)
                .clip(RoundedCornerShape(cornerRadius))
                .background(
                    if (isPlaying) accentColor.copy(alpha = 0.28f)
                    else accentColor.copy(alpha = 0.16f * ledIntensity)
                )
                .border(
                    width = if (isPlaying) 2.dp else 1.5.dp,
                    color = accentColor.copy(alpha = ledIntensity),
                    shape = RoundedCornerShape(cornerRadius)
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (compactMode) 4.5.dp else 6.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = ledIntensity))
                    )
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = if (isPlaying) TextPrimary else accentColor.copy(alpha = ledIntensity.coerceAtLeast(0.55f)),
                        modifier = Modifier.size(if (compactMode) 14.dp else 18.dp)
                    )
                }
                Text(
                    text = "PLAY",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compactMode) 7.5.sp else 9.sp),
                    color = if (isPlaying) accentColor else TextPrimary.copy(alpha = ledIntensity.coerceAtLeast(0.45f))
                )
            }
        }
    }
}

/**
 * Hardware CUE or SYNC performance pad for the bottom dock.
 */
@Composable
fun HardwarePerformancePad(
    label: String,
    accentColor: Color,
    contentDescriptionText: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    compactMode: Boolean = false,
    subLabel: String? = null,
    isActive: Boolean = false,
    padHeight: androidx.compose.ui.unit.Dp? = null
) {
    val cornerRadius = if (compactMode) 8.dp else 10.dp
    val resolvedVisualHeight = padHeight ?: if (compactMode) 39.dp else 48.dp
    Box(
        modifier = modifier
            .height(resolvedVisualHeight.coerceAtLeast(36.dp))
            .clickable { onClick() }
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(resolvedVisualHeight)
                .clip(RoundedCornerShape(cornerRadius))
                .background(if (isActive) accentColor.copy(alpha = 0.24f) else ElevatedControl)
                .border(
                    width = if (isActive) 1.6.dp else 1.2.dp,
                    color = if (isActive) accentColor else accentColor.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(cornerRadius)
                )
                .padding(horizontal = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(if (compactMode) 12.dp else 18.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accentColor)
                )
                Spacer(modifier = Modifier.height(if (subLabel != null) 1.dp else if (compactMode) 2.dp else 4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = when {
                            subLabel != null && compactMode -> 8.sp
                            compactMode -> 9.sp
                            else -> 11.sp
                        },
                        lineHeight = 10.sp
                    ),
                    color = TextPrimary,
                    maxLines = 1
                )
                if (subLabel != null) {
                    Text(
                        text = subLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (compactMode) 7.sp else 8.5.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Compact horizontal precision slider for Tempo, Pitch, and Channel Volume in the horizontal EQ bar.
 */
@Composable
fun HorizontalMicroSlider(
    label: String,
    valueText: String,
    normalizedValue: Float,
    accentColor: Color,
    hasCenterDetent: Boolean,
    onNormalizedChange: (Float) -> Unit,
    onReset: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val currentNorm by rememberUpdatedState(normalizedValue)
    val currentHasCenterDetent by rememberUpdatedState(hasCenterDetent)
    val currentOnNormalizedChange by rememberUpdatedState(onNormalizedChange)
    val currentOnReset by rememberUpdatedState(onReset)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = TextSecondary
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = accentColor
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .testTag(testTag)
                .semantics { contentDescription = "$label $valueText" }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { currentOnReset() })
                }
                .pointerInput(Unit) {
                    var dragNorm = currentNorm
                    detectHorizontalDragGestures(
                        onDragStart = { dragNorm = currentNorm },
                        onHorizontalDrag = { _, dragAmount ->
                            val usableW = (size.width - 20f).coerceAtLeast(30f)
                            dragNorm = (dragNorm + dragAmount / usableW).coerceIn(0f, 1f)
                            val snapped = if (currentHasCenterDetent && abs(dragNorm - 0.5f) < 0.03f) {
                                0.5f
                            } else dragNorm
                            currentOnNormalizedChange(snapped)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val capW = 14.dp.toPx()
                val capH = 16.dp.toPx()
                val padH = capW / 2f + 2.dp.toPx()
                val travel = (size.width - padH * 2f).coerceAtLeast(10f)
                val trackH = 4.dp.toPx()

                // Slot
                drawRoundRect(
                    color = StudioChassis,
                    topLeft = Offset(padH, center.y - trackH / 2f),
                    size = Size(travel, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )

                if (hasCenterDetent) {
                    drawLine(
                        color = HairlineBorder,
                        start = Offset(padH + travel * 0.5f, center.y - 6.dp.toPx()),
                        end = Offset(padH + travel * 0.5f, center.y + 6.dp.toPx()),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }

                val thumbX = padH + normalizedValue.coerceIn(0f, 1f) * travel
                if (hasCenterDetent) {
                    val midX = padH + travel * 0.5f
                    drawRect(
                        color = accentColor.copy(alpha = 0.85f),
                        topLeft = Offset(minOf(thumbX, midX), center.y - trackH / 2f),
                        size = Size(abs(thumbX - midX), trackH)
                    )
                } else {
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.85f),
                        topLeft = Offset(padH, center.y - trackH / 2f),
                        size = Size((thumbX - padH).coerceAtLeast(0f), trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                    )
                }

                val capLeft = thumbX - capW / 2f
                val capTop = center.y - capH / 2f
                drawRoundRect(
                    color = Color(0xFF2D364A),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}

/**
 * 60 FPS Live Dual Scrolling Waveform Scope positioned at the top of the console.
 * Top half: Deck A (Cyan). Bottom half: Deck B (Magenta).
 * Supports tapping/scrubbing horizontally to seek either deck.
 */
@Composable
fun DualWaveformHeaderScope(
    onSeekDeck: (DeckId, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { nanos ->
                frameNanos = nanos
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color(0xFF0A0D14),
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineBorder)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("top_waveform_scope")
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val targetDeck = if (offset.y < size.height * 0.5f) DeckId.A else DeckId.B
                            val deck = DjAudioEngine.deck(targetDeck)
                            val meta = deck.metadata ?: return@detectTapGestures
                            val durMs = meta.durationMs.coerceAtLeast(1L)
                            val curProg = ((deck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / durMs.toDouble())
                                .toFloat()
                                .coerceIn(0f, 1f)
                            val rel = ((offset.x / size.width) - 0.5f) * 0.35f
                            onSeekDeck(targetDeck, (curProg + rel).coerceIn(0f, 1f))
                        }
                    }
            ) {
                // Read frameNanos inside draw scope for smooth 60fps invalidation
                @Suppress("UNUSED_EXPRESSION")
                frameNanos

                val midY = size.height * 0.5f
                val padX = 8.dp.toPx()
                val scopeW = (size.width - padX * 2f).coerceAtLeast(20f)
                val maxBarH = (size.height * 0.44f).coerceAtLeast(4f)

                // Center divider line between the two waveforms
                drawLine(
                    color = HairlineBorder,
                    start = Offset(padX, midY),
                    end = Offset(padX + scopeW, midY),
                    strokeWidth = 1.dp.toPx()
                )

                drawDeckWaveform(
                    deck = DjAudioEngine.deckA,
                    startX = padX,
                    baseY = midY - 1.dp.toPx(),
                    scopeW = scopeW,
                    maxBarH = maxBarH,
                    upward = true,
                    color = DeckACyan
                )
                drawDeckWaveform(
                    deck = DjAudioEngine.deckB,
                    startX = padX,
                    baseY = midY + 1.dp.toPx(),
                    scopeW = scopeW,
                    maxBarH = maxBarH,
                    upward = false,
                    color = DeckBMagenta
                )

                // Central white playhead line
                val playheadX = padX + scopeW * 0.5f
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = Offset(playheadX, 2.dp.toPx()),
                    end = Offset(playheadX, size.height - 2.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp, top = 2.dp, bottom = 2.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "A",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                    color = DeckACyan.copy(alpha = 0.85f)
                )
                Text(
                    text = "B",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                    color = DeckBMagenta.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * 60 FPS Live Scrolling Waveform for a single audio channel (CH 1 / CH 2).
 * Supports tap-to-seek within the visible window.
 */
@Composable
fun SingleDeckWaveformScope(
    deckId: DeckId,
    accentColor: Color,
    onSeekDeck: (DeckId, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { nanos ->
                frameNanos = nanos
            }
        }
    }

    val tag = if (deckId == DeckId.A) "channel_waveform_a" else "channel_waveform_b"
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF0A0D14))
            .border(1.dp, HairlineBorder.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag(tag)
                .pointerInput(deckId) {
                    detectTapGestures { offset ->
                        val deck = DjAudioEngine.deck(deckId)
                        val meta = deck.metadata ?: return@detectTapGestures
                        val durMs = meta.durationMs.coerceAtLeast(1L)
                        val curProg = ((deck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / durMs.toDouble())
                            .toFloat()
                            .coerceIn(0f, 1f)
                        val rel = ((offset.x / size.width) - 0.5f) * 0.35f
                        onSeekDeck(deckId, (curProg + rel).coerceIn(0f, 1f))
                    }
                }
        ) {
            @Suppress("UNUSED_EXPRESSION")
            frameNanos

            val midY = size.height * 0.5f
            val padX = 4.dp.toPx()
            val scopeW = (size.width - padX * 2f).coerceAtLeast(16f)
            val maxBarH = (size.height * 0.43f).coerceAtLeast(3f)

            drawLine(
                color = HairlineBorder.copy(alpha = 0.55f),
                start = Offset(padX, midY),
                end = Offset(padX + scopeW, midY),
                strokeWidth = 1.dp.toPx()
            )

            val deck = DjAudioEngine.deck(deckId)
            val meta = deck.metadata
            val waveform = meta?.waveform
            if (meta != null && waveform != null && waveform.isNotEmpty()) {
                val durMs = meta.durationMs.coerceAtLeast(1L)
                val progress = ((deck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / durMs.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f)

                val visibleBins = 68
                val stepW = scopeW / visibleBins
                val barW = (stepW - 1.2.dp.toPx()).coerceAtLeast(1.2f)
                val centerBinFloat = progress * (waveform.size - 1)

                for (i in 0 until visibleBins) {
                    val offsetBins = i - visibleBins / 2
                    val sampleIdx = (centerBinFloat + offsetBins * 0.6f).toInt()
                    val amp = if (sampleIdx in waveform.indices) waveform[sampleIdx] else 0.05f
                    val barH = (amp * maxBarH).coerceAtLeast(2.dp.toPx())
                    val alpha = if (offsetBins < 0) 0.35f else 0.92f
                    val bx = padX + i * stepW
                    drawRoundRect(
                        color = accentColor.copy(alpha = alpha),
                        topLeft = Offset(bx, midY - barH),
                        size = Size(barW, barH * 2f),
                        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                    )
                }
            }

            // Central playhead cursor
            val playheadX = padX + scopeW * 0.5f
            drawLine(
                color = Color.White.copy(alpha = 0.9f),
                start = Offset(playheadX, 2.dp.toPx()),
                end = Offset(playheadX, size.height - 2.dp.toPx()),
                strokeWidth = 1.6.dp.toPx()
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDeckWaveform(
    deck: DeckAudioPlayer,
    startX: Float,
    baseY: Float,
    scopeW: Float,
    maxBarH: Float,
    upward: Boolean,
    color: Color
) {
    val meta = deck.metadata ?: return
    val waveform = meta.waveform
    if (waveform.isEmpty()) return

    val durMs = meta.durationMs.coerceAtLeast(1L)
    val progress = ((deck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / durMs.toDouble())
        .toFloat()
        .coerceIn(0f, 1f)

    val visibleBins = 96
    val stepW = scopeW / visibleBins
    val barW = (stepW - 1.5.dp.toPx()).coerceAtLeast(1.5f)
    val centerBinFloat = progress * (waveform.size - 1)

    for (i in 0 until visibleBins) {
        val offsetBins = i - visibleBins / 2
        val sampleIdx = (centerBinFloat + offsetBins * 0.55f).toInt()
        val amp = if (sampleIdx in waveform.indices) waveform[sampleIdx] else 0.04f
        val barH = (amp * maxBarH).coerceAtLeast(2.dp.toPx())
        val alpha = if (offsetBins < 0) 0.35f else 0.92f
        val bx = startX + i * stepW
        val topY = if (upward) baseY - barH else baseY

        drawRoundRect(
            color = color.copy(alpha = alpha),
            topLeft = Offset(bx, topY),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
        )
    }
}

/**
 * Segmented Hardware LED VU Meter bar (Green -> Amber -> Red).
 */
@Composable
fun StereoLedVuMeter(
    leftLevel: Float,
    rightLevel: Float,
    modifier: Modifier = Modifier,
    segments: Int = 12
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(StudioChassis)
            .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SingleLedStrip(level = leftLevel, segments = segments, modifier = Modifier.weight(1f).fillMaxHeight())
        SingleLedStrip(level = rightLevel, segments = segments, modifier = Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun SingleLedStrip(
    level: Float,
    segments: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val gap = 2.dp.toPx()
        val segH = ((size.height - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        val activeCount = (level.coerceIn(0f, 1f) * segments).roundToInt()

        for (i in 0 until segments) {
            val fromBottom = segments - 1 - i
            val isLit = fromBottom < activeCount
            val baseColor = when {
                fromBottom >= segments - 2 -> VuRed
                fromBottom >= segments - 4 -> VuAmber
                else -> VuGreen
            }
            val color = if (isLit) baseColor else baseColor.copy(alpha = 0.14f)
            val y = i * (segH + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, y),
                size = Size(size.width, segH),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
            )
        }
    }
}

/**
 * Track Crate / Loader bottom sheet: allows picking a local device audio file via SAF
 * or loading one of the 4 built-in studio loops.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackCrateSheet(
    targetDeck: DeckId,
    presets: List<BuiltInTrackPreset>,
    browserState: FolderBrowserSnapshot,
    permissionDeniedOnce: Boolean,
    onNavigateFolder: (String) -> Unit,
    onNavigateUp: () -> Boolean,
    onRefreshFolders: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickDeviceFile: () -> Unit,
    onLinkExternalFolder: () -> Unit,
    onSelectAudioFile: (DeviceAudioFile) -> Unit,
    onSelectPreset: (BuiltInTrackPreset) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentColor = if (targetDeck == DeckId.A) DeckACyan else DeckBMagenta
    var showPresetsTab by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeckSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = "${stringResource(R.string.crate_title)} • ${
                            if (targetDeck == DeckId.A) stringResource(R.string.deck_a_label)
                            else stringResource(R.string.deck_b_label)
                        }",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Mode switcher: Device Folders & MP3 vs Built-In Studio Rhythms
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MixerPanel)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("crate_tab_folders")
                        .clickable { showPresetsTab = false },
                    color = if (!showPresetsTab) accentColor.copy(alpha = 0.22f) else Color.Transparent,
                    shape = RoundedCornerShape(8.dp),
                    border = if (!showPresetsTab) {
                        androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.7f))
                    } else null
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.crate_tab_folders),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (!showPresetsTab) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (!showPresetsTab) TextPrimary else TextSecondary
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("crate_tab_presets")
                        .clickable { showPresetsTab = true },
                    color = if (showPresetsTab) accentColor.copy(alpha = 0.22f) else Color.Transparent,
                    shape = RoundedCornerShape(8.dp),
                    border = if (showPresetsTab) {
                        androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.7f))
                    } else null
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.crate_tab_presets),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (showPresetsTab) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (showPresetsTab) TextPrimary else TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!showPresetsTab) {
                DeviceFolderBrowserPanel(
                    targetDeck = targetDeck,
                    accentColor = accentColor,
                    browserState = browserState,
                    permissionDeniedOnce = permissionDeniedOnce,
                    onNavigateFolder = onNavigateFolder,
                    onNavigateUp = onNavigateUp,
                    onRefresh = onRefreshFolders,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onPickSystemFile = onPickDeviceFile,
                    onLinkExternalFolder = onLinkExternalFolder,
                    onSelectAudioFile = onSelectAudioFile
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(presets, key = { it.id }) { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("preset_${preset.id}")
                                .clickable { onSelectPreset(preset) },
                            color = MixerPanel,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, HairlineBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AudioFile,
                                    contentDescription = null,
                                    tint = accentColor
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = preset.artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(ElevatedControl)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "${preset.bpm.roundToInt()} BPM",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Top horizontal bar titled "DJ Mixer" configured as an interactive Master Gain / Booster control
 * with unity (0 dB) detent and anti-saturation peak limiter readout.
 */
@Composable
fun MasterBoosterTopBar(
    masterGain: Float,
    isLimiterEngaged: Boolean,
    vuLeft: Float,
    vuRight: Float,
    onGainChange: (Float) -> Unit,
    onResetUnity: () -> Unit,
    modifier: Modifier = Modifier,
    compactColumnMode: Boolean = false
) {
    val maxBoost = DjAudioEngine.MAX_MASTER_BOOST
    val currentGain by rememberUpdatedState(masterGain)
    val currentOnGainChange by rememberUpdatedState(onGainChange)
    val currentOnResetUnity by rememberUpdatedState(onResetUnity)
    val norm = (masterGain / maxBoost).coerceIn(0f, 1f)
    val unityNorm = 1.0f / maxBoost
    val gainPct = (masterGain * 100f).roundToInt()
    val gainDbText = when {
        masterGain <= 0.01f -> "-∞ dB"
        else -> {
            val db = 20.0 * log10(masterGain.toDouble())
            String.format(java.util.Locale.US, "%+.1f dB", db)
        }
    }
    val cdBooster = stringResource(R.string.cd_master_booster)

    val boosterSliderBox: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(
            modifier = boxModifier
                .testTag("master_booster_slider")
                .semantics { contentDescription = "$cdBooster $gainPct% $gainDbText" }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { currentOnResetUnity() },
                        onTap = { offset ->
                            val padPx = 10.dp.toPx()
                            val usableW = (size.width - padPx * 2f).coerceAtLeast(24f)
                            val nextNorm = ((offset.x - padPx) / usableW).coerceIn(0f, 1f)
                            val raw = nextNorm * maxBoost
                            val snapped = if (abs(raw - 1.0f) < 0.08f) 1.0f else raw
                            currentOnGainChange(snapped)
                        }
                    )
                }
                .pointerInput(Unit) {
                    var dragNorm = (currentGain / maxBoost).coerceIn(0f, 1f)
                    detectHorizontalDragGestures(
                        onDragStart = {
                            dragNorm = (currentGain / maxBoost).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            val padPx = 10.dp.toPx()
                            val usableW = (size.width - padPx * 2f).coerceAtLeast(24f)
                            dragNorm = (dragNorm + dragAmount / usableW).coerceIn(0f, 1f)
                            val raw = dragNorm * maxBoost
                            val snapped = if (abs(raw - 1.0f) < 0.08f) 1.0f else raw
                            currentOnGainChange(snapped)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val capW = if (compactColumnMode) 15.dp.toPx() else 24.dp.toPx()
                val capH = if (compactColumnMode) 13.dp.toPx() else 22.dp.toPx()
                val padH = capW / 2f + 2.dp.toPx()
                val travel = (size.width - padH * 2f).coerceAtLeast(20f)
                val trackH = if (compactColumnMode) 4.dp.toPx() else 6.dp.toPx()

                // Background track
                drawRoundRect(
                    color = Color(0xFF151A26),
                    topLeft = Offset(padH, center.y - trackH / 2f),
                    size = Size(travel, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )

                // Unity 0 dB notch tick
                val unityX = padH + unityNorm * travel
                drawLine(
                    color = TextSecondary.copy(alpha = 0.7f),
                    start = Offset(unityX, center.y - (if (compactColumnMode) 7.dp.toPx() else 10.dp.toPx())),
                    end = Offset(unityX, center.y + (if (compactColumnMode) 7.dp.toPx() else 10.dp.toPx())),
                    strokeWidth = 1.4.dp.toPx()
                )

                // Active boost fill
                val thumbX = padH + norm * travel
                val fillBrush = Brush.horizontalGradient(
                    colors = listOf(DeckACyan, VuGreen, VuAmber),
                    startX = padH,
                    endX = padH + travel
                )
                drawRoundRect(
                    brush = fillBrush,
                    topLeft = Offset(padH, center.y - trackH / 2f),
                    size = Size((thumbX - padH).coerceAtLeast(0f), trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )

                // Hardware fader cap
                val capLeft = thumbX - capW / 2f
                val capTop = center.y - capH / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF3E4A63), Color(0xFF1E2434), Color(0xFF2D364A)),
                        startY = capTop,
                        endY = capTop + capH
                    ),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                drawRoundRect(
                    color = if (masterGain > 1.02f) VuGreen else DeckACyan,
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawLine(
                    color = TextPrimary,
                    start = Offset(thumbX, capTop + 3.dp.toPx()),
                    end = Offset(thumbX, capTop + capH - 3.dp.toPx()),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = StudioChassis,
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (masterGain > 1.02f) VuGreen.copy(alpha = 0.65f) else HairlineBorder
        )
    ) {
        if (compactColumnMode) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.46f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = DeckACyan,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 9.5.sp, lineHeight = 11.sp),
                            color = TextPrimary,
                            maxLines = 1
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "$gainPct% ($gainDbText)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 10.sp),
                            color = if (masterGain > 1.02f) VuGreen else TextPrimary,
                            maxLines = 1
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    if (isLimiterEngaged) VuAmber.copy(alpha = 0.24f)
                                    else VuGreen.copy(alpha = 0.14f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isLimiterEngaged) VuAmber else VuGreen.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(3.dp)
                                )
                                .padding(horizontal = 3.dp, vertical = 0.5.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.label_anti_clip),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 6.5.sp, lineHeight = 8.sp),
                                color = if (isLimiterEngaged) VuAmber else VuGreen,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.54f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.label_booster),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp, lineHeight = 9.sp),
                        color = if (masterGain > 1.02f) VuGreen else TextSecondary,
                        maxLines = 1
                    )
                    boosterSliderBox(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    StereoLedVuMeter(
                        leftLevel = vuLeft,
                        rightLevel = vuRight,
                        segments = 5,
                        modifier = Modifier
                            .width(10.dp)
                            .fillMaxHeight()
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = DeckACyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                        color = TextPrimary
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeckSurface)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.label_booster),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (masterGain > 1.02f) VuGreen else TextSecondary
                    )

                    boosterSliderBox(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$gainPct% ($gainDbText)",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            color = if (masterGain > 1.02f) VuGreen else TextPrimary
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isLimiterEngaged) VuAmber.copy(alpha = 0.24f)
                                    else VuGreen.copy(alpha = 0.14f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isLimiterEngaged) VuAmber else VuGreen.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.label_anti_clip),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = if (isLimiterEngaged) VuAmber else VuGreen
                            )
                        }
                    }
                }

                StereoLedVuMeter(
                    leftLevel = vuLeft,
                    rightLevel = vuRight,
                    segments = 7,
                    modifier = Modifier
                        .width(20.dp)
                        .fillMaxHeight()
                )
            }
        }
    }
}

/**
 * Compact dual-deck waveform & beat-phase sync monitor that temporarily replaces the
 * DJ Mixer bar when an MP3 track is imported, keeping exact slot dimensions intact.
 */
@Composable
fun SyncWaveformMonitorTopBar(
    deckA: DeckUiState,
    deckB: DeckUiState,
    modifier: Modifier = Modifier
) {
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { nanos ->
                frameNanos = nanos
            }
        }
    }

    val cdSyncMonitor = stringResource(R.string.cd_mp3_sync_waveform)
    val bothLoaded = deckA.track != null && deckB.track != null
    val playerA = DjAudioEngine.deckA
    val playerB = DjAudioEngine.deckB

    fun beatPhaseFrac(player: DeckAudioPlayer): Double {
        val bf = player.beatFrames().coerceAtLeast(1.0)
        val bp = (player.framePos - player.anchorFramePos()) / bf
        val m = bp % 1.0
        return if (m < 0.0) m + 1.0 else m
    }

    val phaseError = if (bothLoaded) {
        val raw = abs(beatPhaseFrac(playerA) - beatPhaseFrac(playerB))
        kotlin.math.min(raw, 1.0 - raw)
    } else 1.0
    val bpmMatch = bothLoaded && abs(playerA.effectiveBpm() - playerB.effectiveBpm()) < 0.6f
    val isPhaseLocked = bothLoaded && bpmMatch && phaseError < 0.055
    val isPhaseClose = bothLoaded && phaseError < 0.14
    val needleColor = when {
        isPhaseLocked -> VuGreen
        isPhaseClose -> VuAmber
        else -> Color.White
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mp3_sync_waveform_bar")
            .semantics { contentDescription = cdSyncMonitor },
        color = Color(0xFF0A0D14),
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (isPhaseLocked) VuGreen.copy(alpha = 0.78f) else DeckACyan.copy(alpha = 0.55f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION")
                frameNanos

                val padX = 4.dp.toPx()
                val scopeW = (size.width - padX * 2f).coerceAtLeast(24f)
                val midY = size.height * 0.5f
                val topCenterY = size.height * 0.25f
                val botCenterY = size.height * 0.75f
                val halfMaxBarH = (size.height * 0.21f).coerceAtLeast(3f)

                // Horizontal deck separator
                drawLine(
                    color = HairlineBorder.copy(alpha = 0.7f),
                    start = Offset(padX, midY),
                    end = Offset(padX + scopeW, midY),
                    strokeWidth = 0.8.dp.toPx()
                )

                fun drawDeckLane(
                    player: DeckAudioPlayer,
                    accent: Color,
                    laneCenterY: Float,
                    laneTopY: Float,
                    laneBotY: Float
                ) {
                    val meta = player.metadata ?: return
                    val wf = if (meta.detailedWaveform.isNotEmpty()) meta.detailedWaveform else meta.waveform
                    if (wf.isEmpty()) return

                    val durMs = meta.durationMs.coerceAtLeast(1L).toDouble()
                    val curTimeMs = (player.framePos / DeckAudioPlayer.SAMPLE_RATE) * 1000.0
                    val beatMs = 60_000.0 / meta.baseBpm.coerceIn(50f, 220f).toDouble()
                    val barMs = beatMs * 4.0
                    val windowMs = beatMs * 8.0 // 2 full 4-beat bars centered at cursor
                    val startTimeMs = curTimeMs - windowMs * 0.5
                    val endTimeMs = curTimeMs + windowMs * 0.5
                    val offsetMs = if (meta.isBeatGridAnalyzed) {
                        (meta.anchorFrame.toDouble() / DeckAudioPlayer.SAMPLE_RATE.toDouble()) * 1000.0
                    } else {
                        meta.firstBeatOffsetMs.toDouble()
                    }

                    // Beat ticks for phase alignment monitoring
                    val firstBeatIdx = ceil((startTimeMs - offsetMs) / beatMs).toInt()
                    val lastBeatIdx = floor((endTimeMs - offsetMs) / beatMs).toInt()
                    for (bIdx in firstBeatIdx..lastBeatIdx) {
                        val bTimeMs = offsetMs + bIdx * beatMs
                        if (!meta.isBuiltIn && (bTimeMs < 0.0 || bTimeMs > durMs)) continue
                        val xNorm = ((bTimeMs - startTimeMs) / windowMs).toFloat()
                        val bx = padX + xNorm * scopeW
                        val isDownbeat = ((bIdx % 4) + 4) % 4 == 0
                        val isUpcoming = bTimeMs >= curTimeMs
                        drawLine(
                            color = if (isDownbeat) {
                                Color.White.copy(alpha = if (isUpcoming) 0.92f else 0.45f)
                            } else {
                                accent.copy(alpha = if (isUpcoming) 0.42f else 0.18f)
                            },
                            start = Offset(bx, laneTopY),
                            end = Offset(bx, laneBotY),
                            strokeWidth = if (isDownbeat) 1.5.dp.toPx() else 0.8.dp.toPx()
                        )
                    }

                    // Symmetrical compact waveform bars
                    val visibleBars = 72
                    val stepW = scopeW / visibleBars
                    val barW = (stepW - 0.8.dp.toPx()).coerceAtLeast(1.2f)
                    for (i in 0 until visibleBars) {
                        val fracX = (i + 0.5f) / visibleBars.toFloat()
                        val tMs = startTimeMs + fracX * windowMs
                        val wrappedMs = when {
                            meta.isBuiltIn -> ((tMs % durMs) + durMs) % durMs
                            tMs < 0.0 || tMs > durMs -> -1.0
                            else -> tMs
                        }
                        val amp = if (wrappedMs >= 0.0) {
                            val binPos = (wrappedMs / durMs) * (wf.size - 1)
                            val idx0 = binPos.toInt().coerceIn(0, wf.lastIndex)
                            val idx1 = (idx0 + 1).coerceAtMost(wf.lastIndex)
                            val f = (binPos - idx0).toFloat().coerceIn(0f, 1f)
                            wf[idx0] + (wf[idx1] - wf[idx0]) * f
                        } else {
                            0.02f
                        }

                        val relToBar = ((((tMs - offsetMs) % barMs) + barMs) % barMs)
                        val distToDownbeat = kotlin.math.min(relToBar, barMs - relToBar)
                        val downbeatBoost = if (wrappedMs >= 0.0 && distToDownbeat < beatMs * 0.16) {
                            (1.0 - distToDownbeat / (beatMs * 0.16)).toFloat().coerceIn(0f, 1f)
                        } else 0f

                        val barH = ((amp * 0.82f + downbeatBoost * 0.28f).coerceIn(0.05f, 1f) * halfMaxBarH)
                            .coerceAtLeast(1.dp.toPx())
                        val isUpcoming = tMs >= curTimeMs
                        val col = if (downbeatBoost > 0.15f) {
                            lerp(accent, Color.White, 0.55f * downbeatBoost)
                        } else {
                            accent
                        }
                        drawRoundRect(
                            color = col.copy(alpha = if (isUpcoming) 0.90f else 0.36f),
                            topLeft = Offset(padX + i * stepW, laneCenterY - barH),
                            size = Size(barW, barH * 2f),
                            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                        )
                    }
                }

                drawDeckLane(
                    player = playerA,
                    accent = DeckACyan,
                    laneCenterY = topCenterY,
                    laneTopY = 1.dp.toPx(),
                    laneBotY = midY - 1.dp.toPx()
                )
                drawDeckLane(
                    player = playerB,
                    accent = DeckBMagenta,
                    laneCenterY = botCenterY,
                    laneTopY = midY + 1.dp.toPx(),
                    laneBotY = size.height - 1.dp.toPx()
                )

                // Shared vertical beat-sync alignment line
                val centerX = size.width * 0.5f
                drawLine(
                    color = needleColor.copy(alpha = 0.96f),
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }

            // Compact channel badges on left and sync lock badge on right
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "A",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold),
                    color = DeckACyan
                )
                Text(
                    text = "B",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold),
                    color = DeckBMagenta
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 4.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xAA0A0D14))
                    .border(
                        width = 0.8.dp,
                        color = if (isPhaseLocked) VuGreen else if (isPhaseClose) VuAmber else DeckACyan.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(3.dp)
                    )
                    .padding(horizontal = 3.dp, vertical = 0.5.dp)
            ) {
                Text(
                    text = if (isPhaseLocked) "SYNC" else "MP3",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 6.5.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold),
                    color = if (isPhaseLocked) VuGreen else if (isPhaseClose) VuAmber else DeckACyan,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Full, wide, independent waveform channel with symmetrical bars and a fixed center marker line.
 * - Tap: Play / Pause
 * - Horizontal drag: Scrub / Seek smoothly across the track
 * - Long press: Load audio file / select built-in track
 */
@Composable
fun FullIndependentWaveformChannel(
    deckId: DeckId,
    isPlaying: Boolean,
    accentColor: Color,
    contentDescriptionText: String,
    onTogglePlay: (DeckId) -> Unit,
    onSeekDeck: (DeckId, Float) -> Unit,
    onLongPressLoad: (DeckId) -> Unit,
    modifier: Modifier = Modifier
) {
    var frameNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { nanos ->
                frameNanos = nanos
            }
        }
    }

    val tag = if (deckId == DeckId.A) "waveform_channel_a" else "waveform_channel_b"
    val currentOnTogglePlay by rememberUpdatedState(onTogglePlay)
    val currentOnSeekDeck by rememberUpdatedState(onSeekDeck)
    val currentOnLongPressLoad by rememberUpdatedState(onLongPressLoad)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color(0xFF0A0D14),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = if (isPlaying) 1.5.dp else 1.dp,
            color = if (isPlaying) accentColor.copy(alpha = 0.7f) else HairlineBorder
        )
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag(tag)
                .semantics { contentDescription = contentDescriptionText }
                .pointerInput(deckId) {
                    detectTapGestures(
                        onTap = { currentOnTogglePlay(deckId) },
                        onLongPress = { currentOnLongPressLoad(deckId) }
                    )
                }
                .pointerInput(deckId) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        val deck = DjAudioEngine.deck(deckId)
                        val meta = deck.metadata ?: return@detectHorizontalDragGestures
                        val durMs = meta.durationMs.coerceAtLeast(1L).toDouble()
                        val beatMs = 60_000.0 / meta.baseBpm.coerceIn(50f, 220f).toDouble()
                        val windowMs = beatMs * 16.0 // 4 bars visible across channel width
                        val curProg = ((deck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / durMs)
                            .toFloat()
                            .coerceIn(0f, 1f)
                        val deltaProg = (-(dragAmount / size.width.coerceAtLeast(1)) * (windowMs / durMs)).toFloat()
                        currentOnSeekDeck(deckId, (curProg + deltaProg).coerceIn(0f, 1f))
                    }
                }
        ) {
            @Suppress("UNUSED_EXPRESSION")
            frameNanos

            val midY = size.height * 0.5f
            val padX = 10.dp.toPx()
            val scopeW = (size.width - padX * 2f).coerceAtLeast(24f)
            val maxBarH = (size.height * 0.46f).coerceAtLeast(8f)

            // Subtle horizontal center baseline
            drawLine(
                color = HairlineBorder.copy(alpha = 0.6f),
                start = Offset(padX, midY),
                end = Offset(padX + scopeW, midY),
                strokeWidth = 1.dp.toPx()
            )

            val deck = DjAudioEngine.deck(deckId)
            val meta = deck.metadata
            val waveform = if (meta != null && meta.detailedWaveform.isNotEmpty()) {
                meta.detailedWaveform
            } else {
                meta?.waveform
            }

            if (meta != null && waveform != null && waveform.isNotEmpty()) {
                val durMs = meta.durationMs.coerceAtLeast(1L).toDouble()
                val curTimeMs = (deck.framePos / DeckAudioPlayer.SAMPLE_RATE) * 1000.0
                val beatMs = 60_000.0 / meta.baseBpm.coerceIn(50f, 220f).toDouble()
                val barMs = beatMs * 4.0
                val windowMs = barMs * 4.0 // 4 full bars visible across the wide channel
                val startTimeMs = curTimeMs - windowMs * 0.5
                val endTimeMs = curTimeMs + windowMs * 0.5
                val offsetMs = if (meta.isBeatGridAnalyzed) {
                    (meta.anchorFrame.toDouble() / DeckAudioPlayer.SAMPLE_RATE.toDouble()) * 1000.0
                } else {
                    meta.firstBeatOffsetMs.toDouble()
                }

                // 1. Dynamic scrolling beatgrid markers (intense downbeat on 1st beat of each bar)
                val firstBeatIdx = ceil((startTimeMs - offsetMs) / beatMs).toInt()
                val lastBeatIdx = floor((endTimeMs - offsetMs) / beatMs).toInt()
                for (bIdx in firstBeatIdx..lastBeatIdx) {
                    val bTimeMs = offsetMs + bIdx * beatMs
                    if (!meta.isBuiltIn && (bTimeMs < 0.0 || bTimeMs > durMs)) continue
                    val xNorm = ((bTimeMs - startTimeMs) / windowMs).toFloat()
                    val bx = padX + xNorm * scopeW
                    val isDownbeat = ((bIdx % 4) + 4) % 4 == 0
                    val isUpcoming = bTimeMs >= curTimeMs

                    if (isDownbeat) {
                        // Strong luminous rhythmic column highlight for beat 1 of each bar (compás)
                        val bloomAlpha = if (isUpcoming) 0.32f else 0.14f
                        drawRect(
                            color = accentColor.copy(alpha = bloomAlpha),
                            topLeft = Offset(bx - 7.dp.toPx(), 0f),
                            size = Size(14.dp.toPx(), size.height)
                        )
                        // Sharp downbeat bar line
                        drawLine(
                            color = lerp(accentColor, Color.White, 0.70f).copy(
                                alpha = if (isUpcoming) 0.96f else 0.52f
                            ),
                            start = Offset(bx, 0f),
                            end = Offset(bx, size.height),
                            strokeWidth = 2.6.dp.toPx()
                        )
                        // Top & bottom downbeat anchor caps
                        val capH = 5.dp.toPx()
                        val capW = 8.dp.toPx()
                        drawRect(
                            color = Color.White.copy(alpha = if (isUpcoming) 0.98f else 0.55f),
                            topLeft = Offset(bx - capW * 0.5f, 0f),
                            size = Size(capW, capH)
                        )
                        drawRect(
                            color = Color.White.copy(alpha = if (isUpcoming) 0.98f else 0.55f),
                            topLeft = Offset(bx - capW * 0.5f, size.height - capH),
                            size = Size(capW, capH)
                        )
                    } else {
                        // Fainter beat markers for the 3 remaining beats (2, 3, 4) of each bar
                        val beatLineAlpha = if (isUpcoming) 0.32f else 0.14f
                        val tickAlpha = if (isUpcoming) 0.55f else 0.24f
                        drawLine(
                            color = accentColor.copy(alpha = beatLineAlpha),
                            start = Offset(bx, 3.dp.toPx()),
                            end = Offset(bx, size.height - 3.dp.toPx()),
                            strokeWidth = 1.2.dp.toPx()
                        )
                        val subCapH = 3.dp.toPx()
                        val subCapW = 3.5.dp.toPx()
                        drawRect(
                            color = accentColor.copy(alpha = tickAlpha),
                            topLeft = Offset(bx - subCapW * 0.5f, 0f),
                            size = Size(subCapW, subCapH)
                        )
                        drawRect(
                            color = accentColor.copy(alpha = tickAlpha),
                            topLeft = Offset(bx - subCapW * 0.5f, size.height - subCapH),
                            size = Size(subCapW, subCapH)
                        )
                    }
                }

                // 2. High-density complete symmetrical waveform with intense beat-1 & fainter beats 2-4 marking
                val visibleBars = 156
                val stepW = scopeW / visibleBars
                val barW = (stepW - 1.2.dp.toPx()).coerceAtLeast(1.8f)

                for (i in 0 until visibleBars) {
                    val fracX = (i + 0.5f) / visibleBars.toFloat()
                    val tMs = startTimeMs + fracX * windowMs

                    val wrappedTimeMs = when {
                        meta.isBuiltIn -> ((tMs % durMs) + durMs) % durMs
                        tMs < 0.0 || tMs > durMs -> -1.0
                        else -> tMs
                    }

                    val amp = if (wrappedTimeMs >= 0.0) {
                        val binPos = (wrappedTimeMs / durMs) * (waveform.size - 1)
                        val idx0 = binPos.toInt().coerceIn(0, waveform.lastIndex)
                        val idx1 = (idx0 + 1).coerceAtMost(waveform.lastIndex)
                        val f = (binPos - idx0).toFloat().coerceIn(0f, 1f)
                        waveform[idx0] + (waveform[idx1] - waveform[idx0]) * f
                    } else {
                        0.02f
                    }

                    // Proximity to beat 1 of the bar (strong downbeat transient)
                    val relToBar = ((((tMs - offsetMs) % barMs) + barMs) % barMs)
                    val distToDownbeatMs = kotlin.math.min(relToBar, barMs - relToBar)
                    val downbeatHitWindowMs = beatMs * 0.17
                    val downbeatStrength = if (wrappedTimeMs >= 0.0 && distToDownbeatMs < downbeatHitWindowMs) {
                        (1.0 - (distToDownbeatMs / downbeatHitWindowMs)).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }

                    // Proximity to beats 2, 3, 4 (fainter rhythmic accent)
                    val relToBeat = ((((tMs - offsetMs) % beatMs) + beatMs) % beatMs)
                    val distToBeatMs = kotlin.math.min(relToBeat, beatMs - relToBeat)
                    val subBeatWindowMs = beatMs * 0.12
                    val subBeatStrength = if (
                        wrappedTimeMs >= 0.0 &&
                        downbeatStrength == 0f &&
                        distToBeatMs < subBeatWindowMs
                    ) {
                        (1.0 - (distToBeatMs / subBeatWindowMs)).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }

                    val scaledAmp = (amp * 0.72f + downbeatStrength * 0.34f + subBeatStrength * 0.07f)
                        .coerceIn(0.02f, 1f)
                    val barH = (scaledAmp * maxBarH).coerceAtLeast(2.dp.toPx())
                    val isUpcoming = tMs >= curTimeMs
                    val baseAlpha = if (isUpcoming) 0.88f else 0.34f
                    val barColor = when {
                        downbeatStrength > 0.05f -> lerp(accentColor, Color.White, 0.72f * downbeatStrength)
                        subBeatStrength > 0.05f -> lerp(accentColor, Color.White, 0.20f * subBeatStrength)
                        else -> accentColor
                    }
                    val bx = padX + i * stepW

                    drawRoundRect(
                        color = barColor.copy(
                            alpha = (baseAlpha +
                                downbeatStrength * (if (isUpcoming) 0.12f else 0.36f) +
                                subBeatStrength * (if (isUpcoming) 0.06f else 0.14f)).coerceIn(0f, 1f)
                        ),
                        topLeft = Offset(bx, midY - barH),
                        size = Size(barW, barH * 2f),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )

                    if (downbeatStrength > 0.18f) {
                        val coreH = barH * (0.58f + 0.28f * downbeatStrength)
                        drawRoundRect(
                            color = Color.White.copy(
                                alpha = (if (isUpcoming) 0.96f else 0.50f) * downbeatStrength
                            ),
                            topLeft = Offset(bx, midY - coreH),
                            size = Size(barW, coreH * 2f),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                        )
                    }
                }
            }

            // Fixed center marker line inside each independent channel
            val centerX = size.width * 0.5f
            drawLine(
                color = Color.White.copy(alpha = 0.95f),
                start = Offset(centerX, 0f),
                end = Offset(centerX, size.height),
                strokeWidth = 2.2.dp.toPx()
            )
        }
    }
}
