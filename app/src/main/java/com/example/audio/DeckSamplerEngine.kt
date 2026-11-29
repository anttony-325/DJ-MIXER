package com.example.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Real-time polyphonic 12-pad DJ Sampler DSP engine (44.1 kHz Mono/Stereo Float).
 * Each pad generates a distinct studio DJ one-shot sample and mixes cleanly
 * through the assigned deck channel (respecting deck volume, VU meter, and crossfader).
 */
class DeckSamplerEngine {

    private class Voice {
        var active = false
        var padIndex = -1
        var position = 0
        var gain = 0.85f
        var isLooping = false
    }

    private val lock = Any()
    private val voices = Array(MAX_VOICES) { Voice() }

    @Volatile
    private var activeMaskBits: Int = 0

    fun triggerPad(padIndex: Int, latchLoop: Boolean = false, velocity: Float = 0.92f) {
        if (padIndex !in 0 until PAD_COUNT) return
        ensureSamplesInitialized()
        synchronized(lock) {
            if (latchLoop) {
                val existing = voices.firstOrNull { it.active && it.padIndex == padIndex }
                if (existing != null) {
                    existing.active = false
                    existing.isLooping = false
                    existing.padIndex = -1
                    existing.position = 0
                    recomputeMaskLocked()
                    return
                }
            }
            var slot = voices.firstOrNull { !it.active }
            if (slot == null) {
                slot = voices.firstOrNull { it.padIndex == padIndex }
            }
            if (slot == null) {
                slot = voices.firstOrNull { !it.isLooping } ?: voices.maxByOrNull { it.position } ?: voices[0]
            }
            slot.active = true
            slot.padIndex = padIndex
            slot.position = 0
            slot.gain = velocity.coerceIn(0.2f, 1.2f)
            slot.isLooping = latchLoop
            recomputeMaskLocked()
        }
    }

    fun activePadMask(): Int = activeMaskBits

    fun reset() {
        synchronized(lock) {
            for (v in voices) {
                v.active = false
                v.padIndex = -1
                v.position = 0
                v.isLooping = false
            }
            activeMaskBits = 0
        }
    }

    /**
     * Mixes any currently playing sampler voices additively into [outLeft] and [outRight].
     * Returns true if at least one voice contributed audio to this block.
     */
    fun renderInto(outLeft: FloatArray, outRight: FloatArray, frames: Int): Boolean {
        if (activeMaskBits == 0) return false
        var renderedAny = false
        synchronized(lock) {
            for (v in voices) {
                if (!v.active) continue
                val sample = sharedSamples.getOrNull(v.padIndex)
                if (sample == null || sample.isEmpty()) {
                    v.active = false
                    v.isLooping = false
                    continue
                }
                if (!v.isLooping && v.position >= sample.size) {
                    v.active = false
                    continue
                }
                renderedAny = true
                val g = v.gain
                var pos = v.position
                if (v.isLooping) {
                    var written = 0
                    while (written < frames) {
                        if (pos >= sample.size) {
                            pos = 0
                        }
                        val remainingInSample = sample.size - pos
                        val remainingInBlock = frames - written
                        val count = if (remainingInSample < remainingInBlock) remainingInSample else remainingInBlock
                        for (i in 0 until count) {
                            val s = sample[pos + i] * g
                            outLeft[written + i] += s
                            outRight[written + i] += s
                        }
                        pos += count
                        written += count
                    }
                    if (pos >= sample.size) pos = 0
                    v.position = pos
                } else {
                    val remaining = sample.size - pos
                    val count = if (remaining < frames) remaining else frames
                    for (i in 0 until count) {
                        val s = sample[pos + i] * g
                        outLeft[i] += s
                        outRight[i] += s
                    }
                    pos += count
                    if (pos >= sample.size) {
                        v.active = false
                    } else {
                        v.position = pos
                    }
                }
            }
            recomputeMaskLocked()
        }
        return renderedAny
    }

    private fun recomputeMaskLocked() {
        var mask = 0
        for (v in voices) {
            if (v.active && v.padIndex in 0 until PAD_COUNT) {
                mask = mask or (1 shl v.padIndex)
            }
        }
        activeMaskBits = mask
    }

    companion object {
        const val PAD_COUNT = 12
        private const val MAX_VOICES = 12
        private const val SR = DjAudioEngine.SAMPLE_RATE

        @Volatile
        private var samplesReady = false
        private lateinit var sharedSamples: Array<FloatArray>

        fun ensureSamplesInitialized() {
            if (samplesReady) return
            synchronized(this) {
                if (samplesReady) return
                sharedSamples = Array(PAD_COUNT) { idx -> synthesizePadSample(idx) }
                samplesReady = true
            }
        }

        internal fun sampleBufferFor(padIndex: Int): FloatArray {
            ensureSamplesInitialized()
            return sharedSamples[padIndex.coerceIn(0, PAD_COUNT - 1)]
        }

        private fun synthesizePadSample(index: Int): FloatArray {
            return when (index) {
                0 -> synthKick()
                1 -> synthSnare()
                2 -> synthHiHat()
                3 -> synthClap()
                4 -> synthAirHorn()
                5 -> synthSiren()
                6 -> synthBassDrop()
                7 -> synthLaser()
                8 -> synthRimshot()
                9 -> synth808Sub()
                10 -> synthVinylScratch()
                else -> synthCrash()
            }
        }

        private fun nextNoise(seedState: LongArray): Float {
            seedState[0] = (seedState[0] * 6364136223846793005L + 1442695040888963407L)
            val bits = ((seedState[0] ushr 33).toInt() and 0xFFFF)
            return (bits / 32768f) - 1f
        }

        private fun synthKick(): FloatArray {
            val len = (SR * 0.34f).toInt()
            val out = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val freq = 48.0 + 135.0 * exp(-t * 28.0)
                phase += 2.0 * PI * freq / SR
                val env = exp(-t * 9.5)
                val click = sin(t * 2.0 * PI * 900.0) * exp(-t * 90.0) * 0.25
                val raw = (sin(phase) * env + click) * 1.25
                out[i] = tanh(raw).toFloat() * 0.85f
            }
            return out
        }

        private fun synthSnare(): FloatArray {
            val len = (SR * 0.24f).toInt()
            val out = FloatArray(len)
            val seed = longArrayOf(0x123456789AL)
            var phase = 0.0
            var lp = 0f
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val toneFreq = 185.0 + 90.0 * exp(-t * 35.0)
                phase += 2.0 * PI * toneFreq / SR
                val tone = sin(phase) * exp(-t * 18.0) * 0.55
                val n = nextNoise(seed)
                lp = lp * 0.35f + n * 0.65f
                val hpNoise = n - lp * 0.5f
                val noiseEnv = exp(-t * 14.0).toFloat()
                out[i] = tanh((tone + hpNoise * noiseEnv * 0.85) * 1.1).toFloat() * 0.8f
            }
            return out
        }

        private fun synthHiHat(): FloatArray {
            val len = (SR * 0.14f).toInt()
            val out = FloatArray(len)
            val seed = longArrayOf(0xCAFEBABE11L)
            var prev = 0f
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val n = nextNoise(seed)
                val hp = n - prev * 0.82f
                prev = n
                val metallic = (sin(t * 2.0 * PI * 3200.0) + sin(t * 2.0 * PI * 4750.0) + sin(t * 2.0 * PI * 6400.0)) * 0.18
                val env = exp(-t * 28.0)
                out[i] = ((hp * 0.72 + metallic) * env).toFloat().coerceIn(-0.9f, 0.9f)
            }
            return out
        }

        private fun synthClap(): FloatArray {
            val len = (SR * 0.28f).toInt()
            val out = FloatArray(len)
            val seed = longArrayOf(0x9E3779B97FL)
            var bp = 0f
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val burst = when {
                    t < 0.011 -> 1.0
                    t in 0.014..0.025 -> 0.95
                    t in 0.028..0.039 -> 0.9
                    else -> exp(-(t - 0.039).coerceAtLeast(0.0) * 16.0)
                }
                val n = nextNoise(seed)
                bp = bp * 0.45f + n * 0.55f
                val hp = n - bp * 0.35f
                out[i] = tanh(hp * burst * 1.1).toFloat() * 0.78f
            }
            return out
        }

        private fun synthAirHorn(): FloatArray {
            val len = (SR * 0.55f).toInt()
            val out = FloatArray(len)
            val freqs = doubleArrayOf(392.0, 493.88, 587.33, 783.99)
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val attack = (t / 0.018).coerceIn(0.0, 1.0)
                val release = if (t > 0.40) ((0.55 - t) / 0.15).coerceIn(0.0, 1.0) else 1.0
                val vibrato = 1.0 + 0.006 * sin(t * 2.0 * PI * 7.0)
                var sum = 0.0
                for (f in freqs) {
                    val p = t * f * vibrato
                    val saw = 2.0 * (p - kotlin.math.floor(p + 0.5))
                    sum += saw * 0.25
                }
                out[i] = tanh(sum * 1.4).toFloat() * (attack * release).toFloat() * 0.65f
            }
            return out
        }

        private fun synthSiren(): FloatArray {
            val len = (SR * 0.65f).toInt()
            val out = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val freq = 720.0 + 440.0 * sin(t * 2.0 * PI * 4.2)
                phase += 2.0 * PI * freq / SR
                val env = (t / 0.02).coerceIn(0.0, 1.0) * exp(-t * 2.1)
                val wave = tanh(sin(phase) * 1.8)
                out[i] = (wave * env).toFloat() * 0.65f
            }
            return out
        }

        private fun synthBassDrop(): FloatArray {
            val len = (SR * 0.80f).toInt()
            val out = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val freq = 34.0 + 140.0 * exp(-t * 3.8)
                phase += 2.0 * PI * freq / SR
                val env = (t / 0.008).coerceIn(0.0, 1.0) * exp(-t * 2.5)
                out[i] = tanh(sin(phase) * 1.4 * env).toFloat() * 0.85f
            }
            return out
        }

        private fun synthLaser(): FloatArray {
            val len = (SR * 0.25f).toInt()
            val out = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val freq = 140.0 + 1900.0 * exp(-t * 16.0)
                phase += 2.0 * PI * freq / SR
                val env = exp(-t * 7.5)
                out[i] = tanh(sin(phase) * 1.5 * env).toFloat() * 0.72f
            }
            return out
        }

        private fun synthRimshot(): FloatArray {
            val len = (SR * 0.14f).toInt()
            val out = FloatArray(len)
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val s = sin(t * 2.0 * PI * 480.0) * 0.55 +
                    sin(t * 2.0 * PI * 1650.0) * 0.45
                val env = exp(-t * 34.0)
                out[i] = tanh(s * 1.6 * env).toFloat() * 0.82f
            }
            return out
        }

        private fun synth808Sub(): FloatArray {
            val len = (SR * 0.55f).toInt()
            val out = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val freq = 43.65 + 48.0 * exp(-t * 22.0)
                phase += 2.0 * PI * freq / SR
                val env = (t / 0.005).coerceIn(0.0, 1.0) * exp(-t * 4.2)
                out[i] = tanh(sin(phase) * 1.35 * env).toFloat() * 0.86f
            }
            return out
        }

        private fun synthVinylScratch(): FloatArray {
            val len = (SR * 0.28f).toInt()
            val out = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val sweep = sin(t * 2.0 * PI * 6.5)
                val freq = 320.0 + 520.0 * absSweep(sweep)
                phase += 2.0 * PI * freq / SR
                val env = (t / 0.01).coerceIn(0.0, 1.0) * exp(-t * 7.0)
                val chirp = sin(phase) + 0.45 * sin(phase * 2.0) + 0.25 * sin(phase * 3.0)
                out[i] = tanh(chirp * env * 0.9).toFloat() * 0.72f
            }
            return out
        }

        private fun absSweep(x: Double): Double = if (x < 0.0) -x else x

        private fun synthCrash(): FloatArray {
            val len = (SR * 0.70f).toInt()
            val out = FloatArray(len)
            val seed = longArrayOf(0x55AA55AA77L)
            var prev = 0f
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val n = nextNoise(seed)
                val hp = n - prev * 0.78f
                prev = n
                val shimmer = (sin(t * 2.0 * PI * 2760.0) + sin(t * 2.0 * PI * 4120.0) + sin(t * 2.0 * PI * 5890.0)) * 0.14
                val env = (t / 0.008).coerceIn(0.0, 1.0) * exp(-t * 3.8)
                out[i] = ((hp * 0.62 + shimmer) * env).toFloat().coerceIn(-0.85f, 0.85f)
            }
            return out
        }
    }
}
