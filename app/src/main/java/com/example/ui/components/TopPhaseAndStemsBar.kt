package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.DeckAudioPlayer
import com.example.audio.DjAudioEngine
import com.example.model.AiStemType
import com.example.model.DeckId
import com.example.model.DeckUiState
import com.example.model.FxTarget
import com.example.model.SamplerTarget
import com.example.model.StemIsolationMode
import com.example.ui.theme.DeckACyan
import com.example.ui.theme.DeckBMagenta
import com.example.ui.theme.ElevatedControl
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.StudioChassis
import com.example.ui.theme.SyncGold
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VuAmber
import com.example.ui.theme.VuGreen
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * Fixed single-row upper control & rhythm-visualizer header:
 * - Left wing: Larger "A+" button + Conditional Deck A slot (Vocal, Instrumental, Stems IA — or Navigable Waveform) + Wave toggle A
 * - Center: Assignable slideable Sampler button (Deck A side) + Smaller horizontally centered rhythm visualizer + single shared slideable FX button (Deck B side)
 * - Right wing: Wave toggle B + Conditional Deck B slot (Stems IA, Instrumental, Vocal — or Navigable Waveform) + Larger "B+" button
 * Never adds rows underneath or shifts waveforms/platters.
 */
@Composable
fun TopPhaseAndStemsSection(
    deckA: DeckUiState,
    deckB: DeckUiState,
    onToggleStemMode: (DeckId, StemIsolationMode) -> Unit,
    onToggleAiStemPart: (DeckId, AiStemType) -> Unit,
    onQuickPickDeckA: () -> Unit,
    onQuickPickDeckB: () -> Unit,
    isFxModeEnabled: Boolean = false,
    fxTarget: FxTarget = FxTarget.BOTH,
    onToggleFxMode: () -> Unit = {},
    onSelectFxTarget: (FxTarget) -> Unit = {},
    isSamplerModeEnabled: Boolean = false,
    samplerTarget: SamplerTarget = SamplerTarget.BOTH,
    onToggleSamplerMode: () -> Unit = {},
    onSelectSamplerTarget: (SamplerTarget) -> Unit = {},
    onToggleTopWaveform: (DeckId) -> Unit = {},
    onSeekDeck: (DeckId, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val hasActiveAnyDeckFx = deckA.fx.hasAnyActive() || deckB.fx.hasAnyActive()
    val hasActiveAnyDeckSampler = deckA.activeSamplerMask != 0 || deckB.activeSamplerMask != 0

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
    ) {
        // Smaller, strictly centered chronometer with Sampler on Deck A side and FX on Deck B side
        val compactMeterWidth = (maxWidth * 0.130f).coerceIn(82.dp, 120.dp)
        val sideModeBtnWidth = (maxWidth * 0.072f).coerceIn(54.dp, 64.dp)
        val centerGroupGap = 3.dp
        val rowGap = if (maxWidth < 680.dp) 3.dp else 4.dp

        val halfWithoutMeter = ((maxWidth - compactMeterWidth) * 0.5f).coerceAtLeast(110.dp)
        val wingWidth = (halfWithoutMeter - centerGroupGap - sideModeBtnWidth - rowGap).coerceAtLeast(100.dp)
        val leftWingWidth = wingWidth
        val rightWingWidth = wingWidth

        val wingGap = if (maxWidth < 680.dp) 2.dp else 3.dp
        val loadBtnWidth = if (maxWidth < 680.dp) 44.dp else 54.dp
        val waveToggleWidth = if (maxWidth < 680.dp) 28.dp else 32.dp
        val stemAreaWidth = (wingWidth - loadBtnWidth - waveToggleWidth - wingGap * 2f)
            .coerceAtLeast(90.dp)
        val compactSide = stemAreaWidth < 235.dp
        val tightSide = stemAreaWidth < 205.dp
        val stemMainWidth = (stemAreaWidth * 0.27f).coerceIn(44.dp, 58.dp)
        val buttonPadH = when {
            tightSide -> 2.dp
            compactSide -> 3.dp
            else -> 4.dp
        }
        val buttonFontSize = when {
            tightSide -> 6.6.sp
            compactSide -> 7.2.sp
            else -> 7.8.sp
        }
        val miniFontSize = when {
            tightSide -> 6.1.sp
            compactSide -> 6.7.sp
            else -> 7.2.sp
        }
        val stemGap = if (tightSide) 2.dp else 2.5.dp
        val showDot = !compactSide

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(rowGap)
        ) {
            // Left Wing: Larger A+ | Vocal, Instrumental, Stems IA (or Waveform A) | Wave toggle A
            Row(
                modifier = Modifier
                    .width(leftWingWidth)
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(wingGap)
            ) {
                QuickLoadPlusButton(
                    label = stringResource(R.string.action_quick_load_a),
                    contentDescriptionText = stringResource(R.string.cd_quick_load_a),
                    isLoading = deckA.isLoading,
                    accentColor = DeckACyan,
                    testTag = "quick_load_file_a",
                    onClick = onQuickPickDeckA,
                    modifier = Modifier
                        .width(loadBtnWidth)
                        .fillMaxHeight()
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    if (deckA.isTopWaveformVisible) {
                        TopNavigableOverviewWaveform(
                            deck = deckA,
                            accentColor = DeckACyan,
                            contentDescriptionText = stringResource(R.string.cd_top_nav_waveform_a),
                            testTag = "top_nav_waveform_a",
                            onSeekDeck = { progress -> onSeekDeck(DeckId.A, progress) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(wingGap)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(stemGap)
                            ) {
                                if (deckA.stemMode == StemIsolationMode.AI_STEMS) {
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_vocals),
                                        enabled = deckA.aiStemMask.vocalsEnabled,
                                        accentColor = DeckACyan,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_vocals",
                                        onClick = { onToggleAiStemPart(DeckId.A, AiStemType.VOCALS) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_drums),
                                        enabled = deckA.aiStemMask.drumsEnabled,
                                        accentColor = SyncGold,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_drums",
                                        onClick = { onToggleAiStemPart(DeckId.A, AiStemType.DRUMS) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_bass),
                                        enabled = deckA.aiStemMask.bassEnabled,
                                        accentColor = DeckBMagenta,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_bass",
                                        onClick = { onToggleAiStemPart(DeckId.A, AiStemType.BASS) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_melody),
                                        enabled = deckA.aiStemMask.melodyEnabled,
                                        accentColor = VuGreen,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_melody",
                                        onClick = { onToggleAiStemPart(DeckId.A, AiStemType.MELODY) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                } else {
                                    AdvancedStemButton(
                                        label = stringResource(R.string.action_acapella),
                                        icon = Icons.Rounded.Mic,
                                        isActive = deckA.stemMode == StemIsolationMode.ACAPELLA,
                                        accentColor = DeckACyan,
                                        padHorizontal = buttonPadH,
                                        fontSize = buttonFontSize,
                                        showIndicatorDot = showDot,
                                        testTag = "stem_button_acapella",
                                        onClick = { onToggleStemMode(DeckId.A, StemIsolationMode.ACAPELLA) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    AdvancedStemButton(
                                        label = stringResource(R.string.action_instrumental),
                                        icon = Icons.Rounded.MusicNote,
                                        isActive = deckA.stemMode == StemIsolationMode.INSTRUMENTAL,
                                        accentColor = DeckBMagenta,
                                        padHorizontal = buttonPadH,
                                        fontSize = buttonFontSize,
                                        showIndicatorDot = showDot,
                                        testTag = "stem_button_instrumental",
                                        onClick = { onToggleStemMode(DeckId.A, StemIsolationMode.INSTRUMENTAL) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                }
                            }

                            AdvancedStemButton(
                                label = stringResource(R.string.action_ai_stems),
                                icon = Icons.Rounded.AutoAwesome,
                                isActive = deckA.stemMode == StemIsolationMode.AI_STEMS,
                                accentColor = VuGreen,
                                padHorizontal = buttonPadH,
                                fontSize = buttonFontSize,
                                showIndicatorDot = showDot,
                                testTag = "stem_button_ai_stems",
                                onClick = { onToggleStemMode(DeckId.A, StemIsolationMode.AI_STEMS) },
                                modifier = Modifier
                                    .width(stemMainWidth)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }

                TopWaveformToggleButton(
                    isWaveformVisible = deckA.isTopWaveformVisible,
                    hasActiveStemIsolation = deckA.stemMode != StemIsolationMode.FULL,
                    accentColor = DeckACyan,
                    contentDescriptionText = stringResource(R.string.cd_toggle_top_waveform_a),
                    testTag = "wave_toggle_a",
                    onClick = { onToggleTopWaveform(DeckId.A) },
                    modifier = Modifier
                        .width(waveToggleWidth)
                        .fillMaxHeight()
                )
            }

            // Centered Assignable Sampler (Deck A side) + Compact Rhythm / Time Visualizer + Shared Slideable FX (Deck B side)
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(centerGroupGap)
            ) {
                SharedSamplerToggleButton(
                    isEnabled = isSamplerModeEnabled,
                    selectedTarget = samplerTarget,
                    hasActiveSampler = hasActiveAnyDeckSampler,
                    onToggle = onToggleSamplerMode,
                    onSelectTarget = onSelectSamplerTarget,
                    modifier = Modifier
                        .width(sideModeBtnWidth)
                        .fillMaxHeight()
                )
                StackedCenteredPhaseMeter(
                    deckA = deckA,
                    deckB = deckB,
                    modifier = Modifier
                        .width(compactMeterWidth)
                        .fillMaxHeight()
                )
                SharedFxToggleButton(
                    isEnabled = isFxModeEnabled,
                    selectedTarget = fxTarget,
                    hasActiveFx = hasActiveAnyDeckFx,
                    onToggle = onToggleFxMode,
                    onSelectTarget = onSelectFxTarget,
                    modifier = Modifier
                        .width(sideModeBtnWidth)
                        .fillMaxHeight()
                )
            }

            // Right Wing: Wave toggle B | Stems IA, Instrumental, Vocal (or Waveform B) | Larger B+
            Row(
                modifier = Modifier
                    .width(rightWingWidth)
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(wingGap)
            ) {
                TopWaveformToggleButton(
                    isWaveformVisible = deckB.isTopWaveformVisible,
                    hasActiveStemIsolation = deckB.stemMode != StemIsolationMode.FULL,
                    accentColor = DeckBMagenta,
                    contentDescriptionText = stringResource(R.string.cd_toggle_top_waveform_b),
                    testTag = "wave_toggle_b",
                    onClick = { onToggleTopWaveform(DeckId.B) },
                    modifier = Modifier
                        .width(waveToggleWidth)
                        .fillMaxHeight()
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    if (deckB.isTopWaveformVisible) {
                        TopNavigableOverviewWaveform(
                            deck = deckB,
                            accentColor = DeckBMagenta,
                            contentDescriptionText = stringResource(R.string.cd_top_nav_waveform_b),
                            testTag = "top_nav_waveform_b",
                            onSeekDeck = { progress -> onSeekDeck(DeckId.B, progress) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(wingGap)
                        ) {
                            AdvancedStemButton(
                                label = stringResource(R.string.action_ai_stems),
                                icon = Icons.Rounded.AutoAwesome,
                                isActive = deckB.stemMode == StemIsolationMode.AI_STEMS,
                                accentColor = VuGreen,
                                padHorizontal = buttonPadH,
                                fontSize = buttonFontSize,
                                showIndicatorDot = showDot,
                                testTag = "stem_button_ai_stems_b",
                                onClick = { onToggleStemMode(DeckId.B, StemIsolationMode.AI_STEMS) },
                                modifier = Modifier
                                    .width(stemMainWidth)
                                    .fillMaxHeight()
                            )

                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(stemGap)
                            ) {
                                if (deckB.stemMode == StemIsolationMode.AI_STEMS) {
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_vocals),
                                        enabled = deckB.aiStemMask.vocalsEnabled,
                                        accentColor = DeckACyan,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_vocals_b",
                                        onClick = { onToggleAiStemPart(DeckId.B, AiStemType.VOCALS) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_drums),
                                        enabled = deckB.aiStemMask.drumsEnabled,
                                        accentColor = SyncGold,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_drums_b",
                                        onClick = { onToggleAiStemPart(DeckId.B, AiStemType.DRUMS) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_bass),
                                        enabled = deckB.aiStemMask.bassEnabled,
                                        accentColor = DeckBMagenta,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_bass_b",
                                        onClick = { onToggleAiStemPart(DeckId.B, AiStemType.BASS) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    MiniAiStemToggle(
                                        label = stringResource(R.string.stem_melody),
                                        enabled = deckB.aiStemMask.melodyEnabled,
                                        accentColor = VuGreen,
                                        padHorizontal = buttonPadH,
                                        fontSize = miniFontSize,
                                        testTag = "ai_stem_melody_b",
                                        onClick = { onToggleAiStemPart(DeckId.B, AiStemType.MELODY) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                } else {
                                    AdvancedStemButton(
                                        label = stringResource(R.string.action_instrumental),
                                        icon = Icons.Rounded.MusicNote,
                                        isActive = deckB.stemMode == StemIsolationMode.INSTRUMENTAL,
                                        accentColor = DeckBMagenta,
                                        padHorizontal = buttonPadH,
                                        fontSize = buttonFontSize,
                                        showIndicatorDot = showDot,
                                        testTag = "stem_button_instrumental_b",
                                        onClick = { onToggleStemMode(DeckId.B, StemIsolationMode.INSTRUMENTAL) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    AdvancedStemButton(
                                        label = stringResource(R.string.action_acapella),
                                        icon = Icons.Rounded.Mic,
                                        isActive = deckB.stemMode == StemIsolationMode.ACAPELLA,
                                        accentColor = DeckACyan,
                                        padHorizontal = buttonPadH,
                                        fontSize = buttonFontSize,
                                        showIndicatorDot = showDot,
                                        testTag = "stem_button_acapella_b",
                                        onClick = { onToggleStemMode(DeckId.B, StemIsolationMode.ACAPELLA) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }

                QuickLoadPlusButton(
                    label = stringResource(R.string.action_quick_load_b),
                    contentDescriptionText = stringResource(R.string.cd_quick_load_b),
                    isLoading = deckB.isLoading,
                    accentColor = DeckBMagenta,
                    testTag = "quick_load_file_b",
                    onClick = onQuickPickDeckB,
                    modifier = Modifier
                        .width(loadBtnWidth)
                        .fillMaxHeight()
                )
            }
        }
    }
}

/**
 * Assignable shared Sampler button right next to the centered chronometer on the Deck A side:
 * - Fixed press / tap deploys the 12-pad Sampler bank (2 groups of 6 with horizontal swipe) / closes it
 * - Slide left (toward Deck A) -> displays & assigns Sampler only on Deck A
 * - Slide right (toward Deck B) -> displays & assigns Sampler only on Deck B
 * - Slide to center -> displays Sampler on Both Decks
 */
@Composable
private fun SharedSamplerToggleButton(
    isEnabled: Boolean,
    selectedTarget: SamplerTarget,
    hasActiveSampler: Boolean,
    onToggle: () -> Unit,
    onSelectTarget: (SamplerTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnToggle by rememberUpdatedState(onToggle)
    val currentOnSelect by rememberUpdatedState(onSelectTarget)
    val cdSharedSampler = stringResource(R.string.cd_shared_sampler)
    var widthPx by remember { mutableFloatStateOf(0f) }

    val activeAccent = when {
        !isEnabled && hasActiveSampler -> VuGreen
        !isEnabled -> TextSecondary
        selectedTarget == SamplerTarget.DECK_A -> DeckACyan
        selectedTarget == SamplerTarget.DECK_B -> DeckBMagenta
        else -> SyncGold
    }

    val leftLit = isEnabled && (selectedTarget == SamplerTarget.DECK_A || selectedTarget == SamplerTarget.BOTH)
    val rightLit = isEnabled && (selectedTarget == SamplerTarget.DECK_B || selectedTarget == SamplerTarget.BOTH)

    fun targetFromDrag(x: Float, totalDx: Float): SamplerTarget {
        val w = widthPx.coerceAtLeast(1f)
        val norm = (x / w).coerceIn(0f, 1f)
        return when {
            totalDx < -w * 0.45f -> SamplerTarget.DECK_A
            totalDx > w * 0.45f -> SamplerTarget.DECK_B
            norm < 0.35f -> SamplerTarget.DECK_A
            norm > 0.65f -> SamplerTarget.DECK_B
            else -> SamplerTarget.BOTH
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isEnabled -> activeAccent.copy(alpha = 0.26f)
                    hasActiveSampler -> VuGreen.copy(alpha = 0.16f)
                    else -> ElevatedControl
                }
            )
            .border(
                width = if (isEnabled) 1.3.dp else 1.dp,
                color = if (isEnabled) activeAccent else if (hasActiveSampler) VuGreen.copy(alpha = 0.7f) else HairlineBorder,
                shape = RoundedCornerShape(6.dp)
            )
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = down.position.x
                    val slideSlop = maxOf(viewConfiguration.touchSlop, 10.dp.toPx())
                    var isSliding = false
                    var lastEmittedTarget: SamplerTarget? = null

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            if (!isSliding) {
                                currentOnToggle()
                            }
                            break
                        }
                        val totalDx = change.position.x - startX
                        if (!isSliding && abs(totalDx) > slideSlop) {
                            isSliding = true
                        }
                        if (isSliding) {
                            change.consume()
                            val nextTarget = targetFromDrag(change.position.x, totalDx)
                            if (nextTarget != lastEmittedTarget) {
                                lastEmittedTarget = nextTarget
                                currentOnSelect(nextTarget)
                            }
                        }
                    }
                }
            }
            .testTag("shared_sampler_button")
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = cdSharedSampler
                onClick(label = cdSharedSampler) {
                    currentOnToggle()
                    true
                }
            }
            .padding(horizontal = 3.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "A",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 6.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (leftLit) DeckACyan else TextSecondary.copy(alpha = 0.5f),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = stringResource(R.string.action_sampler),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 6.3.sp,
                    letterSpacing = (-0.2).sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (isEnabled) Color.White else if (hasActiveSampler) VuGreen else TextPrimary,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "B",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 6.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (rightLit) DeckBMagenta else TextSecondary.copy(alpha = 0.5f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Single shared FX control right next to the centered phase meter:
 * - Tap toggles FX ON (both platters) / OFF (restores prior platter/CUE/Loop views)
 * - Slide left -> activates FX only on Left Deck (Plato A)
 * - Slide right -> activates FX only on Right Deck (Plato B)
 * - Slide to center -> activates FX on Both Decks (AMBOS)
 * Never adds extra buttons or rows underneath.
 */
@Composable
private fun SharedFxToggleButton(
    isEnabled: Boolean,
    selectedTarget: FxTarget,
    hasActiveFx: Boolean,
    onToggle: () -> Unit,
    onSelectTarget: (FxTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnToggle by rememberUpdatedState(onToggle)
    val currentOnSelect by rememberUpdatedState(onSelectTarget)
    val cdSharedFx = stringResource(R.string.cd_shared_fx)
    var widthPx by remember { mutableFloatStateOf(0f) }

    val activeAccent = when {
        !isEnabled && hasActiveFx -> VuGreen
        !isEnabled -> TextSecondary
        selectedTarget == FxTarget.DECK_A -> DeckACyan
        selectedTarget == FxTarget.DECK_B -> DeckBMagenta
        else -> SyncGold
    }

    val leftLit = isEnabled && (selectedTarget == FxTarget.DECK_A || selectedTarget == FxTarget.BOTH)
    val rightLit = isEnabled && (selectedTarget == FxTarget.DECK_B || selectedTarget == FxTarget.BOTH)

    fun targetFromDrag(x: Float, totalDx: Float): FxTarget {
        val w = widthPx.coerceAtLeast(1f)
        val norm = (x / w).coerceIn(0f, 1f)
        return when {
            totalDx < -w * 0.45f -> FxTarget.DECK_A
            totalDx > w * 0.45f -> FxTarget.DECK_B
            norm < 0.35f -> FxTarget.DECK_A
            norm > 0.65f -> FxTarget.DECK_B
            else -> FxTarget.BOTH
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isEnabled -> activeAccent.copy(alpha = 0.26f)
                    hasActiveFx -> VuGreen.copy(alpha = 0.16f)
                    else -> ElevatedControl
                }
            )
            .border(
                width = if (isEnabled) 1.3.dp else 1.dp,
                color = if (isEnabled) activeAccent else if (hasActiveFx) VuGreen.copy(alpha = 0.7f) else HairlineBorder,
                shape = RoundedCornerShape(6.dp)
            )
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = down.position.x
                    val slideSlop = maxOf(viewConfiguration.touchSlop, 10.dp.toPx())
                    var isSliding = false
                    var lastEmittedTarget: FxTarget? = null

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            if (!isSliding) {
                                currentOnToggle()
                            }
                            break
                        }
                        val totalDx = change.position.x - startX
                        if (!isSliding && abs(totalDx) > slideSlop) {
                            isSliding = true
                        }
                        if (isSliding) {
                            change.consume()
                            val nextTarget = targetFromDrag(change.position.x, totalDx)
                            if (nextTarget != lastEmittedTarget) {
                                lastEmittedTarget = nextTarget
                                currentOnSelect(nextTarget)
                            }
                        }
                    }
                }
            }
            .testTag("shared_fx_button")
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = cdSharedFx
                onClick(label = cdSharedFx) {
                    currentOnToggle()
                    true
                }
            }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "A",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 6.5.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (leftLit) DeckACyan else TextSecondary.copy(alpha = 0.5f)
            )
            Text(
                text = stringResource(R.string.action_fx),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (isEnabled) Color.White else if (hasActiveFx) VuGreen else TextPrimary,
                maxLines = 1
            )
            Text(
                text = "B",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 6.5.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (rightLit) DeckBMagenta else TextSecondary.copy(alpha = 0.5f)
            )
        }
    }
}

@Composable
private fun QuickLoadPlusButton(
    label: String,
    contentDescriptionText: String,
    isLoading: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(7.dp))
            .background(ElevatedControl)
            .border(1.2.dp, accentColor.copy(alpha = 0.78f), RoundedCornerShape(7.dp))
            .clickable { onClick() }
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText },
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                color = accentColor,
                strokeWidth = 1.6.dp
            )
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = accentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun AdvancedStemButton(
    label: String,
    icon: ImageVector,
    isActive: Boolean,
    accentColor: Color,
    padHorizontal: androidx.compose.ui.unit.Dp,
    fontSize: androidx.compose.ui.unit.TextUnit,
    showIndicatorDot: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnClick by rememberUpdatedState(onClick)
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (isActive) accentColor.copy(alpha = 0.24f)
                else ElevatedControl
            )
            .border(
                width = if (isActive) 1.2.dp else 1.dp,
                color = if (isActive) accentColor else HairlineBorder,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = { currentOnClick() })
            .testTag(testTag)
            .padding(horizontal = padHorizontal, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp, Alignment.CenterHorizontally)
    ) {
        if (showIndicatorDot) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(if (isActive) accentColor else HairlineBorder)
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isActive) accentColor else TextSecondary,
            modifier = Modifier.size(if (showIndicatorDot) 10.dp else 9.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = fontSize,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (isActive) TextPrimary else TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniAiStemToggle(
    label: String,
    enabled: Boolean,
    accentColor: Color,
    padHorizontal: androidx.compose.ui.unit.Dp,
    fontSize: androidx.compose.ui.unit.TextUnit,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnClick by rememberUpdatedState(onClick)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(6.dp))
            .background(if (enabled) accentColor.copy(alpha = 0.24f) else StudioChassis)
            .border(
                width = 1.dp,
                color = if (enabled) accentColor.copy(alpha = 0.9f) else HairlineBorder,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = { currentOnClick() })
            .testTag(testTag)
            .padding(horizontal = padHorizontal, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.Bold
            ),
            color = if (enabled) TextPrimary else TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TopWaveformToggleButton(
    isWaveformVisible: Boolean,
    hasActiveStemIsolation: Boolean,
    accentColor: Color,
    contentDescriptionText: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnClick by rememberUpdatedState(onClick)
    val stateLabel = if (isWaveformVisible) "ONDA" else "STEMS"

    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    isWaveformVisible -> accentColor.copy(alpha = 0.26f)
                    else -> ElevatedControl
                }
            )
            .border(
                width = if (isWaveformVisible) 1.3.dp else 1.dp,
                color = if (isWaveformVisible) accentColor else HairlineBorder,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(role = Role.Button, onClick = { currentOnClick() })
            .testTag(testTag)
            .semantics {
                contentDescription = contentDescriptionText
                stateDescription = stateLabel
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = if (isWaveformVisible) accentColor else TextSecondary,
            modifier = Modifier.size(16.dp)
        )
        if (hasActiveStemIsolation) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(VuGreen)
            )
        }
    }
}

@Composable
private fun TopNavigableOverviewWaveform(
    deck: DeckUiState,
    accentColor: Color,
    contentDescriptionText: String,
    testTag: String,
    onSeekDeck: (Float) -> Unit,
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

    val currentOnSeekDeck by rememberUpdatedState(onSeekDeck)

    Surface(
        modifier = modifier
            .testTag(testTag)
            .semantics { contentDescription = contentDescriptionText },
        color = Color(0xFF0A0D14),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.1.dp, accentColor.copy(alpha = 0.72f))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(deck.deckId) {
                    val padX = 4.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val usableW = (size.width.toFloat() - padX * 2f).coerceAtLeast(1f)
                        fun emitAt(xPx: Float) {
                            val norm = ((xPx - padX) / usableW).coerceIn(0f, 1f)
                            currentOnSeekDeck(norm)
                        }
                        down.consume()
                        emitAt(down.position.x)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            emitAt(change.position.x)
                        }
                    }
                }
        ) {
            @Suppress("UNUSED_EXPRESSION")
            frameNanos

            val padX = 4.dp.toPx()
            val scopeW = (size.width - padX * 2f).coerceAtLeast(12f)
            val midY = size.height * 0.5f
            val maxBarHalfH = (size.height * 0.40f).coerceAtLeast(3f)

            val engineDeck = DjAudioEngine.deck(deck.deckId)
            val engineMeta = engineDeck.metadata
            val progress = if (engineMeta != null && engineMeta.durationMs > 0L) {
                ((engineDeck.framePos / DeckAudioPlayer.SAMPLE_RATE * 1000.0) / engineMeta.durationMs.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f)
            } else {
                deck.progress.coerceIn(0f, 1f)
            }

            // Center baseline
            drawLine(
                color = HairlineBorder.copy(alpha = 0.45f),
                start = Offset(padX, midY),
                end = Offset(padX + scopeW, midY),
                strokeWidth = 1.dp.toPx()
            )

            // Full-track overview waveform bars
            val waveform = deck.track?.waveform?.takeIf { it.isNotEmpty() }
                ?: engineDeck.metadata?.waveform?.takeIf { it.isNotEmpty() }
            val barCount = (scopeW / 2.6.dp.toPx()).toInt().coerceIn(24, 96)
            val step = scopeW / barCount.toFloat()
            val strokeW = (step * 0.62f).coerceIn(1.2f, 3.dp.toPx())

            for (i in 0 until barCount) {
                val norm = (i + 0.5f) / barCount.toFloat()
                val amp = if (waveform != null) {
                    val idx = ((norm * (waveform.size - 1)).toInt()).coerceIn(0, waveform.lastIndex)
                    waveform[idx].coerceIn(0.08f, 1f)
                } else {
                    0.16f
                }
                val bx = padX + norm * scopeW
                val halfH = (amp * maxBarHalfH).coerceAtLeast(1.8f)
                val isPlayed = norm <= progress
                drawLine(
                    color = if (isPlayed) {
                        accentColor.copy(alpha = 0.94f)
                    } else {
                        accentColor.copy(alpha = 0.30f)
                    },
                    start = Offset(bx, midY - halfH),
                    end = Offset(bx, midY + halfH),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }

            // Hot Cue top markers along track overview
            val durMs = (deck.durationMs.takeIf { it > 0L } ?: engineDeck.metadata?.durationMs ?: 0L)
            if (durMs > 0L) {
                for (cue in deck.hotCues) {
                    val ms = cue.positionMs ?: continue
                    val cueNorm = (ms.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
                    val cx = padX + cueNorm * scopeW
                    drawLine(
                        color = SyncGold.copy(alpha = 0.9f),
                        start = Offset(cx, 1.dp.toPx()),
                        end = Offset(cx, 5.dp.toPx()),
                        strokeWidth = 1.6.dp.toPx()
                    )
                }
            }

            // Playhead cursor needle with glow
            val playheadX = padX + progress * scopeW
            drawLine(
                color = accentColor.copy(alpha = 0.36f),
                start = Offset(playheadX, 1.dp.toPx()),
                end = Offset(playheadX, size.height - 1.dp.toPx()),
                strokeWidth = 4.5.dp.toPx()
            )
            drawLine(
                color = Color.White,
                start = Offset(playheadX, 1.dp.toPx()),
                end = Offset(playheadX, size.height - 1.dp.toPx()),
                strokeWidth = 1.8.dp.toPx()
            )
        }
    }
}

/**
 * 60 FPS Compact Stacked Rhythm Counter & Time Phase Visualizer:
 * - Occupies reduced horizontal center width to make room for waveform toggle buttons
 * - Top lane: Deck A (Cyan) beat blocks & smooth rhythmic sweep
 * - Bottom lane: Deck B (Magenta) beat blocks & smooth rhythmic sweep directly beneath Deck A
 * - Continuous centered vertical alignment & sync status indicator
 */
@Composable
private fun StackedCenteredPhaseMeter(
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

    val cdPhaseMeter = stringResource(R.string.cd_phase_meter)

    Surface(
        modifier = modifier
            .testTag("symmetrical_phase_meter")
            .semantics { contentDescription = cdPhaseMeter },
        color = Color(0xFF0A0D14),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            // Left Deck Label Column (A over B)
            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "A",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 6.sp,
                        lineHeight = 7.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = DeckACyan,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "B",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 6.sp,
                        lineHeight = 7.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = DeckBMagenta,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Stacked Symmetrical Rhythm Canvas (Deck A top, Deck B bottom)
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                @Suppress("UNUSED_EXPRESSION")
                frameNanos

                val phaseA = computeDeckPhase(DjAudioEngine.deckA)
                val phaseB = computeDeckPhase(DjAudioEngine.deckB)

                val rawDiff = abs(phaseA.beatFraction - phaseB.beatFraction)
                val wrappedPhaseDiff = min(rawDiff, 1f - rawDiff)
                val bpmDiff = abs(deckA.effectiveBpm - deckB.effectiveBpm)
                val sameBarBeat = phaseA.beatInBar == phaseB.beatInBar
                val isPhaseLocked = sameBarBeat && bpmDiff < 0.8f && wrappedPhaseDiff < 0.14f
                val isPhaseClose = bpmDiff < 2.2f && wrappedPhaseDiff < 0.26f
                val syncColor = when {
                    isPhaseLocked -> VuGreen
                    isPhaseClose -> VuAmber
                    else -> Color.White.copy(alpha = 0.65f)
                }

                val laneGap = 1.5.dp.toPx()
                val laneH = ((size.height - laneGap) * 0.5f).coerceAtLeast(3.5f)
                val topLaneY = 0f
                val botLaneY = laneH + laneGap
                val midX = size.width * 0.5f

                // Draw 4 centered beat cells for Deck A (top) and Deck B (bottom) stacked directly over each other
                val cellCount = 4
                val cellGap = 2.dp.toPx()
                val cellW = ((size.width - cellGap * (cellCount - 1)) / cellCount).coerceAtLeast(6f)

                for (beatIdx in 0 until cellCount) {
                    val cx = beatIdx * (cellW + cellGap)
                    val isDownbeat = beatIdx == 0

                    // Deck A cell (top row)
                    val activeA = phaseA.beatInBar == beatIdx
                    val alphaA = when {
                        activeA -> if (isDownbeat) 0.96f else 0.78f
                        phaseA.beatInBar > beatIdx -> 0.26f
                        else -> 0.12f
                    }
                    drawRoundRect(
                        color = (if (activeA && isDownbeat) Color.White else DeckACyan).copy(alpha = alphaA),
                        topLeft = Offset(cx, topLaneY),
                        size = Size(cellW, laneH - 1.5.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )

                    // Deck B cell (bottom row, aligned directly beneath Deck A)
                    val activeB = phaseB.beatInBar == beatIdx
                    val alphaB = when {
                        activeB -> if (isDownbeat) 0.96f else 0.78f
                        phaseB.beatInBar > beatIdx -> 0.26f
                        else -> 0.12f
                    }
                    drawRoundRect(
                        color = (if (activeB && isDownbeat) Color.White else DeckBMagenta).copy(alpha = alphaB),
                        topLeft = Offset(cx, botLaneY + 1.5.dp.toPx()),
                        size = Size(cellW, laneH - 1.5.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                    )
                }

                // Symmetrical continuous beat-phase sweep bars
                val sweepH = 1.6.dp.toPx()
                val sweepAW = (size.width * 0.5f) * phaseA.beatFraction
                val sweepBW = (size.width * 0.5f) * phaseB.beatFraction
                drawRoundRect(
                    color = DeckACyan.copy(alpha = 0.9f),
                    topLeft = Offset(midX - sweepAW, topLaneY + laneH - sweepH),
                    size = Size(sweepAW * 2f, sweepH),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
                drawRoundRect(
                    color = DeckBMagenta.copy(alpha = 0.9f),
                    topLeft = Offset(midX - sweepBW, botLaneY),
                    size = Size(sweepBW * 2f, sweepH),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )

                // Exact center vertical divider spanning across both stacked Deck A & Deck B meters
                drawLine(
                    color = syncColor.copy(alpha = 0.45f),
                    start = Offset(midX, 0f),
                    end = Offset(midX, size.height),
                    strokeWidth = 3.dp.toPx()
                )
                drawLine(
                    color = Color.White,
                    start = Offset(midX, 0f),
                    end = Offset(midX, size.height),
                    strokeWidth = 1.2.dp.toPx()
                )
            }

            // Right BPM Readout Column (A over B)
            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = String.format(java.util.Locale.US, "%.1f", deckA.effectiveBpm),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 6.sp,
                        lineHeight = 7.sp
                    ),
                    color = if (deckA.isPlaying) DeckACyan else TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = String.format(java.util.Locale.US, "%.1f", deckB.effectiveBpm),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 6.sp,
                        lineHeight = 7.sp
                    ),
                    color = if (deckB.isPlaying) DeckBMagenta else TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

private data class DeckPhaseSnapshot(
    val beatInBar: Int,
    val beatFraction: Float
)

private fun computeDeckPhase(deck: DeckAudioPlayer): DeckPhaseSnapshot {
    val meta = deck.metadata ?: return DeckPhaseSnapshot(0, 0f)
    val beatFrames = (60.0 / meta.baseBpm.coerceIn(50f, 220f).toDouble()) * DeckAudioPlayer.SAMPLE_RATE.toDouble()
    val anchorFrame = if (meta.isBeatGridAnalyzed) {
        meta.anchorFrame.toDouble()
    } else {
        (meta.firstBeatOffsetMs.toDouble() / 1000.0) * DeckAudioPlayer.SAMPLE_RATE.toDouble()
    }
    val beatFloat = (deck.framePos - anchorFrame) / beatFrames
    val beatIdx = floor(beatFloat).toInt()
    val beatInBar = ((beatIdx % 4) + 4) % 4
    val frac = (beatFloat - floor(beatFloat)).toFloat().coerceIn(0f, 1f)
    return DeckPhaseSnapshot(beatInBar = beatInBar, beatFraction = frac)
}
