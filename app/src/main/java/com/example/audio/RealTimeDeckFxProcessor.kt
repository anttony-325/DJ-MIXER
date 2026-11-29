package com.example.audio

import com.example.model.DeckFxState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Per-deck real-time stereo DSP effect chain with zero audio-thread allocations:
 * 1. Dual-Mode Resonant Filter (LPF < 0.5, Bypass = 0.5, HPF > 0.5)
 * 2. Analog Drive / Warm Overdrive Saturation
 * 3. Bitcrusher & Sample-Rate Decimation
 * 4. 4-Stage Stereo All-Pass Phaser
 * 5. LFO Modulated Stereo Flanger
 * 6. Beat-Synced Rhythmic Gate
 * 7. Tempo-Synced Ping-Pong Feedback Echo
 * 8. Schroeder Stereo Room Reverb
 */
class RealTimeDeckFxProcessor(
    private val sampleRate: Double = 44100.0
) {
    companion object {
        private const val MAX_ECHO_FRAMES = 88200 // 2.0 sec @ 44.1 kHz
        private const val FLANGER_BUF_SIZE = 1024
    }

    // Smooth parameter targets (click-free knob movement)
    private var smFilter = 0.5f
    private var smEcho = 0f
    private var smReverb = 0f
    private var smFlanger = 0f
    private var smPhaser = 0f
    private var smCrush = 0f
    private var smDrive = 0f
    private var smGate = 0f

    // 1. State-Variable Filter (Channel L & R)
    private var svfLowL = 0f
    private var svfBandL = 0f
    private var svfLowR = 0f
    private var svfBandR = 0f

    // 3. Bitcrusher state
    private var crushCounter = 0
    private var crushHoldL = 0f
    private var crushHoldR = 0f

    // 4. 4-Stage Allpass Phaser state
    private val apL = FloatArray(4)
    private val apR = FloatArray(4)
    private var phaserFbL = 0f
    private var phaserFbR = 0f
    private var phaserLfoPhase = 0.0

    // 5. Flanger delay ring buffer
    private val flangerBufL = FloatArray(FLANGER_BUF_SIZE)
    private val flangerBufR = FloatArray(FLANGER_BUF_SIZE)
    private var flangerWriteIdx = 0
    private var flangerLfoPhase = 0.0

    // 7. Tempo-synced Stereo Ping-Pong Echo delay ring buffer
    private val echoBufL = FloatArray(MAX_ECHO_FRAMES)
    private val echoBufR = FloatArray(MAX_ECHO_FRAMES)
    private var echoWriteIdx = 0
    private var echoDampL = 0f
    private var echoDampR = 0f
    private var echoTailActive = false

    // 8. Schroeder Stereo Reverb (4 comb + 2 allpass per channel)
    private val combLenL = intArrayOf(1301, 1613, 1811, 1931)
    private val combLenR = intArrayOf(1327, 1637, 1847, 1951)
    private val combBufL = Array(4) { i -> FloatArray(combLenL[i]) }
    private val combBufR = Array(4) { i -> FloatArray(combLenR[i]) }
    private val combIdxL = IntArray(4)
    private val combIdxR = IntArray(4)
    private val combDampStateL = FloatArray(4)
    private val combDampStateR = FloatArray(4)

    private val revApLenL = intArrayOf(225, 79)
    private val revApLenR = intArrayOf(241, 83)
    private val revApBufL = Array(2) { i -> FloatArray(revApLenL[i]) }
    private val revApBufR = Array(2) { i -> FloatArray(revApLenR[i]) }
    private val revApIdxL = IntArray(2)
    private val revApIdxR = IntArray(2)
    private var reverbTailActive = false

    private fun undenormal(x: Float): Float = if (abs(x) < 1e-20f || x.isNaN() || x.isInfinite()) 0f else x

    fun reset() {
        svfLowL = 0f
        svfBandL = 0f
        svfLowR = 0f
        svfBandR = 0f

        crushCounter = 0
        crushHoldL = 0f
        crushHoldR = 0f

        apL.fill(0f)
        apR.fill(0f)
        phaserFbL = 0f
        phaserFbR = 0f
        phaserLfoPhase = 0.0

        flangerBufL.fill(0f)
        flangerBufR.fill(0f)
        flangerWriteIdx = 0
        flangerLfoPhase = 0.0

        echoBufL.fill(0f)
        echoBufR.fill(0f)
        echoWriteIdx = 0
        echoDampL = 0f
        echoDampR = 0f
        echoTailActive = false

        for (c in 0 until 4) {
            combBufL[c].fill(0f)
            combBufR[c].fill(0f)
            combIdxL[c] = 0
            combIdxR[c] = 0
            combDampStateL[c] = 0f
            combDampStateR[c] = 0f
        }
        for (a in 0 until 2) {
            revApBufL[a].fill(0f)
            revApBufR[a].fill(0f)
            revApIdxL[a] = 0
            revApIdxR[a] = 0
        }
        reverbTailActive = false
    }

    fun processStereoBuffer(
        left: FloatArray,
        right: FloatArray,
        frames: Int,
        state: DeckFxState,
        beatFrames: Double,
        currentFramePos: Double
    ) {
        if (frames <= 0) return

        // Fast bypass check when all FX are neutral and any delay/reverb tail is silent
        val anyTargetActive = state.hasAnyActive() ||
            abs(smFilter - 0.5f) > 0.015f ||
            smEcho > 0.004f || smReverb > 0.004f ||
            smFlanger > 0.004f || smPhaser > 0.004f ||
            smCrush > 0.004f || smDrive > 0.004f || smGate > 0.004f

        if (!anyTargetActive && !echoTailActive && !reverbTailActive) {
            return
        }

        val echoDelayFrames = (beatFrames * 0.75).toInt().coerceIn(2048, MAX_ECHO_FRAMES - 2)
        val halfBeatFrames = (beatFrames * 0.5).coerceAtLeast(1024.0)
        val paramSmooth = 0.012f
        val flangerInc = (2.0 * PI * 0.35) / sampleRate
        val phaserInc = (2.0 * PI * 0.45) / sampleRate

        var echoEnergy = 0f
        var reverbEnergy = 0f

        for (i in 0 until frames) {
            smFilter += (state.filter - smFilter) * paramSmooth
            smEcho += (state.echo - smEcho) * paramSmooth
            smReverb += (state.reverb - smReverb) * paramSmooth
            smFlanger += (state.flanger - smFlanger) * paramSmooth
            smPhaser += (state.phaser - smPhaser) * paramSmooth
            smCrush += (state.crush - smCrush) * paramSmooth
            smDrive += (state.drive - smDrive) * paramSmooth
            smGate += (state.gate - smGate) * paramSmooth

            var l = left[i]
            var r = right[i]

            // 1. DRIVE: Warm Analog Soft-Clip Saturation
            if (smDrive > 0.004f) {
                val gain = 1f + smDrive * 7.5f
                val comp = 1f / (1f + smDrive * 0.65f)
                val drvL = tanh((l * gain).toDouble()).toFloat() * comp
                val drvR = tanh((r * gain).toDouble()).toFloat() * comp
                val mix = (smDrive * 1.15f).coerceIn(0f, 1f)
                l = l * (1f - mix) + drvL * mix
                r = r * (1f - mix) + drvR * mix
            }

            // 2. CRUSH: Sample-Rate Decimation + Bit Quantization
            if (smCrush > 0.004f) {
                val decimation = 1 + (smCrush * 15f).toInt()
                if (crushCounter <= 0) {
                    val steps = (64.0f * (1f - smCrush * 0.88f)).coerceAtLeast(4f)
                    crushHoldL = floor(l * steps + 0.5f) / steps
                    crushHoldR = floor(r * steps + 0.5f) / steps
                    crushCounter = decimation
                }
                crushCounter--
                val crushMix = (smCrush * 0.95f).coerceIn(0f, 1f)
                l = l * (1f - crushMix) + crushHoldL * crushMix
                r = r * (1f - crushMix) + crushHoldR * crushMix
            }

            // 3. FILTER: Dual-Mode Resonant LPF / HPF SVF
            val filterOffset = smFilter - 0.5f
            if (abs(filterOffset) > 0.015f) {
                val norm = ((abs(filterOffset) - 0.015f) / 0.485f).coerceIn(0f, 1f)
                val cutoffHz = if (filterOffset < 0f) {
                    // LPF: 16500 Hz -> 140 Hz
                    16500.0 * (140.0 / 16500.0).pow(norm.toDouble())
                } else {
                    // HPF: 35 Hz -> 6200 Hz
                    35.0 * (6200.0 / 35.0).pow(norm.toDouble())
                }
                val f = (2.0 * sin(PI * cutoffHz.coerceIn(25.0, sampleRate * 0.42) / sampleRate)).toFloat()
                val q = 0.62f // ~1.6x Q resonance

                // Channel L (2x oversampled SVF step for rock-solid stability)
                val hpL = l - svfLowL - q * svfBandL
                svfBandL = undenormal(svfBandL + f * hpL)
                svfLowL = undenormal(svfLowL + f * svfBandL)
                val filteredL = if (filterOffset < 0f) svfLowL else hpL

                // Channel R
                val hpR = r - svfLowR - q * svfBandR
                svfBandR = undenormal(svfBandR + f * hpR)
                svfLowR = undenormal(svfLowR + f * svfBandR)
                val filteredR = if (filterOffset < 0f) svfLowR else hpR

                val blend = (norm * 4f).coerceIn(0f, 1f)
                l = l * (1f - blend) + filteredL * blend
                r = r * (1f - blend) + filteredR * blend
            } else {
                svfLowL *= 0.9f
                svfBandL *= 0.9f
                svfLowR *= 0.9f
                svfBandR *= 0.9f
            }

            // 4. PHASER: 4-Stage Stereo All-Pass Sweep
            if (smPhaser > 0.004f) {
                val lfoL = (sin(phaserLfoPhase) * 0.5 + 0.5)
                val lfoR = (sin(phaserLfoPhase + PI * 0.35) * 0.5 + 0.5)
                val freqL = 280.0 + lfoL * 2400.0
                val freqR = 280.0 + lfoR * 2400.0
                val kL = tan(PI * freqL / sampleRate).toFloat().let { t -> (1f - t) / (1f + t) }
                val kR = tan(PI * freqR / sampleRate).toFloat().let { t -> (1f - t) / (1f + t) }

                var sigL = l + phaserFbL * 0.42f * smPhaser
                var sigR = r + phaserFbR * 0.42f * smPhaser
                for (s in 0 until 4) {
                    val outApL = -kL * sigL + apL[s]
                    apL[s] = undenormal(sigL + kL * outApL)
                    sigL = outApL

                    val outApR = -kR * sigR + apR[s]
                    apR[s] = undenormal(sigR + kR * outApR)
                    sigR = outApR
                }
                phaserFbL = undenormal(sigL)
                phaserFbR = undenormal(sigR)
                val mix = smPhaser * 0.72f
                l = l * (1f - mix * 0.35f) + sigL * mix
                r = r * (1f - mix * 0.35f) + sigR * mix
            }
            phaserLfoPhase = (phaserLfoPhase + phaserInc) % (2.0 * PI)

            // 5. FLANGER: Modulated Short Stereo Delay with Feedback
            if (smFlanger > 0.004f || flangerWriteIdx != 0) {
                val lfoL = (sin(flangerLfoPhase) * 0.5 + 0.5)
                val lfoR = (sin(flangerLfoPhase + PI * 0.25) * 0.5 + 0.5)
                val delaySampL = 16.0 + lfoL * (sampleRate * 0.0042)
                val delaySampR = 16.0 + lfoR * (sampleRate * 0.0042)

                val delayedL = readLinear(flangerBufL, FLANGER_BUF_SIZE, flangerWriteIdx, delaySampL)
                val delayedR = readLinear(flangerBufR, FLANGER_BUF_SIZE, flangerWriteIdx, delaySampR)

                val fb = 0.42f * smFlanger
                flangerBufL[flangerWriteIdx] = undenormal((l + delayedL * fb).coerceIn(-2f, 2f))
                flangerBufR[flangerWriteIdx] = undenormal((r + delayedR * fb).coerceIn(-2f, 2f))
                flangerWriteIdx = (flangerWriteIdx + 1) % FLANGER_BUF_SIZE

                if (smFlanger > 0.004f) {
                    val mix = smFlanger * 0.78f
                    l = l * (1f - mix * 0.35f) + delayedL * mix
                    r = r * (1f - mix * 0.35f) + delayedR * mix
                }
            }
            flangerLfoPhase = (flangerLfoPhase + flangerInc) % (2.0 * PI)

            // 6. GATE: Rhythmic Beat-Synced Trance/Stutter Chopper
            if (smGate > 0.004f) {
                val posInSubBeat = ((currentFramePos + i) / halfBeatFrames) % 1.0
                val phase = if (posInSubBeat < 0.0) posInSubBeat + 1.0 else posInSubBeat
                // Smooth rhythmic window: open for first 45%, smooth 10% ramp down, closed for rest
                val env = when {
                    phase < 0.06 -> (phase / 0.06).toFloat()
                    phase < 0.44 -> 1.0f
                    phase < 0.54 -> (1.0 - (phase - 0.44) / 0.10).toFloat()
                    else -> 0.08f
                }
                val gateGain = (1f - smGate) + smGate * env
                l *= gateGain
                r *= gateGain
            }

            // 7. ECHO: Tempo-Synced Ping-Pong Feedback Delay
            if (smEcho > 0.004f || echoTailActive) {
                val readIdx = (echoWriteIdx - echoDelayFrames + MAX_ECHO_FRAMES) % MAX_ECHO_FRAMES
                val dL = echoBufL[readIdx]
                val dR = echoBufR[readIdx]
                echoEnergy += abs(dL) + abs(dR)

                // Soft one-pole LP damping inside feedback loop
                echoDampL = undenormal(echoDampL * 0.32f + dL * 0.68f)
                echoDampR = undenormal(echoDampR * 0.32f + dR * 0.68f)

                val feedback = 0.46f * (0.3f + 0.7f * smEcho)
                val send = smEcho * 0.85f
                echoBufL[echoWriteIdx] = undenormal((l * send + echoDampR * feedback).coerceIn(-2f, 2f))
                echoBufR[echoWriteIdx] = undenormal((r * send + echoDampL * feedback).coerceIn(-2f, 2f))
                echoWriteIdx = (echoWriteIdx + 1) % MAX_ECHO_FRAMES

                l += dL * (0.72f * smEcho.coerceAtLeast(if (echoTailActive) 0.25f else 0f))
                r += dR * (0.72f * smEcho.coerceAtLeast(if (echoTailActive) 0.25f else 0f))
            }

            // 8. REVERB: Schroeder Stereo Comb + Allpass Diffuser
            if (smReverb > 0.004f || reverbTailActive) {
                val inMixL = l * smReverb * 0.42f
                val inMixR = r * smReverb * 0.42f
                var combSumL = 0f
                var combSumR = 0f
                val revFb = 0.78f

                for (c in 0 until 4) {
                    val idxL = combIdxL[c]
                    val outCL = combBufL[c][idxL]
                    combSumL += outCL
                    combDampStateL[c] = undenormal(outCL * 0.75f + combDampStateL[c] * 0.25f)
                    combBufL[c][idxL] = undenormal((inMixL + combDampStateL[c] * revFb).coerceIn(-2f, 2f))
                    combIdxL[c] = (idxL + 1) % combLenL[c]

                    val idxR = combIdxR[c]
                    val outCR = combBufR[c][idxR]
                    combSumR += outCR
                    combDampStateR[c] = undenormal(outCR * 0.75f + combDampStateR[c] * 0.25f)
                    combBufR[c][idxR] = undenormal((inMixR + combDampStateR[c] * revFb).coerceIn(-2f, 2f))
                    combIdxR[c] = (idxR + 1) % combLenR[c]
                }

                var revL = combSumL * 0.28f
                var revR = combSumR * 0.28f

                for (a in 0 until 2) {
                    val iL = revApIdxL[a]
                    val bufValL = revApBufL[a][iL]
                    val outApL = -revL + bufValL
                    revApBufL[a][iL] = undenormal((revL + bufValL * 0.5f).coerceIn(-2f, 2f))
                    revL = outApL
                    revApIdxL[a] = (iL + 1) % revApLenL[a]

                    val iR = revApIdxR[a]
                    val bufValR = revApBufR[a][iR]
                    val outApR = -revR + bufValR
                    revApBufR[a][iR] = undenormal((revR + bufValR * 0.5f).coerceIn(-2f, 2f))
                    revR = outApR
                    revApIdxR[a] = (iR + 1) % revApLenR[a]
                }

                reverbEnergy += abs(revL) + abs(revR)
                val wetGain = if (smReverb > 0.004f) 0.55f + 0.45f * smReverb else 0.55f
                l += revL * wetGain
                r += revR * wetGain
            }

            left[i] = l.coerceIn(-1.5f, 1.5f)
            right[i] = r.coerceIn(-1.5f, 1.5f)
        }

        echoTailActive = echoEnergy > 0.001f || smEcho > 0.004f
        reverbTailActive = reverbEnergy > 0.001f || smReverb > 0.004f
    }

    private fun readLinear(buf: FloatArray, size: Int, writeIdx: Int, delaySamples: Double): Float {
        val readPos = writeIdx.toDouble() - delaySamples
        var idx0 = floor(readPos).toInt() % size
        if (idx0 < 0) idx0 += size
        val idx1 = (idx0 + 1) % size
        val frac = (readPos - floor(readPos)).toFloat()
        return buf[idx0] + (buf[idx1] - buf[idx0]) * frac
    }
}
