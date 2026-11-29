package com.example.audio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin 2048-point Complex STFT Stereo Source Separator (75% overlap COLA).
 *
 * Operates 100% offline directly on the Android CPU without requiring network access
 * or external servers, combining:
 * 1. Complex stereo azimuth & inter-channel phase coherence
 * 2. 2D Harmonic-Percussive Source Separation (HPSS) so centered kicks/snares/claps
 *    remain in INSTRUMENTAL rather than bleeding into VOCAL
 * 3. Vocal formant bandwidth & spectral harmonic peakiness classification
 * 4. 3x3 spectro-temporal mask smoothing + Wiener soft mask + complementary complex
 *    residual subtraction (vocal + instrumental = exact phase-coherent original).
 */
class StftWienerStemSeparator(private val sampleRate: Int = 44100) {

    companion object {
        const val N_FFT = 2048
        const val HOP_SIZE = 512
        const val NUM_BINS = N_FFT / 2 + 1 // 1025 bins (~21.5 Hz/bin at 44.1 kHz)
        const val CONTEXT_FRAMES = 4096 // ~93ms overlap guard on each chunk boundary
    }

    private val fft = Radix2Fft(N_FFT)
    private val window = Radix2Fft.periodicSqrtHannWindow(N_FFT)

    private val binFreqHz = FloatArray(NUM_BINS) { k ->
        (k.toFloat() * sampleRate.toFloat()) / N_FFT.toFloat()
    }
    private val subBassCutBin = (110f * N_FFT / sampleRate).toInt().coerceIn(3, NUM_BINS - 1)
    private val vocalLowEndBin = (240f * N_FFT / sampleRate).toInt().coerceIn(subBassCutBin + 1, NUM_BINS - 1)
    private val vocalPresenceLowBin = (320f * N_FFT / sampleRate).toInt()
    private val vocalPresenceHighBin = (5500f * N_FFT / sampleRate).toInt()
    private val vocalHighCutBin = (9500f * N_FFT / sampleRate).toInt().coerceIn(vocalPresenceHighBin, NUM_BINS - 1)

    // Reusable single-frame FFT scratch buffers (thread-confined per instance or synchronized)
    private val tmpReL = FloatArray(N_FFT)
    private val tmpImL = FloatArray(N_FFT)
    private val tmpReR = FloatArray(N_FFT)
    private val tmpImR = FloatArray(N_FFT)

    private val lock = Any()

    /**
     * Separates `[writeStartFrame, writeEndFrame)` of stereo interleaved [pcm] into
     * [outVocal] and [outInstrumental] with surrounding context for seamless chunk boundaries.
     */
    fun separateRange(
        pcm: ShortArray,
        writeStartFrame: Int,
        writeEndFrame: Int,
        outVocal: ShortArray,
        outInstrumental: ShortArray
    ) {
        synchronized(lock) {
            val totalFrames = pcm.size / 2
        if (totalFrames <= 0 || writeEndFrame <= writeStartFrame) return

        val clampedStart = writeStartFrame.coerceIn(0, totalFrames)
        val clampedEnd = writeEndFrame.coerceIn(clampedStart, totalFrames)
        if (clampedEnd <= clampedStart) return

        val ctxStart = max(0, clampedStart - CONTEXT_FRAMES)
        val ctxEnd = min(totalFrames, clampedEnd + CONTEXT_FRAMES)
        val segLen = ctxEnd - ctxStart
        if (segLen <= 0) return

        // Extract normalized stereo floats for context window
        val inL = FloatArray(segLen)
        val inR = FloatArray(segLen)
        for (i in 0 until segLen) {
            val srcIdx = (ctxStart + i) * 2
            inL[i] = pcm[srcIdx].toFloat() / 32768f
            inR[i] = pcm[srcIdx + 1].toFloat() / 32768f
        }

        // Pad symmetrically by N_FFT/2 on both sides for complete COLA coverage
        val pad = N_FFT / 2
        val paddedLen = segLen + N_FFT
        val numStftFrames = ((paddedLen - N_FFT) / HOP_SIZE) + 1

        val specReL = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val specImL = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val specReR = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val specImR = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val centerMag = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val sideMag = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val coherence = Array(numStftFrames) { FloatArray(NUM_BINS) }

        // 1. Forward STFT for Left & Right + Center/Side coherence features
        for (t in 0 until numStftFrames) {
            val frameOffset = t * HOP_SIZE - pad
            for (n in 0 until N_FFT) {
                val idx = (frameOffset + n).coerceIn(0, segLen - 1)
                val w = window[n]
                tmpReL[n] = inL[idx] * w
                tmpImL[n] = 0f
                tmpReR[n] = inR[idx] * w
                tmpImR[n] = 0f
            }
            fft.fft(tmpReL, tmpImL)
            fft.fft(tmpReR, tmpImR)

            val rL = specReL[t]
            val iL = specImL[t]
            val rR = specReR[t]
            val iR = specImR[t]
            val cMag = centerMag[t]
            val sMag = sideMag[t]
            val coh = coherence[t]

            for (k in 0 until NUM_BINS) {
                val rl = tmpReL[k]
                val il = tmpImL[k]
                val rr = tmpReR[k]
                val ir = tmpImR[k]
                rL[k] = rl
                iL[k] = il
                rR[k] = rr
                iR[k] = ir

                val mRe = 0.5f * (rl + rr)
                val mIm = 0.5f * (il + ir)
                val dRe = 0.5f * (rl - rr)
                val dIm = 0.5f * (il - ir)

                cMag[k] = sqrt(mRe * mRe + mIm * mIm)
                sMag[k] = sqrt(dRe * dRe + dIm * dIm)

                val pL = rl * rl + il * il
                val pR = rr * rr + ir * ir
                val crossRe = rl * rr + il * ir
                val denom = sqrt(pL * pR) + 1e-10f
                // Phase coherence [-1..1] attenuated by L/R level balance so hard-panned sounds score low
                val phaseCoh = (crossRe / denom).coerceIn(-1f, 1f)
                val lrBalance = if (pL + pR > 1e-12f) {
                    (2f * sqrt(pL * pR) / (pL + pR)).coerceIn(0f, 1f)
                } else 0f
                coh[k] = phaseCoh.coerceAtLeast(0f) * lrBalance
            }
        }

        // 2. 2D HPSS + Harmonic Peakiness + Raw Vocal Probability Mask
        val rawMask = Array(numStftFrames) { FloatArray(NUM_BINS) }
        val hRadius = 6 // ~70ms half-window in time
        val pRadius = 8 // ~170 Hz half-window in frequency
        val tempBuf = FloatArray(max(hRadius * 2 + 1, pRadius * 2 + 1))

        for (t in 0 until numStftFrames) {
            val cMagT = centerMag[t]
            val sMagT = sideMag[t]
            val cohT = coherence[t]
            val maskT = rawMask[t]

            for (k in subBassCutBin until vocalHighCutBin) {
                val curCenter = cMagT[k]
                if (curCenter < 1e-7f) {
                    maskT[k] = 0f
                    continue
                }

                // Horizontal (temporal) median -> harmonic / sustained voice score
                var hCount = 0
                val t0 = max(0, t - hRadius)
                val t1 = min(numStftFrames - 1, t + hRadius)
                for (tt in t0..t1) {
                    tempBuf[hCount++] = centerMag[tt][k]
                }
                val harmonicMed = medianOf(tempBuf, hCount)

                // Vertical (spectral) median -> percussive / broadband transient score
                var pCount = 0
                val k0 = max(0, k - pRadius)
                val k1 = min(NUM_BINS - 1, k + pRadius)
                for (kk in k0..k1) {
                    tempBuf[pCount++] = cMagT[kk]
                }
                val percussiveMed = medianOf(tempBuf, pCount)

                // HPSS harmonic ratio (suppresses kick, snare, claps, broadband hits)
                val h2 = harmonicMed * harmonicMed
                val p2 = percussiveMed * percussiveMed
                val hpssHarmonic = h2 / (h2 + p2 * 1.15f + 1e-12f)

                // Harmonic overtone prominence: vocal harmonics rise sharply above surrounding bins
                val harmonicPeakRatio = (curCenter / (percussiveMed + 1e-7f)).coerceIn(0f, 3f)
                val peakScore = ((harmonicPeakRatio - 0.85f) / 1.35f).coerceIn(0f, 1f)

                // Spatial center dominance (Center vs Side stereo energy)
                val c2 = curCenter * curCenter
                val s2 = sMagT[k] * sMagT[k]
                val centerRatio = c2 / (c2 + s2 * 2.4f + 1e-12f)
                val spatialScore = (centerRatio * (0.35f + 0.65f * cohT[k])).coerceIn(0f, 1f)

                // Frequency prior: gentle taper below 240 Hz and above 5.5 kHz
                val freq = binFreqHz[k]
                val freqWeight = when {
                    k < vocalLowEndBin -> ((freq - 85f) / (240f - 85f)).coerceIn(0f, 1f) * 0.72f
                    k <= vocalPresenceHighBin -> 1.0f
                    else -> ((9500f - freq) / (9500f - 5500f)).coerceIn(0f, 1f) * 0.85f
                }

                // Combined multi-cue vocal probability
                val harmonicCue = 0.62f * hpssHarmonic + 0.38f * peakScore
                val rawProb = (spatialScore * (0.25f + 0.75f * harmonicCue) * freqWeight).coerceIn(0f, 1f)
                maskT[k] = rawProb
            }
        }

        // 3. 3x3 Spectral-Temporal Smoothing + Power-2 Wiener Soft Mask + Complementary Synthesis
        val synthVocL = FloatArray(paddedLen)
        val synthVocR = FloatArray(paddedLen)
        val winNorm = FloatArray(paddedLen)

        for (t in 0 until numStftFrames) {
            val rL = specReL[t]
            val iL = specImL[t]
            val rR = specReR[t]
            val iR = specImR[t]

            for (k in 0 until NUM_BINS) {
                val wienerVoc = if (k < subBassCutBin || k >= vocalHighCutBin) {
                    0f
                } else {
                    var sumW = 0f
                    var countW = 0f
                    for (dt in -1..1) {
                        val tt = t + dt
                        if (tt !in 0 until numStftFrames) continue
                        val wt = if (dt == 0) 2f else 1f
                        for (dk in -1..1) {
                            val kk = k + dk
                            if (kk !in subBassCutBin until vocalHighCutBin) continue
                            val wk = if (dk == 0) 2f else 1f
                            val w = wt * wk
                            sumW += rawMask[tt][kk] * w
                            countW += w
                        }
                    }
                    val mSmooth = if (countW > 0f) (sumW / countW) else 0f
                    // Steepened Wiener soft mask for strong separation without musical noise
                    val v2 = mSmooth * mSmooth
                    val acc = 1f - mSmooth
                    val a2 = acc * acc
                    (v2 / (v2 + a2 + 1e-10f)).coerceIn(0f, 1f)
                }

                val centerRe = 0.5f * (rL[k] + rR[k])
                val centerIm = 0.5f * (iL[k] + iR[k])
                // Preserve subtle stereo air only when vocal probability is high; reject wide side instruments
                val stereoBleed = (wienerVoc * wienerVoc * 0.14f)
                val vocReL = wienerVoc * (centerRe * (1f - stereoBleed) + rL[k] * stereoBleed)
                val vocImL = wienerVoc * (centerIm * (1f - stereoBleed) + iL[k] * stereoBleed)
                val vocReR = wienerVoc * (centerRe * (1f - stereoBleed) + rR[k] * stereoBleed)
                val vocImR = wienerVoc * (centerIm * (1f - stereoBleed) + iR[k] * stereoBleed)

                tmpReL[k] = vocReL
                tmpImL[k] = vocImL
                tmpReR[k] = vocReR
                tmpImR[k] = vocImR

                if (k in 1 until NUM_BINS - 1) {
                    val sym = N_FFT - k
                    tmpReL[sym] = vocReL
                    tmpImL[sym] = -vocImL
                    tmpReR[sym] = vocReR
                    tmpImR[sym] = -vocImR
                }
            }

            fft.ifft(tmpReL, tmpImL)
            fft.ifft(tmpReR, tmpImR)

            val frameOffset = t * HOP_SIZE
            for (n in 0 until N_FFT) {
                val outIdx = frameOffset + n
                if (outIdx < paddedLen) {
                    val w = window[n]
                    synthVocL[outIdx] += tmpReL[n] * w
                    synthVocR[outIdx] += tmpReR[n] * w
                    winNorm[outIdx] += w * w
                }
            }
        }

        // Write only [clampedStart, clampedEnd) into target buffers.
        // Instrumental = exact residual (Original - Vocal) so phase & energy sum cleanly!
        for (frame in clampedStart until clampedEnd) {
            val segIdx = frame - ctxStart
            val pIdx = segIdx + pad
            val norm = max(1e-6f, winNorm[pIdx])
            val vocL = (synthVocL[pIdx] / norm).coerceIn(-1.15f, 1.15f)
            val vocR = (synthVocR[pIdx] / norm).coerceIn(-1.15f, 1.15f)
            val instL = (inL[segIdx] - vocL).coerceIn(-1.15f, 1.15f)
            val instR = (inR[segIdx] - vocR).coerceIn(-1.15f, 1.15f)

            val outIdx = frame * 2
            outVocal[outIdx] = (vocL * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            outVocal[outIdx + 1] = (vocR * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            outInstrumental[outIdx] = (instL * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            outInstrumental[outIdx + 1] = (instR * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
        }
    }

    private fun medianOf(arr: FloatArray, count: Int): Float {
        if (count <= 0) return 0f
        if (count == 1) return arr[0]
        // Insertion sort on tiny window (<= 17 elements) for zero allocation
        for (i in 1 until count) {
            val key = arr[i]
            var j = i - 1
            while (j >= 0 && arr[j] > key) {
                arr[j + 1] = arr[j]
                j--
            }
            arr[j + 1] = key
        }
        return arr[count ushr 1]
    }
}
