package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.DeckFxState
import com.example.model.DeckId
import com.example.model.DeckPanelMode
import com.example.model.DeckUiState
import com.example.model.HotCueUiState
import com.example.ui.theme.DeckACyan
import com.example.ui.theme.DeckBMagenta
import com.example.ui.theme.DeckSurface
import com.example.ui.theme.ElevatedControl
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.StudioChassis
import com.example.ui.theme.SyncGold
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VuAmber
import com.example.ui.theme.VuGreen
import com.example.ui.theme.VuRed
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class LoopSlotOption(
    val number: Int,
    val beats: Float,
    val primaryLabel: String,
    val unitLabel: String
)

private val LOOP_SLOTS = listOf(
    LoopSlotOption(number = 1, beats = 1f / 16f, primaryLabel = "1/16", unitLabel = "BEAT"),
    LoopSlotOption(number = 2, beats = 1f / 8f, primaryLabel = "1/8", unitLabel = "BEAT"),
    LoopSlotOption(number = 3, beats = 1f / 4f, primaryLabel = "1/4", unitLabel = "BEAT"),
    LoopSlotOption(number = 4, beats = 1f / 2f, primaryLabel = "1/2", unitLabel = "BEAT"),
    LoopSlotOption(number = 5, beats = 1f, primaryLabel = "1", unitLabel = "BEAT"),
    LoopSlotOption(number = 6, beats = 2f, primaryLabel = "2", unitLabel = "BEATS"),
    LoopSlotOption(number = 7, beats = 4f, primaryLabel = "4", unitLabel = "BEATS"),
    LoopSlotOption(number = 8, beats = 8f, primaryLabel = "8", unitLabel = "BEATS"),
    LoopSlotOption(number = 9, beats = 16f, primaryLabel = "16", unitLabel = "BEATS"),
    LoopSlotOption(number = 10, beats = 32f, primaryLabel = "32", unitLabel = "BEATS")
)

private data class SamplerPadUiSpec(
    val index: Int,
    val title: String,
    val subLabel: String,
    val color: Color
)

private val SAMPLER_PADS = listOf(
    SamplerPadUiSpec(0, "KICK", "PAD 1", DeckACyan),
    SamplerPadUiSpec(1, "SNARE", "PAD 2", SyncGold),
    SamplerPadUiSpec(2, "HAT", "PAD 3", DeckBMagenta),
    SamplerPadUiSpec(3, "CLAP", "PAD 4", VuGreen),
    SamplerPadUiSpec(4, "HORN", "PAD 5", VuAmber),
    SamplerPadUiSpec(5, "SIREN", "PAD 6", Color(0xFF4D8DFF)),
    SamplerPadUiSpec(6, "DROP", "PAD 7", VuRed),
    SamplerPadUiSpec(7, "LASER", "PAD 8", Color(0xFFB36BFF)),
    SamplerPadUiSpec(8, "RIM", "PAD 9", Color(0xFF1DE9B6)),
    SamplerPadUiSpec(9, "808", "PAD 10", Color(0xFFC6FF00)),
    SamplerPadUiSpec(10, "SCR", "PAD 11", DeckACyan),
    SamplerPadUiSpec(11, "CRASH", "PAD 12", SyncGold)
)

private val HARDWARE_PAD_COLORS = listOf(
    DeckACyan,          // 1
    SyncGold,           // 2
    DeckBMagenta,       // 3
    VuGreen,            // 4
    VuAmber,            // 5
    Color(0xFF4D8DFF),  // 6
    VuRed,              // 7
    Color(0xFFB36BFF),  // 8
    Color(0xFF1DE9B6),  // 9
    Color(0xFFC6FF00)   // 10
)

private enum class StageContentMode {
    PLATTER,
    CUE,
    LOOP,
    FX,
    SAMPLER
}

/**
 * Per-deck stage zone containing:
 * - Top selector buttons above the platter: "Platter", "CUE", "Loop"
 * - Horizontal sliding transition replacing the virtual platter with full-area 2x2 CUE,
 *   10-pad Loop panels, 8 real-time rotary FX knobs, or 12-pad Sampler bank.
 */
@Composable
fun DeckStageZone(
    deck: DeckUiState,
    accentColor: Color,
    isLeftDeck: Boolean,
    onSelectMode: (DeckPanelMode) -> Unit,
    onTriggerOrSetHotCue: (Int) -> Unit,
    onDeleteHotCue: (Int) -> Unit,
    onToggleBeatLoop: (Float) -> Unit,
    showFxPanel: Boolean = false,
    onSetFxParam: (Int, Float) -> Unit = { _, _ -> },
    onResetFxParam: (Int) -> Unit = {},
    onResetAllFx: () -> Unit = {},
    showSamplerPanel: Boolean = false,
    onTriggerSamplerPad: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    val targetStageMode = when {
        showSamplerPanel -> StageContentMode.SAMPLER
        showFxPanel -> StageContentMode.FX
        else -> when (deck.panelMode) {
            DeckPanelMode.PLATTER -> StageContentMode.PLATTER
            DeckPanelMode.CUE -> StageContentMode.CUE
            DeckPanelMode.LOOP -> StageContentMode.LOOP
        }
    }

    Column(
        modifier = modifier.padding(horizontal = 2.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        DeckModeSelectorBar(
            selectedMode = if (showFxPanel || showSamplerPanel) null else deck.panelMode,
            accentColor = accentColor,
            deckSuffix = suffix,
            hasActiveCue = deck.hotCues.any { it.isActive },
            hasActiveLoop = deck.isLoopActive,
            onSelectMode = onSelectMode,
            modifier = Modifier
                .fillMaxWidth()
                .height(29.dp)
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
        ) {
            AnimatedContent(
                targetState = targetStageMode,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enterOffset = { width: Int -> if (forward) width else -width }
                    val exitOffset = { width: Int -> if (forward) -width else width }
                    (slideInHorizontally(
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                        initialOffsetX = enterOffset
                    ) + fadeIn(animationSpec = tween(200))) togetherWith (slideOutHorizontally(
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                        targetOffsetX = exitOffset
                    ) + fadeOut(animationSpec = tween(160)))
                },
                label = "deck_panel_slide_$suffix",
                modifier = Modifier.fillMaxSize()
            ) { mode ->
                when (mode) {
                    StageContentMode.PLATTER -> {
                        PlatterStatusOverlay(
                            deck = deck,
                            accentColor = accentColor,
                            isLeftDeck = isLeftDeck,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    StageContentMode.CUE -> {
                        HotCueSwipePanel(
                            deck = deck,
                            accentColor = accentColor,
                            onTriggerOrSetHotCue = onTriggerOrSetHotCue,
                            onDeleteHotCue = onDeleteHotCue,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    StageContentMode.LOOP -> {
                        LoopSwipePanel(
                            deck = deck,
                            accentColor = accentColor,
                            onToggleBeatLoop = onToggleBeatLoop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    StageContentMode.FX -> {
                        DeckFxKnobsPanel(
                            deck = deck,
                            accentColor = accentColor,
                            onSetFxParam = onSetFxParam,
                            onResetFxParam = onResetFxParam,
                            onResetAllFx = onResetAllFx,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    StageContentMode.SAMPLER -> {
                        DeckSamplerPanel(
                            deck = deck,
                            accentColor = accentColor,
                            onTriggerPad = onTriggerSamplerPad,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckModeSelectorBar(
    selectedMode: DeckPanelMode?,
    accentColor: Color,
    deckSuffix: String,
    hasActiveCue: Boolean,
    hasActiveLoop: Boolean,
    onSelectMode: (DeckPanelMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(StudioChassis.copy(alpha = 0.90f))
            .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            }
            .padding(2.5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DeckModeTabButton(
            label = stringResource(R.string.panel_platter),
            isSelected = selectedMode == DeckPanelMode.PLATTER,
            indicatorDotColor = null,
            accentColor = accentColor,
            testTag = "panel_tab_platter_$deckSuffix",
            onClick = { onSelectMode(DeckPanelMode.PLATTER) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        DeckModeTabButton(
            label = stringResource(R.string.panel_cue),
            isSelected = selectedMode == DeckPanelMode.CUE,
            indicatorDotColor = if (hasActiveCue) SyncGold else null,
            accentColor = accentColor,
            testTag = "panel_tab_cue_$deckSuffix",
            onClick = { onSelectMode(DeckPanelMode.CUE) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        DeckModeTabButton(
            label = stringResource(R.string.panel_loop),
            isSelected = selectedMode == DeckPanelMode.LOOP,
            indicatorDotColor = if (hasActiveLoop) VuGreen else null,
            accentColor = accentColor,
            testTag = "panel_tab_loop_$deckSuffix",
            onClick = { onSelectMode(DeckPanelMode.LOOP) },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun DeckModeTabButton(
    label: String,
    isSelected: Boolean,
    indicatorDotColor: Color?,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (isSelected) accentColor.copy(alpha = 0.25f) else ElevatedControl.copy(alpha = 0.78f))
            .border(
                width = if (isSelected) 1.2.dp else 0.8.dp,
                color = if (isSelected) accentColor else HairlineBorder.copy(alpha = 0.45f),
                shape = RoundedCornerShape(6.dp)
            )
            .clickable { onClick() }
            .testTag(testTag)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (indicatorDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(5.5.dp)
                        .clip(CircleShape)
                        .background(indicatorDotColor)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = if (isSelected) TextPrimary else TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PlatterStatusOverlay(
    deck: DeckUiState,
    accentColor: Color,
    isLeftDeck: Boolean,
    modifier: Modifier = Modifier
) {
    val deckLabel = if (deck.deckId == DeckId.A) "PLATO A" else "PLATO B"
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .align(if (isLeftDeck) Alignment.TopStart else Alignment.TopEnd)
                .clip(RoundedCornerShape(6.dp))
                .background(StudioChassis.copy(alpha = 0.85f))
                .border(
                    1.dp,
                    accentColor.copy(alpha = if (deck.isScratching) 1f else 0.45f),
                    RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 5.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = deckLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = accentColor
            )
            Text(
                text = String.format(Locale.US, "%.1f BPM", deck.effectiveBpm),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = TextPrimary
            )
        }

        Row(
            modifier = Modifier
                .align(if (isLeftDeck) Alignment.BottomStart else Alignment.BottomEnd)
                .clip(RoundedCornerShape(5.dp))
                .background(StudioChassis.copy(alpha = 0.78f))
                .border(1.dp, HairlineBorder.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = String.format(Locale.US, "T %+.0f%%", deck.tempoPercent),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp),
                color = if (abs(deck.tempoPercent) > 0.2f) accentColor else TextSecondary
            )
            Text(
                text = String.format(Locale.US, "P %+.0fst", deck.pitchSemitones),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp),
                color = if (abs(deck.pitchSemitones) > 0.2f) accentColor else TextSecondary
            )
        }
    }
}

/**
 * Full-space swipeable Hot Cue Panel:
 * - Page 0: 2x2 large pads enumerated 1, 2, 3, 4
 * - Page 1 (swipe): 2x2 large pads enumerated 5, 6, 7, 8
 * - Distinct pad colors + LED indicator dot that lights up when active and turns off when inactive
 */
@Composable
private fun HotCueSwipePanel(
    deck: DeckUiState,
    accentColor: Color,
    onTriggerOrSetHotCue: (Int) -> Unit,
    onDeleteHotCue: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    Surface(
        modifier = modifier
            .testTag("cue_panel_$suffix")
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        color = DeckSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            CompactPanelTopStrip(
                title = stringResource(R.string.cue_panel_title),
                subtitle = stringResource(R.string.cue_panel_hint),
                currentPage = pagerState.currentPage,
                accentColor = accentColor,
                testTagPrefix = "cue_page_$suffix",
                onSelectPage = { page ->
                    coroutineScope.launch { pagerState.animateScrollToPage(page) }
                }
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("cue_pager_$suffix")
            ) { page ->
                val startIndex = page * 4
                val cues = (startIndex until startIndex + 4).map { idx ->
                    deck.hotCues.getOrElse(idx) { HotCueUiState(idx) }
                }

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HotCueNumberPad(
                            cue = cues[0],
                            padColor = HARDWARE_PAD_COLORS[cues[0].index % HARDWARE_PAD_COLORS.size],
                            deckSuffix = suffix,
                            onSingleTap = { onTriggerOrSetHotCue(cues[0].index) },
                            onDoubleTap = { onDeleteHotCue(cues[0].index) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        HotCueNumberPad(
                            cue = cues[1],
                            padColor = HARDWARE_PAD_COLORS[cues[1].index % HARDWARE_PAD_COLORS.size],
                            deckSuffix = suffix,
                            onSingleTap = { onTriggerOrSetHotCue(cues[1].index) },
                            onDoubleTap = { onDeleteHotCue(cues[1].index) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HotCueNumberPad(
                            cue = cues[2],
                            padColor = HARDWARE_PAD_COLORS[cues[2].index % HARDWARE_PAD_COLORS.size],
                            deckSuffix = suffix,
                            onSingleTap = { onTriggerOrSetHotCue(cues[2].index) },
                            onDoubleTap = { onDeleteHotCue(cues[2].index) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        HotCueNumberPad(
                            cue = cues[3],
                            padColor = HARDWARE_PAD_COLORS[cues[3].index % HARDWARE_PAD_COLORS.size],
                            deckSuffix = suffix,
                            onSingleTap = { onTriggerOrSetHotCue(cues[3].index) },
                            onDoubleTap = { onDeleteHotCue(cues[3].index) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HotCueNumberPad(
    cue: HotCueUiState,
    padColor: Color,
    deckSuffix: String,
    onSingleTap: () -> Unit,
    onDoubleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val isActive = cue.isActive
    val padNumber = cue.index + 1
    val emptyLabel = stringResource(R.string.cue_empty_slot)
    val timeLabel = cue.positionMs?.let(::formatCueTime) ?: emptyLabel
    val statusWord = if (isActive) "ACTIVO" else "APAGADO"

    ColorfulHardwarePadFrame(
        primaryLabel = padNumber.toString(),
        subLabel = timeLabel,
        padColor = padColor,
        isActive = isActive,
        dotTestTag = "hot_cue_dot_${padNumber}_$deckSuffix",
        modifier = modifier
            .testTag("hot_cue_${padNumber}_$deckSuffix")
            .semantics(mergeDescendants = true) {
                contentDescription = "CUE $padNumber $timeLabel $statusWord"
            }
            .pointerInput(cue.index) {
                detectTapGestures(
                    onTap = { currentOnSingleTap() },
                    onDoubleTap = { currentOnDoubleTap() }
                )
            }
    )
}

/**
 * Full-space swipeable Loop Panel (10 buttons):
 * - Page 0: 6 pads (2x3 grid) showing large time fractions 1/16, 1/8, 1/4, 1/2, 1, 2
 * - Page 1 (swipe): 4 pads (2x2 grid) showing 4, 8, 16, 32 beats
 * - Distinct pad colors + LED indicator dot that lights up when active and turns off when inactive
 */
@Composable
private fun LoopSwipePanel(
    deck: DeckUiState,
    accentColor: Color,
    onToggleBeatLoop: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    val activeLabel = if (deck.isLoopActive) {
        val found = LOOP_SLOTS.firstOrNull { opt ->
            deck.activeLoopBeats != null && abs(opt.beats - deck.activeLoopBeats) < 0.001f
        }
        found?.let { "${it.primaryLabel} ${it.unitLabel}" } ?: "ON"
    } else {
        stringResource(R.string.loop_panel_ready)
    }

    Surface(
        modifier = modifier
            .testTag("loop_panel_$suffix")
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        color = DeckSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (deck.isLoopActive) VuGreen.copy(alpha = 0.78f) else accentColor.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            CompactPanelTopStrip(
                title = stringResource(R.string.loop_panel_title),
                subtitle = activeLabel,
                currentPage = pagerState.currentPage,
                accentColor = if (deck.isLoopActive) VuGreen else accentColor,
                testTagPrefix = "loop_page_$suffix",
                pageLabels = listOf("1/16-2", "4-32"),
                onSelectPage = { page ->
                    coroutineScope.launch { pagerState.animateScrollToPage(page) }
                }
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("loop_pager_$suffix")
            ) { page ->
                if (page == 0) {
                    // First 6 buttons arranged in 2 rows x 3 columns filling all available space
                    val firstSix = LOOP_SLOTS.subList(0, 6)
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (idx in 0..2) {
                                val slot = firstSix[idx]
                                LoopNumberPad(
                                    slot = slot,
                                    isActive = deck.isLoopActive &&
                                        deck.activeLoopBeats != null &&
                                        abs(deck.activeLoopBeats - slot.beats) < 0.001f,
                                    padColor = HARDWARE_PAD_COLORS[(slot.number - 1) % HARDWARE_PAD_COLORS.size],
                                    deckSuffix = suffix,
                                    compactColumns = true,
                                    onClick = { onToggleBeatLoop(slot.beats) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (idx in 3..5) {
                                val slot = firstSix[idx]
                                LoopNumberPad(
                                    slot = slot,
                                    isActive = deck.isLoopActive &&
                                        deck.activeLoopBeats != null &&
                                        abs(deck.activeLoopBeats - slot.beats) < 0.001f,
                                    padColor = HARDWARE_PAD_COLORS[(slot.number - 1) % HARDWARE_PAD_COLORS.size],
                                    deckSuffix = suffix,
                                    compactColumns = true,
                                    onClick = { onToggleBeatLoop(slot.beats) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                } else {
                    // Remaining 4 buttons arranged in 2 rows x 2 columns filling all available space
                    val lastFour = LOOP_SLOTS.subList(6, 10)
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (idx in 0..1) {
                                val slot = lastFour[idx]
                                LoopNumberPad(
                                    slot = slot,
                                    isActive = deck.isLoopActive &&
                                        deck.activeLoopBeats != null &&
                                        abs(deck.activeLoopBeats - slot.beats) < 0.001f,
                                    padColor = HARDWARE_PAD_COLORS[(slot.number - 1) % HARDWARE_PAD_COLORS.size],
                                    deckSuffix = suffix,
                                    compactColumns = false,
                                    onClick = { onToggleBeatLoop(slot.beats) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (idx in 2..3) {
                                val slot = lastFour[idx]
                                LoopNumberPad(
                                    slot = slot,
                                    isActive = deck.isLoopActive &&
                                        deck.activeLoopBeats != null &&
                                        abs(deck.activeLoopBeats - slot.beats) < 0.001f,
                                    padColor = HARDWARE_PAD_COLORS[(slot.number - 1) % HARDWARE_PAD_COLORS.size],
                                    deckSuffix = suffix,
                                    compactColumns = false,
                                    onClick = { onToggleBeatLoop(slot.beats) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoopNumberPad(
    slot: LoopSlotOption,
    isActive: Boolean,
    padColor: Color,
    deckSuffix: String,
    compactColumns: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusWord = if (isActive) "ACTIVO" else "APAGADO"
    ColorfulHardwarePadFrame(
        primaryLabel = slot.primaryLabel,
        subLabel = slot.unitLabel,
        padColor = padColor,
        isActive = isActive,
        dotTestTag = "loop_dot_${slot.number}_$deckSuffix",
        compactColumns = compactColumns,
        modifier = modifier
            .clickable { onClick() }
            .testTag("loop_pad_${slot.number}_$deckSuffix")
            .semantics { contentDescription = "Loop ${slot.primaryLabel} ${slot.unitLabel} $statusWord" }
    )
}

/**
 * Full-space swipeable 12-Pad DJ Sampler Panel:
 * - Page 0: 6 pads (2x3 grid, Pads 1..6)
 * - Page 1 (horizontal swipe): 6 pads (2x3 grid, Pads 7..12)
 */
@Composable
private fun DeckSamplerPanel(
    deck: DeckUiState,
    accentColor: Color,
    onTriggerPad: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    val deckTag = if (deck.deckId == DeckId.A) "PLATO A" else "PLATO B"
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()
    val hasAnyPlaying = deck.activeSamplerMask != 0

    Surface(
        modifier = modifier
            .testTag("sampler_panel_$suffix")
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        color = DeckSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasAnyPlaying) accentColor else accentColor.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            CompactPanelTopStrip(
                title = "${stringResource(R.string.sampler_panel_title)} · $deckTag",
                subtitle = stringResource(R.string.sampler_panel_ready),
                currentPage = pagerState.currentPage,
                accentColor = accentColor,
                testTagPrefix = "sampler_page_$suffix",
                pageLabels = listOf("1-6", "7-12"),
                onSelectPage = { page ->
                    coroutineScope.launch { pagerState.animateScrollToPage(page) }
                }
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("sampler_pager_$suffix")
            ) { page ->
                val startIdx = page * 6
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (rowIdx in 0..1) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (colIdx in 0..2) {
                                val spec = SAMPLER_PADS[startIdx + rowIdx * 3 + colIdx]
                                val isPlaying = (deck.activeSamplerMask and (1 shl spec.index)) != 0
                                val padNum = spec.index + 1
                                ColorfulHardwarePadFrame(
                                    primaryLabel = spec.title,
                                    subLabel = spec.subLabel,
                                    padColor = spec.color,
                                    isActive = isPlaying,
                                    dotTestTag = "sampler_dot_${padNum}_$suffix",
                                    compactColumns = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { onTriggerPad(spec.index) }
                                        .testTag("sampler_pad_${padNum}_$suffix")
                                        .semantics {
                                            contentDescription = "Sampler $padNum ${spec.title} $deckTag"
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorfulHardwarePadFrame(
    primaryLabel: String,
    subLabel: String,
    padColor: Color,
    isActive: Boolean,
    dotTestTag: String,
    compactColumns: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    val bgBrush = if (isActive) {
        Brush.verticalGradient(
            colors = listOf(
                padColor.copy(alpha = 0.34f),
                padColor.copy(alpha = 0.18f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF192130),
                Color(0xFF111622)
            )
        )
    }

    val primaryFontSize = when {
        primaryLabel.length >= 5 -> if (compactColumns) 10.5.sp else 12.5.sp
        primaryLabel.length >= 3 -> if (compactColumns) 14.sp else 16.sp
        else -> if (compactColumns) 16.5.sp else 18.5.sp
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(
                width = if (isActive) 1.8.dp else 1.2.dp,
                color = if (isActive) padColor else padColor.copy(alpha = 0.58f),
                shape = shape
            )
            .padding(horizontal = if (compactColumns) 4.5.dp else 6.dp, vertical = 4.dp)
    ) {
        // Bottom colored hardware accent bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(if (isActive) 3.dp else 2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (isActive) padColor else padColor.copy(alpha = 0.50f))
        )

        // Top-right LED indicator dot: illuminates brightly when active, turns dark/off when deactivated
        val outerDotSize = if (compactColumns) 10.dp else 12.dp
        val innerDotSize = if (compactColumns) 6.5.dp else 7.5.dp
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(outerDotSize)
                .testTag(dotTestTag)
                .semantics {
                    contentDescription = if (isActive) "Puntito encendido" else "Puntito apagado"
                },
            contentAlignment = Alignment.Center
        ) {
            if (isActive) {
                Box(
                    modifier = Modifier
                        .size(outerDotSize)
                        .clip(CircleShape)
                        .background(padColor.copy(alpha = 0.42f))
                )
                Box(
                    modifier = Modifier
                        .size(innerDotSize)
                        .clip(CircleShape)
                        .background(padColor),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(2.5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.90f))
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(innerDotSize)
                        .clip(CircleShape)
                        .background(Color(0xFF0C1018))
                        .border(1.dp, Color(0xFF2B3446), CircleShape)
                )
            }
        }

        // Large primary fraction/label + clean descriptor
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(bottom = 3.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = primaryLabel,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = primaryFontSize,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = (primaryFontSize.value + 1.5f).sp
                ),
                color = if (isActive) Color.White else padColor,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compactColumns) 6.8.sp else 7.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (isActive) Color.White.copy(alpha = 0.92f) else TextSecondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun CompactPanelTopStrip(
    title: String,
    subtitle: String,
    currentPage: Int,
    accentColor: Color,
    testTagPrefix: String,
    pageLabels: List<String> = listOf("1-4", "5-8"),
    onSelectPage: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 6.5.sp),
                color = TextSecondary,
                maxLines = 1
            )
        }

        PagerGroupIndicator(
            labels = pageLabels,
            currentPage = currentPage,
            accentColor = accentColor,
            testTagPrefix = testTagPrefix,
            onSelectPage = onSelectPage
        )
    }
}

@Composable
private fun PagerGroupIndicator(
    labels: List<String>,
    currentPage: Int,
    accentColor: Color,
    testTagPrefix: String,
    onSelectPage: (Int) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { idx, label ->
            val selected = idx == currentPage
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (selected) accentColor.copy(alpha = 0.24f) else ElevatedControl)
                    .border(
                        1.dp,
                        if (selected) accentColor else HairlineBorder,
                        RoundedCornerShape(4.dp)
                    )
                    .clickable { onSelectPage(idx) }
                    .testTag("${testTagPrefix}_$idx")
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(if (selected) 7.dp else 4.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (selected) accentColor else TextMuted)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 6.5.sp),
                    color = if (selected) TextPrimary else TextSecondary
                )
            }
        }
    }
}

private fun formatCueTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

private data class FxKnobSpec(
    val index: Int,
    val labelResId: Int,
    val accentColor: Color,
    val isBipolarCenter: Boolean = false
)

private val FX_KNOB_SPECS = listOf(
    FxKnobSpec(0, R.string.fx_knob_filter, DeckACyan, isBipolarCenter = true),
    FxKnobSpec(1, R.string.fx_knob_echo, SyncGold),
    FxKnobSpec(2, R.string.fx_knob_reverb, Color(0xFF38BDF8)),
    FxKnobSpec(3, R.string.fx_knob_flanger, Color(0xFF4D8DFF)),
    FxKnobSpec(4, R.string.fx_knob_phaser, Color(0xFFB36BFF)),
    FxKnobSpec(5, R.string.fx_knob_crush, VuAmber),
    FxKnobSpec(6, R.string.fx_knob_drive, VuRed),
    FxKnobSpec(7, R.string.fx_knob_gate, VuGreen)
)

/**
 * Swipeable 2-page Real-Time Per-Deck FX Panel:
 * - Page 0: 4 large rotary knobs (1-4: FILTRO, ECO, REVERB, FLANGER)
 * - Page 1 (swipe): 4 large rotary knobs (5-8: PHASER, CRUSH, DRIVE, GATE)
 */
@Composable
private fun DeckFxKnobsPanel(
    deck: DeckUiState,
    accentColor: Color,
    onSetFxParam: (Int, Float) -> Unit,
    onResetFxParam: (Int) -> Unit,
    onResetAllFx: () -> Unit,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    val deckTag = if (deck.deckId == DeckId.A) "PLATO A" else "PLATO B"
    val anyActive = deck.fx.hasAnyActive()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val coroutineScope = rememberCoroutineScope()

    Surface(
        modifier = modifier
            .testTag("fx_panel_$suffix")
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        color = DeckSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (anyActive) SyncGold.copy(alpha = 0.78f) else accentColor.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            // Compact FX Header Strip with deck identifier, 1-4 / 5-8 page tabs, and Reset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${stringResource(R.string.fx_panel_title)} · $deckTag",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = accentColor
                    )
                    if (anyActive) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(SyncGold)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PagerGroupIndicator(
                        labels = listOf("1-4", "5-8"),
                        currentPage = pagerState.currentPage,
                        accentColor = accentColor,
                        testTagPrefix = "fx_page_$suffix",
                        onSelectPage = { page ->
                            coroutineScope.launch { pagerState.animateScrollToPage(page) }
                        }
                    )

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (anyActive) SyncGold.copy(alpha = 0.22f) else ElevatedControl)
                            .border(
                                1.dp,
                                if (anyActive) SyncGold.copy(alpha = 0.75f) else HairlineBorder,
                                RoundedCornerShape(4.dp)
                            )
                            .clickable { onResetAllFx() }
                            .testTag("fx_reset_$suffix")
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.action_reset),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 6.5.sp),
                            color = if (anyActive) Color.White else TextSecondary
                        )
                    }
                }
            }

            // Swipeable 2-page pager: 4 large knobs (2x2) on Page 0, other 4 large knobs (2x2) on Page 1
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("fx_pager_$suffix")
            ) { page ->
                val startIndex = page * 4
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (rowIdx in 0..1) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (colIdx in 0..1) {
                                val spec = FX_KNOB_SPECS[startIndex + rowIdx * 2 + colIdx]
                                val value = deck.fx.valueAt(spec.index)
                                val isActive = !deck.fx.isNeutralAt(spec.index)
                                RotaryFxKnob(
                                    label = stringResource(spec.labelResId),
                                    value = value,
                                    isBipolarCenter = spec.isBipolarCenter,
                                    isActive = isActive,
                                    knobColor = spec.accentColor,
                                    onValueChange = { next -> onSetFxParam(spec.index, next) },
                                    onReset = { onResetFxParam(spec.index) },
                                    testTag = "fx_knob_${spec.index}_$suffix",
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RotaryFxKnob(
    label: String,
    value: Float,
    isBipolarCenter: Boolean,
    isActive: Boolean,
    knobColor: Color,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val currentVal by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnReset by rememberUpdatedState(onReset)

    val valueText = if (isBipolarCenter) {
        val diff = value - 0.5f
        when {
            abs(diff) < 0.015f -> "FLAT"
            diff < 0f -> "LP ${((-diff / 0.5f) * 100f).roundToInt()}%"
            else -> "HP ${((diff / 0.5f) * 100f).roundToInt()}%"
        }
    } else {
        "${(value * 100f).roundToInt()}%"
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isActive) knobColor.copy(alpha = 0.14f)
                else ElevatedControl.copy(alpha = 0.62f)
            )
            .border(
                width = if (isActive) 1.2.dp else 0.9.dp,
                color = if (isActive) knobColor.copy(alpha = 0.86f) else HairlineBorder.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .testTag(testTag)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label $valueText"
            }
            .pointerInput(Unit) {
                var lastTapTime = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPos = down.position
                    var prevPos = down.position
                    val slop = maxOf(viewConfiguration.touchSlop, 6.dp.toPx())
                    var isDragging = false
                    var yieldedToPager = false
                    var dragVal = currentVal

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val deltaFromStart = change.position - startPos
                        if (!isDragging && !yieldedToPager) {
                            val absX = abs(deltaFromStart.x)
                            val absY = abs(deltaFromStart.y)
                            if (absX > slop && absX > absY * 1.25f) {
                                // Predominantly horizontal swipe -> yield cleanly to HorizontalPager
                                yieldedToPager = true
                                break
                            } else if (absY > slop || hypot(absX, absY) > slop * 1.4f) {
                                isDragging = true
                            }
                        }
                        if (!change.pressed) {
                            if (isDragging) {
                                change.consume()
                            } else if (!yieldedToPager) {
                                change.consume()
                                val now = System.currentTimeMillis()
                                if (now - lastTapTime < 280L) {
                                    currentOnReset()
                                    lastTapTime = 0L
                                } else {
                                    lastTapTime = now
                                }
                            }
                            break
                        }
                        if (isDragging) {
                            val step = change.position - prevPos
                            change.consume()
                            val delta = -step.y + step.x * 0.35f
                            dragVal = (dragVal + delta / 130f).coerceIn(0f, 1f)
                            val snapped = if (isBipolarCenter && abs(dragVal - 0.5f) < 0.015f) {
                                0.5f
                            } else if (!isBipolarCenter && dragVal < 0.01f) {
                                0f
                            } else {
                                dragVal
                            }
                            currentOnValueChange(snapped)
                        }
                        prevPos = change.position
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = (size.minDimension * 0.11f).coerceIn(2.6.dp.toPx(), 4.2.dp.toPx())
                val arcRadius = ((size.minDimension / 2f) - strokeW * 1.15f).coerceAtLeast(8f)
                val topLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

                // Background 270-degree track arc
                drawArc(
                    color = Color(0xFF252E40),
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Active arc sweep
                if (isBipolarCenter) {
                    val sweepFromCenter = (value - 0.5f) * 270f
                    if (abs(sweepFromCenter) > 1.5f) {
                        drawArc(
                            color = knobColor,
                            startAngle = 270f,
                            sweepAngle = sweepFromCenter,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                } else {
                    val sweep = value * 270f
                    if (sweep > 1.5f) {
                        drawArc(
                            color = knobColor,
                            startAngle = 135f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                }

                // Knurled metallic inner cap
                val capRadius = (arcRadius * 0.72f).coerceAtLeast(6f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF2D3546), Color(0xFF151A24)),
                        center = center,
                        radius = capRadius
                    ),
                    radius = capRadius,
                    center = center
                )
                drawCircle(
                    color = if (isActive) knobColor.copy(alpha = 0.85f) else HairlineBorder,
                    radius = capRadius,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )

                // Pointer line
                val angleDeg = 135f + value * 270f
                val angleRad = (angleDeg * PI / 180.0)
                val tipX = center.x + (capRadius * 0.84f) * cos(angleRad).toFloat()
                val tipY = center.y + (capRadius * 0.84f) * sin(angleRad).toFloat()
                val baseX = center.x + (capRadius * 0.25f) * cos(angleRad).toFloat()
                val baseY = center.y + (capRadius * 0.25f) * sin(angleRad).toFloat()
                drawLine(
                    color = if (isActive) Color.White else TextSecondary,
                    start = Offset(baseX, baseY),
                    end = Offset(tipX, tipY),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Active LED dot in knob center
                if (isActive) {
                    drawCircle(
                        color = knobColor,
                        radius = (capRadius * 0.18f).coerceAtLeast(2.2f),
                        center = center
                    )
                }
            }
        }

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            ),
            color = if (isActive) knobColor else TextPrimary,
            maxLines = 1
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 7.2.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = if (isActive) Color.White else TextSecondary,
            maxLines = 1
        )
    }
}
