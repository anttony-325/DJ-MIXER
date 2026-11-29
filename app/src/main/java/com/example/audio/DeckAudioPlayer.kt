package com.example.audio

import com.example.model.AiStemMask
import com.example.model.AudioSourceFormat
import com.example.model.DeckFxState
import com.example.model.DeckId
import com.example.model.DeckPanelMode
import com.example.model.DeckUiState
import com.example.model.EqState
import com.example.model.HotCueUiState
import com.example.model.StemIsolationMode
import com.example.model.TrackMetadata
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Single-deck real-time DSP audio processor.
 * Handles fractional-sample playback, scratching with inertia, 8 Hot Cues, variable Beat Loops,
 * 3-band Biquad EQ, independent Tempo & Pitch shifting, and RMS VU metering.
 */
class DeckAudioPlayer(val deckId: DeckId) {
    companion object {
        const val SAMPLE_RATE = 44100
        const val DEG_PER_FRAME = (33.333333 / 60.0 * 360.0) / SAMPLE_RATE.toDouble()
        const val HOT_CUE_COUNT = 8
    }

    private val eq = ThreeBandEq(SAMPLE_RATE.toDouble())
    private val pitchShifter = StereoPitchShifter(windowSize = 1024)
    private val stemProcessor = RealTimeStemProcessor(SAMPLE_RATE.toDouble())
    private val fxProcessor = RealTimeDeckFxProcessor(SAMPLE_RATE.toDouble())
    val stemCache = StemSeparationCache { framePos.toInt().coerceAtLeast(0) }

    @Volatile private var pcmData: ShortArray = ShortArray(0)
    @Volatile private var totalFrames: Int = 0
    @Volatile var metadata: TrackMetadata? = null
        private set

    @Volatile var isLoading: Boolean = false
    @Volatile var isPlaying: Boolean = false
        private set
    @Volatile var isScratching: Boolean = false
    @Volatile private var scratchTargetSpeed: Double = 0.0
    private var currentSpeed: Double = 0.0

    @Volatile var framePos: Double = 0.0
    @Volatile var cueFrame: Double = 0.0
    @Volatile var isLoopActive: Boolean = false
    @Volatile var activeLoopBeats: Float? = null
        private set
    private var loopStartFrame: Double = 0.0
    private var loopEndFrame: Double = 0.0
    private val hotCueFrames = LongArray(HOT_CUE_COUNT) { -1L }

    @Volatile var tempoPercent: Float = 0f
    @Volatile var pitchSemitones: Float = 0f
    @Volatile var isTempoLocked: Boolean = false
    @Volatile var isPitchLocked: Boolean = false
    @Volatile var keyLock: Boolean = true
    @Volatile var isSyncActive: Boolean = false
    @Volatile var awaitingDownbeatStart: Boolean = false
    @Volatile var silenceBeforeAnchor: Boolean = false
    @Volatile var liveSyncPhaseNudgePct: Float = 0f
    @Volatile var volume: Float = 0.85f
    @Volatile var eqState: EqState = EqState()
        private set
    @Volatile var fxState: DeckFxState = DeckFxState()
        private set
    @Volatile var stemMode: StemIsolationMode = StemIsolationMode.FULL
    @Volatile var aiStemMask: AiStemMask = AiStemMask()

    @Volatile var vuLevel: Float = 0f
        private set
    @Volatile var platterAngleDeg: Float = 0f
        private set
    val samplerEngine = DeckSamplerEngine()

    private val stateLock = Any()
    private val phaseShiftLock = Any()
    private var pendingPhaseShiftFrames: Double = 0.0
    private var phaseDeclickFramesLeft: Int = 0
    private var anchorEntryFadeFramesLeft: Int = 0
    private var prevBlockTailL: Float = 0f
    private var prevBlockTailR: Float = 0f
    private var lastRenderedStemMode: StemIsolationMode = StemIsolationMode.FULL
    private var lastUsedStemCache: Boolean = false

    fun loadTrack(data: DecodedAudioData) {
        synchronized(stateLock) {
            isPlaying = false
            isScratching = false
            currentSpeed = 0.0
            pcmData = data.stereoPcm
            totalFrames = data.stereoPcm.size / 2
            metadata = data.metadata
            framePos = 0.0
            cueFrame = 0.0
            isLoopActive = false
            activeLoopBeats = null
            hotCueFrames.fill(-1L)
            isSyncActive = false
            awaitingDownbeatStart = false
            silenceBeforeAnchor = false
            liveSyncPhaseNudgePct = 0f
            synchronized(phaseShiftLock) { pendingPhaseShiftFrames = 0.0 }
            phaseDeclickFramesLeft = 0
            anchorEntryFadeFramesLeft = 0
            platterAngleDeg = 0f
            eq.reset()
            pitchShifter.reset()
            stemProcessor.reset()
            fxProcessor.reset()
            samplerEngine.reset()
            lastRenderedStemMode = stemMode
            lastUsedStemCache = false
            stemCache.setTrack(data.stereoPcm)
            isLoading = false
        }
    }

    fun togglePlayPause() {
        if (totalFrames <= 0) return
        if (!isPlaying && framePos >= totalFrames - 2) {
            framePos = 0.0
        }
        isPlaying = !isPlaying
    }

    fun setPlaybackActive(playing: Boolean) {
        if (totalFrames <= 0) return
        if (playing && framePos >= totalFrames - 2) {
            framePos = 0.0
        }
        isPlaying = playing
    }

    fun triggerCue() {
        if (totalFrames <= 0) return
        silenceBeforeAnchor = false
        if (isPlaying) {
            isPlaying = false
            framePos = cueFrame.coerceIn(0.0, max(0, totalFrames - 1).toDouble())
        } else {
            cueFrame = framePos.coerceIn(0.0, max(0, totalFrames - 1).toDouble())
        }
    }

    fun triggerOrSetHotCue(index: Int) {
        if (totalFrames <= 0 || index !in 0 until HOT_CUE_COUNT) return
        synchronized(stateLock) {
            val existing = hotCueFrames[index]
            if (existing < 0L) {
                hotCueFrames[index] = framePos.toLong().coerceIn(0L, max(0, totalFrames - 1).toLong())
            } else {
                silenceBeforeAnchor = false
                awaitingDownbeatStart = false
                framePos = existing.toDouble().coerceIn(0.0, max(0, totalFrames - 1).toDouble())
            }
        }
    }

    fun clearHotCue(index: Int) {
        if (index !in 0 until HOT_CUE_COUNT) return
        synchronized(stateLock) {
            hotCueFrames[index] = -1L
        }
    }

    fun toggleLoop() {
        if (totalFrames <= 0) return
        if (isLoopActive) {
            isLoopActive = false
            activeLoopBeats = null
        } else {
            toggleBeatLoop(4f)
        }
    }

    fun toggleBeatLoop(beats: Float) {
        if (totalFrames <= 0) return
        if (isLoopActive && activeLoopBeats == beats) {
            isLoopActive = false
            activeLoopBeats = null
            return
        }
        val bpm = metadata?.baseBpm ?: 124f
        val framesPerBeat = (60.0 / bpm.toDouble()) * SAMPLE_RATE
        val loopLen = (framesPerBeat * beats.toDouble()).coerceAtLeast(256.0)
        val maxFrame = max(0, totalFrames - 1).toDouble()
        val start = if (isLoopActive) {
            loopStartFrame.coerceIn(0.0, maxFrame)
        } else {
            framePos.coerceIn(0.0, maxFrame)
        }
        var end = min(totalFrames.toDouble(), start + loopLen)
        var adjustedStart = start
        if (end <= adjustedStart + 100.0 && totalFrames > 256) {
            end = totalFrames.toDouble()
            adjustedStart = max(0.0, end - loopLen)
        }
        loopStartFrame = adjustedStart
        loopEndFrame = end
        if (framePos >= loopEndFrame) {
            framePos = loopStartFrame
        }
        activeLoopBeats = beats
        isLoopActive = true
    }

    fun seekNormalized(progress: Float) {
        if (totalFrames <= 0) return
        silenceBeforeAnchor = false
        awaitingDownbeatStart = false
        framePos = (progress.coerceIn(0f, 1f) * (totalFrames - 1)).toDouble()
    }

    fun setScratchInput(active: Boolean, relativeSpeed: Double) {
        isScratching = active
        if (active) {
            scratchTargetSpeed = relativeSpeed.coerceIn(-6.0, 6.0)
        }
    }

    fun updateTempo(percent: Float) {
        if (isTempoLocked) return
        isSyncActive = false
        liveSyncPhaseNudgePct = 0f
        tempoPercent = percent.coerceIn(-50f, 50f)
    }

    fun applySyncedTempo(percent: Float) {
        if (isTempoLocked) return
        tempoPercent = percent.coerceIn(-50f, 50f)
    }

    fun clearSync() {
        isSyncActive = false
        awaitingDownbeatStart = false
        silenceBeforeAnchor = false
        liveSyncPhaseNudgePct = 0f
    }

    fun effectiveBpm(): Float {
        val base = metadata?.baseBpm ?: 124f
        return base * (1f + tempoPercent / 100f)
    }

    fun beatFrames(): Double {
        val base = (metadata?.baseBpm ?: 124f).coerceIn(50f, 220f).toDouble()
        return (60.0 / base) * SAMPLE_RATE.toDouble()
    }

    fun anchorFramePos(): Double {
        val meta = metadata ?: return 0.0
        return if (meta.isBeatGridAnalyzed) {
            meta.anchorFrame.toDouble()
        } else {
            (meta.firstBeatOffsetMs.toDouble() / 1000.0) * SAMPLE_RATE.toDouble()
        }
    }

    /**
     * Cues a paused deck cleanly onto Beat 1 of a 4-beat bar (never beats 2, 3, or 4)
     * and arms quantized downbeat launch when playback starts.
     */
    fun cueToBeat1(anchorFrame: Double) {
        if (totalFrames <= 1) return
        val bf = beatFrames()
        val barLen = bf * 4.0
        val maxFrame = (totalFrames - 1).toDouble()
        val targetPos = if (framePos <= anchorFrame + bf * 0.85) {
            anchorFrame
        } else {
            val barNum = kotlin.math.round((framePos - anchorFrame) / barLen)
            var candidate = anchorFrame + barNum * barLen
            while (candidate > maxFrame && candidate - barLen >= 0.0) {
                candidate -= barLen
            }
            candidate
        }
        synchronized(phaseShiftLock) { pendingPhaseShiftFrames = 0.0 }
        silenceBeforeAnchor = false
        awaitingDownbeatStart = true
        framePos = targetPos.coerceIn(0.0, maxFrame)
    }

    /**
     * Starts or aligns playback at [anchorFrame] - [preRollFrames] in silent quantized countdown
     * so Beat 1 enters right as the master track reaches its next Beat 1.
     */
    fun startAtQuantizedPreRoll(
        anchorFrame: Double,
        preRollFrames: Double,
        deferToAudioThread: Boolean,
        startPlayback: Boolean
    ) {
        if (totalFrames <= 1) return
        val targetPos = anchorFrame - preRollFrames.coerceAtLeast(0.0)
        awaitingDownbeatStart = false
        if (preRollFrames > 0.5) {
            silenceBeforeAnchor = true
            if (deferToAudioThread && isPlaying) {
                synchronized(phaseShiftLock) {
                    pendingPhaseShiftFrames = targetPos - framePos
                }
            } else {
                synchronized(phaseShiftLock) { pendingPhaseShiftFrames = 0.0 }
                framePos = targetPos
                if (isPlaying) phaseDeclickFramesLeft = 64
            }
        } else {
            silenceBeforeAnchor = false
            val clampedTarget = targetPos.coerceIn(0.0, (totalFrames - 1).toDouble())
            if (deferToAudioThread && isPlaying) {
                synchronized(phaseShiftLock) {
                    pendingPhaseShiftFrames = clampedTarget - framePos
                }
            } else {
                synchronized(phaseShiftLock) { pendingPhaseShiftFrames = 0.0 }
                framePos = clampedTarget
                if (isPlaying) phaseDeclickFramesLeft = 64
            }
        }
        if (startPlayback && !isPlaying) {
            isPlaying = true
        }
    }

    /**
     * Analyzes the deck's loaded PCM buffer to calculate its exact BPM and locate the
     * first strong downbeat & beat-grid anchor without interrupting active playback.
     */
    fun analyzeBeatGrid(forceReanalyze: Boolean = true): TrackMetadata? {
        val curMeta = metadata ?: return null
        if (!forceReanalyze && curMeta.isBeatGridAnalyzed) return curMeta
        val pcm = pcmData
        val total = totalFrames
        if (total < SAMPLE_RATE * 2 || pcm.size < 4) {
            val marked = curMeta.copy(isBeatGridAnalyzed = true)
            metadata = marked
            return marked
        }
        val result = BeatGridAnalyzer.analyze(pcm, SAMPLE_RATE)
        val updated = curMeta.copy(
            baseBpm = result.bpm,
            firstBeatOffsetMs = result.firstBeatOffsetMs,
            anchorFrame = result.anchorFrame,
            isBeatGridAnalyzed = true
        )
        metadata = updated
        return updated
    }

    private fun wrapFramePosition(rawPos: Double): Double {
        val total = totalFrames
        if (total <= 1) return 0.0
        if (silenceBeforeAnchor && rawPos < anchorFramePos()) {
            return rawPos
        }
        val isBuiltInLoop = metadata?.isBuiltIn == true
        if (isLoopActive && loopEndFrame > loopStartFrame + 100.0) {
            val span = loopEndFrame - loopStartFrame
            var p = rawPos
            while (p >= loopEndFrame) p -= span
            while (p < loopStartFrame) p += span
            return p
        }
        if (isBuiltInLoop) {
            var p = rawPos
            while (p >= total) p -= total
            while (p < 0.0) p += total
            return p
        }
        var p = rawPos
        val barLen = beatFrames() * 4.0
        while (p < 0.0 && p + barLen < total) {
            p += barLen
        }
        return p.coerceIn(0.0, (total - 1).toDouble())
    }

    fun applyPhaseShift(deltaFrames: Double, deferToAudioThread: Boolean) {
        if (totalFrames <= 1 || abs(deltaFrames) < 0.5) return
        if (deferToAudioThread && isPlaying) {
            synchronized(phaseShiftLock) {
                pendingPhaseShiftFrames += deltaFrames
            }
        } else {
            framePos = wrapFramePosition(framePos + deltaFrames)
            if (isPlaying) {
                phaseDeclickFramesLeft = 64
            }
        }
    }

    fun updatePitch(semitones: Float) {
        if (isPitchLocked) return
        pitchSemitones = semitones.coerceIn(-12f, 12f)
    }

    fun toggleTempoLock() {
        isTempoLocked = !isTempoLocked
        if (isTempoLocked) {
            clearSync()
        }
    }

    fun togglePitchLock() {
        isPitchLocked = !isPitchLocked
    }

    fun updateKeyLock(enabled: Boolean) {
        keyLock = enabled
    }

    fun updateVolume(vol: Float) {
        volume = vol.coerceIn(0f, 1f)
    }

    fun updateEq(newEq: EqState) {
        eqState = newEq
        eq.update(
            highDb = if (newEq.highBypass) 0f else newEq.highDb,
            midDb = if (newEq.midBypass) 0f else newEq.midDb,
            lowDb = if (newEq.lowBypass) 0f else newEq.lowDb,
            highKill = newEq.highKill,
            midKill = newEq.midKill,
            lowKill = newEq.lowKill
        )
    }

    fun updateFx(newFx: DeckFxState) {
        fxState = newFx
    }

    fun setFxParam(index: Int, value: Float) {
        fxState = fxState.withValueAt(index, value)
    }

    fun resetFx() {
        fxState = DeckFxState()
        fxProcessor.reset()
    }

    fun triggerSamplerPad(padIndex: Int) {
        val latchMp3 = metadata?.sourceFormat == AudioSourceFormat.MP3
        samplerEngine.triggerPad(padIndex, latchLoop = latchMp3)
    }

    /**
     * Renders [frames] stereo samples into [outLeft] and [outRight].
     * Called exclusively on the high-priority AudioTrack thread.
     */
    fun renderBlock(outLeft: FloatArray, outRight: FloatArray, frames: Int) {
        val pcm = pcmData
        val total = totalFrames
        if (total < 2 || pcm.size < 4) {
            outLeft.fill(0f, 0, frames)
            outRight.fill(0f, 0, frames)
            if (samplerEngine.renderInto(outLeft, outRight, frames)) {
                val vol = volume
                var rmsSum = 0.0f
                for (i in 0 until frames) {
                    val l = outLeft[i] * vol
                    val r = outRight[i] * vol
                    outLeft[i] = l
                    outRight[i] = r
                    rmsSum += l * l + r * r
                }
                val rms = sqrt((rmsSum / max(1, frames * 2)).toDouble()).toFloat()
                val scaledVu = (rms * 2.1f).coerceIn(0f, 1f)
                vuLevel = if (scaledVu > vuLevel) vuLevel * 0.4f + scaledVu * 0.6f else vuLevel * 0.88f + scaledVu * 0.12f
            } else {
                vuLevel *= 0.85f
            }
            return
        }

        val effectiveTempoPct = tempoPercent + if (isSyncActive && !isTempoLocked) liveSyncPhaseNudgePct else 0f
        val tempoMult = 1.0 + (effectiveTempoPct / 100.0)
        val targetSpeed = when {
            isScratching -> scratchTargetSpeed
            isPlaying -> tempoMult
            else -> 0.0
        }

        // Slipmat smoothing coefficient
        val accel = if (isScratching) 0.45 else 0.18
        var pos = framePos
        val pendingShift = synchronized(phaseShiftLock) {
            val s = pendingPhaseShiftFrames
            pendingPhaseShiftFrames = 0.0
            s
        }
        if (abs(pendingShift) > 0.5) {
            pos = wrapFramePosition(pos + pendingShift)
            phaseDeclickFramesLeft = 64
        }
        var rmsSum = 0.0f
        val isBuiltInLoop = metadata?.isBuiltIn == true
        val anchorFrame = anchorFramePos()
        val blockStartPos = pos
        val activeStemMode = stemMode
        val wantsCachedVocal = activeStemMode == StemIsolationMode.ACAPELLA
        val wantsCachedInst = activeStemMode == StemIsolationMode.INSTRUMENTAL
        val wantsCachedStem = wantsCachedVocal || wantsCachedInst
        val vocBuf = if (wantsCachedVocal) stemCache.vocalPcm else ShortArray(0)
        val instBuf = if (wantsCachedInst) stemCache.instrumentalPcm else ShortArray(0)
        var allSamplesFromCache = wantsCachedStem
        var requestedPriorityThisBlock = false

        for (i in 0 until frames) {
            currentSpeed += (targetSpeed - currentSpeed) * accel
            if (abs(currentSpeed) < 0.0005 && targetSpeed == 0.0) {
                currentSpeed = 0.0
            }

            if (currentSpeed == 0.0) {
                outLeft[i] = 0f
                outRight[i] = 0f
                continue
            }

            // Silent quantized Beat-1 countdown pre-roll: advance clock without audio until Beat 1 hits
            if (silenceBeforeAnchor && !isScratching) {
                if (pos < anchorFrame) {
                    outLeft[i] = 0f
                    outRight[i] = 0f
                    pos += currentSpeed
                    continue
                } else {
                    silenceBeforeAnchor = false
                    anchorEntryFadeFramesLeft = 32
                }
            }

            // Wrap or clamp position
            if (isLoopActive && loopEndFrame > loopStartFrame + 100.0 && !isScratching) {
                val loopSpan = loopEndFrame - loopStartFrame
                if (pos >= loopEndFrame) {
                    while (pos >= loopEndFrame) {
                        pos -= loopSpan
                    }
                } else if (pos < loopStartFrame) {
                    pos = loopStartFrame
                }
            } else if (isBuiltInLoop) {
                while (pos >= total) pos -= total
                while (pos < 0.0) pos += total
            } else {
                if (pos >= total - 1) {
                    if (isPlaying && !isScratching) {
                        isPlaying = false
                        currentSpeed = 0.0
                    }
                    pos = (total - 1).toDouble()
                    outLeft[i] = 0f
                    outRight[i] = 0f
                    continue
                } else if (pos < 0.0) {
                    pos = 0.0
                }
            }

            val i0 = pos.toInt().coerceIn(0, total - 1)
            val i1 = if (i0 + 1 < total) i0 + 1 else if (isBuiltInLoop) 0 else i0
            val frac = (pos - i0).toFloat()

            val base0 = i0 * 2
            val base1 = i1 * 2
            val cacheReadyHere = wantsCachedStem &&
                stemCache.isFrameReady(i0) &&
                stemCache.isFrameReady(i1)
            val srcBuf = when {
                cacheReadyHere && wantsCachedVocal && base1 + 1 < vocBuf.size -> vocBuf
                cacheReadyHere && wantsCachedInst && base1 + 1 < instBuf.size -> instBuf
                else -> {
                    if (wantsCachedStem) {
                        allSamplesFromCache = false
                        if (!requestedPriorityThisBlock) {
                            stemCache.requestPriorityForFrame(i0)
                            requestedPriorityThisBlock = true
                        }
                    }
                    pcm
                }
            }

            val l0 = srcBuf[base0].toFloat() / 32768f
            val r0 = srcBuf[base0 + 1].toFloat() / 32768f
            val l1 = srcBuf[base1].toFloat() / 32768f
            val r1 = srcBuf[base1 + 1].toFloat() / 32768f

            var sampleL = l0 + (l1 - l0) * frac
            var sampleR = r0 + (r1 - r0) * frac
            if (anchorEntryFadeFramesLeft > 0) {
                val entryGain = (33 - anchorEntryFadeFramesLeft).toFloat() / 32f
                sampleL *= entryGain
                sampleR *= entryGain
                anchorEntryFadeFramesLeft--
            }
            outLeft[i] = sampleL
            outRight[i] = sampleR

            pos += currentSpeed
        }

        framePos = pos
        platterAngleDeg = ((pos * DEG_PER_FRAME) % 360.0).toFloat().let {
            if (it < 0f) it + 360f else it
        }

        // Apply pitch shift when not scratching (for clean audio & independent key control)
        if (!isScratching && abs(currentSpeed) > 0.01) {
            val manualPitchRatio = 2.0.pow(pitchSemitones.toDouble() / 12.0).toFloat()
            val pitchFactor = if (keyLock) {
                (manualPitchRatio / tempoMult.toFloat()).coerceIn(0.45f, 2.2f)
            } else {
                manualPitchRatio
            }
            pitchShifter.processStereoBuffer(outLeft, outRight, frames, pitchFactor)
        }

        if (activeStemMode != lastRenderedStemMode || allSamplesFromCache != lastUsedStemCache) {
            phaseDeclickFramesLeft = max(phaseDeclickFramesLeft, 64)
            lastRenderedStemMode = activeStemMode
            lastUsedStemCache = allSamplesFromCache
        }

        // Fallback to real-time DSP only for AI_STEMS or brief uncached chunks immediately after seek
        if (!allSamplesFromCache) {
            stemProcessor.processStereoBuffer(outLeft, outRight, frames, activeStemMode, aiStemMask)
        }

        // Apply 3-Band Biquad EQ
        eq.processStereoBuffer(outLeft, outRight, frames)

        // Apply 8 real-time per-deck stereo DSP FX
        fxProcessor.processStereoBuffer(
            left = outLeft,
            right = outRight,
            frames = frames,
            state = fxState,
            beatFrames = beatFrames(),
            currentFramePos = blockStartPos
        )

        // Mix active per-channel DJ Sampler one-shot voices before channel fader & VU
        samplerEngine.renderInto(outLeft, outRight, frames)

        // Apply channel fader gain, de-click phase crossfade if needed, & compute RMS VU
        val vol = volume
        val declickTotal = phaseDeclickFramesLeft
        for (i in 0 until frames) {
            var l = outLeft[i] * vol
            var r = outRight[i] * vol
            if (phaseDeclickFramesLeft > 0) {
                val progress = 1f - (phaseDeclickFramesLeft.toFloat() / max(1, declickTotal).toFloat())
                l = prevBlockTailL * (1f - progress) + l * progress
                r = prevBlockTailR * (1f - progress) + r * progress
                phaseDeclickFramesLeft--
            }
            outLeft[i] = l
            outRight[i] = r
            rmsSum += l * l + r * r
        }
        if (frames > 0) {
            prevBlockTailL = outLeft[frames - 1]
            prevBlockTailR = outRight[frames - 1]
        }

        val rms = sqrt((rmsSum / max(1, frames * 2)).toDouble()).toFloat()
        val scaledVu = (rms * 2.1f).coerceIn(0f, 1f)
        vuLevel = if (scaledVu > vuLevel) {
            vuLevel * 0.4f + scaledVu * 0.6f
        } else {
            vuLevel * 0.88f + scaledVu * 0.12f
        }
    }

    fun snapshotUiState(
        panelMode: DeckPanelMode = DeckPanelMode.PLATTER,
        isTopWaveformVisible: Boolean = false
    ): DeckUiState {
        val meta = metadata
        val total = totalFrames
        val posMs = if (total > 0) ((framePos / SAMPLE_RATE) * 1000.0).toLong().coerceAtLeast(0L) else 0L
        val durMs = meta?.durationMs ?: 0L
        val prog = if (total > 0) (framePos / total.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
        val baseBpm = meta?.baseBpm ?: 124f
        val effBpm = baseBpm * (1f + tempoPercent / 100f)
        val cueMs = if (total > 0) ((cueFrame / SAMPLE_RATE) * 1000.0).toLong().coerceAtLeast(0L) else 0L
        val cues = List(HOT_CUE_COUNT) { idx ->
            val f = hotCueFrames[idx]
            val ms = if (f >= 0L && total > 0) {
                ((f.toDouble() / SAMPLE_RATE) * 1000.0).toLong().coerceAtLeast(0L)
            } else null
            HotCueUiState(index = idx, positionMs = ms)
        }

        return DeckUiState(
            deckId = deckId,
            track = meta,
            isLoading = isLoading,
            isPlaying = isPlaying,
            isScratching = isScratching,
            positionMs = posMs,
            durationMs = durMs,
            progress = prog,
            tempoPercent = tempoPercent,
            pitchSemitones = pitchSemitones,
            isTempoLocked = isTempoLocked,
            isPitchLocked = isPitchLocked,
            keyLock = keyLock,
            isSyncActive = isSyncActive,
            effectiveBpm = effBpm,
            volume = volume,
            eq = eqState,
            fx = fxState,
            cuePointMs = cueMs,
            isLoopActive = isLoopActive,
            activeLoopBeats = activeLoopBeats,
            hotCues = cues,
            panelMode = panelMode,
            stemMode = stemMode,
            aiStemMask = aiStemMask,
            isTopWaveformVisible = isTopWaveformVisible,
            activeSamplerMask = samplerEngine.activePadMask(),
            vuLevel = vuLevel,
            platterAngleDeg = platterAngleDeg
        )
    }
}
