package com.example.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Per-deck pre-computed stereo stem separation cache (`vocalPcm` and `instrumentalPcm`).
 *
 * - Separates loaded tracks into 2-second chunks prioritized around the deck's current playhead
 *   so VOCAL and INSTRUMENTAL isolation work seamlessly offline on CPU via [StftWienerStemSeparator].
 * - Whenever the local neural ONNX Spleeter engine ([LocalStemModelManager.onnxSeparator]) is
 *   available (cached offline or downloaded when online), upgrades chunks in the background to
 *   full 4096-pt neural Spleeter stems without interrupting playback.
 */
class StemSeparationCache(
    private val currentFrameProvider: () -> Int
) {
    companion object {
        const val CHUNK_FRAMES = 44100 * 2 // 2-second STFT chunks for fast playhead prioritization
        private const val TIER_NONE = 0
        private const val TIER_STFT = 1
        private const val TIER_ONNX = 2
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stftSeparator = StftWienerStemSeparator(DeckAudioPlayer.SAMPLE_RATE)
    private val generation = AtomicLong(0L)
    private val priorityChunkHint = AtomicInteger(0)

    @Volatile private var sourcePcm: ShortArray = ShortArray(0)
    @Volatile private var totalFrames: Int = 0
    @Volatile var vocalPcm: ShortArray = ShortArray(0)
        private set
    @Volatile var instrumentalPcm: ShortArray = ShortArray(0)
        private set
    @Volatile private var chunkTiers: IntArray = IntArray(0)
    @Volatile private var activeJob: Job? = null

    fun setTrack(pcm: ShortArray) {
        val gen = generation.incrementAndGet()
        activeJob?.cancel()

        val frames = pcm.size / 2
        if (frames <= 0 || pcm.size < 4) {
            sourcePcm = ShortArray(0)
            totalFrames = 0
            vocalPcm = ShortArray(0)
            instrumentalPcm = ShortArray(0)
            chunkTiers = IntArray(0)
            return
        }

        val numChunks = (frames + CHUNK_FRAMES - 1) / CHUNK_FRAMES
        sourcePcm = pcm
        totalFrames = frames
        vocalPcm = ShortArray(pcm.size)
        instrumentalPcm = ShortArray(pcm.size)
        chunkTiers = IntArray(numChunks)
        priorityChunkHint.set(0)

        launchSeparation(gen)
    }

    fun clear() {
        generation.incrementAndGet()
        activeJob?.cancel()
        sourcePcm = ShortArray(0)
        totalFrames = 0
        vocalPcm = ShortArray(0)
        instrumentalPcm = ShortArray(0)
        chunkTiers = IntArray(0)
    }

    fun isFrameReady(frameIndex: Int): Boolean {
        val tiers = chunkTiers
        if (tiers.isEmpty() || frameIndex < 0 || frameIndex >= totalFrames) return false
        val chunkIdx = frameIndex / CHUNK_FRAMES
        return chunkIdx < tiers.size && tiers[chunkIdx] != TIER_NONE
    }

    fun requestPriorityForFrame(frameIndex: Int) {
        val tiers = chunkTiers
        if (tiers.isEmpty() || totalFrames <= 0) return
        val chunkIdx = (frameIndex.coerceIn(0, totalFrames - 1)) / CHUNK_FRAMES
        if (chunkIdx in tiers.indices && tiers[chunkIdx] == TIER_NONE) {
            priorityChunkHint.set(chunkIdx)
        }
    }

    /**
     * Triggered when [LocalStemModelManager] finishes downloading/initializing ONNX Spleeter
     * so an already-loaded track upgrades its stem cache in the background.
     */
    fun upgradeWithOnnxIfReady() {
        val gen = generation.get()
        if (totalFrames <= 0 || !LocalStemModelManager.isModelReady) return
        val job = activeJob
        if (job == null || !job.isActive) {
            launchSeparation(gen)
        }
    }

    /**
     * Synchronously computes stems for the entire track (or a frame range) on the caller thread.
     * Used in unit tests for deterministic validation.
     */
    fun separateAllSyncForTest() {
        val pcm = sourcePcm
        val frames = totalFrames
        val voc = vocalPcm
        val inst = instrumentalPcm
        val tiers = chunkTiers
        if (frames <= 0 || pcm.size < 4) return

        for (chunkIdx in tiers.indices) {
            val start = chunkIdx * CHUNK_FRAMES
            val end = min(frames, start + CHUNK_FRAMES)
            stftSeparator.separateRange(pcm, start, end, voc, inst)
            tiers[chunkIdx] = TIER_STFT
        }
    }

    private fun launchSeparation(expectedGen: Long) {
        val pcm = sourcePcm
        val frames = totalFrames
        val voc = vocalPcm
        val inst = instrumentalPcm
        val tiers = chunkTiers
        if (frames <= 0 || tiers.isEmpty()) return

        activeJob = scope.launch {
            try {
                // Pass 1: Fast offline STFT Wiener + HPSS separation prioritized around active playhead
                while (generation.get() == expectedGen) {
                    val nextChunk = findNextChunk(tiers, targetTier = TIER_STFT, frames = frames) ?: break
                    val start = nextChunk * CHUNK_FRAMES
                    val end = min(frames, start + CHUNK_FRAMES)
                    stftSeparator.separateRange(pcm, start, end, voc, inst)
                    if (generation.get() != expectedGen) return@launch
                    if (tiers[nextChunk] < TIER_STFT) {
                        tiers[nextChunk] = TIER_STFT
                    }
                }

                // Pass 2: Local ONNX Spleeter neural separation when model is cached/downloaded
                val onnx = LocalStemModelManager.onnxSeparator
                if (onnx != null && onnx.isInitialized && generation.get() == expectedGen) {
                    val winSize = OnnxSpleeterSeparator.SPLIT_AUDIO_FRAMES
                    val startHintChunk = (currentFrameProvider().coerceIn(0, frames - 1)) / CHUNK_FRAMES
                    val startWindow = ((startHintChunk * CHUNK_FRAMES) / winSize) * winSize
                    val windowStarts = buildList {
                        var w = startWindow
                        while (w < frames) {
                            add(w)
                            w += winSize
                        }
                        w = 0
                        while (w < startWindow) {
                            add(w)
                            w += winSize
                        }
                    }

                    for (wStart in windowStarts) {
                        if (generation.get() != expectedGen) return@launch
                        val wEnd = min(frames, wStart + winSize)
                        val firstChunk = wStart / CHUNK_FRAMES
                        val lastChunk = min(tiers.size - 1, (wEnd - 1) / CHUNK_FRAMES)
                        var alreadyOnnx = true
                        for (c in firstChunk..lastChunk) {
                            if (tiers[c] < TIER_ONNX) {
                                alreadyOnnx = false
                                break
                            }
                        }
                        if (alreadyOnnx) continue

                        val ok = onnx.separateWindow(pcm, wStart, wEnd, voc, inst)
                        if (ok && generation.get() == expectedGen) {
                            for (c in firstChunk..lastChunk) {
                                tiers[c] = TIER_ONNX
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Keep any completed STFT chunks valid
            }
        }
    }

    private fun findNextChunk(tiers: IntArray, targetTier: Int, frames: Int): Int? {
        val numChunks = tiers.size
        if (numChunks == 0) return null
        val curFrame = currentFrameProvider().coerceIn(0, frames - 1)
        val anchor = priorityChunkHint.getAndSet(-1).let { hint ->
            if (hint in 0 until numChunks && tiers[hint] < targetTier) hint
            else curFrame / CHUNK_FRAMES
        }
        // Search forward from playhead first, then wrap around earlier chunks
        for (offset in 0 until numChunks) {
            val idx = (anchor + offset) % numChunks
            if (tiers[idx] < targetTier) return idx
        }
        return null
    }
}
