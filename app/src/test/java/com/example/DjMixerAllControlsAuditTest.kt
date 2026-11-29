package com.example

import android.app.Application
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.BuiltInTrackGenerator
import com.example.audio.DjAudioEngine
import com.example.model.CrossfaderCurve
import com.example.model.DeckFxState
import com.example.model.DeckId
import com.example.model.DeckPanelMode
import com.example.model.DeckUiState
import com.example.model.EqState
import com.example.model.FxTarget
import com.example.model.SamplerTarget
import com.example.model.StemIsolationMode
import com.example.ui.BottomPerformanceCrossfaderDock
import com.example.ui.CenterVerticalMixerColumn
import com.example.ui.DjMixerViewModel
import com.example.ui.SideTempoPitchContent
import com.example.ui.TopIndependentWideWaveformsSection
import com.example.ui.components.CrossfaderDock
import com.example.ui.components.DeckStageZone
import com.example.ui.components.TopPhaseAndStemsSection
import com.example.ui.theme.DeckACyan
import com.example.ui.theme.DeckBMagenta
import com.example.ui.theme.DjMixerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h400dp-land")
class DjMixerAllControlsAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun resetEngine() {
        DjAudioEngine.stopEngine()
        DjAudioEngine.crossfader = 0f
        DjAudioEngine.crossfaderCurve = CrossfaderCurve.SMOOTH
        DjAudioEngine.masterVolume = 1.0f
        DjAudioEngine.setFxModeEnabled(false)
        DjAudioEngine.setFxTargetMode(FxTarget.BOTH)
        DjAudioEngine.setSamplerModeEnabled(false)
        DjAudioEngine.setSamplerTargetMode(SamplerTarget.BOTH)

        val trackA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        val trackB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1])

        listOf(DjAudioEngine.deckA to trackA, DjAudioEngine.deckB to trackB).forEach { (deck, track) ->
            if (deck.isTempoLocked) deck.toggleTempoLock()
            if (deck.isPitchLocked) deck.togglePitchLock()
            deck.loadTrack(track)
            deck.clearSync()
            deck.updateTempo(0f)
            deck.updatePitch(0f)
            deck.updateVolume(0.85f)
            deck.updateEq(EqState())
            deck.resetFx()
            deck.samplerEngine.reset()
            deck.setPlaybackActive(false)
            deck.seekNormalized(0.25f)
            for (slot in 0 until 8) {
                deck.clearHotCue(slot)
            }
            if (deck.isLoopActive && deck.activeLoopBeats != null) {
                deck.toggleBeatLoop(deck.activeLoopBeats!!)
            }
            deck.stemMode = StemIsolationMode.FULL
            deck.aiStemMask = com.example.model.AiStemMask()
        }
    }

    @Before
    fun setUp() {
        resetEngine()
    }

    @After
    fun tearDown() {
        resetEngine()
    }

    @Test
    fun `top bar buttons and centered chronometer occupy full available width and height without overlap`() {
        var deckA by mutableStateOf(DeckUiState(deckId = DeckId.A, durationMs = 120_000L))
        var deckB by mutableStateOf(DeckUiState(deckId = DeckId.B, durationMs = 120_000L))
        var quickLoadedA = 0
        var quickLoadedB = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            DjMixerTheme {
                Box(
                    modifier = Modifier
                        .size(width = 830.dp, height = 40.dp)
                        .testTag("top_bar_host")
                ) {
                    TopPhaseAndStemsSection(
                        deckA = deckA,
                        deckB = deckB,
                        onToggleStemMode = { id, mode ->
                            if (id == DeckId.A) {
                                deckA = deckA.copy(
                                    stemMode = if (deckA.stemMode == mode) StemIsolationMode.FULL else mode
                                )
                            } else {
                                deckB = deckB.copy(
                                    stemMode = if (deckB.stemMode == mode) StemIsolationMode.FULL else mode
                                )
                            }
                        },
                        onToggleAiStemPart = { _, _ -> },
                        onQuickPickDeckA = { quickLoadedA++ },
                        onQuickPickDeckB = { quickLoadedB++ },
                        onToggleTopWaveform = { id ->
                            if (id == DeckId.A) {
                                deckA = deckA.copy(isTopWaveformVisible = !deckA.isTopWaveformVisible)
                            } else {
                                deckB = deckB.copy(isTopWaveformVisible = !deckB.isTopWaveformVisible)
                            }
                        },
                        onSeekDeck = { id, progress ->
                            if (id == DeckId.A) {
                                deckA = deckA.copy(progress = progress)
                            } else {
                                deckB = deckB.copy(progress = progress)
                            }
                        }
                    )
                }
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()

        val hostBounds = composeTestRule.onNodeWithTag("top_bar_host").fetchSemanticsNode().boundsInRoot
        val aPlus = composeTestRule.onNodeWithTag("quick_load_file_a").fetchSemanticsNode().boundsInRoot
        val aVoc = composeTestRule.onNodeWithTag("stem_button_acapella").fetchSemanticsNode().boundsInRoot
        val aInst = composeTestRule.onNodeWithTag("stem_button_instrumental").fetchSemanticsNode().boundsInRoot
        val aStem = composeTestRule.onNodeWithTag("stem_button_ai_stems").fetchSemanticsNode().boundsInRoot
        val waveToggleA = composeTestRule.onNodeWithTag("wave_toggle_a").fetchSemanticsNode().boundsInRoot
        val samplerBtn = composeTestRule.onNodeWithTag("shared_sampler_button").fetchSemanticsNode().boundsInRoot
        val meter = composeTestRule.onNodeWithTag("symmetrical_phase_meter").fetchSemanticsNode().boundsInRoot
        val fxBtn = composeTestRule.onNodeWithTag("shared_fx_button").fetchSemanticsNode().boundsInRoot
        val waveToggleB = composeTestRule.onNodeWithTag("wave_toggle_b").fetchSemanticsNode().boundsInRoot
        val bVoc = composeTestRule.onNodeWithTag("stem_button_acapella_b").fetchSemanticsNode().boundsInRoot
        val bInst = composeTestRule.onNodeWithTag("stem_button_instrumental_b").fetchSemanticsNode().boundsInRoot
        val bStem = composeTestRule.onNodeWithTag("stem_button_ai_stems_b").fetchSemanticsNode().boundsInRoot
        val bPlus = composeTestRule.onNodeWithTag("quick_load_file_b").fetchSemanticsNode().boundsInRoot

        // Full width occupancy: first button touches left edge, last button touches right edge
        assertEquals(hostBounds.left, aPlus.left, 2f)
        assertEquals(hostBounds.right, bPlus.right, 2f)

        // Full top-bar height occupancy across buttons, wave toggles, sampler, FX & chronometer
        assertEquals(aPlus.height, meter.height, 1.5f)
        assertEquals(waveToggleA.height, meter.height, 1.5f)
        assertEquals(waveToggleB.height, meter.height, 1.5f)
        assertEquals(samplerBtn.height, meter.height, 1.5f)
        assertEquals(fxBtn.height, meter.height, 1.5f)
        assertEquals(aStem.height, meter.height, 1.5f)
        assertEquals(bStem.height, meter.height, 1.5f)
        assertTrue("Expected expanded top bar height >= 28dp, got ${meter.height}", meter.height >= 28f)
        assertTrue("Expected smaller centered chronometer width <= 128dp, got ${meter.width}", meter.width <= 128f)
        assertTrue("Expected enlarged A+ width >= 54dp, got ${aPlus.width}", aPlus.width >= 54f)
        assertTrue("Expected enlarged B+ width >= 54dp, got ${bPlus.width}", bPlus.width >= 54f)

        // Strict left-to-right non-overlap across the entire top bar:
        // [A+] [Vocal] [Instrumental] [Stems IA] [Wave A] [Sampler] [Chronometer] [FX] [Wave B] [Stems IA] [Instrumental] [Vocal] [B+]
        val ordered = listOf(
            aPlus, aVoc, aInst, aStem, waveToggleA,
            samplerBtn, meter, fxBtn,
            waveToggleB, bStem, bInst, bVoc, bPlus
        )
        for (i in 0 until ordered.lastIndex) {
            assertTrue(
                "Overlap detected between index $i (${ordered[i]}) and ${i + 1} (${ordered[i + 1]})",
                ordered[i].right <= ordered[i + 1].left + 0.5f
            )
        }

        // Chronometer sits horizontally centered in the top bar
        val hostCenterX = (hostBounds.left + hostBounds.right) * 0.5f
        val meterCenterX = (meter.left + meter.right) * 0.5f
        assertEquals(hostCenterX, meterCenterX, 2f)

        // Quick load buttons route exclusively to their own deck
        composeTestRule.onNodeWithTag("quick_load_file_a").performClick()
        assertEquals(1, quickLoadedA)
        assertEquals(0, quickLoadedB)

        composeTestRule.onNodeWithTag("quick_load_file_b").performClick()
        assertEquals(1, quickLoadedA)
        assertEquals(1, quickLoadedB)

        // Activate STEM on both decks and verify 4 inline toggles fill full wing width with zero overlap
        composeTestRule.onNodeWithTag("stem_button_ai_stems").performClick()
        composeTestRule.onNodeWithTag("stem_button_ai_stems_b").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        val vA = composeTestRule.onNodeWithTag("ai_stem_vocals").fetchSemanticsNode().boundsInRoot
        val dA = composeTestRule.onNodeWithTag("ai_stem_drums").fetchSemanticsNode().boundsInRoot
        val baA = composeTestRule.onNodeWithTag("ai_stem_bass").fetchSemanticsNode().boundsInRoot
        val mA = composeTestRule.onNodeWithTag("ai_stem_melody").fetchSemanticsNode().boundsInRoot
        val orderedAiA = listOf(aPlus, vA, dA, baA, mA, aStem, waveToggleA, meter)
        for (i in 0 until orderedAiA.lastIndex) {
            assertTrue(
                "Overlap in AI stem mode A at index $i",
                orderedAiA[i].right <= orderedAiA[i + 1].left + 0.5f
            )
        }

        // Toggle Deck A waveform visibility ON -> hides Deck A stems, shows navigable waveform A, preserves Deck A stemMode & Deck B stems
        composeTestRule.onNodeWithTag("wave_toggle_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        composeTestRule.onNodeWithTag("top_nav_waveform_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_ai_stems").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ai_stem_vocals").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stem_button_ai_stems_b").assertIsDisplayed()
        assertEquals(StemIsolationMode.AI_STEMS, deckA.stemMode)

        // Navigable waveform fits cleanly between A+ and wave_toggle_a without shifting adjacent controls
        val navWaveA = composeTestRule.onNodeWithTag("top_nav_waveform_a").fetchSemanticsNode().boundsInRoot
        assertTrue(aPlus.right <= navWaveA.left + 0.5f)
        assertTrue(navWaveA.right <= waveToggleA.left + 0.5f)

        // Tap/drag on navigable waveform seeks Deck A without touching Deck B
        composeTestRule.onNodeWithTag("top_nav_waveform_a").performTouchInput { swipeRight() }
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue("Expected Deck A progress > 0.5 after waveform seek, got ${deckA.progress}", deckA.progress > 0.5f)
        assertEquals(0f, deckB.progress, 0.01f)

        // Toggle Deck A waveform visibility OFF -> restores AI stem buttons in their exact active state
        composeTestRule.onNodeWithTag("wave_toggle_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        composeTestRule.onNodeWithTag("top_nav_waveform_a").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stem_button_ai_stems").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_stem_vocals").assertIsDisplayed()
        assertEquals(StemIsolationMode.AI_STEMS, deckA.stemMode)
    }

    @Test
    fun `overlay selector bar cue loop and fx panels absorb unconsumed drags so touches never leak to turntable underneath`() {
        var leakedDragsToTurntable = 0
        var deckA by mutableStateOf(DeckUiState(deckId = DeckId.A, panelMode = DeckPanelMode.CUE))
        var showFx by mutableStateOf(false)

        composeTestRule.setContent {
            DjMixerTheme {
                Box(
                    modifier = Modifier
                        .size(width = 280.dp, height = 220.dp)
                        .testTag("underlying_turntable_mock")
                        .pointerInput(Unit) {
                            detectDragGestures { _, _ ->
                                leakedDragsToTurntable++
                            }
                        }
                ) {
                    DeckStageZone(
                        deck = deckA,
                        accentColor = DeckACyan,
                        isLeftDeck = true,
                        onSelectMode = { deckA = deckA.copy(panelMode = it) },
                        onTriggerOrSetHotCue = {},
                        onDeleteHotCue = {},
                        onToggleBeatLoop = {},
                        showFxPanel = showFx,
                        onSetFxParam = { _, _ -> },
                        onResetFxParam = {},
                        onResetAllFx = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // Drag on top mode selector bar -> must NOT bleed through to turntable
        composeTestRule.onNodeWithTag("panel_tab_cue_a").performTouchInput { swipeUp() }
        // Drag on CUE panel border/surface -> must NOT bleed through
        composeTestRule.onNodeWithTag("cue_panel_a").performTouchInput {
            down(Offset(left + 4f, top + 6f))
            moveBy(Offset(40f, 30f))
            up()
        }

        // Switch to LOOP mode and drag on LOOP panel border -> must NOT bleed through
        composeTestRule.onNodeWithTag("panel_tab_loop_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("loop_panel_a").performTouchInput {
            down(Offset(left + 4f, top + 6f))
            moveBy(Offset(40f, 30f))
            up()
        }

        // Switch to FX mode and drag on FX panel border -> must NOT bleed through
        composeTestRule.runOnIdle { showFx = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fx_panel_a").performTouchInput {
            down(Offset(left + 4f, top + 6f))
            moveBy(Offset(40f, 30f))
            up()
        }

        assertEquals(
            "Unconsumed drags on overlay panels must never leak to underlying libGDX turntable",
            0,
            leakedDragsToTurntable
        )
    }

    @Test
    fun `every individual deck A deck B and center control acts exclusively on its own target and runs simultaneously`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = DjMixerViewModel(app)

        // Ensure deterministic preloaded tracks on JVM without waiting on Dispatchers.Default race
        val trackA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        val trackB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1])
        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)
        DjAudioEngine.deckA.seekNormalized(0.25f)
        DjAudioEngine.deckB.seekNormalized(0.25f)
        viewModel.setTempo(DeckId.A, 0f)
        viewModel.setTempo(DeckId.B, 0f)
        viewModel.setPitch(DeckId.A, 0f)
        viewModel.setPitch(DeckId.B, 0f)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            val state by viewModel.uiState.collectAsState()
            val showFxA = state.isFxModeEnabled &&
                (state.fxTarget == FxTarget.BOTH || state.fxTarget == FxTarget.DECK_A)
            val showFxB = state.isFxModeEnabled &&
                (state.fxTarget == FxTarget.BOTH || state.fxTarget == FxTarget.DECK_B)
            val showSamplerA = state.isSamplerModeEnabled &&
                (state.samplerTarget == SamplerTarget.BOTH || state.samplerTarget == SamplerTarget.DECK_A)
            val showSamplerB = state.isSamplerModeEnabled &&
                (state.samplerTarget == SamplerTarget.BOTH || state.samplerTarget == SamplerTarget.DECK_B)

            DjMixerTheme {
                Column(modifier = Modifier.size(width = 830.dp, height = 390.dp)) {
                    TopPhaseAndStemsSection(
                        deckA = state.deckA,
                        deckB = state.deckB,
                        onToggleStemMode = viewModel::toggleStemMode,
                        onToggleAiStemPart = viewModel::toggleAiStemPart,
                        onQuickPickDeckA = { viewModel.openCrate(DeckId.A) },
                        onQuickPickDeckB = { viewModel.openCrate(DeckId.B) },
                        isFxModeEnabled = state.isFxModeEnabled,
                        fxTarget = state.fxTarget,
                        onToggleFxMode = viewModel::toggleFxMode,
                        onSelectFxTarget = viewModel::setFxTarget,
                        isSamplerModeEnabled = state.isSamplerModeEnabled,
                        samplerTarget = state.samplerTarget,
                        onToggleSamplerMode = viewModel::toggleSamplerMode,
                        onSelectSamplerTarget = viewModel::setSamplerTarget,
                        onToggleTopWaveform = viewModel::toggleTopBarWaveform,
                        onSeekDeck = viewModel::seekDeck
                    )

                    TopIndependentWideWaveformsSection(
                        state = state,
                        onTogglePlay = viewModel::togglePlay,
                        onSeekDeck = viewModel::seekDeck,
                        onLoadDeck = viewModel::openCrate,
                        onToggleLoop = viewModel::toggleLoop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        SideTempoPitchContent(
                            deck = state.deckA,
                            accentColor = DeckACyan,
                            onTempoChange = { viewModel.setTempo(DeckId.A, it) },
                            onResetTempo = { viewModel.resetTempo(DeckId.A) },
                            onPitchChange = { viewModel.setPitch(DeckId.A, it) },
                            onResetPitch = { viewModel.resetPitch(DeckId.A) },
                            onToggleTempoLock = { viewModel.toggleTempoLock(DeckId.A) },
                            onTogglePitchLock = { viewModel.togglePitchLock(DeckId.A) },
                            modifier = Modifier.size(width = 76.dp, height = 220.dp)
                        )

                        DeckStageZone(
                            deck = state.deckA,
                            accentColor = DeckACyan,
                            isLeftDeck = true,
                            onSelectMode = { viewModel.setDeckPanelMode(DeckId.A, it) },
                            onTriggerOrSetHotCue = { viewModel.triggerOrSetHotCue(DeckId.A, it) },
                            onDeleteHotCue = { viewModel.clearHotCue(DeckId.A, it) },
                            onToggleBeatLoop = { viewModel.toggleBeatLoop(DeckId.A, it) },
                            showFxPanel = showFxA,
                            onSetFxParam = { idx, v -> viewModel.setFxParam(DeckId.A, idx, v) },
                            onResetFxParam = { idx -> viewModel.resetFxParam(DeckId.A, idx) },
                            onResetAllFx = { viewModel.resetDeckFx(DeckId.A) },
                            showSamplerPanel = showSamplerA,
                            onTriggerSamplerPad = { padIdx -> viewModel.triggerSamplerPad(DeckId.A, padIdx) },
                            modifier = Modifier
                                .weight(1f)
                                .height(220.dp)
                        )

                        CenterVerticalMixerColumn(
                            state = state,
                            viewModel = viewModel,
                            modifier = Modifier.size(width = 274.dp, height = 220.dp)
                        )

                        DeckStageZone(
                            deck = state.deckB,
                            accentColor = DeckBMagenta,
                            isLeftDeck = false,
                            onSelectMode = { viewModel.setDeckPanelMode(DeckId.B, it) },
                            onTriggerOrSetHotCue = { viewModel.triggerOrSetHotCue(DeckId.B, it) },
                            onDeleteHotCue = { viewModel.clearHotCue(DeckId.B, it) },
                            onToggleBeatLoop = { viewModel.toggleBeatLoop(DeckId.B, it) },
                            showFxPanel = showFxB,
                            onSetFxParam = { idx, v -> viewModel.setFxParam(DeckId.B, idx, v) },
                            onResetFxParam = { idx -> viewModel.resetFxParam(DeckId.B, idx) },
                            onResetAllFx = { viewModel.resetDeckFx(DeckId.B) },
                            showSamplerPanel = showSamplerB,
                            onTriggerSamplerPad = { padIdx -> viewModel.triggerSamplerPad(DeckId.B, padIdx) },
                            modifier = Modifier
                                .weight(1f)
                                .height(220.dp)
                        )

                        SideTempoPitchContent(
                            deck = state.deckB,
                            accentColor = DeckBMagenta,
                            onTempoChange = { viewModel.setTempo(DeckId.B, it) },
                            onResetTempo = { viewModel.resetTempo(DeckId.B) },
                            onPitchChange = { viewModel.setPitch(DeckId.B, it) },
                            onResetPitch = { viewModel.resetPitch(DeckId.B) },
                            onToggleTempoLock = { viewModel.toggleTempoLock(DeckId.B) },
                            onTogglePitchLock = { viewModel.togglePitchLock(DeckId.B) },
                            modifier = Modifier.size(width = 76.dp, height = 220.dp)
                        )
                    }

                    BottomPerformanceCrossfaderDock(
                        state = state,
                        viewModel = viewModel,
                        padHeight = 38.dp
                    )
                }
            }
        }

        fun tick(ms: Long = 80L) {
            composeTestRule.mainClock.advanceTimeBy(ms)
        }
        tick(150L)

        // 1. TOP BAR CRATE & LOAD CHIPS: A+ / LOAD A / B+ / LOAD B
        composeTestRule.onNodeWithTag("quick_load_file_a").performClick(); tick()
        assertEquals(DeckId.A, viewModel.uiState.value.activeCrateDeck)
        viewModel.closeCrate()
        composeTestRule.onNodeWithTag("quick_load_file_b").performClick(); tick()
        assertEquals(DeckId.B, viewModel.uiState.value.activeCrateDeck)
        viewModel.closeCrate()

        composeTestRule.onNodeWithTag("load_button_a").performClick(); tick()
        assertEquals(DeckId.A, viewModel.uiState.value.activeCrateDeck)
        viewModel.closeCrate()
        composeTestRule.onNodeWithTag("load_button_b").performClick(); tick()
        assertEquals(DeckId.B, viewModel.uiState.value.activeCrateDeck)
        viewModel.closeCrate()

        // 2. TOP WAVEFORMS: Tap toggles play only on tapped deck; Long press opens crate; Drag seeks; Loop chip toggles loop
        val posBeforeSeekA = viewModel.uiState.value.deckA.positionMs
        composeTestRule.onNodeWithTag("waveform_channel_a").performTouchInput { swipeLeft() }; tick()
        assertNotEquals(posBeforeSeekA, viewModel.uiState.value.deckA.positionMs)

        composeTestRule.onNodeWithTag("waveform_channel_b").performTouchInput { longClick() }; tick()
        assertEquals(DeckId.B, viewModel.uiState.value.activeCrateDeck)
        viewModel.closeCrate()

        composeTestRule.onNodeWithTag("loop_button_a").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.isLoopActive)
        assertFalse(viewModel.uiState.value.deckB.isLoopActive)
        composeTestRule.onNodeWithTag("loop_button_b").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckB.isLoopActive)
        composeTestRule.onNodeWithTag("loop_button_a").performClick(); tick()
        composeTestRule.onNodeWithTag("loop_button_b").performClick(); tick()

        // 3. PLAY / CUE / SYNC BUTTONS (A & B independently, then both playing simultaneously)
        composeTestRule.onNodeWithTag("play_button_a").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.isPlaying)
        assertFalse(viewModel.uiState.value.deckB.isPlaying)

        composeTestRule.onNodeWithTag("play_button_b").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.isPlaying)
        assertTrue(viewModel.uiState.value.deckB.isPlaying)

        // Sync B to A -> B syncs without affecting A's playing state
        composeTestRule.onNodeWithTag("sync_button_b").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckB.isSyncActive)
        assertFalse(viewModel.uiState.value.deckA.isSyncActive)
        assertEquals(viewModel.uiState.value.deckA.effectiveBpm, viewModel.uiState.value.deckB.effectiveBpm, 0.2f)

        // Sync A to B independently -> A takes sync without stopping B
        composeTestRule.onNodeWithTag("sync_button_a").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.isSyncActive)
        assertFalse(viewModel.uiState.value.deckB.isSyncActive)
        assertTrue(viewModel.uiState.value.deckB.isPlaying)

        // CUE button on A pauses/returns A to cue while B keeps playing uninterrupted
        composeTestRule.onNodeWithTag("cue_button_a").performClick(); tick()
        assertFalse(viewModel.uiState.value.deckA.isPlaying)
        assertTrue(viewModel.uiState.value.deckB.isPlaying)

        // Resume A so BOTH decks play simultaneously while we test all mixer, stem, cue, loop & FX controls
        composeTestRule.onNodeWithTag("play_button_a").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.isPlaying && viewModel.uiState.value.deckB.isPlaying)

        // 4. STEM CONTROLS (A & B independently, without interference between decks)
        composeTestRule.onNodeWithTag("stem_button_acapella").performClick(); tick()
        composeTestRule.onNodeWithTag("stem_button_instrumental_b").performClick(); tick()
        assertEquals(StemIsolationMode.ACAPELLA, viewModel.uiState.value.deckA.stemMode)
        assertEquals(StemIsolationMode.INSTRUMENTAL, viewModel.uiState.value.deckB.stemMode)

        composeTestRule.onNodeWithTag("stem_button_ai_stems").performClick(); tick(200L)
        composeTestRule.onNodeWithTag("ai_stem_drums").performClick(); tick()
        composeTestRule.onNodeWithTag("ai_stem_bass").performClick(); tick()
        assertEquals(StemIsolationMode.AI_STEMS, viewModel.uiState.value.deckA.stemMode)
        assertFalse(viewModel.uiState.value.deckA.aiStemMask.drumsEnabled)
        assertFalse(viewModel.uiState.value.deckA.aiStemMask.bassEnabled)
        // Deck B remains INSTRUMENTAL and all AI mask flags untouched
        assertEquals(StemIsolationMode.INSTRUMENTAL, viewModel.uiState.value.deckB.stemMode)
        assertTrue(viewModel.uiState.value.deckB.aiStemMask.drumsEnabled)

        composeTestRule.onNodeWithTag("stem_button_ai_stems_b").performClick(); tick(200L)
        composeTestRule.onNodeWithTag("ai_stem_vocals_b").performClick(); tick()
        composeTestRule.onNodeWithTag("ai_stem_melody_b").performClick(); tick()
        assertFalse(viewModel.uiState.value.deckB.aiStemMask.vocalsEnabled)
        assertFalse(viewModel.uiState.value.deckB.aiStemMask.melodyEnabled)
        assertTrue(viewModel.uiState.value.deckA.aiStemMask.vocalsEnabled)

        // Toggle top-bar navigable waveform independently on Deck A while AI_STEMS is active, then restore stems intact
        composeTestRule.onNodeWithTag("wave_toggle_a").performClick(); tick(150L)
        assertTrue(viewModel.uiState.value.deckA.isTopWaveformVisible)
        assertFalse(viewModel.uiState.value.deckB.isTopWaveformVisible)
        composeTestRule.onNodeWithTag("top_nav_waveform_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_stem_vocals").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ai_stem_vocals_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("top_nav_waveform_a").performTouchInput { swipeRight() }; tick(150L)
        assertTrue(viewModel.uiState.value.deckA.progress > 0.4f)
        composeTestRule.onNodeWithTag("wave_toggle_a").performClick(); tick(150L)
        assertFalse(viewModel.uiState.value.deckA.isTopWaveformVisible)
        composeTestRule.onNodeWithTag("ai_stem_vocals").assertIsDisplayed()
        assertEquals(StemIsolationMode.AI_STEMS, viewModel.uiState.value.deckA.stemMode)
        assertFalse(viewModel.uiState.value.deckA.aiStemMask.drumsEnabled)

        // Toggle top-bar navigable waveform independently on Deck B, seek, then restore stems intact
        composeTestRule.onNodeWithTag("wave_toggle_b").performClick(); tick(150L)
        assertTrue(viewModel.uiState.value.deckB.isTopWaveformVisible)
        composeTestRule.onNodeWithTag("top_nav_waveform_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("top_nav_waveform_b").performTouchInput { swipeRight() }; tick(150L)
        assertTrue(viewModel.uiState.value.deckB.progress > 0.4f)
        composeTestRule.onNodeWithTag("wave_toggle_b").performClick(); tick(150L)
        assertFalse(viewModel.uiState.value.deckB.isTopWaveformVisible)
        composeTestRule.onNodeWithTag("ai_stem_vocals_b").assertIsDisplayed()

        // Turn off STEM A & B -> Vocal/Instrumental restore cleanly
        composeTestRule.onNodeWithTag("stem_button_ai_stems").performClick(); tick(200L)
        composeTestRule.onNodeWithTag("stem_button_ai_stems_b").performClick(); tick(200L)
        assertEquals(StemIsolationMode.FULL, viewModel.uiState.value.deckA.stemMode)
        assertEquals(StemIsolationMode.FULL, viewModel.uiState.value.deckB.stemMode)

        // 5. STAGE TABS & ALL 8 CUE PADS + ALL 10 LOOP PADS ON BOTH DECKS
        composeTestRule.onNodeWithTag("panel_tab_cue_a").performClick(); tick(300L)
        composeTestRule.onNodeWithTag("panel_tab_loop_b").performClick(); tick(300L)
        assertEquals(DeckPanelMode.CUE, viewModel.uiState.value.deckA.panelMode)
        assertEquals(DeckPanelMode.LOOP, viewModel.uiState.value.deckB.panelMode)

        // CUE 1..4 on Deck A
        for (pad in 1..4) {
            composeTestRule.onNodeWithTag("hot_cue_${pad}_a").performClick()
        }
        tick(400L)
        assertTrue((0..3).all { viewModel.uiState.value.deckA.hotCues[it].isActive })
        // Double-tap clears pad 1 exclusively
        composeTestRule.onNodeWithTag("hot_cue_1_a").performTouchInput { doubleClick() }
        tick(400L)
        assertFalse(viewModel.uiState.value.deckA.hotCues[0].isActive)
        assertTrue(viewModel.uiState.value.deckA.hotCues[1].isActive)
        assertTrue(viewModel.uiState.value.deckB.hotCues.all { !it.isActive })

        // CUE 5..8 on Deck A (page 1)
        composeTestRule.onNodeWithTag("cue_page_a_1").performClick(); tick(350L)
        for (pad in 5..8) {
            composeTestRule.onNodeWithTag("hot_cue_${pad}_a").performClick()
        }
        tick(400L)
        assertTrue((4..7).all { viewModel.uiState.value.deckA.hotCues[it].isActive })

        // LOOP 1..6 and 7..10 on Deck B without altering Deck A
        for (pad in 1..6) {
            composeTestRule.onNodeWithTag("loop_pad_${pad}_b").performClick(); tick()
            assertTrue(viewModel.uiState.value.deckB.isLoopActive)
            assertFalse(viewModel.uiState.value.deckA.isLoopActive)
        }
        composeTestRule.onNodeWithTag("loop_page_b_1").performClick(); tick(350L)
        for (pad in 7..10) {
            composeTestRule.onNodeWithTag("loop_pad_${pad}_b").performClick(); tick()
            assertTrue(viewModel.uiState.value.deckB.isLoopActive)
        }
        // Second tap on active pad 10 turns loop B off
        composeTestRule.onNodeWithTag("loop_pad_10_b").performClick(); tick()
        assertFalse(viewModel.uiState.value.deckB.isLoopActive)

        // 6. SHARED FX BUTTON + ALL 8 FX KNOBS ON BOTH DECKS + INDEPENDENT RESET
        composeTestRule.onNodeWithTag("shared_fx_button").performClick(); tick(350L)
        assertTrue(viewModel.uiState.value.isFxModeEnabled)
        assertEquals(FxTarget.BOTH, viewModel.uiState.value.fxTarget)

        // Adjust Knobs 0..3 on Page 0 of Deck A (leave Deck B untouched)
        for (k in 0..3) {
            composeTestRule.onNodeWithTag("fx_knob_${k}_a").performTouchInput { swipeUp() }; tick()
            assertFalse("Expected Deck A FX $k non-neutral", viewModel.uiState.value.deckA.fx.isNeutralAt(k))
            assertTrue("Expected Deck B FX $k still neutral", viewModel.uiState.value.deckB.fx.isNeutralAt(k))
        }
        // Adjust Knobs 4..7 on Page 1 of Deck A
        composeTestRule.onNodeWithTag("fx_page_a_1").performClick(); tick(350L)
        for (k in 4..7) {
            composeTestRule.onNodeWithTag("fx_knob_${k}_a").performTouchInput { swipeUp() }; tick()
            assertFalse("Expected Deck A FX $k non-neutral", viewModel.uiState.value.deckA.fx.isNeutralAt(k))
            assertTrue("Expected Deck B FX $k still neutral", viewModel.uiState.value.deckB.fx.isNeutralAt(k))
        }
        // Adjust Knob 2 on Deck B -> affects Deck B only
        composeTestRule.onNodeWithTag("fx_knob_2_b").performTouchInput { swipeUp() }; tick()
        assertFalse(viewModel.uiState.value.deckB.fx.isNeutralAt(2))

        // Reset all FX on Deck A -> Deck B FX 2 stays active!
        composeTestRule.onNodeWithTag("fx_reset_a").performClick(); tick()
        assertFalse(viewModel.uiState.value.deckA.fx.hasAnyActive())
        assertFalse(viewModel.uiState.value.deckB.fx.isNeutralAt(2))

        // Slide FX left -> DECK_A only (Deck B restores LOOP), slide right -> DECK_B only (Deck A restores CUE), tap -> OFF
        composeTestRule.onNodeWithTag("shared_fx_button").performTouchInput { swipeLeft() }; tick(350L)
        assertEquals(FxTarget.DECK_A, viewModel.uiState.value.fxTarget)
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()

        composeTestRule.onNodeWithTag("shared_fx_button").performTouchInput { swipeRight() }; tick(350L)
        assertEquals(FxTarget.DECK_B, viewModel.uiState.value.fxTarget)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()

        composeTestRule.onNodeWithTag("shared_fx_button").performClick(); tick(350L)
        assertFalse(viewModel.uiState.value.isFxModeEnabled)

        // 6B. SHARED ASSIGNABLE SAMPLER BUTTON + 12 PADS (2x6 swipe) ON BOTH / A / B
        composeTestRule.onNodeWithTag("shared_sampler_button").performClick(); tick(350L)
        assertTrue(viewModel.uiState.value.isSamplerModeEnabled)
        assertEquals(SamplerTarget.BOTH, viewModel.uiState.value.samplerTarget)
        composeTestRule.onNodeWithTag("sampler_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sampler_panel_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sampler_pad_1_a").assertIsDisplayed().performClick(); tick()
        assertTrue((viewModel.uiState.value.deckA.activeSamplerMask and 1) != 0)
        assertEquals(0, viewModel.uiState.value.deckB.activeSamplerMask)

        composeTestRule.onNodeWithTag("sampler_page_a_1").performClick(); tick(350L)
        composeTestRule.onNodeWithTag("sampler_pad_7_a").assertIsDisplayed()

        composeTestRule.onNodeWithTag("shared_sampler_button").performTouchInput { swipeLeft() }; tick(350L)
        assertEquals(SamplerTarget.DECK_A, viewModel.uiState.value.samplerTarget)
        composeTestRule.onNodeWithTag("sampler_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()

        composeTestRule.onNodeWithTag("shared_sampler_button").performTouchInput { swipeRight() }; tick(350L)
        assertEquals(SamplerTarget.DECK_B, viewModel.uiState.value.samplerTarget)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sampler_panel_b").assertIsDisplayed()

        composeTestRule.onNodeWithTag("shared_sampler_button").performClick(); tick(350L)
        assertFalse(viewModel.uiState.value.isSamplerModeEnabled)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()

        // 7. CENTER VERTICAL MIXER: Master Booster, VOL 1, VOL 2, EQ High/Mid/Low + Mute A & B
        composeTestRule.onNodeWithTag("master_booster_slider").performTouchInput { swipeRight() }; tick()
        assertTrue(
            "Expected masterVolume > 1.2f, got ${viewModel.uiState.value.masterVolume}",
            viewModel.uiState.value.masterVolume > 1.2f
        )
        composeTestRule.onNodeWithTag("master_booster_slider").performTouchInput { doubleClick() }; tick()
        assertEquals(1.0f, viewModel.uiState.value.masterVolume, 0.01f)

        composeTestRule.onNodeWithTag("volume_fader_a").performTouchInput { swipeDown() }; tick()
        val volA = viewModel.uiState.value.deckA.volume
        assertTrue("Expected VOL 1 < 0.85, got $volA", volA < 0.7f)
        assertEquals(0.85f, viewModel.uiState.value.deckB.volume, 0.01f)

        composeTestRule.onNodeWithTag("volume_fader_b").performTouchInput { swipeDown() }; tick()
        assertTrue(viewModel.uiState.value.deckB.volume < 0.7f)

        // Mute EQ Low on Deck A, Mute EQ High on Deck B -> completely isolated
        composeTestRule.onNodeWithTag("eq_low_a_mute").performClick(); tick()
        composeTestRule.onNodeWithTag("eq_high_b_mute").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.eq.lowKill)
        assertFalse(viewModel.uiState.value.deckB.eq.lowKill)
        assertTrue(viewModel.uiState.value.deckB.eq.highKill)
        assertFalse(viewModel.uiState.value.deckA.eq.highKill)

        // 8. OUTER SIDE PANELS: Tempo, Pitch, Tempo Lock, Pitch Lock (A & B independently)
        composeTestRule.onNodeWithTag("tempo_fader_a").performTouchInput { swipeUp() }; tick()
        assertTrue(viewModel.uiState.value.deckA.tempoPercent > 3f)
        composeTestRule.onNodeWithTag("tempo_lock_a").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckA.isTempoLocked)
        assertFalse(viewModel.uiState.value.deckB.isTempoLocked)

        composeTestRule.onNodeWithTag("pitch_fader_b").performTouchInput { swipeUp() }; tick()
        assertTrue(viewModel.uiState.value.deckB.pitchSemitones > 1f)
        composeTestRule.onNodeWithTag("pitch_lock_b").performClick(); tick()
        assertTrue(viewModel.uiState.value.deckB.isPitchLocked)
        assertFalse(viewModel.uiState.value.deckA.isPitchLocked)

        // 9. BOTTOM CROSSFADER & CURVE BUTTON
        composeTestRule.onNodeWithTag("crossfader_curve_button").performClick(); tick()
        assertEquals(CrossfaderCurve.SHARP, viewModel.uiState.value.crossfaderCurve)
        composeTestRule.onNodeWithTag("crossfader_curve_button").performClick(); tick()
        assertEquals(CrossfaderCurve.SMOOTH, viewModel.uiState.value.crossfaderCurve)

        composeTestRule.onNodeWithTag("crossfader_slider").performTouchInput { swipeRight() }; tick()
        assertTrue(viewModel.uiState.value.crossfader > 0.3f)
        composeTestRule.onNodeWithTag("crossfader_slider").performTouchInput { doubleClick() }; tick()
        assertEquals(0f, viewModel.uiState.value.crossfader, 0.01f)

        // Confirm BOTH decks remained playing simultaneously throughout mixer, stem, cue, loop, EQ & FX operations
        assertTrue(viewModel.uiState.value.deckA.isPlaying)
        assertTrue(viewModel.uiState.value.deckB.isPlaying)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `crossfader lighting synchronizes with playback volume center blink and extreme side full bar`() {
        var xf by mutableStateOf(0f)
        var playingA by mutableStateOf(false)
        var playingB by mutableStateOf(false)
        var volA by mutableStateOf(0.85f)
        var volB by mutableStateOf(0.85f)

        composeTestRule.setContent {
            DjMixerTheme {
                Box(modifier = Modifier.size(width = 320.dp, height = 80.dp)) {
                    CrossfaderDock(
                        crossfader = xf,
                        curve = CrossfaderCurve.SMOOTH,
                        onCrossfaderChange = { xf = it },
                        onResetCenter = { xf = 0f },
                        onToggleCurve = {},
                        isDeckAPlaying = playingA,
                        isDeckBPlaying = playingB,
                        deckAVolume = volA,
                        deckBVolume = volB,
                        deckAVu = if (playingA) 0.7f else 0f,
                        deckBVu = if (playingB) 0.7f else 0f
                    )
                }
            }
        }

        fun assertXfLightState(expected: String) {
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("crossfader_slider").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected)
            )
        }

        // 1. Neither deck playing -> bar completely off
        assertXfLightState("APAGADO")

        // 2. Deck A playing, centered -> Deck A blinks
        playingA = true
        assertXfLightState("PARPADEO A")

        // 3. Volume A reduced to 0 -> bar stays off even though transport plays
        volA = 0f
        assertXfLightState("APAGADO")
        volA = 0.85f

        // 4. Deck B playing only, centered -> Deck B blinks
        playingA = false
        playingB = true
        assertXfLightState("PARPADEO B")

        // 5. Both decks playing & sounding, centered -> both blink
        playingA = true
        assertXfLightState("PARPADEO A+B")

        // 6. Extreme left -> Deck A full bar color (and Deck B silenced)
        xf = -1.0f
        assertXfLightState("PLATO A COMPLETO")

        // 7. Extreme right -> Deck B full bar color (and Deck A silenced)
        xf = 1.0f
        assertXfLightState("PLATO B COMPLETO")

        // 8. Extreme left while Deck A is paused and Deck B plays -> opposite silenced, bar off
        playingA = false
        playingB = true
        xf = -1.0f
        assertXfLightState("APAGADO")
    }
}
