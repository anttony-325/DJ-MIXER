package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Real-time stereo Overlap-Add (OLA) time-domain granular pitch shifter.
 * Shifts audio pitch by [pitchFactor] (e.g., 0.5 = -12st, 1.0 = original, 2.0 = +12st)
 * without altering tempo. Zero heap allocations during audio processing.
 */
class StereoPitchShifter(
    private val windowSize: Int = 1024
) {
    private val bufferMask = 4095 // 4096-sample ring buffer
    private val bufferSize = 4096

    private val ringL = FloatArray(bufferSize)
    private val ringR = FloatArray(bufferSize)
    private val hannWindow = FloatArray(windowSize)

    private var writePos = 0
    private var phase = 0.0

    init {
        for (i in 0 until windowSize) {
            val s = sin(PI * i / windowSize)
            hannWindow[i] = (s * s).toFloat()
        }
    }

    fun reset() {
        ringL.fill(0f)
        ringR.fill(0f)
        writePos = 0
        phase = 0.0
    }

    fun processStereoBuffer(left: FloatArray, right: FloatArray, frames: Int, pitchFactor: Float) {
        val clampedPitch = pitchFactor.coerceIn(0.45f, 2.2f)
        if (abs(clampedPitch - 1.0f) < 0.005f) {
            // Still feed ring buffer to stay warm if pitch is toggled dynamically
            for (i in 0 until frames) {
                ringL[writePos] = left[i]
                ringR[writePos] = right[i]
                writePos = (writePos + 1) and bufferMask
            }
            return
        }

        val phaseDelta = (1.0 - clampedPitch.toDouble()) / windowSize.toDouble()

        for (i in 0 until frames) {
            val inL = left[i]
            val inR = right[i]
            ringL[writePos] = inL
            ringR[writePos] = inR

            // Wrap phase in [0.0, 1.0)
            var p1 = phase
            while (p1 < 0.0) p1 += 1.0
            while (p1 >= 1.0) p1 -= 1.0

            var p2 = p1 + 0.5
            if (p2 >= 1.0) p2 -= 1.0

            val delay1 = p1 * windowSize
            val delay2 = p2 * windowSize

            val idx1 = (p1 * windowSize).toInt().coerceIn(0, windowSize - 1)
            val idx2 = (p2 * windowSize).toInt().coerceIn(0, windowSize - 1)
            val w1 = hannWindow[idx1]
            val w2 = hannWindow[idx2]

            val rPos1 = writePos - delay1
            val rPos2 = writePos - delay2

            val outL = readInterpolated(ringL, rPos1) * w1 + readInterpolated(ringL, rPos2) * w2
            val outR = readInterpolated(ringR, rPos1) * w1 + readInterpolated(ringR, rPos2) * w2

            left[i] = outL
            right[i] = outR

            writePos = (writePos + 1) and bufferMask
            phase += phaseDelta
            while (phase < 0.0) phase += 1.0
            while (phase >= 1.0) phase -= 1.0
        }
    }

    private fun readInterpolated(buf: FloatArray, pos: Double): Float {
        var wrapped = pos % bufferSize
        if (wrapped < 0.0) wrapped += bufferSize
        val i0 = wrapped.toInt() and bufferMask
        val i1 = (i0 + 1) and bufferMask
        val frac = (wrapped - wrapped.toInt()).toFloat()
        return buf[i0] + (buf[i1] - buf[i0]) * frac
    }
}
