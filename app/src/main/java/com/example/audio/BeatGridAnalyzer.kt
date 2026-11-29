package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToLong

data class BeatGridAnalysisResult(
    val bpm: Float,
    val anchorFrame: Long,
    val firstBeatOffsetMs: Long,
    val confidence: Float
)

/**
 * Real-time PCM beat-grid, BPM, and first-strong-downbeat analyzer (44.1 kHz Stereo).
 * Computes kick-weighted + broadband onset flux at ~5.8 ms hop resolution, estimates exact BPM
 * via multi-beat harmonic comb autocorrelation with 0.05 BPM refinement, and locates the
 * strongest first bar downbeat anchor while skipping leading silence or soft intros.
 */
object BeatGridAnalyzer {
    private const val SAMPLE_RATE = 44100
    private const val HOP_FRAMES = 256 // ~5.805 ms per envelope bin
    private const val MIN_BPM = 70.0
    private const val MAX_BPM = 175.0

    fun analyze(stereoPcm: ShortArray, sampleRate: Int = SAMPLE_RATE): BeatGridAnalysisResult {
        val totalFrames = stereoPcm.size / 2
        if (totalFrames < sampleRate * 2) {
            return BeatGridAnalysisResult(
                bpm = 120f,
                anchorFrame = 0L,
                firstBeatOffsetMs = 0L,
                confidence = 0f
            )
        }

        val maxAnalyzeFrames = min(totalFrames, sampleRate * 42)
        val numBins = maxAnalyzeFrames / HOP_FRAMES
        if (numBins < 180) {
            return BeatGridAnalysisResult(
                bpm = 120f,
                anchorFrame = 0L,
                firstBeatOffsetMs = 0L,
                confidence = 0f
            )
        }

        // Single-pass 1-pole LPF (< 170 Hz kick/sub) + broadband RMS energy envelope
        val lowEnergy = FloatArray(numBins)
        val fullEnergy = FloatArray(numBins)
        val alphaLow = (1.0 - exp(-2.0 * PI * 170.0 / sampleRate.toDouble())).toFloat()
        var lpState = 0f

        for (b in 0 until numBins) {
            val baseFrame = b * HOP_FRAMES
            var lowSum = 0f
            var fullSum = 0f
            var f = 0
            while (f < HOP_FRAMES) {
                val idx = (baseFrame + f) * 2
                val mono = (stereoPcm[idx].toFloat() + stereoPcm[idx + 1].toFloat()) * (0.5f / 32768f)
                lpState += (mono - lpState) * alphaLow
                lowSum += abs(lpState)
                fullSum += abs(mono)
                f += 2
            }
            val count = (HOP_FRAMES / 2).toFloat()
            lowEnergy[b] = lowSum / count
            fullEnergy[b] = fullSum / count
        }

        // Half-wave rectified onset flux:
        // - combinedFlux: kick-weighted for tempo & downbeat selection
        // - fullFlux / percussiveFlux: broadband-weighted so snares, crash, chords & kicks anchor the true beat grid
        val lowFlux = FloatArray(numBins)
        val fullFlux = FloatArray(numBins)
        val combinedFlux = FloatArray(numBins)
        val percussiveFlux = FloatArray(numBins)
        // Include onset spike at bin 0 if audio starts immediately on a beat (e.g., frame 0)
        lowFlux[0] = lowEnergy[0]
        fullFlux[0] = fullEnergy[0]
        combinedFlux[0] = lowEnergy[0] * 1.45f + fullEnergy[0] * 0.85f
        percussiveFlux[0] = fullEnergy[0] * 1.80f + lowEnergy[0] * 0.30f
        for (b in 1 until numBins) {
            val lf = max(0f, lowEnergy[b] - lowEnergy[b - 1])
            val ff = max(0f, fullEnergy[b] - fullEnergy[b - 1])
            lowFlux[b] = lf
            fullFlux[b] = ff
            combinedFlux[b] = lf * 1.45f + ff * 0.85f
            percussiveFlux[b] = ff * 1.80f + lf * 0.30f
        }

        val fps = sampleRate.toDouble() / HOP_FRAMES.toDouble()
        val (bpm, confidence) = estimateExactBpm(combinedFlux, fps)
        val anchorFrame = detectFirstStrongDownbeatFrame(
            stereoPcm = stereoPcm,
            lowEnergy = lowEnergy,
            fullEnergy = fullEnergy,
            fullFlux = fullFlux,
            combinedFlux = combinedFlux,
            percussiveFlux = percussiveFlux,
            bpm = bpm,
            sampleRate = sampleRate,
            totalFrames = totalFrames
        )
        val offsetMs = ((anchorFrame.toDouble() * 1000.0) / sampleRate.toDouble()).roundToLong()

        return BeatGridAnalysisResult(
            bpm = bpm.toFloat(),
            anchorFrame = anchorFrame,
            firstBeatOffsetMs = offsetMs,
            confidence = confidence
        )
    }

    private fun estimateExactBpm(flux: FloatArray, fps: Double): Pair<Double, Float> {
        val n = flux.size

        fun interpCorrAtLag(lagF: Double): Double {
            val l0 = lagF.toInt()
            val l1 = l0 + 1
            if (l0 < 4 || l1 >= n / 2) return 0.0
            val frac = lagF - l0
            var c0 = 0.0
            var c1 = 0.0
            val limit = n - l1
            var i = 0
            while (i < limit) {
                val v = flux[i].toDouble()
                c0 += v * flux[i + l0].toDouble()
                c1 += v * flux[i + l1].toDouble()
                i++
            }
            return (c0 * (1.0 - frac) + c1 * frac) / max(1, limit)
        }

        fun scoreBpm(bpm: Double): Double {
            if (bpm < MIN_BPM || bpm > MAX_BPM) return 0.0
            val lag1 = (60.0 / bpm) * fps
            val lag2 = lag1 * 2.0
            val lag4 = lag1 * 4.0

            val c1 = interpCorrAtLag(lag1)
            val c2 = interpCorrAtLag(lag2)
            val c4 = if (lag4.toInt() + 1 < n / 2) interpCorrAtLag(lag4) else c2

            // Combine 1-beat pulse, 2-beat half-bar, and 4-beat bar lock
            val comb = c1 * 0.52 + c2 * 0.24 + c4 * 0.24
            // Mild DJ tempo prior centered in 90..150 BPM to resolve half/double-time ambiguity
            val prior = when {
                bpm in 90.0..146.0 -> 1.07
                bpm in 80.0..158.0 -> 1.01
                else -> 0.94
            }
            return comb * prior
        }

        var coarseBest = 124.0
        var bestScore = -1.0
        var cand = MIN_BPM
        while (cand <= MAX_BPM) {
            val s = scoreBpm(cand)
            if (s > bestScore) {
                bestScore = s
                coarseBest = cand
            }
            cand += 0.5
        }

        // Check octave candidates (half/double) explicitly to prevent 2x/0.5x lock
        val halfCand = coarseBest * 0.5
        if (halfCand >= MIN_BPM && scoreBpm(halfCand) > bestScore * 1.02) {
            coarseBest = halfCand
            bestScore = scoreBpm(halfCand)
        }
        val doubleCand = coarseBest * 2.0
        if (doubleCand <= MAX_BPM && scoreBpm(doubleCand) > bestScore * 1.02) {
            coarseBest = doubleCand
            bestScore = scoreBpm(doubleCand)
        }

        // Fine refinement in 0.05 BPM increments around coarseBest
        var fineBest = coarseBest
        var fineScore = bestScore
        var fineCand = max(MIN_BPM, coarseBest - 1.0)
        val fineEnd = min(MAX_BPM, coarseBest + 1.0)
        while (fineCand <= fineEnd) {
            val s = scoreBpm(fineCand)
            if (s > fineScore) {
                fineScore = s
                fineBest = fineCand
            }
            fineCand += 0.05
        }

        // Sub-0.05 parabolic interpolation
        val sPrev = scoreBpm(fineBest - 0.05)
        val sNext = scoreBpm(fineBest + 0.05)
        val denom = 2.0 * (sPrev - 2.0 * fineScore + sNext)
        val shift = if (abs(denom) > 1e-12) ((sPrev - sNext) / denom).coerceIn(-0.5, 0.5) * 0.05 else 0.0
        val roundedBpm = (round((fineBest + shift) * 10.0) / 10.0).coerceIn(MIN_BPM, MAX_BPM)

        val normConf = if (bestScore > 0.0) (fineScore / (fineScore + 0.002)).toFloat().coerceIn(0f, 1f) else 0f
        return roundedBpm to normConf
    }

    private fun detectFirstStrongDownbeatFrame(
        stereoPcm: ShortArray,
        lowEnergy: FloatArray,
        fullEnergy: FloatArray,
        fullFlux: FloatArray,
        combinedFlux: FloatArray,
        percussiveFlux: FloatArray,
        bpm: Double,
        sampleRate: Int,
        totalFrames: Int
    ): Long {
        val beatFrames = (60.0 / bpm) * sampleRate.toDouble()
        val barFrames = beatFrames * 4.0
        val numBins = combinedFlux.size

        fun weightedPeak(arr: FloatArray, bin: Int): Float {
            var best = arr[bin]
            if (bin - 1 >= 0) best = max(best, arr[bin - 1] * 0.55f)
            if (bin + 1 < numBins) best = max(best, arr[bin + 1] * 0.55f)
            return best
        }

        // Step 1: Align sub-beat grid phase across 64 phase candidates inside one beat.
        // Combine 1-beat broadband percussive correlation with strong 4-beat bar-downbeat
        // reinforcement so syncopated grooves lock onto Beat 1's quarter-note grid.
        val phaseSteps = 64
        var bestBeatPhaseFrames = 0.0
        var bestBeatScore = -1.0

        for (p in 0 until phaseSteps) {
            val phaseFrames = (p.toDouble() / phaseSteps.toDouble()) * beatFrames
            var beatScore = 0.0
            val barSlotScores = DoubleArray(4)
            var k = 0
            while (true) {
                val frame = phaseFrames + k * beatFrames
                val bin = (frame / HOP_FRAMES + 0.5).toInt()
                if (bin >= numBins) break
                val pPeak = weightedPeak(percussiveFlux, bin).toDouble()
                val fFlux = weightedPeak(fullFlux, bin).toDouble()
                val cFlux = weightedPeak(combinedFlux, bin).toDouble()
                val fEnergy = weightedPeak(fullEnergy, bin).toDouble()
                beatScore += pPeak
                barSlotScores[k and 3] += fFlux * 1.1 + cFlux * 0.8 + fEnergy * 1.0
                k++
            }
            val strongestBarSlot = max(
                max(barSlotScores[0], barSlotScores[1]),
                max(barSlotScores[2], barSlotScores[3])
            )
            val totalScore = beatScore + strongestBarSlot * 2.0
            if (totalScore > bestBeatScore) {
                bestBeatScore = totalScore
                bestBeatPhaseFrames = phaseFrames
            }
        }

        // Step 2: Determine which beat in the 4-beat bar (0, 1, 2, 3) is the strongest downbeat (Beat 1)
        // Use the exact same number of full bars across all 4 beat positions so track-end boundaries cannot bias the score
        val maxAnalyzeFrame = (numBins - 1) * HOP_FRAMES.toDouble()
        val commonBars = max(1, ((maxAnalyzeFrame - bestBeatPhaseFrames - 3.0 * beatFrames) / barFrames).toInt() + 1)
        var bestBarOffset = 0
        var bestDownbeatScore = -1.0
        for (beatInBar in 0 until 4) {
            val startPhase = bestBeatPhaseFrames + beatInBar * beatFrames
            var score = 0.0
            for (barIdx in 0 until commonBars) {
                val frame = startPhase + barIdx * barFrames
                val bin = (frame / HOP_FRAMES + 0.5).toInt()
                if (bin >= numBins) break
                val peakFullFlux = weightedPeak(fullFlux, bin)
                val peakCombinedFlux = weightedPeak(combinedFlux, bin)
                val peakFull = weightedPeak(fullEnergy, bin)
                val peakLow = weightedPeak(lowEnergy, bin)
                score += peakFullFlux * 1.1 + peakCombinedFlux * 1.0 + peakFull * 0.9 + peakLow * 0.6
            }
            if (score > bestDownbeatScore) {
                bestDownbeatScore = score
                bestBarOffset = beatInBar
            }
        }

        val downbeatBaseFrames = (bestBeatPhaseFrames + bestBarOffset * beatFrames) % barFrames

        // Step 3: Find the FIRST bar downbeat whose kick/onset energy passes threshold (skipping leading silence)
        val sortedLow = lowEnergy.copyOf().apply { sort() }
        val activeLowRef = sortedLow[(sortedLow.size * 0.80).toInt().coerceIn(0, sortedLow.lastIndex)]
        val minBeatLow = max(0.015f, activeLowRef * 0.30f)

        val sortedFull = fullEnergy.copyOf().apply { sort() }
        val activeFullRef = sortedFull[(sortedFull.size * 0.80).toInt().coerceIn(0, sortedFull.lastIndex)]
        val minBeatFull = max(0.025f, activeFullRef * 0.35f)

        fun hasBeatEnergyAt(candFrame: Double): Boolean {
            val bin = (candFrame / HOP_FRAMES + 0.5).toInt()
            if (bin !in 0 until numBins) return false
            var localLowMax = 0f
            var localFullMax = 0f
            val lo = max(0, bin - 1)
            val hi = min(numBins - 1, bin + 3)
            for (b in lo..hi) {
                if (lowEnergy[b] > localLowMax) localLowMax = lowEnergy[b]
                if (fullEnergy[b] > localFullMax) localFullMax = fullEnergy[b]
            }
            return localLowMax >= minBeatLow || localFullMax >= minBeatFull
        }

        var firstDownbeatFrame = downbeatBaseFrames
        if (downbeatBaseFrames > barFrames * 0.90 && hasBeatEnergyAt(0.0)) {
            // Slight phase centering (-1..2% beat) wrapped past 0 to the end of bar 0; lock onto bar 0 downbeat
            firstDownbeatFrame = 0.0
        } else {
            var barIdx = 0
            while (true) {
                val candFrame = downbeatBaseFrames + barIdx * barFrames
                val bin = (candFrame / HOP_FRAMES + 0.5).toInt()
                if (bin >= numBins) break
                if (hasBeatEnergyAt(candFrame)) {
                    firstDownbeatFrame = candFrame
                    break
                }
                barIdx++
            }
        }

        // Step 4: Refine to exact onset peak sample within +/- 12ms (~530 frames)
        val center = firstDownbeatFrame.toInt().coerceIn(0, max(0, totalFrames - 1))
        val searchRadius = min(530, totalFrames / 8)
        val startSearch = max(0, center - searchRadius)
        val endSearch = min(totalFrames - 1, center + searchRadius)
        var peakSample = center
        var peakAmp = 0f
        var s = startSearch
        while (s <= endSearch) {
            val a = (abs(stereoPcm[s * 2].toFloat()) + abs(stereoPcm[s * 2 + 1].toFloat())) * 0.5f
            if (a > peakAmp) {
                peakAmp = a
                peakSample = s
            }
            s += 4
        }

        // If the first strong beat is at the immediate start of the track (within 10ms of sample 0), lock to 0L
        return if (center <= 441 && peakSample <= 660) {
            0L
        } else {
            // Snap back slightly from peak to transient start (~3ms prior) for crisp cue/beat lock
            max(0L, (peakSample - 132).toLong())
        }
    }
}
