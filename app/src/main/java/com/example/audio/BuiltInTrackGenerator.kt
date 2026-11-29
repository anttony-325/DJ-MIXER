package com.example.audio

import com.example.model.BeatStyle
import com.example.model.BuiltInTrackPreset
import com.example.model.TrackMetadata
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

data class DecodedAudioData(
    val metadata: TrackMetadata,
    val stereoPcm: ShortArray
)

object BuiltInTrackGenerator {
    const val SAMPLE_RATE = 44100

    val presets = listOf(
        BuiltInTrackPreset(
            id = "builtin_house",
            title = "Neon Pulse",
            artist = "Studio Crate • House",
            bpm = 124f,
            style = BeatStyle.HOUSE_GROOVE
        ),
        BuiltInTrackPreset(
            id = "builtin_tech",
            title = "Cyber Bassline",
            artist = "Studio Crate • Tech House",
            bpm = 128f,
            style = BeatStyle.TECH_BASS
        ),
        BuiltInTrackPreset(
            id = "builtin_break",
            title = "Midnight Break",
            artist = "Studio Crate • Breakbeat",
            bpm = 96f,
            style = BeatStyle.BREAKBEAT
        ),
        BuiltInTrackPreset(
            id = "builtin_acid",
            title = "Acid Horizon",
            artist = "Studio Crate • Acid Techno",
            bpm = 132f,
            style = BeatStyle.ACID_TECHNO
        )
    )

    fun generate(preset: BuiltInTrackPreset): DecodedAudioData {
        val beatsPerBar = 4
        val bars = 8
        val totalBeats = beatsPerBar * bars
        val secondsPerBeat = 60.0 / preset.bpm.toDouble()
        val totalSeconds = totalBeats * secondsPerBeat
        val totalFrames = (totalSeconds * SAMPLE_RATE).toInt()
        val pcm = ShortArray(totalFrames * 2)

        val framesPerBeat = secondsPerBeat * SAMPLE_RATE
        val framesPerStep = framesPerBeat / 4.0 // 16th note steps

        // Bass note frequencies (Hz) per 16th step in a 16-step bar
        val bassPatternHz = when (preset.style) {
            BeatStyle.HOUSE_GROOVE -> doubleArrayOf(
                55.0, 0.0, 55.0, 0.0, 65.41, 0.0, 73.42, 0.0,
                55.0, 0.0, 82.41, 0.0, 73.42, 65.41, 55.0, 0.0
            )
            BeatStyle.TECH_BASS -> doubleArrayOf(
                49.0, 49.0, 0.0, 49.0, 0.0, 58.27, 49.0, 0.0,
                65.41, 0.0, 49.0, 49.0, 73.42, 0.0, 58.27, 0.0
            )
            BeatStyle.BREAKBEAT -> doubleArrayOf(
                43.65, 0.0, 0.0, 43.65, 0.0, 0.0, 51.91, 0.0,
                43.65, 0.0, 58.27, 0.0, 65.41, 0.0, 51.91, 0.0
            )
            BeatStyle.ACID_TECHNO -> doubleArrayOf(
                61.74, 61.74, 123.47, 61.74, 92.50, 61.74, 123.47, 82.41,
                61.74, 61.74, 123.47, 73.42, 110.0, 92.50, 82.41, 123.47
            )
        }

        // Chord stabs (root frequencies)
        val chordRoots = when (preset.style) {
            BeatStyle.HOUSE_GROOVE -> doubleArrayOf(220.0, 261.63, 293.66, 246.94)
            BeatStyle.TECH_BASS -> doubleArrayOf(196.0, 233.08, 196.0, 261.63)
            BeatStyle.BREAKBEAT -> doubleArrayOf(174.61, 207.65, 233.08, 261.63)
            BeatStyle.ACID_TECHNO -> doubleArrayOf(246.94, 246.94, 293.66, 220.0)
        }

        var noiseSeed = 133742

        for (frame in 0 until totalFrames) {
            val t = frame.toDouble() / SAMPLE_RATE
            val stepFloat = frame / framesPerStep
            val totalStep = stepFloat.toInt()
            val stepInBar = totalStep % 16
            val barIdx = (totalStep / 16) % bars
            val stepFrac = stepFloat - totalStep
            val stepSec = stepFrac * (framesPerStep / SAMPLE_RATE)

            val beatFloat = frame / framesPerBeat
            val beatIdx = beatFloat.toInt()
            val beatSec = (beatFloat - beatIdx) * secondsPerBeat

            // Pseudo-random white noise [-1, 1]
            noiseSeed = noiseSeed * 1664525 + 1013904223
            val noise = ((noiseSeed ushr 16) and 0xFFFF) / 32768.0 - 1.0

            // 1. Kick drum (stronger downbeat transient on beat 1 of each bar)
            val isBarDownbeat = stepInBar == 0
            val kickHit = when (preset.style) {
                BeatStyle.BREAKBEAT -> stepInBar == 0 || stepInBar == 6 || stepInBar == 10
                else -> stepInBar % 4 == 0
            }
            var kick = 0.0
            if (kickHit || (preset.style != BeatStyle.BREAKBEAT && beatSec < 0.28)) {
                val kt = if (preset.style == BeatStyle.BREAKBEAT) stepSec else beatSec
                if (kt < 0.28) {
                    val pitchEnv = 48.0 + (if (isBarDownbeat) 150.0 else 125.0) * exp(-kt * 32.0)
                    val ampEnv = exp(-kt * (if (isBarDownbeat) 9.5 else 12.0))
                    val kickGain = if (isBarDownbeat) 1.0 else 0.72
                    kick = sin(2.0 * PI * pitchEnv * kt) * ampEnv * kickGain
                }
            }

            // 2. Snare / Clap
            val snareHit = when (preset.style) {
                BeatStyle.BREAKBEAT -> stepInBar == 4 || stepInBar == 12 || (barIdx % 2 == 1 && stepInBar == 14)
                else -> stepInBar == 4 || stepInBar == 12
            }
            var snare = 0.0
            if (snareHit && stepSec < 0.16) {
                val env = exp(-stepSec * 24.0)
                val tone = sin(2.0 * PI * 185.0 * stepSec) * exp(-stepSec * 35.0)
                snare = (noise * 0.65 + tone * 0.5) * env * 0.46
            }

            // 3. Hi-Hats (offbeat open + 16th closed + subtle downbeat crash shimmer)
            var hat = 0.0
            val hatHit = when (preset.style) {
                BeatStyle.HOUSE_GROOVE, BeatStyle.TECH_BASS -> stepInBar % 2 == 0 || stepInBar % 4 == 2
                BeatStyle.BREAKBEAT -> true
                BeatStyle.ACID_TECHNO -> stepInBar % 2 == 1 || stepInBar % 4 == 2 || isBarDownbeat
            }
            if (hatHit) {
                val isOffBeat = stepInBar % 4 == 2
                val decay = if (isBarDownbeat) 18.0 else if (isOffBeat) 22.0 else 65.0
                val amp = if (isBarDownbeat) 0.26 else if (isOffBeat) 0.20 else 0.11
                val metallic = sin(2.0 * PI * 6400.0 * t) * 0.35 + noise * 0.65
                hat = metallic * exp(-stepSec * decay) * amp
            }

            // 4. Bass / Acid Synth
            var bass = 0.0
            val freq = bassPatternHz[stepInBar]
            if (freq > 0.0) {
                val bassEnv = exp(-stepSec * if (preset.style == BeatStyle.ACID_TECHNO) 9.0 else 6.5)
                val phase = (t * freq) % 1.0
                val saw = 2.0 * phase - 1.0
                val sub = sin(2.0 * PI * freq * t)
                val sq = if (phase < 0.5) 1.0 else -1.0
                bass = when (preset.style) {
                    BeatStyle.ACID_TECHNO -> {
                        val resFreq = freq * (3.0 + 4.5 * exp(-stepSec * 14.0))
                        (saw * 0.55 + sin(2.0 * PI * resFreq * t) * 0.45) * bassEnv * 0.35
                    }
                    else -> (sub * 0.65 + sq * 0.25 + saw * 0.1) * bassEnv * 0.40
                }
            }

            // 5. Stereo Synth Pad / Chord Stabs
            var synthL = 0.0
            var synthR = 0.0
            val chordHit = stepInBar == 0 || stepInBar == 7 || (barIdx % 2 == 1 && stepInBar == 11)
            if (chordHit) {
                val root = chordRoots[barIdx % chordRoots.size]
                val chordEnv = exp(-stepSec * 5.0)
                val c1 = sin(2.0 * PI * root * t)
                val c2 = sin(2.0 * PI * (root * 1.1892) * t) // minor 3rd
                val c3 = sin(2.0 * PI * (root * 1.4983) * t) // 5th
                val c4 = sin(2.0 * PI * (root * 1.7818) * t) // minor 7th
                val stabScale = if (isBarDownbeat) 0.25 else 0.18
                synthL = (c1 * 0.4 + c2 * 0.3 + c3 * 0.2 + c4 * 0.2) * chordEnv * stabScale
                synthR = (c1 * 0.4 + c2 * 0.2 + c3 * 0.3 + c4 * 0.2) * chordEnv * stabScale
            }

            // Stereo width on hats & synth
            val panMod = sin(2.0 * PI * 0.5 * t) * 0.25
            val mixL = tanh((kick + snare * 0.95 + hat * (1.0 - panMod) + bass + synthL) * 0.92)
            val mixR = tanh((kick + snare * 1.05 + hat * (1.0 + panMod) + bass + synthR) * 0.92)

            pcm[frame * 2] = (mixL * 31000.0).toInt().coerceIn(-32767, 32767).toShort()
            pcm[frame * 2 + 1] = (mixR * 31000.0).toInt().coerceIn(-32767, 32767).toShort()
        }

        val waveform = WaveformAnalyzer.computeWaveform(pcm, 160)
        val detailedWaveform = WaveformAnalyzer.computeWaveform(pcm, 1280)
        val durationMs = (totalFrames * 1000L) / SAMPLE_RATE

        return DecodedAudioData(
            metadata = TrackMetadata(
                id = preset.id,
                title = preset.title,
                artist = preset.artist,
                durationMs = durationMs,
                baseBpm = preset.bpm,
                waveform = waveform,
                detailedWaveform = detailedWaveform,
                firstBeatOffsetMs = 0L,
                isBuiltIn = true
            ),
            stereoPcm = pcm
        )
    }
}

object WaveformAnalyzer {
    fun computeWaveform(stereoPcm: ShortArray, bins: Int = 160): FloatArray {
        val out = FloatArray(bins)
        val totalFrames = stereoPcm.size / 2
        if (totalFrames <= 0 || bins <= 0) return out
        val framesPerBin = max(1, totalFrames / bins)

        var globalMax = 1e-5f
        for (b in 0 until bins) {
            val start = b * framesPerBin
            val end = min(totalFrames, start + framesPerBin)
            var peak = 0f
            val step = max(1, (end - start) / 48)
            var i = start
            while (i < end) {
                val l = abs(stereoPcm[i * 2].toFloat())
                val r = abs(stereoPcm[i * 2 + 1].toFloat())
                val m = max(l, r) / 32768f
                if (m > peak) peak = m
                i += step
            }
            out[b] = peak
            if (peak > globalMax) globalMax = peak
        }

        if (globalMax > 0.01f) {
            for (b in 0 until bins) {
                out[b] = (out[b] / globalMax).coerceIn(0.06f, 1f)
            }
        }
        return out
    }
}
