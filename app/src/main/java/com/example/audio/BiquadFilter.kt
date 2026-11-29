package com.example.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stereo IIR Biquad filter supporting Low-Shelf, Peaking, and High-Shelf EQ bands.
 * Thread-safe coefficient updates via volatile swaps; zero heap allocations on audio thread.
 */
class StereoBiquadBand(
    private val type: BandType,
    private val frequencyHz: Double,
    private val q: Double = 0.707,
    private val sampleRate: Double = 44100.0
) {
    enum class BandType {
        LOW_SHELF,
        PEAKING,
        HIGH_SHELF
    }

    @Volatile private var b0 = 1.0f
    @Volatile private var b1 = 0.0f
    @Volatile private var b2 = 0.0f
    @Volatile private var a1 = 0.0f
    @Volatile private var a2 = 0.0f

    // Filter state (Left & Right)
    private var x1L = 0.0f
    private var x2L = 0.0f
    private var y1L = 0.0f
    private var y2L = 0.0f

    private var x1R = 0.0f
    private var x2R = 0.0f
    private var y1R = 0.0f
    private var y2R = 0.0f

    init {
        setGainDb(0.0f)
    }

    fun resetState() {
        x1L = 0f; x2L = 0f; y1L = 0f; y2L = 0f
        x1R = 0f; x2R = 0f; y1R = 0f; y2R = 0f
    }

    fun setGainDb(gainDb: Float) {
        val clampedDb = gainDb.coerceIn(-30.0f, 12.0f).toDouble()
        val a = 10.0.pow(clampedDb / 40.0)
        val w0 = 2.0 * PI * frequencyHz / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)

        val nb0: Double
        val nb1: Double
        val nb2: Double
        val na0: Double
        val na1: Double
        val na2: Double

        when (type) {
            BandType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                nb0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                nb1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                nb2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                na0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                na1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                na2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            BandType.PEAKING -> {
                nb0 = 1.0 + alpha * a
                nb1 = -2.0 * cosW0
                nb2 = 1.0 - alpha * a
                na0 = 1.0 + alpha / a
                na1 = -2.0 * cosW0
                na2 = 1.0 - alpha / a
            }
            BandType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                nb0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                nb1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                nb2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                na0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                na1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                na2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
        }

        b0 = (nb0 / na0).toFloat()
        b1 = (nb1 / na0).toFloat()
        b2 = (nb2 / na0).toFloat()
        a1 = (na1 / na0).toFloat()
        a2 = (na2 / na0).toFloat()
    }

    fun processLeft(x: Float): Float {
        val y = b0 * x + b1 * x1L + b2 * x2L - a1 * y1L - a2 * y2L
        x2L = x1L
        x1L = x
        y2L = y1L
        y1L = y
        return y
    }

    fun processRight(x: Float): Float {
        val y = b0 * x + b1 * x1R + b2 * x2R - a1 * y1R - a2 * y2R
        x2R = x1R
        x1R = x
        y2R = y1R
        y1R = y
        return y
    }
}

/**
 * Single-pole stereo biquad helper supporting Low-Pass, High-Pass, and All-Pass responses
 * for phase-coherent 4th-order Linkwitz-Riley (LR4) 3-band DJ isolator crossovers.
 */
private class StereoCrossoverFilter(
    mode: Mode,
    frequencyHz: Double,
    sampleRate: Double = 44100.0
) {
    enum class Mode { LOW_PASS, HIGH_PASS, ALL_PASS }

    private val b0: Float
    private val b1: Float
    private val b2: Float
    private val a1: Float
    private val a2: Float

    private var x1L = 0f
    private var x2L = 0f
    private var y1L = 0f
    private var y2L = 0f

    private var x1R = 0f
    private var x2R = 0f
    private var y1R = 0f
    private var y2R = 0f

    init {
        val w0 = 2.0 * PI * frequencyHz / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        // Butterworth Q = 1 / sqrt(2) -> 2*Q = sqrt(2)
        val alpha = sinW0 / sqrt(2.0)
        val a0 = 1.0 + alpha

        val nb0: Double
        val nb1: Double
        val nb2: Double
        when (mode) {
            Mode.LOW_PASS -> {
                nb0 = (1.0 - cosW0) * 0.5
                nb1 = 1.0 - cosW0
                nb2 = (1.0 - cosW0) * 0.5
            }
            Mode.HIGH_PASS -> {
                nb0 = (1.0 + cosW0) * 0.5
                nb1 = -(1.0 + cosW0)
                nb2 = (1.0 + cosW0) * 0.5
            }
            Mode.ALL_PASS -> {
                nb0 = 1.0 - alpha
                nb1 = -2.0 * cosW0
                nb2 = 1.0 + alpha
            }
        }

        b0 = (nb0 / a0).toFloat()
        b1 = (nb1 / a0).toFloat()
        b2 = (nb2 / a0).toFloat()
        a1 = ((-2.0 * cosW0) / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }

    fun reset() {
        x1L = 0f; x2L = 0f; y1L = 0f; y2L = 0f
        x1R = 0f; x2R = 0f; y1R = 0f; y2R = 0f
    }

    fun processLeft(x: Float): Float {
        val y = b0 * x + b1 * x1L + b2 * x2L - a1 * y1L - a2 * y2L
        x2L = x1L
        x1L = x
        y2L = y1L
        y1L = y
        return y
    }

    fun processRight(x: Float): Float {
        val y = b0 * x + b1 * x1R + b2 * x2R - a1 * y1R - a2 * y2R
        x2R = x1R
        x1R = x
        y2R = y1R
        y1R = y
        return y
    }
}

/**
 * Phase-coherent 24 dB/oct Linkwitz-Riley (LR4) 3-band DJ Isolator EQ.
 * - Center (0 dB): exact 1.0 all-pass flat unity sum across Low, Mid, and High
 * - Right (> 0 dB): smooth boost up to +12 dB
 * - Left (< 0 dB): smooth cut down to -24 dB
 * - Mute/Kill button: click-free instant silence (gain -> 0.0f) for that exact frequency band
 */
class ThreeBandEq(sampleRate: Double = 44100.0) {
    // Low / (Mid+High) crossover at 280 Hz
    private val lp1a = StereoCrossoverFilter(StereoCrossoverFilter.Mode.LOW_PASS, 280.0, sampleRate)
    private val lp1b = StereoCrossoverFilter(StereoCrossoverFilter.Mode.LOW_PASS, 280.0, sampleRate)
    private val hp1a = StereoCrossoverFilter(StereoCrossoverFilter.Mode.HIGH_PASS, 280.0, sampleRate)
    private val hp1b = StereoCrossoverFilter(StereoCrossoverFilter.Mode.HIGH_PASS, 280.0, sampleRate)

    // Mid / High crossover at 3000 Hz + phase-matching all-pass on Low path
    private val ap2Low = StereoCrossoverFilter(StereoCrossoverFilter.Mode.ALL_PASS, 3000.0, sampleRate)
    private val lp2a = StereoCrossoverFilter(StereoCrossoverFilter.Mode.LOW_PASS, 3000.0, sampleRate)
    private val lp2b = StereoCrossoverFilter(StereoCrossoverFilter.Mode.LOW_PASS, 3000.0, sampleRate)
    private val hp2a = StereoCrossoverFilter(StereoCrossoverFilter.Mode.HIGH_PASS, 3000.0, sampleRate)
    private val hp2b = StereoCrossoverFilter(StereoCrossoverFilter.Mode.HIGH_PASS, 3000.0, sampleRate)

    @Volatile private var targetLowGain = 1.0f
    @Volatile private var targetMidGain = 1.0f
    @Volatile private var targetHighGain = 1.0f

    private var curLowGain = 1.0f
    private var curMidGain = 1.0f
    private var curHighGain = 1.0f

    private val gainSmoothCoeff = (1.0 - kotlin.math.exp(-1.0 / (sampleRate * 0.003))).toFloat()

    fun update(highDb: Float, midDb: Float, lowDb: Float, highKill: Boolean, midKill: Boolean, lowKill: Boolean) {
        targetHighGain = if (highKill) 0.0f else dbToLinearGain(highDb)
        targetMidGain = if (midKill) 0.0f else dbToLinearGain(midDb)
        targetLowGain = if (lowKill) 0.0f else dbToLinearGain(lowDb)
    }

    private fun dbToLinearGain(db: Float): Float {
        val clamped = db.coerceIn(-24.0f, 12.0f).toDouble()
        return 10.0.pow(clamped / 20.0).toFloat()
    }

    fun reset() {
        lp1a.reset(); lp1b.reset()
        hp1a.reset(); hp1b.reset()
        ap2Low.reset()
        lp2a.reset(); lp2b.reset()
        hp2a.reset(); hp2b.reset()
        curLowGain = targetLowGain
        curMidGain = targetMidGain
        curHighGain = targetHighGain
    }

    fun processStereoBuffer(left: FloatArray, right: FloatArray, frames: Int) {
        val tLow = targetLowGain
        val tMid = targetMidGain
        val tHigh = targetHighGain
        val coeff = gainSmoothCoeff

        for (i in 0 until frames) {
            curLowGain += (tLow - curLowGain) * coeff
            curMidGain += (tMid - curMidGain) * coeff
            curHighGain += (tHigh - curHighGain) * coeff

            val xL = left[i]
            val lowL = ap2Low.processLeft(lp1b.processLeft(lp1a.processLeft(xL)))
            val restL = hp1b.processLeft(hp1a.processLeft(xL))
            val midL = lp2b.processLeft(lp2a.processLeft(restL))
            val highL = hp2b.processLeft(hp2a.processLeft(restL))

            val xR = right[i]
            val lowR = ap2Low.processRight(lp1b.processRight(lp1a.processRight(xR)))
            val restR = hp1b.processRight(hp1a.processRight(xR))
            val midR = lp2b.processRight(lp2a.processRight(restR))
            val highR = hp2b.processRight(hp2a.processRight(restR))

            left[i] = lowL * curLowGain + midL * curMidGain + highL * curHighGain
            right[i] = lowR * curLowGain + midR * curMidGain + highR * curHighGain
        }
    }
}
