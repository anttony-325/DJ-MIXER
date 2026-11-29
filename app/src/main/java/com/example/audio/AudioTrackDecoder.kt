package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AudioSourceFormat
import com.example.model.TrackMetadata
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Decodes local device audio files (MP3, WAV, AAC, M4A, OGG, FLAC) via MediaExtractor + MediaCodec
 * into 44.1kHz Stereo 16-bit PCM for real-time DJ mixing, scratching, EQ, tempo & pitch shifting.
 */
object AudioTrackDecoder {
    private const val TARGET_SAMPLE_RATE = 44100
    private const val MAX_DURATION_SECONDS = 480 // Cap at 8 min to stay memory-safe on mobile

    fun decodeFromUri(context: Context, uri: Uri): DecodedAudioData {
        val resolver = context.contentResolver
        val rawFileName = resolveRawFileName(context, uri)
        var title = rawFileName.substringBeforeLast('.').takeIf { it.isNotBlank() } ?: "Pista de Audio"
        var artist = "Audio Local"
        var retrieverMime: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            retrieverMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let {
                title = it
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let {
                artist = it
            }
        } catch (_: Exception) {
            // Fallback to filename
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try {
                if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    val file = java.io.File(uri.path!!)
                    if (!file.exists() || !file.canRead()) {
                        throw IllegalStateException("No se puede leer el archivo MP3 (${file.name}). Verifica que exista y tenga permiso de lectura.")
                    }
                    extractor.setDataSource(file.absolutePath)
                } else {
                    val afd = resolver.openAssetFileDescriptor(uri, "r")
                    if (afd != null) {
                        afd.use {
                            if (it.length >= 0L) {
                                extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                            } else {
                                extractor.setDataSource(it.fileDescriptor)
                            }
                        }
                    } else {
                        extractor.setDataSource(context, uri, null)
                    }
                }
            } catch (sec: SecurityException) {
                throw IllegalStateException("Sin permiso para abrir \"$title\". Concede acceso al audio e inténtalo de nuevo.", sec)
            } catch (fnf: java.io.FileNotFoundException) {
                throw IllegalStateException("No se encontró el archivo \"$title\" en el almacenamiento.", fnf)
            } catch (ill: IllegalStateException) {
                throw ill
            } catch (e: Exception) {
                throw IllegalStateException("No se pudo abrir \"$title\": formato no válido o archivo inaccesible.", e)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("El archivo \"$title\" no contiene una pista de audio compatible (usa MP3, WAV, M4A, OGG o FLAC).")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("No se pudo detectar el códec de audio de \"$title\".")
            var sourceSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else TARGET_SAMPLE_RATE
            var sourceChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            try {
                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(inputFormat, null, null, 0)
                codec.start()
            } catch (e: Exception) {
                throw IllegalStateException("Este dispositivo no puede decodificar \"$title\" ($mime).", e)
            }

            val bufferInfo = MediaCodec.BufferInfo()
            val maxFramesSource = MAX_DURATION_SECONDS * max(8000, sourceSampleRate)
            val pcmByteStream = ByteArrayOutputStream(1024 * 512)
            var totalSourceFrames = 0
            var isEos = false
            var outputDone = false
            var stallCycles = 0

            while (!outputDone && totalSourceFrames < maxFramesSource) {
                var progressed = false
                if (!isEos) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        progressed = true
                        val inputBuf = codec.getInputBuffer(inIndex)
                        if (inputBuf != null) {
                            val sampleSize = extractor.readSampleData(inputBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                isEos = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sourceSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIndex >= 0 -> {
                        progressed = true
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            pcmByteStream.write(chunk)
                            totalSourceFrames += bufferInfo.size / (2 * max(1, sourceChannels))
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }

                if (progressed) {
                    stallCycles = 0
                } else {
                    stallCycles++
                    if (stallCycles > 500) {
                        throw IllegalStateException("El archivo \"$title\" parece estar dañado o incompleto.")
                    }
                }
            }

            val rawBytes = pcmByteStream.toByteArray()
            if (rawBytes.size < 4) {
                throw IllegalStateException("El archivo \"$title\" está vacío o no contiene audio reproducible.")
            }
            val shortCount = rawBytes.size / 2
            val rawShorts = ShortArray(shortCount)
            ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(rawShorts)

            val stereo44k = convertToStereo44k(rawShorts, sourceChannels, sourceSampleRate)
            if (stereo44k.size < 4) {
                throw IllegalStateException("No se pudo generar audio estéreo válido desde \"$title\".")
            }
            val durationMs = ((stereo44k.size / 2) * 1000L) / TARGET_SAMPLE_RATE
            val waveform = WaveformAnalyzer.computeWaveform(stereo44k, 160)
            val detailedWaveform = WaveformAnalyzer.computeWaveform(stereo44k, 2048)
            val beatGrid = BeatGridAnalyzer.analyze(stereo44k, TARGET_SAMPLE_RATE)

            val sourceFormat = detectSourceFormat(
                mimeType = mime.ifBlank { retrieverMime },
                fileNameOrUri = rawFileName.ifBlank { uri.toString() }
            )

            return DecodedAudioData(
                metadata = TrackMetadata(
                    id = uri.toString(),
                    title = title,
                    artist = artist,
                    durationMs = durationMs,
                    baseBpm = beatGrid.bpm,
                    waveform = waveform,
                    detailedWaveform = detailedWaveform,
                    firstBeatOffsetMs = beatGrid.firstBeatOffsetMs,
                    anchorFrame = beatGrid.anchorFrame,
                    isBeatGridAnalyzed = true,
                    isBuiltIn = false,
                    sourceFormat = sourceFormat
                ),
                stereoPcm = stereo44k
            )
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    fun detectSourceFormat(mimeType: String?, fileNameOrUri: String?): AudioSourceFormat {
        val ext = fileNameOrUri
            ?.substringBefore('?')
            ?.substringBefore('#')
            ?.substringAfterLast('/')
            ?.substringAfterLast('.', "")
            ?.trim()
            ?.lowercase(java.util.Locale.US)
            .orEmpty()
        val mime = mimeType?.trim()?.lowercase(java.util.Locale.US).orEmpty()

        return when {
            ext == "mp3" || mime.contains("mpeg") || mime.contains("mp3") -> AudioSourceFormat.MP3
            ext == "wav" || ext == "wave" || mime.contains("wav") || mime == "audio/raw" -> AudioSourceFormat.WAV
            else -> AudioSourceFormat.OTHER
        }
    }

    private fun resolveRawFileName(context: Context, uri: Uri): String {
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val fName = java.io.File(uri.path!!).name
            if (fName.isNotBlank()) return fName
        }
        var name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: ""
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val raw = cursor.getString(idx)
                        if (!raw.isNullOrBlank()) {
                            name = raw
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return name
    }

    private fun convertToStereo44k(src: ShortArray, channels: Int, srcRate: Int): ShortArray {
        val ch = max(1, channels)
        val srcFrames = src.size / ch
        if (srcFrames == 0) return ShortArray(0)

        if (ch == 2 && srcRate == TARGET_SAMPLE_RATE) {
            return src
        }

        val ratio = srcRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val dstFrames = max(1, (srcFrames / ratio).toInt())
        val dst = ShortArray(dstFrames * 2)

        for (i in 0 until dstFrames) {
            val srcPos = i * ratio
            val f0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
            val f1 = min(srcFrames - 1, f0 + 1)
            val frac = (srcPos - f0).toFloat()

            val base0 = f0 * ch
            val base1 = f1 * ch

            val l0 = src[base0].toFloat()
            val l1 = src[base1].toFloat()
            val l = l0 + (l1 - l0) * frac

            val r = if (ch >= 2) {
                val r0 = src[base0 + 1].toFloat()
                val r1 = src[base1 + 1].toFloat()
                r0 + (r1 - r0) * frac
            } else {
                l
            }

            dst[i * 2] = l.toInt().coerceIn(-32768, 32767).toShort()
            dst[i * 2 + 1] = r.toInt().coerceIn(-32768, 32767).toShort()
        }
        return dst
    }
}
