package com.example.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-performance precomputed in-place Radix-2 Cooley-Tukey FFT/iFFT
 * with zero per-call heap allocations on inner STFT loops.
 */
internal class Radix2Fft(val size: Int) {
    init {
        require(size > 0 && (size and (size - 1)) == 0) { "FFT size must be a power of 2: $size" }
    }

    private val log2N: Int = Integer.numberOfTrailingZeros(size)
    private val bitReversed = IntArray(size)
    private val cosTable = FloatArray(size / 2)
    private val sinTableFwd = FloatArray(size / 2)
    private val sinTableInv = FloatArray(size / 2)

    init {
        for (i in 0 until size) {
            var rev = 0
            var x = i
            for (b in 0 until log2N) {
                rev = (rev shl 1) or (x and 1)
                x = x ushr 1
            }
            bitReversed[i] = rev
        }
        for (k in 0 until size / 2) {
            val angle = -2.0 * PI * k / size
            cosTable[k] = cos(angle).toFloat()
            sinTableFwd[k] = sin(angle).toFloat()
            sinTableInv[k] = (-sin(angle)).toFloat()
        }
    }

    fun fft(real: FloatArray, imag: FloatArray) = transform(real, imag, inverse = false)

    fun ifft(real: FloatArray, imag: FloatArray) = transform(real, imag, inverse = true)

    private fun transform(real: FloatArray, imag: FloatArray, inverse: Boolean) {
        val n = size
        for (i in 0 until n) {
            val j = bitReversed[i]
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        val sinTbl = if (inverse) sinTableInv else sinTableFwd
        var halfLen = 1
        while (halfLen < n) {
            val step = n / (halfLen shl 1)
            val len = halfLen shl 1
            var i = 0
            while (i < n) {
                var twiddleIdx = 0
                for (j in 0 until halfLen) {
                    val c = cosTable[twiddleIdx]
                    val s = sinTbl[twiddleIdx]
                    val idx1 = i + j
                    val idx2 = idx1 + halfLen
                    val r2 = real[idx2]
                    val im2 = imag[idx2]
                    val tr = r2 * c - im2 * s
                    val ti = r2 * s + im2 * c
                    real[idx2] = real[idx1] - tr
                    imag[idx2] = imag[idx1] - ti
                    real[idx1] += tr
                    imag[idx1] += ti
                    twiddleIdx += step
                }
                i += len
            }
            halfLen = len
        }

        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }

    companion object {
        fun periodicHannWindow(n: Int): FloatArray {
            val win = FloatArray(n)
            val twoPiOverN = (2.0 * PI) / n.toDouble()
            for (i in 0 until n) {
                win[i] = (0.5 * (1.0 - cos(twoPiOverN * i))).toFloat()
            }
            return win
        }

        fun periodicSqrtHannWindow(n: Int): FloatArray {
            val hann = periodicHannWindow(n)
            for (i in 0 until n) {
                hann[i] = sqrt(hann[i])
            }
            return hann
        }
    }
}
