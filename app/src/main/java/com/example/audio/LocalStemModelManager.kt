package com.example.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages local storage, asset extraction, and opportunistic online caching of the
 * MIT-licensed Deezer Spleeter 2-stems ONNX models (`vocals.fp16.onnx` & `accompaniment.fp16.onnx`,
 * exported under Apache 2.0 via k2-fsa/sherpa-onnx).
 *
 * - Works 100% offline once cached (and also checks bundled assets if present).
 * - When internet is available and models are not yet cached locally, downloads them in the
 *   background into `filesDir/stem_models/spleeter_2stems/` so future offline sessions use the
 *   full neural network separator seamlessly.
 */
object LocalStemModelManager {

    private const val MODEL_SUBDIR = "stem_models/spleeter_2stems"
    private const val VOCALS_FILE_NAME = "vocals.fp16.onnx"
    private const val ACC_FILE_NAME = "accompaniment.fp16.onnx"
    private const val MIN_VALID_MODEL_BYTES = 1_000_000L

    // Permissive MIT (Spleeter weights) / Apache 2.0 (sherpa-onnx export) static ONNX model files
    private const val VOCALS_MODEL_URL =
        "https://huggingface.co/csukuangfj/sherpa-onnx-spleeter-2stems-fp16/resolve/main/vocals.fp16.onnx"
    private const val ACC_MODEL_URL =
        "https://huggingface.co/csukuangfj/sherpa-onnx-spleeter-2stems-fp16/resolve/main/accompaniment.fp16.onnx"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initInProgress = AtomicBoolean(false)

    @Volatile
    var onnxSeparator: OnnxSpleeterSeparator? = null
        private set

    @Volatile
    var isModelReady: Boolean = false
        private set

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun initializeAsync(context: Context, onModelReady: () -> Unit) {
        if (isModelReady && onnxSeparator?.isInitialized == true) return
        if (!initInProgress.compareAndSet(false, true)) return

        val appContext = context.applicationContext
        scope.launch {
            try {
                val modelDir = File(appContext.filesDir, MODEL_SUBDIR).apply { mkdirs() }
                val vocalsFile = File(modelDir, VOCALS_FILE_NAME)
                val accFile = File(modelDir, ACC_FILE_NAME)

                // 1. Copy from bundled assets if packaged offline
                if (!areModelsPresent(vocalsFile, accFile)) {
                    copyAssetIfExists(appContext, "$MODEL_SUBDIR/$VOCALS_FILE_NAME", vocalsFile)
                    copyAssetIfExists(appContext, "$MODEL_SUBDIR/$ACC_FILE_NAME", accFile)
                }

                // 2. If still absent and network is available, download & cache locally for offline use
                if (!areModelsPresent(vocalsFile, accFile) && isNetworkAvailable(appContext)) {
                    val gotVocals = downloadFileAtomic(VOCALS_MODEL_URL, vocalsFile)
                    val gotAcc = if (gotVocals) downloadFileAtomic(ACC_MODEL_URL, accFile) else false
                    if (!gotVocals || !gotAcc) {
                        // Clean partial cache if only one succeeded
                        if (!areModelsPresent(vocalsFile, accFile)) {
                            vocalsFile.delete()
                            accFile.delete()
                        }
                    }
                }

                // 3. Initialize ONNX Runtime sessions if model files are locally present
                if (areModelsPresent(vocalsFile, accFile)) {
                    val sep = OnnxSpleeterSeparator(vocalsFile, accFile)
                    if (sep.initialize()) {
                        onnxSeparator = sep
                        isModelReady = true
                        onModelReady()
                    } else {
                        sep.close()
                    }
                }
            } catch (_: Throwable) {
                // Keep offline STFT Wiener separator active without failing
            } finally {
                initInProgress.set(false)
            }
        }
    }

    private fun areModelsPresent(vocalsFile: File, accFile: File): Boolean {
        return vocalsFile.exists() && vocalsFile.length() >= MIN_VALID_MODEL_BYTES &&
            accFile.exists() && accFile.length() >= MIN_VALID_MODEL_BYTES
    }

    private fun copyAssetIfExists(context: Context, assetPath: String, dest: File) {
        if (dest.exists() && dest.length() >= MIN_VALID_MODEL_BYTES) return
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        try {
            context.assets.open(assetPath).use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
            if (tmp.length() >= MIN_VALID_MODEL_BYTES) {
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
            } else {
                tmp.delete()
            }
        } catch (_: Throwable) {
            tmp.delete()
        }
    }

    private fun downloadFileAtomic(url: String, dest: File): Boolean {
        if (dest.exists() && dest.length() >= MIN_VALID_MODEL_BYTES) return true
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        return try {
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val body = resp.body ?: return false
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                        }
                    }
                }
            }
            if (tmp.length() >= MIN_VALID_MODEL_BYTES) {
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
            } else {
                tmp.delete()
                false
            }
        } catch (_: Throwable) {
            tmp.delete()
            false
        }
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }
}
