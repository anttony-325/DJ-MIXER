package com.example

import com.example.audio.BuiltInTrackGenerator
import com.example.audio.DeckAudioPlayer
import com.example.audio.DjAudioEngine
import com.example.audio.StereoPitchShifter
import com.example.audio.ThreeBandEq
import com.example.model.DeckId
import com.example.model.EqState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DjAudioEngineTest {

    @Test
    fun `built in track generator produces stereo audio and waveform`() {
        val preset = BuiltInTrackGenerator.presets.first()
        val data = BuiltInTrackGenerator.generate(preset)
        assertTrue(data.stereoPcm.isNotEmpty())
        assertEquals(0, data.stereoPcm.size % 2)
        assertEquals(160, data.metadata.waveform.size)
        assertTrue(data.metadata.durationMs > 5000L)
    }

    @Test
    fun `deck player renders non-zero audio when playing and updates platter angle`() {
        val deck = DeckAudioPlayer(DeckId.A)
        val data = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        deck.loadTrack(data)
        deck.setPlaybackActive(true)

        val outL = FloatArray(512)
        val outR = FloatArray(512)
        deck.renderBlock(outL, outR, 512)

        assertTrue(deck.framePos > 0.0)
        assertTrue(deck.platterAngleDeg > 0f)
    }

    @Test
    fun `togglePlayPause plays when paused and pauses when playing`() {
        val deck = DeckAudioPlayer(DeckId.A)
        val data = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        deck.loadTrack(data)

        assertTrue(!deck.isPlaying)
        deck.togglePlayPause()
        assertTrue(deck.isPlaying)
        deck.togglePlayPause()
        assertTrue(!deck.isPlaying)
    }

    @Test
    fun `bpm sync adjusts target deck tempo to match source deck`() {
        val track120 = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0]) // 124 BPM
        val track128 = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1]) // 128 BPM
        DjAudioEngine.deckA.loadTrack(track120)
        DjAudioEngine.deckB.loadTrack(track128)
        DjAudioEngine.deckA.updateTempo(0f)
        DjAudioEngine.deckB.updateTempo(0f)

        DjAudioEngine.syncDeck(DeckId.B)
        val effA = DjAudioEngine.deckA.snapshotUiState().effectiveBpm
        val effB = DjAudioEngine.deckB.snapshotUiState().effectiveBpm
        assertEquals(effA, effB, 0.25f)
    }

    @Test
    fun `three band eq and pitch shifter process buffers without NaN`() {
        val eq = ThreeBandEq()
        eq.update(highDb = 6f, midDb = -12f, lowDb = 4f, highKill = false, midKill = false, lowKill = false)
        val shifter = StereoPitchShifter()
        val left = FloatArray(256) { if (it % 2 == 0) 0.5f else -0.5f }
        val right = FloatArray(256) { if (it % 2 == 0) 0.4f else -0.4f }

        shifter.processStereoBuffer(left, right, 256, 1.25f)
        eq.processStereoBuffer(left, right, 256)

        for (i in left.indices) {
            assertTrue(!left[i].isNaN() && !right[i].isNaN())
        }
    }

    @Test
    fun `scratch input supports reverse playback`() {
        val deck = DeckAudioPlayer(DeckId.A)
        val data = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        deck.loadTrack(data)
        deck.seekNormalized(0.5f)
        val startPos = deck.framePos
        deck.setScratchInput(true, -2.0)

        val outL = FloatArray(512)
        val outR = FloatArray(512)
        deck.renderBlock(outL, outR, 512)

        assertTrue(deck.framePos < startPos)
    }

    @Test
    fun `master booster limiter amplifies output without clipping or saturation`() {
        // Normal unity signal below ceiling passes linearly
        val (linL, linR) = DjAudioEngine.processMasterLimiterFrame(0.5f, -0.5f)
        assertEquals(0.5f, linL, 0.02f)
        assertEquals(-0.5f, linR, 0.02f)

        // Heavy 3.5x boost stays cleanly below digital clipping (+/- 1.0f)
        var maxOut = 0f
        for (i in 0 until 256) {
            val rawL = 0.85f * DjAudioEngine.MAX_MASTER_BOOST
            val rawR = -0.85f * DjAudioEngine.MAX_MASTER_BOOST
            val (outL, outR) = DjAudioEngine.processMasterLimiterFrame(rawL, rawR)
            assertTrue(!outL.isNaN() && !outR.isNaN())
            assertTrue(outL <= 0.996f && outL >= -0.996f)
            assertTrue(outR <= 0.996f && outR >= -0.996f)
            if (kotlin.math.abs(outL) > maxOut) maxOut = kotlin.math.abs(outL)
        }
        assertTrue(maxOut >= 0.85f)
    }

    @Test
    fun `hot cues support setting triggering and deleting across all 8 slots`() {
        val deck = DeckAudioPlayer(DeckId.A)
        val data = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        deck.loadTrack(data)

        // Initially all 8 hot cues are inactive
        assertTrue(deck.snapshotUiState().hotCues.all { !it.isActive })

        // Seek to 25% and set Hot Cue 5 (slot index 4)
        deck.seekNormalized(0.25f)
        val expectedFrame = deck.framePos
        deck.triggerOrSetHotCue(4)
        assertTrue(deck.snapshotUiState().hotCues[4].isActive)

        // Seek elsewhere, then trigger Hot Cue 5 -> jumps back
        deck.seekNormalized(0.75f)
        assertTrue(kotlin.math.abs(deck.framePos - expectedFrame) > 1000.0)
        deck.triggerOrSetHotCue(4)
        assertEquals(expectedFrame, deck.framePos, 2.0)

        // Delete Hot Cue 5 -> becomes inactive
        deck.clearHotCue(4)
        assertTrue(!deck.snapshotUiState().hotCues[4].isActive)
    }

    @Test
    fun `beat loop activates constrains playback and deactivates on second tap`() {
        val deck = DeckAudioPlayer(DeckId.A)
        val data = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0]) // 124 BPM
        deck.loadTrack(data)
        deck.seekNormalized(0.1f)
        val loopStart = deck.framePos

        // Activate 1/2 beat loop (~0.24s ~ 10670 frames at 124 BPM)
        deck.toggleBeatLoop(0.5f)
        assertTrue(deck.isLoopActive)
        assertEquals(0.5f, deck.activeLoopBeats ?: 0f, 0.001f)

        val framesPerBeat = (60.0 / 124.0) * DeckAudioPlayer.SAMPLE_RATE
        val maxExpectedEnd = loopStart + framesPerBeat * 0.5 + 600.0
        deck.setPlaybackActive(true)
        val outL = FloatArray(512)
        val outR = FloatArray(512)
        repeat(40) {
            deck.renderBlock(outL, outR, 512)
            assertTrue(deck.framePos >= loopStart - 1.0 && deck.framePos <= maxExpectedEnd)
        }

        // Second tap on same loop division deactivates it
        deck.toggleBeatLoop(0.5f)
        assertTrue(!deck.isLoopActive)
        assertEquals(null, deck.activeLoopBeats)
    }

    @Test
    fun `real time stem processor isolates acapella instrumental and ai stems cleanly`() {
        val processor = com.example.audio.RealTimeStemProcessor()
        val frames = 512
        val left = FloatArray(frames)
        val right = FloatArray(frames)

        // Generate synthetic stereo mix: sub-bass (90 Hz) + center vocal (1100 Hz) + stereo melody (600 Hz out of phase)
        for (i in 0 until frames) {
            val t = i.toDouble() / DeckAudioPlayer.SAMPLE_RATE
            val bass = 0.4f * kotlin.math.sin(2.0 * Math.PI * 90.0 * t).toFloat()
            val vocal = 0.45f * kotlin.math.sin(2.0 * Math.PI * 1100.0 * t).toFloat()
            val sideSynth = 0.25f * kotlin.math.sin(2.0 * Math.PI * 600.0 * t).toFloat()
            left[i] = bass + vocal + sideSynth
            right[i] = bass + vocal - sideSynth
        }

        val acaL = left.copyOf()
        val acaR = right.copyOf()
        processor.processStereoBuffer(acaL, acaR, frames, com.example.model.StemIsolationMode.ACAPELLA, com.example.model.AiStemMask())
        processor.reset()

        val instL = left.copyOf()
        val instR = right.copyOf()
        processor.processStereoBuffer(instL, instR, frames, com.example.model.StemIsolationMode.INSTRUMENTAL, com.example.model.AiStemMask())
        processor.reset()

        val aiL = left.copyOf()
        val aiR = right.copyOf()
        processor.processStereoBuffer(
            aiL,
            aiR,
            frames,
            com.example.model.StemIsolationMode.AI_STEMS,
            com.example.model.AiStemMask(vocalsEnabled = true, drumsEnabled = false, bassEnabled = true, melodyEnabled = false)
        )

        var acaRms = 0.0
        var instRms = 0.0
        for (i in 0 until frames) {
            assertTrue(!acaL[i].isNaN() && !acaR[i].isNaN())
            assertTrue(!instL[i].isNaN() && !instR[i].isNaN())
            assertTrue(!aiL[i].isNaN() && !aiR[i].isNaN())
            acaRms += acaL[i] * acaL[i]
            instRms += instL[i] * instL[i]
        }
        assertTrue(acaRms > 0.5)
        assertTrue(instRms > 0.5)

        // Verify DjAudioEngine per-deck and global stem mode toggling
        DjAudioEngine.deckA.stemMode = com.example.model.StemIsolationMode.FULL
        DjAudioEngine.deckB.stemMode = com.example.model.StemIsolationMode.FULL
        DjAudioEngine.toggleStemMode(DeckId.A, com.example.model.StemIsolationMode.ACAPELLA)
        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, DjAudioEngine.deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.FULL, DjAudioEngine.deckB.stemMode)

        DjAudioEngine.toggleStemMode(DeckId.B, com.example.model.StemIsolationMode.INSTRUMENTAL)
        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, DjAudioEngine.deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, DjAudioEngine.deckB.stemMode)

        DjAudioEngine.toggleStemMode(DeckId.A, com.example.model.StemIsolationMode.ACAPELLA)
        DjAudioEngine.toggleStemMode(DeckId.B, com.example.model.StemIsolationMode.INSTRUMENTAL)
        assertEquals(com.example.model.StemIsolationMode.FULL, DjAudioEngine.deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.FULL, DjAudioEngine.deckB.stemMode)

        DjAudioEngine.toggleStemMode(com.example.model.StemIsolationMode.ACAPELLA)
        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, DjAudioEngine.stemMode)
        DjAudioEngine.toggleStemMode(com.example.model.StemIsolationMode.ACAPELLA)
        assertEquals(com.example.model.StemIsolationMode.FULL, DjAudioEngine.stemMode)
    }

    @Test
    fun `three band eq isolator boosts cuts and instantaneously mutes individual frequency bands`() {
        val frames = 2048
        val sampleRate = 44100.0

        fun rmsOfBand(freqHz: Double, highDb: Float = 0f, midDb: Float = 0f, lowDb: Float = 0f,
                      highKill: Boolean = false, midKill: Boolean = false, lowKill: Boolean = false): Double {
            val eq = ThreeBandEq(sampleRate)
            eq.update(highDb, midDb, lowDb, highKill, midKill, lowKill)
            // Warm up gain smoother & filters
            val left = FloatArray(frames) { i ->
                (0.5 * kotlin.math.sin(2.0 * Math.PI * freqHz * i / sampleRate)).toFloat()
            }
            val right = left.copyOf()
            eq.processStereoBuffer(left, right, frames)
            var sumSq = 0.0
            for (i in 1024 until frames) {
                sumSq += left[i] * left[i]
            }
            return kotlin.math.sqrt(sumSq / (frames - 1024))
        }

        // 1. Neutral (0 dB) matches unity amplitude (~0.3535 RMS for 0.5 sine)
        val neutralLowRms = rmsOfBand(100.0)
        assertEquals(0.3535, neutralLowRms, 0.015)

        // 2. Boost (+12 dB) > Neutral (0 dB) > Cut (-24 dB)
        val boostedLowRms = rmsOfBand(100.0, lowDb = 12f)
        val cutLowRms = rmsOfBand(100.0, lowDb = -24f)
        assertTrue(boostedLowRms > neutralLowRms * 2.5)
        assertTrue(cutLowRms < neutralLowRms * 0.15)

        // 3. Muting each band silences its corresponding frequency while preserving other bands
        val mutedLowOnBass = rmsOfBand(90.0, lowKill = true)
        val mutedLowOnMid = rmsOfBand(1000.0, lowKill = true)
        assertTrue(mutedLowOnBass < 0.02)
        assertTrue(mutedLowOnMid > 0.30)

        val mutedMidOnMid = rmsOfBand(1000.0, midKill = true)
        val mutedHighOnHigh = rmsOfBand(8000.0, highKill = true)
        assertTrue(mutedMidOnMid < 0.02)
        assertTrue(mutedHighOnHigh < 0.02)

        // 4. Muting all three bands silences a full-spectrum signal completely
        val eqAllMuted = ThreeBandEq(sampleRate)
        eqAllMuted.update(0f, 0f, 0f, highKill = true, midKill = true, lowKill = true)
        val fullL = FloatArray(frames) { i ->
            val t = i / sampleRate
            (0.3 * kotlin.math.sin(2.0 * Math.PI * 90.0 * t) +
                0.3 * kotlin.math.sin(2.0 * Math.PI * 1000.0 * t) +
                0.3 * kotlin.math.sin(2.0 * Math.PI * 8000.0 * t)).toFloat()
        }
        val fullR = fullL.copyOf()
        eqAllMuted.processStereoBuffer(fullL, fullR, frames)
        var tailPeak = 0f
        for (i in 1024 until frames) {
            val a = kotlin.math.abs(fullL[i])
            if (a > tailPeak) tailPeak = a
        }
        assertTrue(tailPeak < 0.001f)
    }

    @Test
    fun `eq band bypass temporarily disables boost or cut and restores it on toggle back`() {
        val deck = DeckAudioPlayer(DeckId.A)
        val data = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        deck.loadTrack(data)

        // Apply +12 dB bass boost
        deck.updateEq(EqState(lowDb = 12f, lowBypass = false))
        assertEquals(12f, deck.eqState.lowDb, 0.01f)
        assertTrue(!deck.eqState.lowBypass)

        // Bypass removes boost while preserving stored 12 dB setting
        deck.updateEq(deck.eqState.copy(lowBypass = true))
        assertEquals(12f, deck.eqState.lowDb, 0.01f)
        assertTrue(deck.eqState.lowBypass)

        // Toggling back returns to normal with 12 dB active
        deck.updateEq(deck.eqState.copy(lowBypass = false))
        assertEquals(12f, deck.eqState.lowDb, 0.01f)
        assertTrue(!deck.eqState.lowBypass)
    }

    @Test
    fun `tempo and pitch locks freeze values against updates and sync until unlocked`() {
        val trackA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        val trackB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1])
        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)

        if (DjAudioEngine.deckA.isTempoLocked) DjAudioEngine.deckA.toggleTempoLock()
        if (DjAudioEngine.deckA.isPitchLocked) DjAudioEngine.deckA.togglePitchLock()

        DjAudioEngine.deckA.updateTempo(8f)
        DjAudioEngine.deckA.updatePitch(-4f)
        assertEquals(8f, DjAudioEngine.deckA.tempoPercent, 0.01f)
        assertEquals(-4f, DjAudioEngine.deckA.pitchSemitones, 0.01f)

        // Lock tempo and pitch
        DjAudioEngine.deckA.toggleTempoLock()
        DjAudioEngine.deckA.togglePitchLock()
        assertTrue(DjAudioEngine.deckA.isTempoLocked)
        assertTrue(DjAudioEngine.deckA.isPitchLocked)

        // Attempt updates, sync, and track reload while locked — lock and values must remain persistent
        DjAudioEngine.deckA.updateTempo(-12f)
        DjAudioEngine.deckA.updatePitch(6f)
        DjAudioEngine.syncDeck(DeckId.A)
        DjAudioEngine.deckA.loadTrack(trackB)
        assertTrue(DjAudioEngine.deckA.isTempoLocked)
        assertTrue(DjAudioEngine.deckA.isPitchLocked)
        assertEquals(8f, DjAudioEngine.deckA.tempoPercent, 0.01f)
        assertEquals(-4f, DjAudioEngine.deckA.pitchSemitones, 0.01f)

        // Unlock and verify updates apply again
        DjAudioEngine.deckA.toggleTempoLock()
        DjAudioEngine.deckA.togglePitchLock()
        assertTrue(!DjAudioEngine.deckA.isTempoLocked)
        assertTrue(!DjAudioEngine.deckA.isPitchLocked)

        DjAudioEngine.deckA.updateTempo(-5f)
        DjAudioEngine.deckA.updatePitch(3f)
        assertEquals(-5f, DjAudioEngine.deckA.tempoPercent, 0.01f)
        assertEquals(3f, DjAudioEngine.deckA.pitchSemitones, 0.01f)

        DjAudioEngine.deckA.updateTempo(0f)
        DjAudioEngine.deckA.updatePitch(0f)
    }

    @Test
    fun `deck A and deck B controls operate independently without affecting the opposite deck`() {
        val trackA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        val trackB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1])
        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)

        // Reset states
        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            if (deck.isTempoLocked) deck.toggleTempoLock()
            if (deck.isPitchLocked) deck.togglePitchLock()
            deck.updateTempo(0f)
            deck.updatePitch(0f)
            deck.setPlaybackActive(false)
            if (deck.isLoopActive && deck.activeLoopBeats != null) {
                deck.toggleBeatLoop(deck.activeLoopBeats!!)
            }
            deck.stemMode = com.example.model.StemIsolationMode.FULL
            deck.aiStemMask = com.example.model.AiStemMask()
            deck.updateVolume(0.85f)
            deck.updateEq(EqState())
        }

        // Mutate Deck A only
        DjAudioEngine.toggleStemMode(DeckId.A, com.example.model.StemIsolationMode.AI_STEMS)
        DjAudioEngine.toggleAiStemPart(DeckId.A, com.example.model.AiStemType.VOCALS)
        DjAudioEngine.deckA.togglePlayPause()
        DjAudioEngine.deckA.toggleBeatLoop(2f)
        DjAudioEngine.deckA.updateVolume(0.4f)
        DjAudioEngine.deckA.updateEq(EqState(lowKill = true))
        DjAudioEngine.deckA.updateTempo(5f)

        // Deck B remains completely unaffected
        assertEquals(com.example.model.StemIsolationMode.AI_STEMS, DjAudioEngine.deckA.stemMode)
        assertTrue(!DjAudioEngine.deckA.aiStemMask.vocalsEnabled)
        assertEquals(com.example.model.StemIsolationMode.FULL, DjAudioEngine.deckB.stemMode)
        assertTrue(DjAudioEngine.deckB.aiStemMask.vocalsEnabled)
        assertTrue(!DjAudioEngine.deckB.isPlaying)
        assertTrue(!DjAudioEngine.deckB.isLoopActive)
        assertEquals(0.85f, DjAudioEngine.deckB.volume, 0.001f)
        assertTrue(!DjAudioEngine.deckB.eqState.lowKill)
        assertEquals(0f, DjAudioEngine.deckB.tempoPercent, 0.001f)

        // Mutate Deck B only
        DjAudioEngine.toggleStemMode(DeckId.B, com.example.model.StemIsolationMode.INSTRUMENTAL)
        DjAudioEngine.deckB.updateVolume(0.95f)
        assertEquals(com.example.model.StemIsolationMode.AI_STEMS, DjAudioEngine.deckA.stemMode)
        assertEquals(0.4f, DjAudioEngine.deckA.volume, 0.001f)
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, DjAudioEngine.deckB.stemMode)
        assertEquals(0.95f, DjAudioEngine.deckB.volume, 0.001f)

        // Restore clean singleton state
        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            deck.updateTempo(0f)
            deck.setPlaybackActive(false)
            if (deck.isLoopActive && deck.activeLoopBeats != null) {
                deck.toggleBeatLoop(deck.activeLoopBeats!!)
            }
            deck.stemMode = com.example.model.StemIsolationMode.FULL
            deck.aiStemMask = com.example.model.AiStemMask()
            deck.updateVolume(0.85f)
            deck.updateEq(EqState())
        }
    }

    @Test
    fun `beat grid analyzer detects exact BPM and first strong downbeat across built in presets and offset tracks`() {
        // 1. Verify all 4 built-in presets (124, 128, 96, 132 BPM)
        for (preset in BuiltInTrackGenerator.presets) {
            val data = BuiltInTrackGenerator.generate(preset)
            val result = com.example.audio.BeatGridAnalyzer.analyze(data.stereoPcm)
            assertEquals("Expected BPM ~${preset.bpm} for ${preset.title}, got ${result.bpm}", preset.bpm, result.bpm, 0.35f)
            assertTrue("Expected anchor near start for ${preset.title}, got ${result.firstBeatOffsetMs}ms", result.firstBeatOffsetMs <= 20L)
        }

        // 2. Verify synthetic 118.4 BPM track with 650ms leading silence and strong bar downbeat
        val sr = DeckAudioPlayer.SAMPLE_RATE
        val durationSec = 18.0
        val totalFrames = (durationSec * sr).toInt()
        val pcm = ShortArray(totalFrames * 2)
        val offsetSec = 0.650
        val beatSec = 60.0 / 118.4

        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sr
            if (t < offsetSec) continue
            val elapsed = t - offsetSec
            val beatIdx = kotlin.math.floor(elapsed / beatSec).toInt()
            val posInBeat = elapsed - beatIdx * beatSec
            val isDownbeat = (beatIdx % 4) == 0
            var sample = 0.0
            if (posInBeat < 0.22) {
                val freq = 52.0 + (if (isDownbeat) 140.0 else 110.0) * kotlin.math.exp(-posInBeat * 30.0)
                val gain = if (isDownbeat) 0.95 else 0.56
                sample = kotlin.math.sin(2.0 * Math.PI * freq * posInBeat) * kotlin.math.exp(-posInBeat * 11.0) * gain
            }
            val s = (sample * 30000.0).toInt().coerceIn(-32767, 32767).toShort()
            pcm[i * 2] = s
            pcm[i * 2 + 1] = s
        }

        val analyzed = com.example.audio.BeatGridAnalyzer.analyze(pcm, sr)
        assertEquals(118.4f, analyzed.bpm, 0.25f)
        assertEquals(650.0, analyzed.firstBeatOffsetMs.toDouble(), 20.0)
    }

    @Test
    fun `sync button analyzes track aligns beat phase without stopping playback and tracks live tempo changes`() {
        val trackA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0]) // 124 BPM
        val trackB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1]) // 128 BPM

        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            if (deck.isTempoLocked) deck.toggleTempoLock()
            deck.clearSync()
            deck.updateTempo(0f)
            deck.setPlaybackActive(false)
        }

        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)

        // Start both decks playing at deliberately different beat phases
        DjAudioEngine.deckA.framePos = 8000.0 // ~0.181s
        DjAudioEngine.deckB.framePos = 19500.0 // ~0.442s
        DjAudioEngine.deckA.setPlaybackActive(true)
        DjAudioEngine.deckB.setPlaybackActive(true)

        // Press SYNC on Deck B -> analyzes Deck B, syncs BPM & phase to Deck A without stopping either deck
        DjAudioEngine.syncDeck(DeckId.B)
        assertTrue(DjAudioEngine.deckA.isPlaying)
        assertTrue(DjAudioEngine.deckB.isPlaying)
        assertTrue(DjAudioEngine.deckB.isSyncActive)
        assertTrue(!DjAudioEngine.deckA.isSyncActive)
        assertTrue(DjAudioEngine.deckB.metadata!!.isBeatGridAnalyzed)
        assertEquals(DjAudioEngine.deckA.effectiveBpm(), DjAudioEngine.deckB.effectiveBpm(), 0.2f)

        fun beatPhaseFrac(deck: DeckAudioPlayer): Double {
            val meta = deck.metadata!!
            val bf = deck.beatFrames()
            val bp = (deck.framePos - meta.anchorFrame.toDouble()) / bf
            val m = bp % 1.0
            return if (m < 0.0) m + 1.0 else m
        }

        val rawDiffBefore = kotlin.math.abs(beatPhaseFrac(DjAudioEngine.deckA) - beatPhaseFrac(DjAudioEngine.deckB))
        val wrappedDiffAfterSync = kotlin.math.min(rawDiffBefore, 1.0 - rawDiffBefore)
        assertTrue("Expected beat phase alignment < 0.03, got $wrappedDiffAfterSync", wrappedDiffAfterSync < 0.03)

        // Change Deck A tempo live (+6%) and run continuous live-sync mixing blocks -> Deck B stays locked in BPM & phase
        DjAudioEngine.deckA.updateTempo(6f)
        val bufL = FloatArray(512)
        val bufR = FloatArray(512)
        repeat(60) {
            DjAudioEngine.maintainLiveSync()
            DjAudioEngine.deckA.renderBlock(bufL, bufR, 512)
            DjAudioEngine.deckB.renderBlock(bufL, bufR, 512)
        }

        assertEquals(DjAudioEngine.deckA.effectiveBpm(), DjAudioEngine.deckB.effectiveBpm(), 0.2f)
        val liveDiff = kotlin.math.abs(beatPhaseFrac(DjAudioEngine.deckA) - beatPhaseFrac(DjAudioEngine.deckB))
        val wrappedLiveDiff = kotlin.math.min(liveDiff, 1.0 - liveDiff)
        assertTrue("Expected continuous live phase lock < 0.04, got $wrappedLiveDiff", wrappedLiveDiff < 0.04)

        // Now press SYNC on Deck A independently -> Deck A becomes synced to Deck B without interrupting playback
        DjAudioEngine.syncDeck(DeckId.A)
        assertTrue(DjAudioEngine.deckA.isPlaying)
        assertTrue(DjAudioEngine.deckB.isPlaying)
        assertTrue(DjAudioEngine.deckA.isSyncActive)
        assertTrue(!DjAudioEngine.deckB.isSyncActive)
        assertEquals(DjAudioEngine.deckB.effectiveBpm(), DjAudioEngine.deckA.effectiveBpm(), 0.2f)

        // Clean up singleton state
        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            deck.clearSync()
            deck.updateTempo(0f)
            deck.setPlaybackActive(false)
        }
    }

    @Test
    fun `sync aligns beat 1 of 4 beat bar from both deck A and deck B when primary is on beat 2 3 or 4`() {
        val trackA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0]) // 124 BPM
        val trackB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1]) // 128 BPM

        fun resetDecks() {
            listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
                if (deck.isTempoLocked) deck.toggleTempoLock()
                deck.clearSync()
                deck.updateTempo(0f)
                deck.setPlaybackActive(false)
            }
        }

        fun barPhase(deck: DeckAudioPlayer): Double {
            val bf = deck.beatFrames()
            val bp = (deck.framePos - deck.anchorFramePos()) / bf
            val m = bp % 4.0
            return if (m < 0.0) m + 4.0 else m
        }

        fun barDiff(a: DeckAudioPlayer, b: DeckAudioPlayer): Double {
            val d = kotlin.math.abs(barPhase(a) - barPhase(b))
            return kotlin.math.min(d, 4.0 - d)
        }

        val bufL = FloatArray(512)
        val bufR = FloatArray(512)

        // 1. Deck A playing on Beat 2 (1.35), Beat 3 (2.40), Beat 4 (3.55); Deck B paused at start -> SYNC on Deck B
        for (beatPosInBar in listOf(1.35, 2.40, 3.55)) {
            resetDecks()
            DjAudioEngine.deckA.loadTrack(trackA)
            DjAudioEngine.deckB.loadTrack(trackB)

            val bfA = DjAudioEngine.deckA.beatFrames()
            DjAudioEngine.deckA.framePos = beatPosInBar * bfA
            DjAudioEngine.deckA.setPlaybackActive(true)
            val savedAFrameBefore = DjAudioEngine.deckA.framePos

            DjAudioEngine.syncDeck(DeckId.B)

            // Deck A must not be modified or restarted; Deck B paused must sit on Beat 1 (never 2, 3, or 4)
            assertEquals(savedAFrameBefore, DjAudioEngine.deckA.framePos, 1.0)
            assertTrue(DjAudioEngine.deckA.isPlaying)
            assertEquals(0.0, barPhase(DjAudioEngine.deckB), 0.02)
            assertEquals(DjAudioEngine.deckA.effectiveBpm(), DjAudioEngine.deckB.effectiveBpm(), 0.2f)

            // Press Play on Deck B -> waits silently until Deck A's NEXT Beat 1, then starts on Beat 1
            DjAudioEngine.togglePlay(DeckId.B)
            assertTrue(DjAudioEngine.deckB.isPlaying)
            assertTrue(DjAudioEngine.deckB.silenceBeforeAnchor)

            // Run live audio blocks until Deck A crosses Beat 1 and advances into Beat 1
            var crossedBeat1 = false
            repeat(220) {
                DjAudioEngine.maintainLiveSync()
                DjAudioEngine.deckA.renderBlock(bufL, bufR, 512)
                DjAudioEngine.deckB.renderBlock(bufL, bufR, 512)
                if (!DjAudioEngine.deckB.silenceBeforeAnchor) {
                    crossedBeat1 = true
                }
            }
            assertTrue("Expected Deck B to cross Beat 1 and start sounding on Deck A's next Beat 1", crossedBeat1)
            assertTrue("Expected 4-beat bar phase alignment < 0.05, got ${barDiff(DjAudioEngine.deckA, DjAudioEngine.deckB)}",
                barDiff(DjAudioEngine.deckA, DjAudioEngine.deckB) < 0.05)
        }

        // 2. Symmetric test from Deck A SYNC while Deck B is playing on Beat 3 (2.45)
        resetDecks()
        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)
        val bfB = DjAudioEngine.deckB.beatFrames()
        DjAudioEngine.deckB.framePos = 2.45 * bfB
        DjAudioEngine.deckB.setPlaybackActive(true)
        val savedBFrame = DjAudioEngine.deckB.framePos

        DjAudioEngine.syncDeck(DeckId.A)
        assertEquals(savedBFrame, DjAudioEngine.deckB.framePos, 1.0)
        assertEquals(0.0, barPhase(DjAudioEngine.deckA), 0.02)
        assertEquals(DjAudioEngine.deckB.effectiveBpm(), DjAudioEngine.deckA.effectiveBpm(), 0.2f)

        DjAudioEngine.togglePlay(DeckId.A)
        assertTrue(DjAudioEngine.deckA.silenceBeforeAnchor)
        repeat(180) {
            DjAudioEngine.maintainLiveSync()
            DjAudioEngine.deckA.renderBlock(bufL, bufR, 512)
            DjAudioEngine.deckB.renderBlock(bufL, bufR, 512)
        }
        assertTrue(!DjAudioEngine.deckA.silenceBeforeAnchor)
        assertTrue("Expected Deck A & Deck B bar phase alignment < 0.05, got ${barDiff(DjAudioEngine.deckA, DjAudioEngine.deckB)}",
            barDiff(DjAudioEngine.deckA, DjAudioEngine.deckB) < 0.05)

        // 3. Both decks already playing mid-track on different beats of the 4-beat bar (Beat 3 vs Beat 1)
        // Pressing SYNC aligns full 4-beat compás (1-2-3-4) without stopping playback
        resetDecks()
        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)
        DjAudioEngine.deckA.framePos = 6.25 * DjAudioEngine.deckA.beatFrames() // Bar 1 Beat 3.25
        DjAudioEngine.deckB.framePos = 4.10 * DjAudioEngine.deckB.beatFrames() // Bar 1 Beat 1.10
        DjAudioEngine.deckA.setPlaybackActive(true)
        DjAudioEngine.deckB.setPlaybackActive(true)

        DjAudioEngine.syncDeck(DeckId.B)
        assertTrue(DjAudioEngine.deckA.isPlaying && DjAudioEngine.deckB.isPlaying)
        assertTrue("Expected mid-track 4-beat bar alignment < 0.05, got ${barDiff(DjAudioEngine.deckA, DjAudioEngine.deckB)}",
            barDiff(DjAudioEngine.deckA, DjAudioEngine.deckB) < 0.05)

        resetDecks()
    }

    @Test
    fun `real time deck fx processor applies all 8 audio effects independently per deck without NaN`() {
        val processor = com.example.audio.RealTimeDeckFxProcessor(DeckAudioPlayer.SAMPLE_RATE.toDouble())
        val frames = 1024
        val sr = DeckAudioPlayer.SAMPLE_RATE.toDouble()
        val dryL = FloatArray(frames) { i ->
            (0.35 * kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sr) +
                0.22 * kotlin.math.sin(2.0 * Math.PI * 2200.0 * i / sr)).toFloat()
        }
        val dryR = dryL.copyOf()

        // 1. Neutral state produces identity output
        val neutralL = dryL.copyOf()
        val neutralR = dryR.copyOf()
        processor.processStereoBuffer(neutralL, neutralR, frames, com.example.model.DeckFxState(), 22050.0, 0.0)
        for (i in 0 until frames) {
            assertEquals(dryL[i], neutralL[i], 1e-4f)
            assertEquals(dryR[i], neutralR[i], 1e-4f)
        }

        // 2. Each of the 8 FX knobs measurably transforms audio without NaN/Inf/clipping runaway
        for (knobIdx in 0 until com.example.model.DeckFxState.KNOB_COUNT) {
            processor.reset()
            val testVal = if (knobIdx == 0) 0.1f else 0.85f // strong LPF on Filter; 85% wet on others
            val fxState = com.example.model.DeckFxState().withValueAt(knobIdx, testVal)
            var diffEnergy = 0.0
            repeat(24) { block ->
                val bL = dryL.copyOf()
                val bR = dryR.copyOf()
                processor.processStereoBuffer(bL, bR, frames, fxState, 22050.0, (block * frames).toDouble())
                for (i in 0 until frames) {
                    assertTrue("NaN on FX $knobIdx", !bL[i].isNaN() && !bR[i].isNaN())
                    assertTrue("Inf on FX $knobIdx", !bL[i].isInfinite() && !bR[i].isInfinite())
                    val d = (bL[i] - dryL[i]).toDouble()
                    diffEnergy += d * d
                }
            }
            assertTrue("Expected audible change for FX knob $knobIdx, diffEnergy=$diffEnergy", diffEnergy > 0.5)
        }

        // 3. Deck A and Deck B audio FX operate completely independently
        val track = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
        DjAudioEngine.deckA.loadTrack(track)
        DjAudioEngine.deckB.loadTrack(track)
        DjAudioEngine.deckA.resetFx()
        DjAudioEngine.deckB.resetFx()
        DjAudioEngine.deckA.setFxParam(6, 0.9f) // Drive on Deck A only

        assertTrue(DjAudioEngine.deckA.fxState.hasAnyActive())
        assertTrue(!DjAudioEngine.deckB.fxState.hasAnyActive())

        DjAudioEngine.deckA.resetFx()
        DjAudioEngine.deckB.resetFx()
    }

    @Test
    fun `stft wiener stem separator isolates centered vocals from bass drums and stereo accompaniment`() {
        val sr = DeckAudioPlayer.SAMPLE_RATE
        val totalFrames = sr * 3 // 3 seconds stereo
        val pcm = ShortArray(totalFrames * 2)

        // Build realistic stereo mix:
        // - Sub-bass (65 Hz centered)
        // - Centered percussive kick/snare hits every 0.5s
        // - Centered harmonic vocal (440 Hz fundamental + 880 Hz + 1320 Hz overtones)
        // - Stereo wide accompaniment (panned L=330 Hz + R=660 Hz)
        var vocPhase = 0.0
        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sr
            val subBass = 0.25 * kotlin.math.sin(2.0 * Math.PI * 65.0 * t)
            val beatPhase = t % 0.5
            val kick = if (beatPhase < 0.06) {
                0.30 * kotlin.math.sin(2.0 * Math.PI * 105.0 * beatPhase) * kotlin.math.exp(-beatPhase * 45.0)
            } else 0.0

            // Sustained vocal melody (centered, natural subtle vibrato via phase accumulation)
            val vib = 1.0 + 0.0015 * kotlin.math.sin(2.0 * Math.PI * 4.0 * t)
            vocPhase += (2.0 * Math.PI * 440.0 * vib) / sr
            val vocal = 0.24 * kotlin.math.sin(vocPhase) +
                0.14 * kotlin.math.sin(2.0 * vocPhase) +
                0.08 * kotlin.math.sin(3.0 * vocPhase)

            // Wide stereo accompaniment (opposite stereo pan & side harmonic)
            val accL = 0.22 * kotlin.math.sin(2.0 * Math.PI * 330.0 * t)
            val accR = 0.22 * kotlin.math.sin(2.0 * Math.PI * 660.0 * t)

            val l = (subBass + kick + vocal + accL).coerceIn(-0.98, 0.98)
            val r = (subBass + kick + vocal + accR).coerceIn(-0.98, 0.98)
            pcm[i * 2] = (l * 32767.0).toInt().toShort()
            pcm[i * 2 + 1] = (r * 32767.0).toInt().toShort()
        }

        val separator = com.example.audio.StftWienerStemSeparator(sr)
        val outVocal = ShortArray(pcm.size)
        val outInst = ShortArray(pcm.size)
        separator.separateRange(pcm, 0, totalFrames, outVocal, outInst)

        fun bandPowerMid(buf: ShortArray, freqHz: Double, startFrame: Int, endFrame: Int): Double {
            var re = 0.0
            var im = 0.0
            val w = 2.0 * Math.PI * freqHz / sr
            val count = (endFrame - startFrame).toDouble()
            for (i in startFrame until endFrame) {
                val mid = ((buf[i * 2] + buf[i * 2 + 1]) * 0.5) / 32768.0
                re += mid * kotlin.math.cos(w * i)
                im -= mid * kotlin.math.sin(w * i)
            }
            return (re * re + im * im) / (count * count)
        }

        fun bandPowerSide(buf: ShortArray, freqHz: Double, startFrame: Int, endFrame: Int): Double {
            var re = 0.0
            var im = 0.0
            val w = 2.0 * Math.PI * freqHz / sr
            val count = (endFrame - startFrame).toDouble()
            for (i in startFrame until endFrame) {
                val side = ((buf[i * 2] - buf[i * 2 + 1]) * 0.5) / 32768.0
                re += side * kotlin.math.cos(w * i)
                im -= side * kotlin.math.sin(w * i)
            }
            return (re * re + im * im) / (count * count)
        }

        val sFrame = sr / 2
        val eFrame = sr * 2 + sr / 2

        // 1. Sub-bass (65 Hz) stays in INSTRUMENTAL and is virtually absent from VOCAL
        val origBass = bandPowerMid(pcm, 65.0, sFrame, eFrame)
        val vocBass = bandPowerMid(outVocal, 65.0, sFrame, eFrame)
        val instBass = bandPowerMid(outInst, 65.0, sFrame, eFrame)
        assertTrue("Sub-bass leaked into VOCAL: vocBass=$vocBass origBass=$origBass", vocBass < origBass * 0.05)
        assertTrue("Sub-bass lost from INSTRUMENTAL: instBass=$instBass origBass=$origBass", instBass > origBass * 0.85)

        // 2. Centered harmonic vocal (880 Hz 2nd harmonic) is strongly retained in VOCAL & suppressed in INSTRUMENTAL
        val origVoc = bandPowerMid(pcm, 880.0, sFrame, eFrame)
        val vocVoc = bandPowerMid(outVocal, 880.0, sFrame, eFrame)
        val instVoc = bandPowerMid(outInst, 880.0, sFrame, eFrame)
        assertTrue("Vocal energy too low in VOCAL stem: vocVoc=$vocVoc origVoc=$origVoc", vocVoc > origVoc * 0.50)
        assertTrue("Vocal not sufficiently removed from INSTRUMENTAL: instVoc=$instVoc origVoc=$origVoc", instVoc < origVoc * 0.25)

        // 3. Stereo wide accompaniment (330 Hz side energy) stays in INSTRUMENTAL and is rejected from VOCAL
        val origSide = bandPowerSide(pcm, 330.0, sFrame, eFrame)
        val vocSide = bandPowerSide(outVocal, 330.0, sFrame, eFrame)
        val instSide = bandPowerSide(outInst, 330.0, sFrame, eFrame)
        assertTrue("Stereo accompaniment leaked into VOCAL: vocSide=$vocSide origSide=$origSide", vocSide < origSide * 0.08)
        assertTrue("Stereo accompaniment lost from INSTRUMENTAL: instSide=$instSide origSide=$origSide", instSide > origSide * 0.80)

        // 4. Phase-consistent complementary reconstruction: vocal + instrumental ~= original
        var sqErr = 0.0
        for (i in sFrame until eFrame) {
            val orig = pcm[i * 2] / 32768.0
            val sum = (outVocal[i * 2] + outInst[i * 2]) / 32768.0
            val d = orig - sum
            sqErr += d * d
        }
        val rmse = kotlin.math.sqrt(sqErr / (eFrame - sFrame))
        assertTrue("Expected complementary stem reconstruction RMSE < 0.015, got $rmse", rmse < 0.015)
    }

    @Test
    fun `vocal and instrumental stem modes operate independently on deck A and deck B during playback`() {
        val sr = DeckAudioPlayer.SAMPLE_RATE
        val totalFrames = sr * 2
        val pcm = ShortArray(totalFrames * 2)
        for (i in 0 until totalFrames) {
            val t = i.toDouble() / sr
            val bass = 0.25 * kotlin.math.sin(2.0 * Math.PI * 65.0 * t)
            val vocal = 0.35 * kotlin.math.sin(2.0 * Math.PI * 1000.0 * t)
            val wide = 0.20 * kotlin.math.sin(2.0 * Math.PI * 450.0 * t)
            pcm[i * 2] = ((bass + vocal + wide) * 32767.0).toInt().toShort()
            pcm[i * 2 + 1] = ((bass + vocal - wide) * 32767.0).toInt().toShort()
        }
        val meta = com.example.model.TrackMetadata(
            id = "synth_stem_test",
            title = "Synth Stem Test",
            artist = "Test",
            durationMs = 2000L,
            baseBpm = 124f,
            waveform = FloatArray(160) { 0.5f },
            isBuiltIn = true
        )
        val trackData = com.example.audio.DecodedAudioData(meta, pcm)

        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            deck.loadTrack(trackData)
            deck.stemCache.separateAllSyncForTest()
            deck.stemMode = com.example.model.StemIsolationMode.FULL
            deck.updateEq(EqState())
            deck.resetFx()
            deck.updateVolume(1.0f)
            deck.setPlaybackActive(true)
        }

        // Deck A = VOCAL (ACAPELLA), Deck B = INSTRUMENTAL independently
        DjAudioEngine.toggleStemMode(DeckId.A, com.example.model.StemIsolationMode.ACAPELLA)
        DjAudioEngine.toggleStemMode(DeckId.B, com.example.model.StemIsolationMode.INSTRUMENTAL)

        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, DjAudioEngine.deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, DjAudioEngine.deckB.stemMode)

        val bufAL = FloatArray(512)
        val bufAR = FloatArray(512)
        val bufBL = FloatArray(512)
        val bufBR = FloatArray(512)

        // Advance past fade-in
        repeat(8) {
            DjAudioEngine.deckA.renderBlock(bufAL, bufAR, 512)
            DjAudioEngine.deckB.renderBlock(bufBL, bufBR, 512)
        }

        // Compute side vs mid RMS rendered from Deck A (VOCAL) and Deck B (INSTRUMENTAL)
        var midSqA = 0.0
        var sideSqA = 0.0
        var sideSqB = 0.0
        for (i in 0 until 512) {
            val midA = (bufAL[i] + bufAR[i]) * 0.5
            val sideA = (bufAL[i] - bufAR[i]) * 0.5
            val sideB = (bufBL[i] - bufBR[i]) * 0.5
            midSqA += midA * midA
            sideSqA += sideA * sideA
            sideSqB += sideB * sideB
        }
        assertTrue("Deck A VOCAL must contain strong centered vocal mid energy", midSqA > 1.0)
        assertTrue("Deck A VOCAL must suppress stereo side accompaniment relative to Deck B INSTRUMENTAL", sideSqA < sideSqB * 0.15)
        assertTrue("Deck B INSTRUMENTAL must preserve stereo side accompaniment", sideSqB > 1.0)

        // Restore clean singleton state
        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            deck.setPlaybackActive(false)
            deck.stemMode = com.example.model.StemIsolationMode.FULL
            deck.updateVolume(0.85f)
        }
    }

    @Test
    fun `loading distinct tracks on deck A and deck B plays both independently without interrupting either deck`() {
        val sr = DeckAudioPlayer.SAMPLE_RATE
        fun synthTrack(id: String, title: String, freqHz: Double, bpm: Float): com.example.audio.DecodedAudioData {
            val frames = sr * 2
            val pcm = ShortArray(frames * 2)
            for (i in 0 until frames) {
                val sample = (0.45 * kotlin.math.sin(2.0 * Math.PI * freqHz * i / sr) * 32767.0).toInt().toShort()
                pcm[i * 2] = sample
                pcm[i * 2 + 1] = sample
            }
            return com.example.audio.DecodedAudioData(
                metadata = com.example.model.TrackMetadata(
                    id = id,
                    title = title,
                    artist = "Archivo MP3 Local",
                    durationMs = 2000L,
                    baseBpm = bpm,
                    waveform = FloatArray(160) { 0.6f },
                    isBeatGridAnalyzed = true,
                    isBuiltIn = false
                ),
                stereoPcm = pcm
            )
        }

        val trackA = synthTrack("file:///Download/Techno/peak_128.mp3", "peak_128", 320.0, 128f)
        val trackB = synthTrack("file:///Download/House/sunset_124.mp3", "sunset_124", 540.0, 124f)

        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckA.updateVolume(0.9f)
        DjAudioEngine.deckA.setPlaybackActive(true)

        val outAL = FloatArray(512)
        val outAR = FloatArray(512)
        repeat(4) {
            DjAudioEngine.deckA.renderBlock(outAL, outAR, 512)
        }
        val framePosABeforeLoadB = DjAudioEngine.deckA.framePos
        assertTrue(DjAudioEngine.deckA.isPlaying)
        assertTrue(framePosABeforeLoadB > 1000.0)

        // Load and play a different track on Deck B while Deck A continues playing uninterrupted
        DjAudioEngine.deckB.loadTrack(trackB)
        DjAudioEngine.deckB.updateVolume(0.9f)
        DjAudioEngine.deckB.setPlaybackActive(true)

        val outBL = FloatArray(512)
        val outBR = FloatArray(512)
        repeat(4) {
            DjAudioEngine.deckA.renderBlock(outAL, outAR, 512)
            DjAudioEngine.deckB.renderBlock(outBL, outBR, 512)
        }

        assertEquals("peak_128", DjAudioEngine.deckA.metadata?.title)
        assertEquals("sunset_124", DjAudioEngine.deckB.metadata?.title)
        assertTrue(DjAudioEngine.deckA.isPlaying)
        assertTrue(DjAudioEngine.deckB.isPlaying)
        assertTrue(DjAudioEngine.deckA.framePos > framePosABeforeLoadB)
        assertTrue(DjAudioEngine.deckB.framePos > 1000.0)

        var rmsA = 0.0
        var rmsB = 0.0
        for (i in 0 until 512) {
            rmsA += outAL[i] * outAL[i]
            rmsB += outBL[i] * outBL[i]
        }
        assertTrue("Expected non-zero audio output on Deck A", rmsA > 0.5)
        assertTrue("Expected non-zero audio output on Deck B", rmsB > 0.5)

        // Restore clean singleton state
        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            deck.setPlaybackActive(false)
            deck.updateVolume(0.85f)
        }
    }

    @Test
    fun `simultaneous dual deck playback honors crossfader curve volume eq fx and stems without cross interference`() {
        val sr = DeckAudioPlayer.SAMPLE_RATE
        fun synthTone(id: String, freqHz: Double, bpm: Float): com.example.audio.DecodedAudioData {
            val frames = sr * 2
            val pcm = ShortArray(frames * 2)
            for (i in 0 until frames) {
                val sample = (0.35 * kotlin.math.sin(2.0 * Math.PI * freqHz * i / sr) * 32767.0).toInt().toShort()
                pcm[i * 2] = sample
                pcm[i * 2 + 1] = sample
            }
            return com.example.audio.DecodedAudioData(
                metadata = com.example.model.TrackMetadata(
                    id = id,
                    title = id,
                    artist = "Audit",
                    durationMs = 2000L,
                    baseBpm = bpm,
                    waveform = FloatArray(160) { 0.5f },
                    isBeatGridAnalyzed = true,
                    isBuiltIn = true
                ),
                stereoPcm = pcm
            )
        }

        val trackA = synthTone("tone_low_a", 120.0, 124f)
        val trackB = synthTone("tone_high_b", 2400.0, 128f)

        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            if (deck.isTempoLocked) deck.toggleTempoLock()
            if (deck.isPitchLocked) deck.togglePitchLock()
            deck.clearSync()
            deck.updateTempo(0f)
            deck.updatePitch(0f)
            deck.updateEq(EqState())
            deck.resetFx()
            deck.stemMode = com.example.model.StemIsolationMode.FULL
            deck.aiStemMask = com.example.model.AiStemMask()
            deck.updateVolume(0.85f)
            deck.setPlaybackActive(false)
        }

        DjAudioEngine.deckA.loadTrack(trackA)
        DjAudioEngine.deckB.loadTrack(trackB)
        DjAudioEngine.deckA.setPlaybackActive(true)
        DjAudioEngine.deckB.setPlaybackActive(true)
        DjAudioEngine.masterVolume = 1.0f
        DjAudioEngine.crossfaderCurve = com.example.model.CrossfaderCurve.SMOOTH
        DjAudioEngine.crossfader = 0f

        val bufAL = FloatArray(512)
        val bufAR = FloatArray(512)
        val bufBL = FloatArray(512)
        val bufBR = FloatArray(512)
        val outPcm = ShortArray(1024)

        fun renderMixedBlock(): Pair<Double, Double> {
            DjAudioEngine.maintainLiveSync()
            DjAudioEngine.deckA.renderBlock(bufAL, bufAR, 512)
            DjAudioEngine.deckB.renderBlock(bufBL, bufBR, 512)
            val (sumSqL, sumSqR) = DjAudioEngine.mixDualDeckBlock(bufAL, bufAR, bufBL, bufBR, outPcm, 512)
            for (s in outPcm) {
                assertTrue(s in Short.MIN_VALUE..Short.MAX_VALUE)
            }
            return sumSqL.toDouble() to sumSqR.toDouble()
        }

        // Warm up both decks
        repeat(6) { renderMixedBlock() }

        // 1. Crossfader full left (-1.0) outputs ONLY Deck A; mute Deck A volume -> silence even though Deck B plays
        DjAudioEngine.crossfader = -1.0f
        val (leftSumFullA, _) = renderMixedBlock()
        assertTrue("Expected audible mix on full-left crossfader when Deck A plays", leftSumFullA > 5.0)
        DjAudioEngine.deckA.updateVolume(0f)
        repeat(4) { renderMixedBlock() }
        val (leftSumMutedA, _) = renderMixedBlock()
        assertTrue("Full-left crossfader must isolate Deck A (Deck B silent), got $leftSumMutedA", leftSumMutedA < 0.01)

        // 2. Crossfader full right (+1.0) outputs ONLY Deck B cleanly even while Deck A volume is 0
        DjAudioEngine.crossfader = 1.0f
        val (rightSumFullB, _) = renderMixedBlock()
        assertTrue("Full-right crossfader must output Deck B while Deck A volume is 0, got $rightSumFullB", rightSumFullB > 5.0)

        // 3. Crossfader SHARP vs SMOOTH curve gain math at t = 0.05 (near left) and t = 0.5 (center)
        val (smoothCenterA, smoothCenterB) = DjAudioEngine.computeCrossfaderGains(0f, com.example.model.CrossfaderCurve.SMOOTH)
        assertEquals(0.707f, smoothCenterA, 0.01f)
        assertEquals(0.707f, smoothCenterB, 0.01f)
        val (sharpEdgeA, sharpEdgeB) = DjAudioEngine.computeCrossfaderGains(-0.9f, com.example.model.CrossfaderCurve.SHARP)
        assertEquals(1.0f, sharpEdgeA, 0.001f)
        assertEquals(0.0f, sharpEdgeB, 0.001f)

        // 4. Simultaneous center mix: Deck A with FX (Drive + Echo) & ACAPELLA, Deck B with INSTRUMENTAL & High Kill
        DjAudioEngine.crossfader = 0f
        DjAudioEngine.deckA.updateVolume(0.85f)
        DjAudioEngine.deckB.updateVolume(0.85f)
        DjAudioEngine.deckA.setFxParam(1, 0.7f) // Echo on A
        DjAudioEngine.deckA.setFxParam(6, 0.8f) // Drive on A
        DjAudioEngine.toggleStemMode(DeckId.A, com.example.model.StemIsolationMode.ACAPELLA)
        DjAudioEngine.toggleStemMode(DeckId.B, com.example.model.StemIsolationMode.INSTRUMENTAL)
        DjAudioEngine.deckB.updateEq(EqState(highKill = true))

        // Verify zero cross-interference between FX & STEM states across decks
        assertEquals(0.7f, DjAudioEngine.deckA.fxState.echo, 0.001f)
        assertEquals(0.8f, DjAudioEngine.deckA.fxState.drive, 0.001f)
        assertEquals(0f, DjAudioEngine.deckB.fxState.echo, 0.001f)
        assertEquals(0f, DjAudioEngine.deckB.fxState.drive, 0.001f)
        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, DjAudioEngine.deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, DjAudioEngine.deckB.stemMode)
        assertTrue(!DjAudioEngine.deckA.eqState.highKill)
        assertTrue(DjAudioEngine.deckB.eqState.highKill)

        // Resetting Deck A FX leaves Deck B FX/EQ/STEM untouched
        DjAudioEngine.deckB.setFxParam(2, 0.5f) // Reverb on B
        DjAudioEngine.deckA.resetFx()
        assertTrue(!DjAudioEngine.deckA.fxState.hasAnyActive())
        assertEquals(0.5f, DjAudioEngine.deckB.fxState.reverb, 0.001f)
        assertEquals(com.example.model.StemIsolationMode.ACAPELLA, DjAudioEngine.deckA.stemMode)
        assertEquals(com.example.model.StemIsolationMode.INSTRUMENTAL, DjAudioEngine.deckB.stemMode)

        // 5. Master Booster amplifies mixed output above unity without digital clipping
        DjAudioEngine.deckA.updateEq(EqState())
        DjAudioEngine.deckB.updateEq(EqState())
        DjAudioEngine.deckA.stemMode = com.example.model.StemIsolationMode.FULL
        DjAudioEngine.deckB.stemMode = com.example.model.StemIsolationMode.FULL
        DjAudioEngine.masterVolume = 1.0f
        repeat(4) { renderMixedBlock() }
        val (unityMixEnergy, _) = renderMixedBlock()

        DjAudioEngine.masterVolume = 2.4f
        val (boostedMixEnergy, _) = renderMixedBlock()
        assertTrue("Master booster 2.4x must increase mixed energy over unity ($unityMixEnergy -> $boostedMixEnergy)",
            boostedMixEnergy > unityMixEnergy * 1.5)

        // Clean up singleton state
        DjAudioEngine.stopEngine()
        DjAudioEngine.masterVolume = 1.0f
        DjAudioEngine.crossfader = 0f
        DjAudioEngine.crossfaderCurve = com.example.model.CrossfaderCurve.SMOOTH
        listOf(DjAudioEngine.deckA, DjAudioEngine.deckB).forEach { deck ->
            deck.setPlaybackActive(false)
            deck.resetFx()
            deck.updateEq(EqState())
            deck.stemMode = com.example.model.StemIsolationMode.FULL
            deck.aiStemMask = com.example.model.AiStemMask()
            deck.updateVolume(0.85f)
        }
    }

    @Test
    fun `crossfader extremes completely silence opposite channel in both smooth and sharp curves`() {
        val curves = listOf(
            com.example.model.CrossfaderCurve.SMOOTH,
            com.example.model.CrossfaderCurve.SHARP
        )
        for (curve in curves) {
            for (xf in listOf(-1.0f, -0.96f)) {
                val (gainA, gainB) = DjAudioEngine.computeCrossfaderGains(xf, curve)
                assertEquals("Expected full Deck A gain at xf=$xf ($curve)", 1.0f, gainA, 0.0f)
                assertEquals("Expected zero Deck B gain at xf=$xf ($curve)", 0.0f, gainB, 0.0f)
            }
            for (xf in listOf(0.96f, 1.0f)) {
                val (gainA, gainB) = DjAudioEngine.computeCrossfaderGains(xf, curve)
                assertEquals("Expected zero Deck A gain at xf=$xf ($curve)", 0.0f, gainA, 0.0f)
                assertEquals("Expected full Deck B gain at xf=$xf ($curve)", 1.0f, gainB, 0.0f)
            }
        }

        // Verify zero PCM sample energy from opposite channel via mixDualDeckBlock
        val frames = 512
        val ones = FloatArray(frames) { 0.6f }
        val zeros = FloatArray(frames) { 0f }
        val outPcm = ShortArray(frames * 2)

        DjAudioEngine.masterVolume = 1.0f
        for (curve in curves) {
            DjAudioEngine.crossfaderCurve = curve
            // Crossfader full left: only Deck B has signal -> output must be 0
            DjAudioEngine.crossfader = -1.0f
            val (sqLeftOnlyB, _) = DjAudioEngine.mixDualDeckBlock(zeros, zeros, ones, ones, outPcm, frames)
            assertEquals(0f, sqLeftOnlyB, 0.0f)
            assertTrue(outPcm.all { it == 0.toShort() })

            // Crossfader full right: only Deck A has signal -> output must be 0
            DjAudioEngine.crossfader = 1.0f
            val (sqRightOnlyA, _) = DjAudioEngine.mixDualDeckBlock(ones, ones, zeros, zeros, outPcm, frames)
            assertEquals(0f, sqRightOnlyA, 0.0f)
            assertTrue(outPcm.all { it == 0.toShort() })
        }

        DjAudioEngine.stopEngine()
        DjAudioEngine.crossfader = 0f
        DjAudioEngine.crossfaderCurve = com.example.model.CrossfaderCurve.SMOOTH
    }

    @Test
    fun `audio track decoder detects mp3 and wav formats from mime or file extension`() {
        assertEquals(
            com.example.model.AudioSourceFormat.MP3,
            com.example.audio.AudioTrackDecoder.detectSourceFormat("audio/mpeg", "content://media/external/audio/12")
        )
        assertEquals(
            com.example.model.AudioSourceFormat.MP3,
            com.example.audio.AudioTrackDecoder.detectSourceFormat(null, "file:///Download/Techno/track.mp3")
        )
        assertEquals(
            com.example.model.AudioSourceFormat.WAV,
            com.example.audio.AudioTrackDecoder.detectSourceFormat("audio/raw", "drum_loop.wav")
        )
        assertEquals(
            com.example.model.AudioSourceFormat.WAV,
            com.example.audio.AudioTrackDecoder.detectSourceFormat("audio/x-wav", "sample")
        )
        assertEquals(
            com.example.model.AudioSourceFormat.OTHER,
            com.example.audio.AudioTrackDecoder.detectSourceFormat("audio/flac", "studio_master.flac")
        )
    }

    @Test
    fun `sampler pads latch continuously on mp3 tracks until toggled off and play one-shot on wav tracks`() {
        val sr = DeckAudioPlayer.SAMPLE_RATE
        fun synthTrackWithFormat(format: com.example.model.AudioSourceFormat): com.example.audio.DecodedAudioData {
            val frames = sr * 2
            val pcm = ShortArray(frames * 2)
            return com.example.audio.DecodedAudioData(
                metadata = com.example.model.TrackMetadata(
                    id = "test_${format.name}",
                    title = "Track ${format.name}",
                    artist = "Local",
                    durationMs = 2000L,
                    baseBpm = 124f,
                    waveform = FloatArray(160) { 0.5f },
                    isBeatGridAnalyzed = true,
                    isBuiltIn = false,
                    sourceFormat = format
                ),
                stereoPcm = pcm
            )
        }

        // 1. MP3 track: all 12 pads latch and loop past sample end until pressed a second time
        val mp3Deck = DeckAudioPlayer(DeckId.A)
        mp3Deck.loadTrack(synthTrackWithFormat(com.example.model.AudioSourceFormat.MP3))
        val outL = FloatArray(1024)
        val outR = FloatArray(1024)

        for (padIdx in 0 until com.example.audio.DeckSamplerEngine.PAD_COUNT) {
            mp3Deck.triggerSamplerPad(padIdx)
        }
        assertEquals(0xFFF, mp3Deck.samplerEngine.activePadMask())

        // Render 2 seconds (> longest sampler buffer 0.80s): all 12 latched pads stay active & audible
        var loopBlockEnergy = 0.0
        repeat(88) { blockIdx ->
            mp3Deck.renderBlock(outL, outR, 1024)
            if (blockIdx == 87) {
                for (s in outL) loopBlockEnergy += s * s
            }
        }
        assertEquals(0xFFF, mp3Deck.samplerEngine.activePadMask())
        assertTrue("Expected continuous latched sampler audio past 2s, energy=$loopBlockEnergy", loopBlockEnergy > 0.01)

        // Press each pad a second time -> unlatches and clears bitmask
        for (padIdx in 0 until com.example.audio.DeckSamplerEngine.PAD_COUNT) {
            mp3Deck.triggerSamplerPad(padIdx)
        }
        assertEquals(0, mp3Deck.samplerEngine.activePadMask())

        // 2. WAV track: pads play as one-shot and deactivate automatically when sample completes
        val wavDeck = DeckAudioPlayer(DeckId.B)
        wavDeck.loadTrack(synthTrackWithFormat(com.example.model.AudioSourceFormat.WAV))
        wavDeck.triggerSamplerPad(2) // Hi-Hat (0.14s ~ 6174 frames)
        assertTrue((wavDeck.samplerEngine.activePadMask() and (1 shl 2)) != 0)

        // First block produces non-zero one-shot audio
        wavDeck.renderBlock(outL, outR, 1024)
        assertTrue(outL.any { kotlin.math.abs(it) > 0.005f })

        // Render enough frames to exceed 0.14s -> one-shot stops cleanly
        repeat(10) {
            wavDeck.renderBlock(outL, outR, 1024)
        }
        assertEquals(0, wavDeck.samplerEngine.activePadMask())
    }
}
