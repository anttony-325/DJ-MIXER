package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import com.example.model.AiStemMask
import com.example.model.AiStemType
import com.example.model.CrossfaderCurve
import com.example.model.DeckId
import com.example.model.DeckPanelMode
import com.example.model.FxTarget
import com.example.model.MixerUiState
import com.example.model.SamplerTarget
import com.example.model.StemIsolationMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Central real-time stereo audio mixer engine using Android AudioTrack (44.1kHz Stereo PCM).
 * Shared singleton bridge between Jetpack Compose ViewModel and UI visualizers.
 */
object DjAudioEngine {
    const val SAMPLE_RATE = 44100
    const val MAX_MASTER_BOOST = 3.5f
    private const val BLOCK_FRAMES = 512
    private const val LIMITER_CEILING = 0.92f

    val deckA = DeckAudioPlayer(DeckId.A)
    val deckB = DeckAudioPlayer(DeckId.B)

    @Volatile var crossfader: Float = 0f // -1.0 (A) .. 0.0 (Center) .. +1.0 (B)
    @Volatile var crossfaderCurve: CrossfaderCurve = CrossfaderCurve.SMOOTH
    @Volatile var masterVolume: Float = 1.0f // 0.0 .. 3.5 (Master Gain / Booster)
    @Volatile var isLimiterEngaged: Boolean = false
        private set
    @Volatile var masterVuLeft: Float = 0f
        private set
    @Volatile var masterVuRight: Float = 0f
        private set
    @Volatile var centerMixerFraction: Float = 0.36f
    @Volatile var stemMode: StemIsolationMode = StemIsolationMode.FULL
        private set
    @Volatile var aiStemMask: AiStemMask = AiStemMask()
        private set
    @Volatile var isFxModeEnabled: Boolean = false
        private set
    @Volatile var fxTarget: FxTarget = FxTarget.BOTH
        private set
    @Volatile var isSamplerModeEnabled: Boolean = false
        private set
    @Volatile var samplerTarget: SamplerTarget = SamplerTarget.BOTH
        private set

    private var limiterGain: Float = 1.0f

    @Volatile private var isRunning = false
    private var audioThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    fun deck(id: DeckId): DeckAudioPlayer = if (id == DeckId.A) deckA else deckB

    fun initLocalStemEngine(context: Context) {
        LocalStemModelManager.initializeAsync(context) {
            deckA.stemCache.upgradeWithOnnxIfReady()
            deckB.stemCache.upgradeWithOnnxIfReady()
        }
    }

    internal fun softLimitSample(x: Float): Float {
        val ax = abs(x)
        if (ax <= LIMITER_CEILING) return x
        val sign = if (x >= 0f) 1f else -1f
        val excess = (ax - LIMITER_CEILING) / (1.0f - LIMITER_CEILING)
        return sign * (LIMITER_CEILING + 0.075f * tanh(excess.toDouble()).toFloat())
    }

    /**
     * Applies Master Gain / Booster with a stereo-linked fast-attack, smooth-release peak limiter
     * and soft-knee safety ceiling so output power increases without clipping or saturation.
     */
    internal fun processMasterLimiterFrame(rawL: Float, rawR: Float): Pair<Float, Float> {
        val peak = max(abs(rawL), abs(rawR))
        val targetGain = if (peak > LIMITER_CEILING) LIMITER_CEILING / peak else 1.0f
        val coeff = if (targetGain < limiterGain) 0.35f else 0.0012f
        limiterGain += (targetGain - limiterGain) * coeff
        val outL = softLimitSample(rawL * limiterGain)
        val outR = softLimitSample(rawR * limiterGain)
        return outL to outR
    }

    internal fun computeCrossfaderGains(
        xf: Float = crossfader,
        curve: CrossfaderCurve = crossfaderCurve
    ): Pair<Float, Float> {
        val clamped = xf.coerceIn(-1f, 1f)
        if (clamped <= -0.96f) return 1f to 0f
        if (clamped >= 0.96f) return 0f to 1f
        val t = (clamped + 1f) * 0.5f // 0..1
        return when (curve) {
            CrossfaderCurve.SMOOTH -> {
                cos(t * PI * 0.5).toFloat().coerceIn(0f, 1f) to
                    sin(t * PI * 0.5).toFloat().coerceIn(0f, 1f)
            }
            CrossfaderCurve.SHARP -> {
                val gainA = if (t <= 0.1f) 1f else if (t >= 0.9f) 0f else cos(((t - 0.1f) / 0.8f) * PI * 0.5).toFloat().let { it * 1.15f }.coerceIn(0f, 1f)
                val gainB = if (t >= 0.9f) 1f else if (t <= 0.1f) 0f else sin(((t - 0.1f) / 0.8f) * PI * 0.5).toFloat().let { it * 1.15f }.coerceIn(0f, 1f)
                gainA to gainB
            }
        }
    }

    internal fun mixDualDeckBlock(
        bufAL: FloatArray,
        bufAR: FloatArray,
        bufBL: FloatArray,
        bufBR: FloatArray,
        outPcm: ShortArray,
        frames: Int
    ): Pair<Float, Float> {
        val (gainA, gainB) = computeCrossfaderGains()
        val mVol = masterVolume.coerceIn(0f, MAX_MASTER_BOOST)
        var sumSqL = 0f
        var sumSqR = 0f

        for (i in 0 until frames) {
            val rawL = (bufAL[i] * gainA + bufBL[i] * gainB) * mVol
            val rawR = (bufAR[i] * gainA + bufBR[i] * gainB) * mVol

            val (limL, limR) = processMasterLimiterFrame(rawL, rawR)

            sumSqL += limL * limL
            sumSqR += limR * limR

            outPcm[i * 2] = (limL * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            outPcm[i * 2 + 1] = (limR * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        return sumSqL to sumSqR
    }

    @Synchronized
    fun startEngine() {
        if (isRunning) return
        isRunning = true
        limiterGain = 1.0f

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(BLOCK_FRAMES * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        track.play()

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val bufAL = FloatArray(BLOCK_FRAMES)
            val bufAR = FloatArray(BLOCK_FRAMES)
            val bufBL = FloatArray(BLOCK_FRAMES)
            val bufBR = FloatArray(BLOCK_FRAMES)
            val outPcm = ShortArray(BLOCK_FRAMES * 2)

            while (isRunning) {
                maintainLiveSync()
                deckA.renderBlock(bufAL, bufAR, BLOCK_FRAMES)
                deckB.renderBlock(bufBL, bufBR, BLOCK_FRAMES)

                val (sumSqL, sumSqR) = mixDualDeckBlock(
                    bufAL = bufAL,
                    bufAR = bufAR,
                    bufBL = bufBL,
                    bufBR = bufBR,
                    outPcm = outPcm,
                    frames = BLOCK_FRAMES
                )

                isLimiterEngaged = limiterGain < 0.985f

                val rmsL = (sqrt((sumSqL / BLOCK_FRAMES).toDouble()).toFloat() * 1.9f).coerceIn(0f, 1f)
                val rmsR = (sqrt((sumSqR / BLOCK_FRAMES).toDouble()).toFloat() * 1.9f).coerceIn(0f, 1f)

                masterVuLeft = if (rmsL > masterVuLeft) masterVuLeft * 0.4f + rmsL * 0.6f else masterVuLeft * 0.88f + rmsL * 0.12f
                masterVuRight = if (rmsR > masterVuRight) masterVuRight * 0.4f + rmsR * 0.6f else masterVuRight * 0.88f + rmsR * 0.12f

                try {
                    track.write(outPcm, 0, outPcm.size)
                } catch (_: Exception) {
                    // Ignore write errors during teardown
                }
            }
        }, "DjAudioMixerThread")
        audioThread = thread
        thread.start()
    }

    @Synchronized
    fun stopEngine() {
        isRunning = false
        limiterGain = 1.0f
        isLimiterEngaged = false
        try {
            audioThread?.join(300)
        } catch (_: Exception) {}
        audioThread = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) {}
        audioTrack = null
    }

    fun togglePlay(deckId: DeckId) {
        val target = deck(deckId)
        val source = deck(if (deckId == DeckId.A) DeckId.B else DeckId.A)
        if (target.isPlaying) {
            target.setPlaybackActive(false)
            target.silenceBeforeAnchor = false
            if (target.isSyncActive) {
                val anchor = target.anchorFramePos()
                if (abs(target.framePos - anchor) <= target.beatFrames() * 0.25) {
                    target.awaitingDownbeatStart = true
                }
            }
            return
        }

        val shouldQuantizeLaunch = (target.isSyncActive || source.isSyncActive) &&
            source.isPlaying &&
            target.metadata != null &&
            source.metadata != null &&
            (target.awaitingDownbeatStart ||
                (target.isSyncActive && target.framePos <= target.anchorFramePos() + target.beatFrames() * 0.85))

        if (shouldQuantizeLaunch) {
            val tgtMeta = target.analyzeBeatGrid(forceReanalyze = false)
            val srcMeta = source.analyzeBeatGrid(forceReanalyze = false)
            if (tgtMeta != null && srcMeta != null) {
                if (target.isSyncActive && !target.isTempoLocked) {
                    val neededTempoPct = ((source.effectiveBpm() / max(40f, tgtMeta.baseBpm)) - 1f) * 100f
                    target.applySyncedTempo(neededTempoPct)
                }
                val srcAnchor = source.anchorFramePos()
                val srcBeatFrames = source.beatFrames()
                val srcBarPhase = positiveMod((source.framePos - srcAnchor) / srcBeatFrames, 4.0)

                val tgtBaseAnchor = target.anchorFramePos()
                val tgtBeatFrames = target.beatFrames()
                val tgtBarFrames = tgtBeatFrames * 4.0
                val launchBeat1Frame = if (target.framePos <= tgtBaseAnchor + tgtBeatFrames * 0.85) {
                    tgtBaseAnchor
                } else {
                    val barsFromAnchor = kotlin.math.round((target.framePos - tgtBaseAnchor) / tgtBarFrames)
                    tgtBaseAnchor + barsFromAnchor * tgtBarFrames
                }

                if (srcBarPhase in 0.10..3.90) {
                    val remainingBeats = 4.0 - srcBarPhase
                    target.startAtQuantizedPreRoll(
                        anchorFrame = launchBeat1Frame,
                        preRollFrames = remainingBeats * tgtBeatFrames,
                        deferToAudioThread = false,
                        startPlayback = true
                    )
                } else {
                    val tinyOffset = wrapSigned(srcBarPhase, 4.0)
                    target.startAtQuantizedPreRoll(
                        anchorFrame = launchBeat1Frame,
                        preRollFrames = -tinyOffset * tgtBeatFrames,
                        deferToAudioThread = false,
                        startPlayback = true
                    )
                }
                return
            }
        }

        target.awaitingDownbeatStart = false
        target.silenceBeforeAnchor = false
        target.togglePlayPause()
    }

    fun syncDeck(targetDeck: DeckId) {
        val clicked = deck(targetDeck)
        val other = deck(if (targetDeck == DeckId.A) DeckId.B else DeckId.A)

        // 1. Analyze clicked track's PCM to compute exact BPM & Beat 1 of the 4-beat bar without interrupting playback
        val clickedMeta = clicked.analyzeBeatGrid(forceReanalyze = true) ?: return
        if (clicked.isTempoLocked) return

        // 2. Ensure opposite deck's beat grid (Beat 1 & BPM) is also analyzed
        val otherMeta = other.analyzeBeatGrid(forceReanalyze = false) ?: return

        // Case A: Clicked deck is already playing while the other deck is paused ->
        // Never stop, restart, or jump the actively playing deck; match tempo smoothly and cue paused deck on Beat 1
        if (clicked.isPlaying && !other.isPlaying) {
            other.clearSync()
            val neededTempoPct = ((other.effectiveBpm() / max(40f, clickedMeta.baseBpm)) - 1f) * 100f
            clicked.applySyncedTempo(neededTempoPct)
            other.cueToBeat1(other.anchorFramePos())
            clicked.liveSyncPhaseNudgePct = 0f
            clicked.isSyncActive = true
            return
        }

        // Case B: Clicked deck is paused ->
        // Disengage sync on master, match BPM, and cue clicked deck cleanly onto Beat 1 (never Beats 2, 3, or 4)
        if (!clicked.isPlaying) {
            other.clearSync()
            val neededTempoPct = ((other.effectiveBpm() / max(40f, clickedMeta.baseBpm)) - 1f) * 100f
            clicked.applySyncedTempo(neededTempoPct)
            clicked.cueToBeat1(clicked.anchorFramePos())
            clicked.liveSyncPhaseNudgePct = 0f
            clicked.isSyncActive = true
            return
        }

        // Case C: Both decks are playing ->
        // Keep reference deck untouched, match BPM, and align 4-beat bar phase (Beat 1 to Beat 1, 1-2-3-4)
        other.clearSync()
        val neededTempoPct = ((other.effectiveBpm() / max(40f, clickedMeta.baseBpm)) - 1f) * 100f
        clicked.applySyncedTempo(neededTempoPct)

        alignTargetBarPhaseToSource(
            target = clicked,
            source = other,
            srcAnchorFrame = other.anchorFramePos(),
            tgtAnchorFrame = clicked.anchorFramePos(),
            deferToAudioThread = isRunning
        )

        clicked.liveSyncPhaseNudgePct = 0f
        clicked.isSyncActive = true
    }

    /**
     * Continuously keeps the active SYNC-locked deck matched to the opposite deck's
     * live effective BPM, beat phase, and 4-beat bar (Beat 1-2-3-4) throughout the live mix.
     */
    internal fun maintainLiveSync() {
        val (target, source) = when {
            deckA.isSyncActive && !deckB.isSyncActive -> deckA to deckB
            deckB.isSyncActive && !deckA.isSyncActive -> deckB to deckA
            else -> return
        }
        if (target.isTempoLocked) {
            target.clearSync()
            return
        }
        val tgtMeta = target.metadata ?: return
        if (source.metadata == null) return

        val sourceEffBpm = source.effectiveBpm()
        val neededTempoPct = ((sourceEffBpm / max(40f, tgtMeta.baseBpm)) - 1f) * 100f
        target.applySyncedTempo(neededTempoPct)

        if (target.isPlaying && source.isPlaying && !target.isScratching && !source.isScratching && !target.isLoopActive) {
            val srcBeatFrames = source.beatFrames()
            val tgtBeatFrames = target.beatFrames()
            val srcBarPos = (source.framePos - source.anchorFramePos()) / srcBeatFrames
            val tgtBarPos = (target.framePos - target.anchorFramePos()) / tgtBeatFrames
            val barDiff = wrapSigned(positiveMod(srcBarPos, 4.0) - positiveMod(tgtBarPos, 4.0), 4.0)

            if (abs(barDiff) > 0.18) {
                target.applyPhaseShift(barDiff * tgtBeatFrames, deferToAudioThread = isRunning)
                target.liveSyncPhaseNudgePct = 0f
            } else if (abs(barDiff) > 0.002) {
                target.liveSyncPhaseNudgePct = (barDiff * 24.0).toFloat().coerceIn(-1.8f, 1.8f)
            } else {
                target.liveSyncPhaseNudgePct = 0f
            }
        } else {
            target.liveSyncPhaseNudgePct = 0f
        }
    }

    private fun alignTargetBarPhaseToSource(
        target: DeckAudioPlayer,
        source: DeckAudioPlayer,
        srcAnchorFrame: Double,
        tgtAnchorFrame: Double,
        deferToAudioThread: Boolean
    ) {
        val srcBeatFrames = source.beatFrames()
        val tgtBeatFrames = target.beatFrames()
        val srcBeatPos = (source.framePos - srcAnchorFrame) / srcBeatFrames
        val tgtBeatPos = (target.framePos - tgtAnchorFrame) / tgtBeatFrames
        val srcBarPhase = positiveMod(srcBeatPos, 4.0)
        val tgtBarPhase = positiveMod(tgtBeatPos, 4.0)

        // If the target deck just started near its Beat 1 and source is in Beat 2, 3, or 4,
        // wait in silent quantized pre-roll so target's Beat 1 enters right on source's NEXT Beat 1
        if (target.framePos <= tgtAnchorFrame + tgtBeatFrames * 0.85) {
            if (srcBarPhase in 0.12..3.88) {
                val remainingBeats = 4.0 - srcBarPhase
                target.startAtQuantizedPreRoll(
                    anchorFrame = tgtAnchorFrame,
                    preRollFrames = remainingBeats * tgtBeatFrames,
                    deferToAudioThread = deferToAudioThread,
                    startPlayback = false
                )
            } else {
                val tinyOffset = wrapSigned(srcBarPhase, 4.0)
                target.startAtQuantizedPreRoll(
                    anchorFrame = tgtAnchorFrame,
                    preRollFrames = -tinyOffset * tgtBeatFrames,
                    deferToAudioThread = deferToAudioThread,
                    startPlayback = false
                )
            }
            return
        }

        // Target is already playing mid-track: align 4-beat bar phase (1, 2, 3, 4) without restarting
        val phaseShiftBeats = wrapSigned(srcBarPhase - tgtBarPhase, 4.0)
        val projectedPos = target.framePos + phaseShiftBeats * tgtBeatFrames
        if (projectedPos < tgtAnchorFrame && target.metadata?.isBuiltIn != true) {
            target.silenceBeforeAnchor = true
        }
        target.applyPhaseShift(phaseShiftBeats * tgtBeatFrames, deferToAudioThread = deferToAudioThread)
    }

    private fun positiveMod(value: Double, modulus: Double): Double {
        val r = value % modulus
        return if (r < 0.0) r + modulus else r
    }

    private fun wrapSigned(diff: Double, period: Double): Double {
        var d = positiveMod(diff, period)
        if (d >= period * 0.5) d -= period
        return d
    }

    fun toggleStemMode(deckId: DeckId, mode: StemIsolationMode) {
        val target = deck(deckId)
        val next = if (target.stemMode == mode) StemIsolationMode.FULL else mode
        target.stemMode = next
        if (next == StemIsolationMode.AI_STEMS &&
            !target.aiStemMask.vocalsEnabled && !target.aiStemMask.drumsEnabled &&
            !target.aiStemMask.bassEnabled && !target.aiStemMask.melodyEnabled
        ) {
            target.aiStemMask = AiStemMask()
        }
        if (deckId == DeckId.A) {
            stemMode = next
            aiStemMask = target.aiStemMask
        }
    }

    fun toggleAiStemPart(deckId: DeckId, part: AiStemType) {
        val target = deck(deckId)
        val curMask = target.aiStemMask
        val nextMask = when (part) {
            AiStemType.VOCALS -> curMask.copy(vocalsEnabled = !curMask.vocalsEnabled)
            AiStemType.DRUMS -> curMask.copy(drumsEnabled = !curMask.drumsEnabled)
            AiStemType.BASS -> curMask.copy(bassEnabled = !curMask.bassEnabled)
            AiStemType.MELODY -> curMask.copy(melodyEnabled = !curMask.melodyEnabled)
        }
        target.aiStemMask = nextMask
        if (target.stemMode != StemIsolationMode.AI_STEMS) {
            target.stemMode = StemIsolationMode.AI_STEMS
        }
        if (deckId == DeckId.A) {
            stemMode = target.stemMode
            aiStemMask = nextMask
        }
    }

    fun toggleStemMode(mode: StemIsolationMode) {
        val next = if (stemMode == mode) StemIsolationMode.FULL else mode
        stemMode = next
        if (next == StemIsolationMode.AI_STEMS &&
            !aiStemMask.vocalsEnabled && !aiStemMask.drumsEnabled &&
            !aiStemMask.bassEnabled && !aiStemMask.melodyEnabled
        ) {
            aiStemMask = AiStemMask()
        }
        deckA.stemMode = next
        deckB.stemMode = next
        deckA.aiStemMask = aiStemMask
        deckB.aiStemMask = aiStemMask
    }

    fun toggleAiStemPart(part: AiStemType) {
        val nextMask = when (part) {
            AiStemType.VOCALS -> aiStemMask.copy(vocalsEnabled = !aiStemMask.vocalsEnabled)
            AiStemType.DRUMS -> aiStemMask.copy(drumsEnabled = !aiStemMask.drumsEnabled)
            AiStemType.BASS -> aiStemMask.copy(bassEnabled = !aiStemMask.bassEnabled)
            AiStemType.MELODY -> aiStemMask.copy(melodyEnabled = !aiStemMask.melodyEnabled)
        }
        aiStemMask = nextMask
        if (stemMode != StemIsolationMode.AI_STEMS) {
            stemMode = StemIsolationMode.AI_STEMS
        }
        deckA.stemMode = stemMode
        deckB.stemMode = stemMode
        deckA.aiStemMask = nextMask
        deckB.aiStemMask = nextMask
    }

    fun toggleFxMode() {
        if (!isFxModeEnabled) {
            fxTarget = FxTarget.BOTH
            isFxModeEnabled = true
            isSamplerModeEnabled = false
        } else {
            isFxModeEnabled = false
        }
    }

    fun setFxModeEnabled(enabled: Boolean) {
        isFxModeEnabled = enabled
    }

    fun setFxTargetMode(target: FxTarget) {
        fxTarget = target
    }

    fun activateFxTarget(target: FxTarget) {
        fxTarget = target
        isFxModeEnabled = true
        clearSamplerOverlayForFxTarget(target)
    }

    fun toggleSamplerMode() {
        if (!isSamplerModeEnabled) {
            samplerTarget = SamplerTarget.BOTH
            isSamplerModeEnabled = true
            isFxModeEnabled = false
        } else {
            isSamplerModeEnabled = false
        }
    }

    fun setSamplerModeEnabled(enabled: Boolean) {
        isSamplerModeEnabled = enabled
    }

    fun setSamplerTargetMode(target: SamplerTarget) {
        samplerTarget = target
    }

    fun activateSamplerTarget(target: SamplerTarget) {
        samplerTarget = target
        isSamplerModeEnabled = true
        clearFxOverlayForSamplerTarget(target)
    }

    fun triggerSamplerPad(deckId: DeckId, padIndex: Int) {
        deck(deckId).triggerSamplerPad(padIndex)
    }

    private fun clearSamplerOverlayForFxTarget(target: FxTarget) {
        if (!isSamplerModeEnabled) return
        when (target) {
            FxTarget.BOTH -> isSamplerModeEnabled = false
            FxTarget.DECK_A -> when (samplerTarget) {
                SamplerTarget.BOTH -> samplerTarget = SamplerTarget.DECK_B
                SamplerTarget.DECK_A -> isSamplerModeEnabled = false
                SamplerTarget.DECK_B -> {}
            }
            FxTarget.DECK_B -> when (samplerTarget) {
                SamplerTarget.BOTH -> samplerTarget = SamplerTarget.DECK_A
                SamplerTarget.DECK_B -> isSamplerModeEnabled = false
                SamplerTarget.DECK_A -> {}
            }
        }
    }

    private fun clearFxOverlayForSamplerTarget(target: SamplerTarget) {
        if (!isFxModeEnabled) return
        when (target) {
            SamplerTarget.BOTH -> isFxModeEnabled = false
            SamplerTarget.DECK_A -> when (fxTarget) {
                FxTarget.BOTH -> fxTarget = FxTarget.DECK_B
                FxTarget.DECK_A -> isFxModeEnabled = false
                FxTarget.DECK_B -> {}
            }
            SamplerTarget.DECK_B -> when (fxTarget) {
                FxTarget.BOTH -> fxTarget = FxTarget.DECK_A
                FxTarget.DECK_B -> isFxModeEnabled = false
                FxTarget.DECK_A -> {}
            }
        }
    }

    fun snapshotUiState(
        activeCrateDeck: DeckId? = null,
        errorMessage: String? = null,
        panelModeA: DeckPanelMode = DeckPanelMode.PLATTER,
        panelModeB: DeckPanelMode = DeckPanelMode.PLATTER,
        topWaveformVisibleA: Boolean = false,
        topWaveformVisibleB: Boolean = false
    ): MixerUiState {
        return MixerUiState(
            deckA = deckA.snapshotUiState(
                panelMode = panelModeA,
                isTopWaveformVisible = topWaveformVisibleA
            ),
            deckB = deckB.snapshotUiState(
                panelMode = panelModeB,
                isTopWaveformVisible = topWaveformVisibleB
            ),
            crossfader = crossfader,
            crossfaderCurve = crossfaderCurve,
            masterVolume = masterVolume,
            isLimiterEngaged = isLimiterEngaged,
            masterVuLeft = masterVuLeft,
            masterVuRight = masterVuRight,
            stemMode = stemMode,
            aiStemMask = aiStemMask,
            isFxModeEnabled = isFxModeEnabled,
            fxTarget = fxTarget,
            isSamplerModeEnabled = isSamplerModeEnabled,
            samplerTarget = samplerTarget,
            activeCrateDeck = activeCrateDeck,
            errorMessage = errorMessage
        )
    }
}
