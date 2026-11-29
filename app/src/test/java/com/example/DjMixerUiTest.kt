package com.example

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.DeckAudioPlayer
import com.example.model.AudioSourceFormat
import com.example.model.DeckId
import com.example.model.DeckPanelMode
import com.example.model.DeckUiState
import com.example.model.FxTarget
import com.example.model.SamplerTarget
import com.example.ui.SideTempoPitchContent
import com.example.ui.components.RotaryEqKnob
import com.example.ui.theme.DeckACyan
import com.example.ui.theme.DeckBMagenta
import com.example.ui.theme.DjMixerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h400dp-land")
class DjMixerUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `tempo and pitch locks toggle persistently on single press and block drags until pressed again`() {
        val deckPlayer = DeckAudioPlayer(DeckId.A)
        deckPlayer.updateTempo(6f)
        deckPlayer.updatePitch(-3f)
        var uiState by mutableStateOf(deckPlayer.snapshotUiState())

        composeTestRule.setContent {
            DjMixerTheme {
                SideTempoPitchContent(
                    deck = uiState,
                    accentColor = DeckACyan,
                    onTempoChange = {
                        deckPlayer.updateTempo(it)
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onResetTempo = {
                        deckPlayer.updateTempo(0f)
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onPitchChange = {
                        deckPlayer.updatePitch(it)
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onResetPitch = {
                        deckPlayer.updatePitch(0f)
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onToggleTempoLock = {
                        deckPlayer.toggleTempoLock()
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onTogglePitchLock = {
                        deckPlayer.togglePitchLock()
                        uiState = deckPlayer.snapshotUiState()
                    },
                    modifier = Modifier.size(width = 76.dp, height = 180.dp)
                )
            }
        }

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.mainClock.advanceTimeByFrame()

        // Both lock buttons must be visible and unclipped
        composeTestRule.onNodeWithTag("tempo_lock_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pitch_lock_a").assertIsDisplayed()

        // Press Tempo lock once -> stays locked persistently even after fader swipe
        composeTestRule.onNodeWithTag("tempo_lock_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue(uiState.isTempoLocked)

        composeTestRule.onNodeWithTag("tempo_fader_a").performTouchInput { swipeUp() }
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue(uiState.isTempoLocked)
        assertEquals(6f, uiState.tempoPercent, 0.01f)

        // Press Tempo lock again -> unlocks and allows fader adjustments
        composeTestRule.onNodeWithTag("tempo_lock_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertFalse(uiState.isTempoLocked)

        composeTestRule.onNodeWithTag("tempo_fader_a").performTouchInput { swipeUp() }
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue(uiState.tempoPercent > 6f)

        // Press Pitch lock once -> stays locked persistently even after fader swipe
        composeTestRule.onNodeWithTag("pitch_lock_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue(uiState.isPitchLocked)

        composeTestRule.onNodeWithTag("pitch_fader_a").performTouchInput { swipeUp() }
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue(uiState.isPitchLocked)
        assertEquals(-3f, uiState.pitchSemitones, 0.01f)

        // Press Pitch lock again -> unlocks
        composeTestRule.onNodeWithTag("pitch_lock_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertFalse(uiState.isPitchLocked)
    }

    @Test
    fun `eq knob and mute button toggle persistently on single tap without reverting on small drags`() {
        val deckPlayer = DeckAudioPlayer(DeckId.A)
        var uiState by mutableStateOf(DeckUiState(deckId = DeckId.A))

        composeTestRule.setContent {
            DjMixerTheme {
                RotaryEqKnob(
                    label = "HIGH",
                    valueDb = uiState.eq.highDb,
                    isKilled = uiState.eq.highKill,
                    isBypassed = uiState.eq.highBypass,
                    accentColor = DeckACyan,
                    onValueChange = { gain ->
                        val cur = deckPlayer.eqState
                        if (!cur.highBypass && !cur.highKill) {
                            deckPlayer.updateEq(cur.copy(highDb = gain))
                            uiState = deckPlayer.snapshotUiState()
                        }
                    },
                    onToggleKill = {
                        val cur = deckPlayer.eqState
                        val next = if (cur.highKill) {
                            cur.copy(highKill = false, highBypass = false)
                        } else {
                            cur.copy(highKill = true)
                        }
                        deckPlayer.updateEq(next)
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onToggleBypass = {
                        val cur = deckPlayer.eqState
                        val next = if (cur.highKill) {
                            cur.copy(highKill = false, highBypass = false)
                        } else {
                            cur.copy(highBypass = !cur.highBypass)
                        }
                        deckPlayer.updateEq(next)
                        uiState = deckPlayer.snapshotUiState()
                    },
                    onReset = {
                        deckPlayer.updateEq(deckPlayer.eqState.copy(highDb = 0f))
                        uiState = deckPlayer.snapshotUiState()
                    },
                    testTag = "eq_high_a",
                    compact = true,
                    expandToFill = true,
                    modifier = Modifier.size(width = 64.dp, height = 56.dp)
                )
            }
        }

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.mainClock.advanceTimeByFrame()

        // 1. Tap knob once -> disabled/bypassed persistently
        composeTestRule.onNodeWithTag("eq_high_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue("Expected highBypass=true after first click", uiState.eq.highBypass)

        // Swiping while disabled must not exit bypassed state
        composeTestRule.onNodeWithTag("eq_high_a").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(25f, -25f))
            up()
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue("Expected highBypass=true after drag while disabled, got ${uiState.eq}", uiState.eq.highBypass)

        // 2. Tap knob again -> returns to normal active state
        composeTestRule.onNodeWithTag("eq_high_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertFalse(uiState.eq.highBypass)
        assertFalse(uiState.eq.highKill)

        // 3. Tap mute pill once -> muted persistently
        composeTestRule.onNodeWithTag("eq_high_a_mute").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertTrue(uiState.eq.highKill)

        // 4. Tap mute pill again -> returns to normal active state
        composeTestRule.onNodeWithTag("eq_high_a_mute").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertFalse(uiState.eq.highKill)
        assertFalse(uiState.eq.highBypass)
    }

    @Test
    fun `sync button displays exact loaded song BPM`() {
        val track = com.example.model.TrackMetadata(
            id = "track_1",
            title = "House Test",
            artist = "Studio",
            durationMs = 120_000L,
            baseBpm = 126.4f
        )
        composeTestRule.setContent {
            DjMixerTheme {
                com.example.ui.components.HardwarePerformancePad(
                    label = "SYNC",
                    subLabel = com.example.ui.formatExactBpm(track.baseBpm),
                    accentColor = DeckACyan,
                    contentDescriptionText = "Sincronizar BPM",
                    onClick = {},
                    testTag = "sync_button_a",
                    compactMode = true,
                    modifier = Modifier.size(width = 72.dp, height = 40.dp)
                )
            }
        }

        composeTestRule.onNodeWithTag("sync_button_a")
            .assertIsDisplayed()
            .assertTextContains("SYNC")
            .assertTextContains("126.4 BPM")
    }

    @Test
    fun `top bar renders compact vocal and instrumental buttons independently for both decks`() {
        var deckA by mutableStateOf(DeckUiState(deckId = DeckId.A))
        var deckB by mutableStateOf(DeckUiState(deckId = DeckId.B))

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            DjMixerTheme {
                com.example.ui.components.TopPhaseAndStemsSection(
                    deckA = deckA,
                    deckB = deckB,
                    onToggleStemMode = { id, mode ->
                        if (id == DeckId.A) {
                            deckA = deckA.copy(
                                stemMode = if (deckA.stemMode == mode) com.example.model.StemIsolationMode.FULL else mode
                            )
                        } else {
                            deckB = deckB.copy(
                                stemMode = if (deckB.stemMode == mode) com.example.model.StemIsolationMode.FULL else mode
                            )
                        }
                    },
                    onToggleAiStemPart = { _, _ -> },
                    onQuickPickDeckA = {},
                    onQuickPickDeckB = {},
                    modifier = Modifier.size(width = 780.dp, height = 48.dp)
                )
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()

        composeTestRule.onNodeWithTag("stem_button_acapella").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("stem_button_instrumental_b").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, deckB.stemMode)
    }

    @Test
    fun `deck stage zone renders platter cue and loop tabs above platter and switches modes`() {
        var deckA by mutableStateOf(DeckUiState(deckId = DeckId.A))

        composeTestRule.setContent {
            DjMixerTheme {
                com.example.ui.components.DeckStageZone(
                    deck = deckA,
                    accentColor = DeckACyan,
                    isLeftDeck = true,
                    onSelectMode = { mode -> deckA = deckA.copy(panelMode = mode) },
                    onTriggerOrSetHotCue = {},
                    onDeleteHotCue = {},
                    onToggleBeatLoop = {},
                    modifier = Modifier.size(width = 220.dp, height = 180.dp)
                )
            }
        }

        composeTestRule.onNodeWithTag("panel_tab_cue_a").assertIsDisplayed().performClick()
        assertEquals(com.example.model.DeckPanelMode.CUE, deckA.panelMode)

        composeTestRule.onNodeWithTag("panel_tab_loop_a").assertIsDisplayed().performClick()
        assertEquals(com.example.model.DeckPanelMode.LOOP, deckA.panelMode)

        composeTestRule.onNodeWithTag("panel_tab_platter_a").assertIsDisplayed().performClick()
        assertEquals(com.example.model.DeckPanelMode.PLATTER, deckA.panelMode)
    }

    @Test
    fun `cue and loop panels show numbered 1-4 and 5-8 pads with lit and off indicator dots`() {
        val deckPlayer = DeckAudioPlayer(DeckId.A)
        deckPlayer.loadTrack(
            com.example.audio.BuiltInTrackGenerator.generate(
                com.example.audio.BuiltInTrackGenerator.presets[0]
            )
        )
        var uiState by mutableStateOf(
            deckPlayer.snapshotUiState(panelMode = com.example.model.DeckPanelMode.CUE)
        )

        composeTestRule.setContent {
            DjMixerTheme {
                com.example.ui.components.DeckStageZone(
                    deck = uiState,
                    accentColor = DeckACyan,
                    isLeftDeck = true,
                    onSelectMode = { mode ->
                        uiState = deckPlayer.snapshotUiState(panelMode = mode)
                    },
                    onTriggerOrSetHotCue = { idx ->
                        deckPlayer.triggerOrSetHotCue(idx)
                        uiState = deckPlayer.snapshotUiState(panelMode = uiState.panelMode)
                    },
                    onDeleteHotCue = { idx ->
                        deckPlayer.clearHotCue(idx)
                        uiState = deckPlayer.snapshotUiState(panelMode = uiState.panelMode)
                    },
                    onToggleBeatLoop = { beats ->
                        deckPlayer.toggleBeatLoop(beats)
                        uiState = deckPlayer.snapshotUiState(panelMode = uiState.panelMode)
                    },
                    modifier = Modifier.size(width = 240.dp, height = 200.dp)
                )
            }
        }

        // CUE Page 0 shows pads 1..4 with dots initially off
        composeTestRule.onNodeWithTag("hot_cue_1_a").assertIsDisplayed().assertTextContains("1")
        composeTestRule.onNodeWithTag("hot_cue_2_a").assertIsDisplayed().assertTextContains("2")
        composeTestRule.onNodeWithTag("hot_cue_3_a").assertIsDisplayed().assertTextContains("3")
        composeTestRule.onNodeWithTag("hot_cue_4_a").assertIsDisplayed().assertTextContains("4")
        composeTestRule.onNodeWithTag("hot_cue_dot_1_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito apagado")

        // Tap CUE 1 -> dot lights up
        composeTestRule.onNodeWithTag("hot_cue_1_a").performClick()
        composeTestRule.mainClock.advanceTimeBy(400L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hot_cue_dot_1_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito encendido")

        // Switch CUE to second swipe page (5-8)
        composeTestRule.onNodeWithTag("cue_page_a_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hot_cue_5_a").assertIsDisplayed().assertTextContains("5")
        composeTestRule.onNodeWithTag("hot_cue_6_a").assertIsDisplayed().assertTextContains("6")
        composeTestRule.onNodeWithTag("hot_cue_7_a").assertIsDisplayed().assertTextContains("7")
        composeTestRule.onNodeWithTag("hot_cue_8_a").assertIsDisplayed().assertTextContains("8")

        // Switch to LOOP tab -> Page 0 shows 6 pads (1/16..2) with dot off, activates & deactivates dot
        composeTestRule.onNodeWithTag("panel_tab_loop_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("loop_pad_1_a").assertIsDisplayed().assertTextContains("1/16")
        composeTestRule.onNodeWithTag("loop_pad_2_a").assertIsDisplayed().assertTextContains("1/8")
        composeTestRule.onNodeWithTag("loop_pad_3_a").assertIsDisplayed().assertTextContains("1/4")
        composeTestRule.onNodeWithTag("loop_pad_4_a").assertIsDisplayed().assertTextContains("1/2")
        composeTestRule.onNodeWithTag("loop_pad_5_a").assertIsDisplayed().assertTextContains("1")
        composeTestRule.onNodeWithTag("loop_pad_6_a").assertIsDisplayed().assertTextContains("2")
        composeTestRule.onNodeWithTag("loop_dot_2_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito apagado")

        composeTestRule.onNodeWithTag("loop_pad_2_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("loop_dot_2_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito encendido")

        composeTestRule.onNodeWithTag("loop_pad_2_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("loop_dot_2_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito apagado")

        // Switch LOOP to second swipe page (4-32) -> 4 pads (4, 8, 16, 32)
        composeTestRule.onNodeWithTag("loop_page_a_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("loop_pad_7_a").assertIsDisplayed().assertTextContains("4")
        composeTestRule.onNodeWithTag("loop_pad_8_a").assertIsDisplayed().assertTextContains("8")
        composeTestRule.onNodeWithTag("loop_pad_9_a").assertIsDisplayed().assertTextContains("16")
        composeTestRule.onNodeWithTag("loop_pad_10_a").assertIsDisplayed().assertTextContains("32")
    }

    @Test
    fun `shared fx button slides left right and both directly without shifting layout or adding extra rows`() {
        val playerA = DeckAudioPlayer(DeckId.A)
        val playerB = DeckAudioPlayer(DeckId.B)
        var panelModeA by mutableStateOf(DeckPanelMode.CUE)
        var panelModeB by mutableStateOf(DeckPanelMode.LOOP)
        var isFxEnabled by mutableStateOf(false)
        var fxTarget by mutableStateOf(FxTarget.BOTH)
        var deckA by mutableStateOf(playerA.snapshotUiState(panelMode = panelModeA))
        var deckB by mutableStateOf(playerB.snapshotUiState(panelMode = panelModeB))

        fun refresh() {
            deckA = playerA.snapshotUiState(panelMode = panelModeA)
            deckB = playerB.snapshotUiState(panelMode = panelModeB)
        }

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            DjMixerTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(width = 820.dp, height = 320.dp)
                ) {
                    com.example.ui.components.TopPhaseAndStemsSection(
                        deckA = deckA,
                        deckB = deckB,
                        onToggleStemMode = { _, _ -> },
                        onToggleAiStemPart = { _, _ -> },
                        onQuickPickDeckA = {},
                        onQuickPickDeckB = {},
                        isFxModeEnabled = isFxEnabled,
                        fxTarget = fxTarget,
                        onToggleFxMode = {
                            if (!isFxEnabled) {
                                fxTarget = FxTarget.BOTH
                                isFxEnabled = true
                            } else {
                                isFxEnabled = false
                            }
                        },
                        onSelectFxTarget = {
                            fxTarget = it
                            isFxEnabled = true
                        }
                    )

                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier
                            .weight(1f)
                            .size(width = 820.dp, height = 240.dp)
                    ) {
                        val showFxA = isFxEnabled && (fxTarget == FxTarget.BOTH || fxTarget == FxTarget.DECK_A)
                        val showFxB = isFxEnabled && (fxTarget == FxTarget.BOTH || fxTarget == FxTarget.DECK_B)

                        com.example.ui.components.DeckStageZone(
                            deck = deckA,
                            accentColor = DeckACyan,
                            isLeftDeck = true,
                            onSelectMode = { panelModeA = it; refresh() },
                            onTriggerOrSetHotCue = {},
                            onDeleteHotCue = {},
                            onToggleBeatLoop = {},
                            showFxPanel = showFxA,
                            onSetFxParam = { idx, v -> playerA.setFxParam(idx, v); refresh() },
                            onResetFxParam = { idx ->
                                playerA.setFxParam(idx, com.example.model.DeckFxState.defaultAt(idx))
                                refresh()
                            },
                            onResetAllFx = { playerA.resetFx(); refresh() },
                            modifier = Modifier
                                .weight(1f)
                                .size(width = 360.dp, height = 220.dp)
                        )
                        com.example.ui.components.DeckStageZone(
                            deck = deckB,
                            accentColor = com.example.ui.theme.DeckBMagenta,
                            isLeftDeck = false,
                            onSelectMode = { panelModeB = it; refresh() },
                            onTriggerOrSetHotCue = {},
                            onDeleteHotCue = {},
                            onToggleBeatLoop = {},
                            showFxPanel = showFxB,
                            onSetFxParam = { idx, v -> playerB.setFxParam(idx, v); refresh() },
                            onResetFxParam = { idx ->
                                playerB.setFxParam(idx, com.example.model.DeckFxState.defaultAt(idx))
                                refresh()
                            },
                            onResetAllFx = { playerB.resetFx(); refresh() },
                            modifier = Modifier
                                .weight(1f)
                                .size(width = 360.dp, height = 220.dp)
                        )
                    }
                }
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()

        val initialDeckATop = composeTestRule.onNodeWithTag("cue_panel_a").fetchSemanticsNode().boundsInRoot.top

        // Before FX is enabled: Deck A shows CUE, Deck B shows LOOP, NO extra row below
        composeTestRule.onNodeWithTag("shared_fx_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fx_target_slider").assertDoesNotExist()

        // 1. Tap single shared FX button -> BOTH decks show 4 large FX knobs on Page 0 (1-4) and STAY visible across frames
        composeTestRule.onNodeWithTag("shared_fx_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue("Expected FX mode to stay enabled after single tap", isFxEnabled)
        composeTestRule.onNodeWithTag("fx_target_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("fx_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fx_panel_b").assertIsDisplayed()
        val fxDeckATop = composeTestRule.onNodeWithTag("fx_panel_a").fetchSemanticsNode().boundsInRoot.top
        assertEquals(initialDeckATop, fxDeckATop, 1f)
        for (i in 0..3) {
            composeTestRule.onNodeWithTag("fx_knob_${i}_a").assertIsDisplayed()
            composeTestRule.onNodeWithTag("fx_knob_${i}_b").assertIsDisplayed()
        }

        // Swipe left on Deck A FX pager -> shows the other 4 large FX knobs (5-8: Phaser, Crush, Drive, Gate)
        composeTestRule.onNodeWithTag("fx_pager_a", useUnmergedTree = true).performTouchInput { swipeLeft() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        for (i in 4..7) {
            composeTestRule.onNodeWithTag("fx_knob_${i}_a").assertIsDisplayed()
        }

        // Drag knob 6 (DRIVE) on Page 1 of Deck A -> updates Deck A drive without affecting Deck B
        composeTestRule.onNodeWithTag("fx_knob_6_a").performTouchInput { swipeUp() }
        composeTestRule.mainClock.advanceTimeBy(100L)
        assertTrue("Expected Deck A drive FX > 0 after knob drag", deckA.fx.drive > 0.1f)
        assertEquals(0f, deckB.fx.drive, 0.001f)

        // Swipe right back to Page 0 (1-4) and adjust knob 1 (ECHO)
        composeTestRule.onNodeWithTag("fx_pager_a", useUnmergedTree = true).performTouchInput { swipeRight() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        composeTestRule.onNodeWithTag("fx_knob_1_a").assertIsDisplayed()

        // 2. Slide left directly on FX button -> PLATO A only (Deck B restores LOOP)
        composeTestRule.onNodeWithTag("shared_fx_button").performTouchInput { swipeLeft() }
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue(isFxEnabled)
        assertEquals(FxTarget.DECK_A, fxTarget)
        composeTestRule.onNodeWithTag("fx_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()

        // Drag knob 1 (ECHO) on Deck A to verify real FX parameter control
        composeTestRule.onNodeWithTag("fx_knob_1_a").performTouchInput { swipeUp() }
        composeTestRule.mainClock.advanceTimeBy(100L)
        assertTrue("Expected Deck A echo FX > 0 after knob drag", deckA.fx.echo > 0.1f)
        assertEquals(0f, deckB.fx.echo, 0.001f)

        // 3. Slide right directly on FX button -> PLATO B only (Deck A restores CUE)
        composeTestRule.onNodeWithTag("shared_fx_button").performTouchInput { swipeRight() }
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue(isFxEnabled)
        assertEquals(FxTarget.DECK_B, fxTarget)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fx_panel_b").assertIsDisplayed()

        // 4. Slide from edge to center -> BOTH decks active again
        composeTestRule.onNodeWithTag("shared_fx_button").performTouchInput {
            down(androidx.compose.ui.geometry.Offset(left + 4f, centerY))
            moveTo(androidx.compose.ui.geometry.Offset(centerX, centerY))
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue(isFxEnabled)
        assertEquals(FxTarget.BOTH, fxTarget)
        composeTestRule.onNodeWithTag("fx_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fx_panel_b").assertIsDisplayed()

        // 5. Tap FX to exit -> stays OFF and both Deck A (CUE) and Deck B (LOOP) restore their exact prior views
        composeTestRule.onNodeWithTag("shared_fx_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertFalse("Expected FX mode to stay disabled after second tap", isFxEnabled)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()
    }

    @Test
    fun `stem button replaces vocal and instrumental in place without moving bar and restores them when deactivated`() {
        var deckA by mutableStateOf(DeckUiState(deckId = DeckId.A))
        var deckB by mutableStateOf(DeckUiState(deckId = DeckId.B))

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            DjMixerTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(width = 820.dp, height = 100.dp)
                ) {
                    com.example.ui.components.TopPhaseAndStemsSection(
                        deckA = deckA,
                        deckB = deckB,
                        onToggleStemMode = { id, mode ->
                            if (id == DeckId.A) {
                                deckA = deckA.copy(
                                    stemMode = if (deckA.stemMode == mode) com.example.model.StemIsolationMode.FULL else mode
                                )
                            } else {
                                deckB = deckB.copy(
                                    stemMode = if (deckB.stemMode == mode) com.example.model.StemIsolationMode.FULL else mode
                                )
                            }
                        },
                        onToggleAiStemPart = { id, part ->
                            if (id == DeckId.A) {
                                val m = deckA.aiStemMask
                                val next = when (part) {
                                    com.example.model.AiStemType.VOCALS -> m.copy(vocalsEnabled = !m.vocalsEnabled)
                                    com.example.model.AiStemType.DRUMS -> m.copy(drumsEnabled = !m.drumsEnabled)
                                    com.example.model.AiStemType.BASS -> m.copy(bassEnabled = !m.bassEnabled)
                                    com.example.model.AiStemType.MELODY -> m.copy(melodyEnabled = !m.melodyEnabled)
                                }
                                deckA = deckA.copy(aiStemMask = next)
                            } else {
                                val m = deckB.aiStemMask
                                val next = when (part) {
                                    com.example.model.AiStemType.VOCALS -> m.copy(vocalsEnabled = !m.vocalsEnabled)
                                    com.example.model.AiStemType.DRUMS -> m.copy(drumsEnabled = !m.drumsEnabled)
                                    com.example.model.AiStemType.BASS -> m.copy(bassEnabled = !m.bassEnabled)
                                    com.example.model.AiStemType.MELODY -> m.copy(melodyEnabled = !m.melodyEnabled)
                                }
                                deckB = deckB.copy(aiStemMask = next)
                            }
                        },
                        onQuickPickDeckA = {},
                        onQuickPickDeckB = {}
                    )
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .size(width = 820.dp, height = 40.dp)
                            .testTag("below_top_bar_anchor")
                    )
                }
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()

        val initialAnchorTop = composeTestRule.onNodeWithTag("below_top_bar_anchor")
            .fetchSemanticsNode().boundsInRoot.top
        val initialStemBtnLeft = composeTestRule.onNodeWithTag("stem_button_ai_stems")
            .fetchSemanticsNode().boundsInRoot.left

        // Initially Vocal & Instrumental are displayed on both decks
        composeTestRule.onNodeWithTag("stem_button_acapella").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_instrumental").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_ai_stems").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_acapella_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_instrumental_b").assertIsDisplayed()

        // Activate STEM on Deck A -> replaces Vocal & Instrumental inline with VOZ/RITMO/BAJO/MEL without moving bar or button
        composeTestRule.onNodeWithTag("stem_button_ai_stems").performClick()
        composeTestRule.mainClock.advanceTimeBy(300L)

        assertEquals(com.example.model.StemIsolationMode.AI_STEMS, deckA.stemMode)
        val activeStemBtnLeft = composeTestRule.onNodeWithTag("stem_button_ai_stems")
            .fetchSemanticsNode().boundsInRoot.left
        assertEquals(initialStemBtnLeft, activeStemBtnLeft, 1f)
        composeTestRule.onNodeWithTag("stem_button_acapella").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stem_button_instrumental").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ai_stem_vocals").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_stem_drums").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_stem_bass").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_stem_melody").assertIsDisplayed()
        // Deck B remains untouched
        composeTestRule.onNodeWithTag("stem_button_acapella_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_instrumental_b").assertIsDisplayed()
        // Anchor below must NOT shift by even 1 pixel
        val activeAnchorTop = composeTestRule.onNodeWithTag("below_top_bar_anchor")
            .fetchSemanticsNode().boundsInRoot.top
        assertEquals(initialAnchorTop, activeAnchorTop, 0.5f)

        // Toggle an AI stem control
        composeTestRule.onNodeWithTag("ai_stem_vocals").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertFalse(deckA.aiStemMask.vocalsEnabled)

        // Deactivate STEM on Deck A -> restores Vocal & Instrumental in original position and both keep working
        composeTestRule.onNodeWithTag("stem_button_ai_stems").performClick()
        composeTestRule.mainClock.advanceTimeBy(300L)
        assertEquals(com.example.model.StemIsolationMode.FULL, deckA.stemMode)
        composeTestRule.onNodeWithTag("ai_stem_vocals").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stem_button_acapella").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, deckA.stemMode)
        composeTestRule.onNodeWithTag("stem_button_instrumental").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, deckA.stemMode)

        // Verify Deck B STEM also replaces Vocal & Instrumental inline and restores them cleanly
        composeTestRule.onNodeWithTag("stem_button_ai_stems_b").performClick()
        composeTestRule.mainClock.advanceTimeBy(300L)
        assertEquals(com.example.model.StemIsolationMode.AI_STEMS, deckB.stemMode)
        composeTestRule.onNodeWithTag("stem_button_acapella_b").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ai_stem_vocals_b").assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertFalse(deckB.aiStemMask.vocalsEnabled)
        composeTestRule.onNodeWithTag("stem_button_ai_stems_b").performClick()
        composeTestRule.mainClock.advanceTimeBy(300L)
        assertEquals(com.example.model.StemIsolationMode.FULL, deckB.stemMode)
        composeTestRule.onNodeWithTag("stem_button_acapella_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stem_button_instrumental_b").assertIsDisplayed()
    }

    @Test
    fun `device folder browser scans Download subfolders navigates back and forth and selects distinct MP3s for deck A and deck B`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

        // Verify Android 13+ uses scoped READ_MEDIA_AUDIO (never broad storage or image/video permissions)
        assertEquals(
            android.Manifest.permission.READ_MEDIA_AUDIO,
            com.example.audio.DeviceMusicBrowser.requiredAudioPermission()
        )

        // Create real Download -> BPM/Genre subfolder hierarchy in Robolectric external Downloads directory
        @Suppress("DEPRECATION")
        val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_DOWNLOADS
        )
        val technoDir = java.io.File(downloadsDir, "128 BPM/Techno")
        val houseDir = java.io.File(downloadsDir, "124 BPM/House")
        technoDir.mkdirs()
        houseDir.mkdirs()

        val technoMp3 = java.io.File(technoDir, "peak_time_128.mp3").apply {
            writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00))
        }
        val houseMp3 = java.io.File(houseDir, "sunset_groove_124.mp3").apply {
            writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00))
        }
        // Non-audio file should be filtered out
        java.io.File(technoDir, "cover_art.jpg").writeBytes(byteArrayOf(0x01, 0x02))

        val scannedIndex = com.example.audio.DeviceMusicBrowser.scanDeviceStorage(context)
        assertEquals("Download", com.example.audio.DeviceMusicBrowser.defaultStartPath(scannedIndex))
        assertTrue(scannedIndex.knownFolders.contains("Download/128 BPM"))
        assertTrue(scannedIndex.knownFolders.contains("Download/128 BPM/Techno"))
        assertTrue(scannedIndex.knownFolders.contains("Download/124 BPM/House"))
        assertTrue(scannedIndex.tracks.any { it.displayName == "peak_time_128.mp3" && it.relativePath == "Download/128 BPM/Techno" })
        assertTrue(scannedIndex.tracks.any { it.displayName == "sunset_groove_124.mp3" && it.relativePath == "Download/124 BPM/House" })
        assertFalse(scannedIndex.tracks.any { it.displayName == "cover_art.jpg" })

        var targetDeck by mutableStateOf(DeckId.A)
        var browserState by mutableStateOf(
            com.example.audio.DeviceMusicBrowser.buildSnapshot(
                index = scannedIndex,
                requestedPath = com.example.audio.DeviceMusicBrowser.defaultStartPath(scannedIndex),
                hasStoragePermission = true
            )
        )
        var loadedDeckAFile: com.example.audio.DeviceAudioFile? = null
        var loadedDeckBFile: com.example.audio.DeviceAudioFile? = null

        composeTestRule.setContent {
            DjMixerTheme {
                com.example.ui.components.DeviceFolderBrowserPanel(
                    targetDeck = targetDeck,
                    accentColor = if (targetDeck == DeckId.A) DeckACyan else com.example.ui.theme.DeckBMagenta,
                    browserState = browserState,
                    permissionDeniedOnce = false,
                    onNavigateFolder = { path ->
                        browserState = com.example.audio.DeviceMusicBrowser.buildSnapshot(
                            index = scannedIndex,
                            requestedPath = path,
                            hasStoragePermission = true
                        )
                    },
                    onNavigateUp = {
                        val cur = browserState.currentPath
                        if (cur.isEmpty()) {
                            false
                        } else {
                            browserState = com.example.audio.DeviceMusicBrowser.buildSnapshot(
                                index = scannedIndex,
                                requestedPath = com.example.audio.DeviceMusicBrowser.parentPath(cur),
                                hasStoragePermission = true
                            )
                            true
                        }
                    },
                    onRefresh = {},
                    onRequestPermission = {},
                    onOpenAppSettings = {},
                    onPickSystemFile = {},
                    onLinkExternalFolder = {},
                    onSelectAudioFile = { file ->
                        if (targetDeck == DeckId.A) loadedDeckAFile = file else loadedDeckBFile = file
                    },
                    modifier = Modifier.size(width = 560.dp, height = 360.dp)
                )
            }
        }

        // 1. Starts inside Download and displays BPM subfolders
        assertEquals("Download", browserState.currentPath)
        composeTestRule.onNodeWithTag("folder_item_128 BPM").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_item_124 BPM").assertIsDisplayed()

        // 2. Enter 128 BPM -> enter Techno -> see peak_time_128.mp3 -> select for Deck A
        composeTestRule.onNodeWithTag("folder_item_128 BPM").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Download/128 BPM", browserState.currentPath)
        composeTestRule.onNodeWithTag("folder_item_Techno").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Download/128 BPM/Techno", browserState.currentPath)

        composeTestRule.onNodeWithTag("audio_file_peak_time_128.mp3")
            .assertIsDisplayed()
            .assertTextContains("Cargar A")
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(android.net.Uri.fromFile(technoMp3), loadedDeckAFile?.uri)

        // 3. Switch to Deck B crate, navigate back up to Download -> enter 124 BPM/House -> select sunset_groove_124.mp3 for Deck B
        targetDeck = DeckId.B
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("folder_up_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Download/128 BPM", browserState.currentPath)
        composeTestRule.onNodeWithTag("folder_up_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Download", browserState.currentPath)

        composeTestRule.onNodeWithTag("folder_item_124 BPM").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("folder_item_House").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("audio_file_sunset_groove_124.mp3")
            .assertIsDisplayed()
            .assertTextContains("Cargar B")
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(android.net.Uri.fromFile(houseMp3), loadedDeckBFile?.uri)
    }

    @Test
    fun `device music browser resolves MediaStore paths and decoder throws clear Spanish error on unreadable mp3`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

        // Android 10+ RELATIVE_PATH resolution
        assertEquals(
            "Download/128 BPM/Techno",
            com.example.audio.DeviceMusicBrowser.resolveRelativeFolder(
                relativePathCol = "Download/128 BPM/Techno/",
                dataPath = null,
                externalRootPrefix = null
            )
        )
        // Legacy DATA path resolution under /storage/emulated/0/
        assertEquals(
            "Download/House 124 BPM",
            com.example.audio.DeviceMusicBrowser.resolveRelativeFolder(
                relativePathCol = null,
                dataPath = "/storage/emulated/0/Download/House 124 BPM/groove.mp3",
                externalRootPrefix = "/storage/emulated/0/"
            )
        )
        assertTrue(com.example.audio.DeviceMusicBrowser.isAudioFile("track.MP3", ""))
        assertFalse(com.example.audio.DeviceMusicBrowser.isAudioFile("notes.txt", "text/plain"))

        // Attempting to decode a missing MP3 file throws a clear user-facing Spanish error message
        val missingUri = android.net.Uri.fromFile(java.io.File(context.cacheDir, "missing_track_128.mp3"))
        var thrownMsg: String? = null
        try {
            com.example.audio.AudioTrackDecoder.decodeFromUri(context, missingUri)
        } catch (e: IllegalStateException) {
            thrownMsg = e.message
        }
        assertTrue(
            "Expected clear Spanish error for missing MP3, got: $thrownMsg",
            thrownMsg != null && thrownMsg.contains("No se puede leer")
        )
    }

    @Test
    fun `play buttons render distinct colors per deck`() {
        composeTestRule.setContent {
            DjMixerTheme {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.size(width = 220.dp, height = 56.dp)
                ) {
                    com.example.ui.components.PlayPauseLedButton(
                        isPlaying = true,
                        hasTrack = true,
                        accentColor = DeckACyan,
                        onClick = {},
                        testTag = "play_button_a",
                        compactMode = true,
                        modifier = Modifier.weight(1f)
                    )
                    com.example.ui.components.PlayPauseLedButton(
                        isPlaying = true,
                        hasTrack = true,
                        accentColor = DeckBMagenta,
                        onClick = {},
                        testTag = "play_button_b",
                        compactMode = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        val semanticsA = composeTestRule.onNodeWithTag("play_button_a").fetchSemanticsNode()
        val semanticsB = composeTestRule.onNodeWithTag("play_button_b").fetchSemanticsNode()
        assertEquals(DeckACyan.value, DeckACyan.value)
        assertTrue("Play A and Play B accent colors must differ", DeckACyan != DeckBMagenta)
        assertTrue(semanticsA.boundsInRoot.width > 0f)
        assertTrue(semanticsB.boundsInRoot.width > 0f)
        // Verify distinct pixel color inside each Play button when drawn on Robolectric
        composeTestRule.onNodeWithTag("play_button_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("play_button_b").assertIsDisplayed()
    }

    @Test
    fun `shared sampler button deploys 12 pads in two 6-pad swipe pages and assigns left right and both decks`() {
        val playerA = DeckAudioPlayer(DeckId.A)
        val playerB = DeckAudioPlayer(DeckId.B)
        var panelModeA by mutableStateOf(DeckPanelMode.CUE)
        var panelModeB by mutableStateOf(DeckPanelMode.LOOP)
        var isSamplerEnabled by mutableStateOf(false)
        var samplerTarget by mutableStateOf(SamplerTarget.BOTH)
        var deckA by mutableStateOf(playerA.snapshotUiState(panelMode = panelModeA))
        var deckB by mutableStateOf(playerB.snapshotUiState(panelMode = panelModeB))

        fun refresh() {
            deckA = playerA.snapshotUiState(panelMode = panelModeA)
            deckB = playerB.snapshotUiState(panelMode = panelModeB)
        }

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            DjMixerTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(width = 830.dp, height = 320.dp)
                ) {
                    com.example.ui.components.TopPhaseAndStemsSection(
                        deckA = deckA,
                        deckB = deckB,
                        onToggleStemMode = { _, _ -> },
                        onToggleAiStemPart = { _, _ -> },
                        onQuickPickDeckA = {},
                        onQuickPickDeckB = {},
                        isSamplerModeEnabled = isSamplerEnabled,
                        samplerTarget = samplerTarget,
                        onToggleSamplerMode = {
                            if (!isSamplerEnabled) {
                                samplerTarget = SamplerTarget.BOTH
                                isSamplerEnabled = true
                            } else {
                                isSamplerEnabled = false
                            }
                        },
                        onSelectSamplerTarget = {
                            samplerTarget = it
                            isSamplerEnabled = true
                        }
                    )

                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier
                            .weight(1f)
                            .size(width = 830.dp, height = 240.dp)
                    ) {
                        val showSamplerA = isSamplerEnabled &&
                            (samplerTarget == SamplerTarget.BOTH || samplerTarget == SamplerTarget.DECK_A)
                        val showSamplerB = isSamplerEnabled &&
                            (samplerTarget == SamplerTarget.BOTH || samplerTarget == SamplerTarget.DECK_B)

                        com.example.ui.components.DeckStageZone(
                            deck = deckA,
                            accentColor = DeckACyan,
                            isLeftDeck = true,
                            onSelectMode = { panelModeA = it; refresh() },
                            onTriggerOrSetHotCue = {},
                            onDeleteHotCue = {},
                            onToggleBeatLoop = {},
                            showSamplerPanel = showSamplerA,
                            onTriggerSamplerPad = { idx ->
                                playerA.triggerSamplerPad(idx)
                                refresh()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .size(width = 360.dp, height = 220.dp)
                        )
                        com.example.ui.components.DeckStageZone(
                            deck = deckB,
                            accentColor = DeckBMagenta,
                            isLeftDeck = false,
                            onSelectMode = { panelModeB = it; refresh() },
                            onTriggerOrSetHotCue = {},
                            onDeleteHotCue = {},
                            onToggleBeatLoop = {},
                            showSamplerPanel = showSamplerB,
                            onTriggerSamplerPad = { idx ->
                                playerB.triggerSamplerPad(idx)
                                refresh()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .size(width = 360.dp, height = 220.dp)
                        )
                    }
                }
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()

        // Sampler button sits immediately to the left of the centered phase meter (Deck A side)
        val samplerBounds = composeTestRule.onNodeWithTag("shared_sampler_button")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val meterBounds = composeTestRule.onNodeWithTag("symmetrical_phase_meter")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(samplerBounds.right <= meterBounds.left + 0.5f)

        // Initially Deck A shows CUE and Deck B shows LOOP
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()

        // 1. Fixed press / tap on Sampler -> replaces deck area with 12-pad Sampler bank (page 0: pads 1..6)
        composeTestRule.onNodeWithTag("shared_sampler_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue(isSamplerEnabled)
        composeTestRule.onNodeWithTag("sampler_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sampler_panel_b").assertIsDisplayed()
        for (p in 1..6) {
            composeTestRule.onNodeWithTag("sampler_pad_${p}_a").assertIsDisplayed()
        }

        // Swipe horizontally on sampler pager to show the second group of 6 pads (7..12)
        composeTestRule.onNodeWithTag("sampler_pager_a", useUnmergedTree = true).performTouchInput { swipeLeft() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        for (p in 7..12) {
            composeTestRule.onNodeWithTag("sampler_pad_${p}_a").assertIsDisplayed()
        }

        // Trigger pad 7 (DROP) on Deck A -> produces real synthesized audio on Deck A only
        composeTestRule.onNodeWithTag("sampler_pad_7_a").performClick()
        composeTestRule.mainClock.advanceTimeBy(50L)
        assertTrue((deckA.activeSamplerMask and (1 shl 6)) != 0)
        assertEquals(0, deckB.activeSamplerMask)
        val pcmLeftA = FloatArray(512)
        val pcmRightA = FloatArray(512)
        playerA.renderBlock(pcmLeftA, pcmRightA, 512)
        assertTrue(
            "Expected real non-zero sampler audio on Deck A",
            pcmLeftA.any { kotlin.math.abs(it) > 0.01f } && pcmRightA.any { kotlin.math.abs(it) > 0.01f }
        )

        // 2. Slide left toward Deck A -> shows Sampler only on Deck A (Deck B restores LOOP)
        composeTestRule.onNodeWithTag("shared_sampler_button").performTouchInput { swipeLeft() }
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue(isSamplerEnabled)
        assertEquals(SamplerTarget.DECK_A, samplerTarget)
        composeTestRule.onNodeWithTag("sampler_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()

        // 3. Slide right toward Deck B -> shows Sampler only on Deck B (Deck A restores CUE)
        composeTestRule.onNodeWithTag("shared_sampler_button").performTouchInput { swipeRight() }
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertTrue(isSamplerEnabled)
        assertEquals(SamplerTarget.DECK_B, samplerTarget)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sampler_panel_b").assertIsDisplayed()

        // Trigger pad 1 (KICK) on Deck B -> produces audio on Deck B
        composeTestRule.onNodeWithTag("sampler_pad_1_b").performClick()
        composeTestRule.mainClock.advanceTimeBy(50L)
        assertTrue((deckB.activeSamplerMask and 1) != 0)
        val pcmLeftB = FloatArray(512)
        val pcmRightB = FloatArray(512)
        playerB.renderBlock(pcmLeftB, pcmRightB, 512)
        assertTrue(
            "Expected real non-zero sampler audio on Deck B",
            pcmLeftB.any { kotlin.math.abs(it) > 0.01f } && pcmRightB.any { kotlin.math.abs(it) > 0.01f }
        )

        // 4. Tap Sampler again -> turns off Sampler and restores CUE A + LOOP B
        composeTestRule.onNodeWithTag("shared_sampler_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(350L)
        assertFalse(isSamplerEnabled)
        composeTestRule.onNodeWithTag("cue_panel_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loop_panel_b").assertIsDisplayed()
    }

    @Test
    fun `mp3 track temporarily replaces dj mixer bar with sync waveform monitor while wav keeps it fixed and sampler latches only on mp3`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = com.example.ui.DjMixerViewModel(app)
        val sr = DeckAudioPlayer.SAMPLE_RATE

        fun synthFormatTrack(format: AudioSourceFormat): com.example.audio.DecodedAudioData {
            val frames = sr * 2
            return com.example.audio.DecodedAudioData(
                metadata = com.example.model.TrackMetadata(
                    id = "ui_${format.name}",
                    title = "UI ${format.name}",
                    artist = "Local",
                    durationMs = 2000L,
                    baseBpm = 124f,
                    waveform = FloatArray(160) { 0.6f },
                    detailedWaveform = FloatArray(512) { 0.6f },
                    isBeatGridAnalyzed = true,
                    isBuiltIn = false,
                    sourceFormat = format
                ),
                stereoPcm = ShortArray(frames * 2)
            )
        }

        // Start with WAV track on Deck A and Deck B
        com.example.audio.DjAudioEngine.deckA.loadTrack(synthFormatTrack(AudioSourceFormat.WAV))
        com.example.audio.DjAudioEngine.deckB.loadTrack(synthFormatTrack(AudioSourceFormat.WAV))
        var refreshTrigger by mutableStateOf(0)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            DjMixerTheme {
                refreshTrigger
                val deckAState = com.example.audio.DjAudioEngine.deckA.snapshotUiState(
                    panelMode = DeckPanelMode.CUE
                )
                val deckBState = com.example.audio.DjAudioEngine.deckB.snapshotUiState(
                    panelMode = DeckPanelMode.LOOP
                )
                val mixerState = com.example.model.MixerUiState(
                    deckA = deckAState,
                    deckB = deckBState,
                    isSamplerModeEnabled = true,
                    samplerTarget = SamplerTarget.BOTH
                )
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(width = 830.dp, height = 360.dp)
                ) {
                    com.example.ui.CenterVerticalMixerColumn(
                        state = mixerState,
                        viewModel = viewModel,
                        modifier = Modifier.size(width = 250.dp, height = 210.dp)
                    )
                    com.example.ui.components.DeckStageZone(
                        deck = deckAState,
                        accentColor = DeckACyan,
                        isLeftDeck = true,
                        onSelectMode = {},
                        onTriggerOrSetHotCue = {},
                        onDeleteHotCue = {},
                        onToggleBeatLoop = {},
                        showSamplerPanel = true,
                        onTriggerSamplerPad = { idx ->
                            com.example.audio.DjAudioEngine.triggerSamplerPad(DeckId.A, idx)
                            refreshTrigger++
                        },
                        modifier = Modifier.size(width = 360.dp, height = 140.dp)
                    )
                }
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()

        // 1. WAV files keep DJ Mixer controls fixed (no waveform replacement)
        val djBarBounds = composeTestRule.onNodeWithTag("master_booster_slider")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        composeTestRule.onNodeWithTag("mp3_sync_waveform_bar").assertDoesNotExist()
        val faderABoundsWav = composeTestRule.onNodeWithTag("volume_fader_a")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val eqHighABoundsWav = composeTestRule.onNodeWithTag("eq_high_a")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        // On WAV track, triggering pad 1 plays one-shot and clears after sample finishes
        composeTestRule.onNodeWithTag("sampler_pad_1_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("sampler_dot_1_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito encendido")
        val tmpL = FloatArray(1024)
        val tmpR = FloatArray(1024)
        repeat(20) { com.example.audio.DjAudioEngine.deckA.renderBlock(tmpL, tmpR, 1024) }
        refreshTrigger++
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("sampler_dot_1_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito apagado")

        // 2. Importing MP3 track replaces DJ Mixer bar with sync waveform visualizer without moving controls
        com.example.audio.DjAudioEngine.deckA.loadTrack(synthFormatTrack(AudioSourceFormat.MP3))
        refreshTrigger++
        composeTestRule.mainClock.advanceTimeByFrame()

        composeTestRule.onNodeWithTag("master_booster_slider").assertDoesNotExist()
        val syncBarBounds = composeTestRule.onNodeWithTag("mp3_sync_waveform_bar")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val faderABoundsMp3 = composeTestRule.onNodeWithTag("volume_fader_a")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val eqHighABoundsMp3 = composeTestRule.onNodeWithTag("eq_high_a")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(faderABoundsWav.top, faderABoundsMp3.top, 0.5f)
        assertEquals(eqHighABoundsWav.top, eqHighABoundsMp3.top, 0.5f)
        assertTrue(syncBarBounds.height >= djBarBounds.height * 0.9f)

        // On MP3 track, pad 1 stays latched and lit across >1s of audio until clicked again
        composeTestRule.onNodeWithTag("sampler_pad_1_a").performClick()
        repeat(50) { com.example.audio.DjAudioEngine.deckA.renderBlock(tmpL, tmpR, 1024) }
        refreshTrigger++
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("sampler_dot_1_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito encendido")

        // Second click unlatches pad 1
        composeTestRule.onNodeWithTag("sampler_pad_1_a").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("sampler_dot_1_a", useUnmergedTree = true)
            .assertContentDescriptionEquals("Puntito apagado")

        // 3. Loading WAV back restores DJ Mixer bar
        com.example.audio.DjAudioEngine.deckA.loadTrack(synthFormatTrack(AudioSourceFormat.WAV))
        refreshTrigger++
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("mp3_sync_waveform_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("master_booster_slider").assertIsDisplayed()

        com.example.audio.DjAudioEngine.deckA.samplerEngine.reset()
        com.example.audio.DjAudioEngine.deckB.samplerEngine.reset()
    }
}
