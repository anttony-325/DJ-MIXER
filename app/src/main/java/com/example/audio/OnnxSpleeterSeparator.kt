package com.example.audio

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Local on-device neural network stem separator powered by ONNX Runtime Android
 * running the MIT-licensed Deezer Spleeter 2-stems model (`vocals` + `accompaniment`).
 *
 * Inference runs 100% locally on device (zero cloud audio uploads). When cached locally,
 * operates completely offline.
 */
class OnnxSpleeterSeparator(
    private val vocalsModelFile: File,
    private val accompanimentModelFile: File
) : AutoCloseable {

    companion object {
        const val SAMPLE_RATE = 44100
        const val N_FFT = 4096
        const val HOP_LENGTH = 1024
        const val NUM_BINS_FULL = N_FFT / 2 + 1 // 2049
        const val MODEL_FREQ_BINS = 1024 // Spleeter uses bins 0..1023 (~0..11.02 kHz)
        const val SPLIT_STFT_FRAMES = 512
        const val SPLIT_AUDIO_FRAMES = SPLIT_STFT_FRAMES * HOP_LENGTH // 524,288 frames (~11.89s)
        private const val CONTEXT_FRAMES = N_FFT // 4096 frames overlap on chunk boundaries
    }

    private val lock = Any()
    private val fft = Radix2Fft(N_FFT)
    private val window = Radix2Fft.periodicHannWindow(N_FFT)

    private var env: OrtEnvironment? = null
    private var vocalsSession: OrtSession? = null
    private var accompanimentSession: OrtSession? = null

    @Volatile
    var isInitialized: Boolean = false
        private set

    fun initialize(): Boolean = synchronized(lock) {
        if (isInitialized) return true
        if (!vocalsModelFile.exists() || !accompanimentModelFile.exists()) return false
        if (vocalsModelFile.length() < 512_000L || accompanimentModelFile.length() < 512_000L) return false

        return try {
            val ortEnv = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                setIntraOpNumThreads(cores)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val vSess = ortEnv.createSession(vocalsModelFile.absolutePath, opts)
            val aSess = ortEnv.createSession(accompanimentModelFile.absolutePath, opts)
            env = ortEnv
            vocalsSession = vSess
            accompanimentSession = aSess
            isInitialized = true
            true
        } catch (_: Throwable) {
            closeInternal()
            false
        }
    }

    /**
     * Runs real 2-stem ONNX Spleeter inference over `[startFrame, endFrame)`
     * where `endFrame - startFrame <= SPLIT_AUDIO_FRAMES`.
     */
    fun separateWindow(
        pcm: ShortArray,
        startFrame: Int,
        endFrame: Int,
        outVocal: ShortArray,
        outInstrumental: ShortArray
    ): Boolean = synchronized(lock) {
        if (!isInitialized && !initialize()) return false
        val ortEnv = env ?: return false
        val vSess = vocalsSession ?: return false
        val aSess = accompanimentSession ?: return false

        val totalFrames = pcm.size / 2
        val clampedStart = startFrame.coerceIn(0, totalFrames)
        val clampedEnd = endFrame.coerceIn(clampedStart, totalFrames)
        val targetLen = clampedEnd - clampedStart
        if (targetLen <= 0) return false

        val ctxStart = max(0, clampedStart - CONTEXT_FRAMES)
        val ctxEnd = min(totalFrames, clampedEnd + CONTEXT_FRAMES)
        val segLen = min(ctxEnd - ctxStart, SPLIT_AUDIO_FRAMES)
        if (segLen <= 0) return false

        val inL = FloatArray(segLen)
        val inR = FloatArray(segLen)
        for (i in 0 until segLen) {
            val idx = (ctxStart + i) * 2
            inL[i] = pcm[idx].toFloat() / 32768f
            inR[i] = pcm[idx + 1].toFloat() / 32768f
        }

        val pad = N_FFT / 2
        val paddedLen = SPLIT_AUDIO_FRAMES + N_FFT
        val activeStftFrames = (((segLen + N_FFT - 1) / HOP_LENGTH) + 1).coerceIn(1, SPLIT_STFT_FRAMES)

        val specReL = Array(SPLIT_STFT_FRAMES) { FloatArray(NUM_BINS_FULL) }
        val specImL = Array(SPLIT_STFT_FRAMES) { FloatArray(NUM_BINS_FULL) }
        val specReR = Array(SPLIT_STFT_FRAMES) { FloatArray(NUM_BINS_FULL) }
        val specImR = Array(SPLIT_STFT_FRAMES) { FloatArray(NUM_BINS_FULL) }
        val magInput = FloatArray(2 * SPLIT_STFT_FRAMES * MODEL_FREQ_BINS)

        val tmpReL = FloatArray(N_FFT)
        val tmpImL = FloatArray(N_FFT)
        val tmpReR = FloatArray(N_FFT)
        val tmpImR = FloatArray(N_FFT)

        // 1. Forward 4096-pt STFT (periodic Hann window) & pack magnitude [2, 1, 512, 1024]
        val chStride = SPLIT_STFT_FRAMES * MODEL_FREQ_BINS
        for (t in 0 until activeStftFrames) {
            val frameOffset = t * HOP_LENGTH - pad
            for (n in 0 until N_FFT) {
                val sIdx = frameOffset + n
                val clampedS = sIdx.coerceIn(0, segLen - 1)
                val w = window[n]
                tmpReL[n] = inL[clampedS] * w
                tmpImL[n] = 0f
                tmpReR[n] = inR[clampedS] * w
                tmpImR[n] = 0f
            }
            fft.fft(tmpReL, tmpImL)
            fft.fft(tmpReR, tmpImR)

            val rL = specReL[t]
            val iL = specImL[t]
            val rR = specReR[t]
            val iR = specImR[t]
            val rowOffset = t * MODEL_FREQ_BINS

            for (k in 0 until NUM_BINS_FULL) {
                val rl = tmpReL[k]
                val il = tmpImL[k]
                val rr = tmpReR[k]
                val ir = tmpImR[k]
                rL[k] = rl
                iL[k] = il
                rR[k] = rr
                iR[k] = ir
                if (k < MODEL_FREQ_BINS) {
                    magInput[rowOffset + k] = sqrt(rl * rl + il * il)
                    magInput[chStride + rowOffset + k] = sqrt(rr * rr + ir * ir)
                }
            }
        }

        // 2. Run ONNX inference for Vocals & Accompaniment magnitude estimates
        val estVocMag = runSession(ortEnv, vSess, magInput) ?: return false
        val estAccMag = runSession(ortEnv, aSess, magInput) ?: return false

        // 3. Wiener soft mask (E_voc^2 / (E_voc^2 + E_acc^2)) + 4096-pt iSTFT COLA synthesis
        val synthVocL = FloatArray(paddedLen)
        val synthVocR = FloatArray(paddedLen)
        val synthAccL = FloatArray(paddedLen)
        val synthAccR = FloatArray(paddedLen)
        val winNorm = FloatArray(paddedLen)

        val tmpAccReL = FloatArray(N_FFT)
        val tmpAccImL = FloatArray(N_FFT)
        val tmpAccReR = FloatArray(N_FFT)
        val tmpAccImR = FloatArray(N_FFT)

        for (t in 0 until activeStftFrames) {
            val rL = specReL[t]
            val iL = specImL[t]
            val rR = specReR[t]
            val iR = specImR[t]
            val rowOffset = t * MODEL_FREQ_BINS

            for (k in 0 until NUM_BINS_FULL) {
                val wVocL: Float
                val wVocR: Float
                if (k < MODEL_FREQ_BINS) {
                    val idxL = rowOffset + k
                    val idxR = chStride + idxL
                    val vL = estVocMag[idxL].coerceAtLeast(0f)
                    val aL = estAccMag[idxL].coerceAtLeast(0f)
                    val vR = estVocMag[idxR].coerceAtLeast(0f)
                    val aR = estAccMag[idxR].coerceAtLeast(0f)
                    val vL2 = vL * vL
                    val aL2 = aL * aL
                    val vR2 = vR * vR
                    val aR2 = aR * aR
                    wVocL = ((vL2 + 0.5e-10f) / (vL2 + aL2 + 1e-10f)).coerceIn(0f, 1f)
                    wVocR = ((vR2 + 0.5e-10f) / (vR2 + aR2 + 1e-10f)).coerceIn(0f, 1f)
                } else {
                    // Above 11.02 kHz: route high-hat/air shimmer cleanly to accompaniment
                    wVocL = 0f
                    wVocR = 0f
                }

                val wAccL = 1f - wVocL
                val wAccR = 1f - wVocR

                val vrL = rL[k] * wVocL
                val viL = iL[k] * wVocL
                val vrR = rR[k] * wVocR
                val viR = iR[k] * wVocR

                val arL = rL[k] * wAccL
                val aiL = iL[k] * wAccL
                val arR = rR[k] * wAccR
                val aiR = iR[k] * wAccR

                tmpReL[k] = vrL
                tmpImL[k] = viL
                tmpReR[k] = vrR
                tmpImR[k] = viR

                tmpAccReL[k] = arL
                tmpAccImL[k] = aiL
                tmpAccReR[k] = arR
                tmpAccImR[k] = aiR

                if (k in 1 until NUM_BINS_FULL - 1) {
                    val sym = N_FFT - k
                    tmpReL[sym] = vrL
                    tmpImL[sym] = -viL
                    tmpReR[sym] = vrR
                    tmpImR[sym] = -viR

                    tmpAccReL[sym] = arL
                    tmpAccImL[sym] = -aiL
                    tmpAccReR[sym] = arR
                    tmpAccImR[sym] = -aiR
                }
            }

            fft.ifft(tmpReL, tmpImL)
            fft.ifft(tmpReR, tmpImR)
            fft.ifft(tmpAccReL, tmpAccImL)
            fft.ifft(tmpAccReR, tmpAccImR)

            val frameOffset = t * HOP_LENGTH
            for (n in 0 until N_FFT) {
                val outPos = frameOffset + n
                if (outPos < paddedLen) {
                    val w = window[n]
                    synthVocL[outPos] += tmpReL[n] * w
                    synthVocR[outPos] += tmpReR[n] * w
                    synthAccL[outPos] += tmpAccReL[n] * w
                    synthAccR[outPos] += tmpAccReR[n] * w
                    winNorm[outPos] += w * w
                }
            }
        }

        // Write normalized stems for [clampedStart, clampedEnd)
        val writeEndBounded = min(clampedEnd, ctxStart + segLen)
        for (frame in clampedStart until writeEndBounded) {
            val segIdx = frame - ctxStart
            val pIdx = segIdx + pad
            val norm = max(1e-6f, winNorm[pIdx])
            val vocL = (synthVocL[pIdx] / norm).coerceIn(-1.15f, 1.15f)
            val vocR = (synthVocR[pIdx] / norm).coerceIn(-1.15f, 1.15f)
            val accL = (synthAccL[pIdx] / norm).coerceIn(-1.15f, 1.15f)
            val accR = (synthAccR[pIdx] / norm).coerceIn(-1.15f, 1.15f)

            val outIdx = frame * 2
            outVocal[outIdx] = (vocL * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            outVocal[outIdx + 1] = (vocR * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            outInstrumental[outIdx] = (accL * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            outInstrumental[outIdx + 1] = (accR * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
        return true
    }

    private fun runSession(
        ortEnv: OrtEnvironment,
        session: OrtSession,
        magInput: FloatArray
    ): FloatArray? {
        val inputName = session.inputNames.firstOrNull() ?: return null
        val tensorInfo = session.inputInfo[inputName]?.info as? TensorInfo
        val shape = if (tensorInfo != null && tensorInfo.shape.size == 3) {
            longArrayOf(2L, SPLIT_STFT_FRAMES.toLong(), MODEL_FREQ_BINS.toLong())
        } else {
            longArrayOf(2L, 1L, SPLIT_STFT_FRAMES.toLong(), MODEL_FREQ_BINS.toLong())
        }
        val useFp16Input = tensorInfo?.type == OnnxJavaType.FLOAT16

        var inputTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        return try {
            inputTensor = if (useFp16Input) {
                val shortBuf = ByteBuffer
                    .allocateDirect(magInput.size * 2)
                    .order(ByteOrder.nativeOrder())
                    .asShortBuffer()
                for (i in magInput.indices) {
                    shortBuf.put(floatToFloat16Bits(magInput[i]))
                }
                shortBuf.rewind()
                OnnxTensor.createTensor(ortEnv, shortBuf, shape, OnnxJavaType.FLOAT16)
            } else {
                val floatBuf = FloatBuffer.wrap(magInput)
                OnnxTensor.createTensor(ortEnv, floatBuf, shape)
            }

            result = session.run(mapOf(inputName to inputTensor))
            val outTensor = result[0] as? OnnxTensor ?: return null
            val outArr = FloatArray(magInput.size)
            if (outTensor.info.type == OnnxJavaType.FLOAT16) {
                val sb = outTensor.shortBuffer
                val count = min(outArr.size, sb.remaining())
                for (i in 0 until count) {
                    outArr[i] = float16BitsToFloat(sb.get())
                }
            } else {
                val fb = outTensor.floatBuffer
                val count = min(outArr.size, fb.remaining())
                fb.get(outArr, 0, count)
            }
            outArr
        } catch (_: Throwable) {
            null
        } finally {
            try {
                result?.close()
            } catch (_: Throwable) {}
            try {
                inputTensor?.close()
            } catch (_: Throwable) {}
        }
    }

    override fun close() = synchronized(lock) {
        closeInternal()
    }

    private fun closeInternal() {
        isInitialized = false
        try {
            vocalsSession?.close()
        } catch (_: Throwable) {}
        try {
            accompanimentSession?.close()
        } catch (_: Throwable) {}
        vocalsSession = null
        accompanimentSession = null
        env = null
    }

    /** IEEE-754 float32 -> float16 bit-packing. */
    private fun floatToFloat16Bits(f: Float): Short {
        val bits = java.lang.Float.floatToIntBits(f)
        val sign = (bits ushr 16) and 0x8000
        var valBits = (bits and 0x7fffffff) + 0x1000
        if (valBits >= 0x47800000) {
            return if ((bits and 0x7fffffff) >= 0x47800000) {
                if (valBits < 0x7f800000) (sign or 0x7c00).toShort()
                else (sign or 0x7c00 or ((bits and 0x007fffff) ushr 13)).toShort()
            } else {
                (sign or 0x7bff).toShort()
            }
        }
        if (valBits >= 0x38800000) {
            return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
        }
        if (valBits < 0x33000000) {
            return sign.toShort()
        }
        valBits = (bits and 0x7fffffff) ushr 23
        val mantissa = ((bits and 0x007fffff) or 0x00800000) + (0x00800000 ushr (valBits - 102))
        return (sign or (mantissa ushr (126 - valBits))).toShort()
    }

    /** IEEE-754 float16 -> float32 unpacking. */
    private fun float16BitsToFloat(h: Short): Float {
        val hBits = h.toInt() and 0xFFFF
        val sign = (hBits and 0x8000) shl 16
        val exp = (hBits ushr 10) and 0x1F
        val mant = hBits and 0x03FF
        val outBits = when (exp) {
            0 -> {
                if (mant == 0) sign
                else {
                    var e = -1
                    var m = mant
                    do {
                        e++
                        m = m shl 1
                    } while ((m and 0x0400) == 0)
                    sign or ((127 - 15 - e) shl 23) or ((m and 0x03FF) shl 13)
                }
            }
            0x1F -> sign or 0x7F800000 or (mant shl 13)
            else -> sign or ((exp + (127 - 15)) shl 23) or (mant shl 13)
        }
        return java.lang.Float.intBitsToFloat(outBits)
    }
}
