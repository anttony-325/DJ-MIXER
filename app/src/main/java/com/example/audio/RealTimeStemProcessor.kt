package com.example.audio

import com.example.model.AiStemMask
import com.example.model.StemIsolationMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time 44.1 kHz stereo DSP stem separator and track isolator.
 * Decomposes each audio buffer into 4 stems (Bass, Drums, Vocals, Melody) using
 * Biquad Linkwitz-style crossover bands, Mid-Side spatial separation, and adaptive
 * transient/spectral gating with zero allocations on the audio thread.
 */
class RealTimeStemProcessor(private val sampleRate: Double = 44100.0) {

    // 2nd-order Biquad filter state (left/right or mid/side)
    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f
        var a1 = 0f; var a2 = 0f
        private var z1 = 0f; private var z2 = 0f

        fun reset() {
            z1 = 0f; z2 = 0f
        }

        fun setLowPass(freq: Double, q: Double, sr: Double) {
            val w0 = 2.0 * PI * freq / sr
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 - cosW) / 2.0) / a0).toFloat()
            b1 = ((1.0 - cosW) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setHighPass(freq: Double, q: Double, sr: Double) {
            val w0 = 2.0 * PI * freq / sr
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 + cosW) / 2.0) / a0).toFloat()
            b1 = (-(1.0 + cosW) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setBandPass(freq: Double, q: Double, sr: Double) {
            val w0 = 2.0 * PI * freq / sr
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (alpha / a0).toFloat()
            b1 = 0f
            b2 = (-alpha / a0).toFloat()
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private val bassLpL = Biquad()
    private val bassLpR = Biquad()
    private val vocalBpMid = Biquad()
    private val vocalPresenceMid = Biquad()
    private val highHpL = Biquad()
    private val highHpR = Biquad()
    private val drumPunchBpMid = Biquad()

    // Adaptive envelope followers for AI transient vs harmonic vocal discrimination
    private var fastDrumEnv = 0f
    private var slowDrumEnv = 0f
    private var midVocalEnv = 0f

    init {
        val qButter = 0.7071
        bassLpL.setLowPass(205.0, qButter, sampleRate)
        bassLpR.setLowPass(205.0, qButter, sampleRate)

        // Core vocal formant focus (~320 Hz .. 3800 Hz)
        vocalBpMid.setBandPass(1150.0, 0.72, sampleRate)
        vocalPresenceMid.setBandPass(2650.0, 1.05, sampleRate)

        highHpL.setHighPass(4400.0, qButter, sampleRate)
        highHpR.setHighPass(4400.0, qButter, sampleRate)

        drumPunchBpMid.setBandPass(120.0, 1.1, sampleRate)
    }

    fun reset() {
        bassLpL.reset()
        bassLpR.reset()
        vocalBpMid.reset()
        vocalPresenceMid.reset()
        highHpL.reset()
        highHpR.reset()
        drumPunchBpMid.reset()
        fastDrumEnv = 0f
        slowDrumEnv = 0f
        midVocalEnv = 0f
    }

    fun processStereoBuffer(
        left: FloatArray,
        right: FloatArray,
        frames: Int,
        mode: StemIsolationMode,
        mask: AiStemMask
    ) {
        if (mode == StemIsolationMode.FULL) return

        for (i in 0 until frames) {
            val l = left[i]
            val r = right[i]
            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f

            // Frequency-band stem extraction
            val bassL = bassLpL.process(l)
            val bassR = bassLpR.process(r)
            val highL = highHpL.process(l)
            val highR = highHpR.process(r)

            val vocalCore = vocalBpMid.process(mid) + vocalPresenceMid.process(mid) * 0.45f
            val drumLow = drumPunchBpMid.process(mid)

            // Real-time adaptive transient detector (separates percussive hits from sustained vocals)
            val percEnergy = abs(drumLow) + (abs(highL) + abs(highR)) * 0.5f
            fastDrumEnv = fastDrumEnv * 0.90f + percEnergy * 0.10f
            slowDrumEnv = slowDrumEnv * 0.996f + percEnergy * 0.004f
            midVocalEnv = midVocalEnv * 0.96f + abs(vocalCore) * 0.04f

            val transientRatio = if (slowDrumEnv > 1e-4f) {
                ((fastDrumEnv - slowDrumEnv) / (slowDrumEnv * 1.6f)).coerceIn(0f, 1f)
            } else {
                0f
            }

            // Vocal probability weighting: high when sustained center energy dominates over sharp kick transient
            val vocalGate = (1f - transientRatio * 0.65f).coerceIn(0.28f, 1f)
            val vocalStem = vocalCore * vocalGate

            // Harmonic stereo melody/synth component (midrange without sub-bass, hats, or center vocal)
            val midRangeL = l - bassL - highL
            val midRangeR = r - bassR - highR
            val melodyL = (midRangeL - vocalStem * 0.85f) + side * 0.25f
            val melodyR = (midRangeR - vocalStem * 0.85f) - side * 0.25f

            // Drum stem combines crisp transients (low kick punch + high hats/snares)
            val drumTransientBoost = 0.65f + 0.55f * transientRatio
            val drumL = (drumLow * 0.85f + highL * 0.95f) * drumTransientBoost
            val drumR = (drumLow * 0.85f + highR * 0.95f) * drumTransientBoost

            // Sub-bass stem (sub energy excluding transient punch)
            val subBassL = bassL - drumLow * 0.45f
            val subBassR = bassR - drumLow * 0.45f

            when (mode) {
                StemIsolationMode.ACAPELLA -> {
                    // Isolate clean centered vocals with subtle stereo air
                    val air = (highL + highR) * 0.06f
                    val outV = vocalStem * 1.32f + air
                    left[i] = (outV + side * 0.10f).coerceIn(-1.2f, 1.2f)
                    right[i] = (outV - side * 0.10f).coerceIn(-1.2f, 1.2f)
                }

                StemIsolationMode.INSTRUMENTAL -> {
                    // Suppress center vocal while retaining bass, drums, and stereo instrumentation
                    val instL = subBassL + drumL + melodyL
                    val instR = subBassR + drumR + melodyR
                    left[i] = instL.coerceIn(-1.2f, 1.2f)
                    right[i] = instR.coerceIn(-1.2f, 1.2f)
                }

                StemIsolationMode.AI_STEMS -> {
                    var sumL = 0f
                    var sumR = 0f
                    if (mask.vocalsEnabled) {
                        sumL += vocalStem * 1.15f
                        sumR += vocalStem * 1.15f
                    }
                    if (mask.drumsEnabled) {
                        sumL += drumL
                        sumR += drumR
                    }
                    if (mask.bassEnabled) {
                        sumL += subBassL * 1.08f
                        sumR += subBassR * 1.08f
                    }
                    if (mask.melodyEnabled) {
                        sumL += melodyL
                        sumR += melodyR
                    }
                    left[i] = sumL.coerceIn(-1.2f, 1.2f)
                    right[i] = sumR.coerceIn(-1.2f, 1.2f)
                }

                StemIsolationMode.FULL -> Unit
            }
        }
    }
}
