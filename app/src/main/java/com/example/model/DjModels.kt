package com.example.model

enum class DeckId {
    A, B
}

enum class DeckPanelMode {
    PLATTER,
    CUE,
    LOOP
}

data class HotCueUiState(
    val index: Int,
    val positionMs: Long? = null
) {
    val isActive: Boolean get() = positionMs != null
}

enum class StemIsolationMode {
    FULL,
    ACAPELLA,
    INSTRUMENTAL,
    AI_STEMS
}

enum class AiStemType {
    VOCALS,
    DRUMS,
    BASS,
    MELODY
}

data class AiStemMask(
    val vocalsEnabled: Boolean = true,
    val drumsEnabled: Boolean = true,
    val bassEnabled: Boolean = true,
    val melodyEnabled: Boolean = true
)

enum class CrossfaderCurve {
    SMOOTH,
    SHARP
}

enum class BeatStyle {
    HOUSE_GROOVE,
    TECH_BASS,
    BREAKBEAT,
    ACID_TECHNO
}

data class BuiltInTrackPreset(
    val id: String,
    val title: String,
    val artist: String,
    val bpm: Float,
    val style: BeatStyle
)

enum class AudioSourceFormat {
    BUILT_IN,
    MP3,
    WAV,
    OTHER
}

data class TrackMetadata(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val baseBpm: Float,
    val waveform: FloatArray = FloatArray(160),
    val detailedWaveform: FloatArray = FloatArray(0),
    val firstBeatOffsetMs: Long = 0L,
    val anchorFrame: Long = 0L,
    val isBeatGridAnalyzed: Boolean = false,
    val isBuiltIn: Boolean = false,
    val sourceFormat: AudioSourceFormat = if (isBuiltIn) AudioSourceFormat.BUILT_IN else AudioSourceFormat.OTHER
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TrackMetadata) return false
        return id == other.id &&
            title == other.title &&
            durationMs == other.durationMs &&
            baseBpm == other.baseBpm &&
            firstBeatOffsetMs == other.firstBeatOffsetMs &&
            anchorFrame == other.anchorFrame &&
            isBeatGridAnalyzed == other.isBeatGridAnalyzed &&
            sourceFormat == other.sourceFormat
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + baseBpm.hashCode()
        result = 31 * result + firstBeatOffsetMs.hashCode()
        result = 31 * result + anchorFrame.hashCode()
        result = 31 * result + isBeatGridAnalyzed.hashCode()
        result = 31 * result + sourceFormat.hashCode()
        return result
    }
}

data class EqState(
    val highDb: Float = 0f,
    val midDb: Float = 0f,
    val lowDb: Float = 0f,
    val highKill: Boolean = false,
    val midKill: Boolean = false,
    val lowKill: Boolean = false,
    val highBypass: Boolean = false,
    val midBypass: Boolean = false,
    val lowBypass: Boolean = false
)

enum class FxTarget {
    BOTH,
    DECK_A,
    DECK_B
}

enum class SamplerTarget {
    BOTH,
    DECK_A,
    DECK_B
}

data class DeckFxState(
    val filter: Float = 0.5f,   // 0..1 (0.5 = flat bypass, <0.5 = LPF, >0.5 = HPF)
    val echo: Float = 0f,       // 0..1 wet feedback delay
    val reverb: Float = 0f,     // 0..1 stereo room reverb
    val flanger: Float = 0f,    // 0..1 LFO flanger depth
    val phaser: Float = 0f,     // 0..1 all-pass phaser sweep
    val crush: Float = 0f,      // 0..1 bitcrusher / decimation
    val drive: Float = 0f,      // 0..1 analog overdrive saturation
    val gate: Float = 0f        // 0..1 beat-synced rhythmic gate
) {
    fun valueAt(index: Int): Float = when (index) {
        0 -> filter
        1 -> echo
        2 -> reverb
        3 -> flanger
        4 -> phaser
        5 -> crush
        6 -> drive
        7 -> gate
        else -> 0f
    }

    fun withValueAt(index: Int, value: Float): DeckFxState {
        val v = value.coerceIn(0f, 1f)
        return when (index) {
            0 -> copy(filter = v)
            1 -> copy(echo = v)
            2 -> copy(reverb = v)
            3 -> copy(flanger = v)
            4 -> copy(phaser = v)
            5 -> copy(crush = v)
            6 -> copy(drive = v)
            7 -> copy(gate = v)
            else -> this
        }
    }

    fun isNeutralAt(index: Int): Boolean = when (index) {
        0 -> kotlin.math.abs(filter - 0.5f) < 0.015f
        else -> valueAt(index) < 0.01f
    }

    fun hasAnyActive(): Boolean = (0..7).any { !isNeutralAt(it) }

    companion object {
        const val KNOB_COUNT = 8
        fun defaultAt(index: Int): Float = if (index == 0) 0.5f else 0f
    }
}

data class DeckUiState(
    val deckId: DeckId,
    val track: TrackMetadata? = null,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isScratching: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val progress: Float = 0f,
    val tempoPercent: Float = 0f,       // -25f..+25f (%)
    val pitchSemitones: Float = 0f,     // -12f..+12f (semitones)
    val isTempoLocked: Boolean = false,
    val isPitchLocked: Boolean = false,
    val keyLock: Boolean = true,
    val isSyncActive: Boolean = false,
    val effectiveBpm: Float = 124f,
    val volume: Float = 0.85f,
    val eq: EqState = EqState(),
    val fx: DeckFxState = DeckFxState(),
    val cuePointMs: Long = 0L,
    val isLoopActive: Boolean = false,
    val activeLoopBeats: Float? = null,
    val hotCues: List<HotCueUiState> = List(8) { HotCueUiState(it) },
    val panelMode: DeckPanelMode = DeckPanelMode.PLATTER,
    val stemMode: StemIsolationMode = StemIsolationMode.FULL,
    val aiStemMask: AiStemMask = AiStemMask(),
    val isTopWaveformVisible: Boolean = false,
    val activeSamplerMask: Int = 0,
    val vuLevel: Float = 0f,
    val platterAngleDeg: Float = 0f
)

data class MixerUiState(
    val deckA: DeckUiState = DeckUiState(deckId = DeckId.A),
    val deckB: DeckUiState = DeckUiState(deckId = DeckId.B),
    val crossfader: Float = 0f, // -1f (Deck A) .. 0f (Center) .. +1f (Deck B)
    val crossfaderCurve: CrossfaderCurve = CrossfaderCurve.SMOOTH,
    val masterVolume: Float = 1.0f, // 0f .. 3.5f Master Gain / Booster
    val isLimiterEngaged: Boolean = false,
    val masterVuLeft: Float = 0f,
    val masterVuRight: Float = 0f,
    val stemMode: StemIsolationMode = StemIsolationMode.FULL,
    val aiStemMask: AiStemMask = AiStemMask(),
    val isFxModeEnabled: Boolean = false,
    val fxTarget: FxTarget = FxTarget.BOTH,
    val isSamplerModeEnabled: Boolean = false,
    val samplerTarget: SamplerTarget = SamplerTarget.BOTH,
    val activeCrateDeck: DeckId? = null,
    val errorMessage: String? = null
)
