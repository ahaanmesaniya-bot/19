package com.r7studio.r7ai

import android.content.Context
import android.media.*
import android.net.Uri
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipInputStream

object Voice {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var engine: OfflineTts? = null

    private fun dir(c: Context) = File(c.filesDir, "voice")
    fun ready(c: Context) = File(dir(c), "hi_male.onnx").exists()

    fun stop() { job?.cancel() }

    fun import(c: Context, uri: Uri) {
        stop()
        val temp = File(c.filesDir, "voice_new")
        temp.deleteRecursively()
        temp.mkdirs()
        ZipInputStream(c.contentResolver.openInputStream(uri)!!).use { zip ->
            generateSequence { zip.nextEntry }.forEach { e ->
                val out = File(temp, e.name)
                check(out.canonicalPath.startsWith(temp.canonicalPath + "/")) { "गलत zip" }
                if (!e.isDirectory) {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        check(listOf("hi_male.onnx", "tokens.txt", "espeak-ng-data/phontab")
            .all { File(temp, it).exists() }) { "यह Kahani आवाज़ की zip नहीं है" }
        dir(c).deleteRecursively()
        check(temp.renameTo(dir(c))) { "आवाज़ सेव नहीं हुई" }
        engine = null
    }

    fun speak(c: Context, text: String, onError: (String) -> Unit) {
        val previous = job
        previous?.cancel()
        job = scope.launch {
            previous?.join()
            try {
                val d = dir(c).path
                val tts = engine ?: OfflineTts(config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(model = "$d/hi_male.onnx",
                            tokens = "$d/tokens.txt", dataDir = "$d/espeak-ng-data"),
                        numThreads = 2))).also { engine = it }
                // sentence by sentence, so stop works and memory stays small
                for (line in text.split(Regex("(?<=[।.!?\\n])")).filter { it.isNotBlank() }) {
                    ensureActive()
                    val audio = tts.generate(line)
                    play(audio.samples, audio.sampleRate)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onError("आवाज़ नहीं चली: ${e.message}") }
            }
        }
    }

    private suspend fun play(samples: FloatArray, rate: Int) {
        val track = AudioTrack.Builder()
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 4)
            .build()
        try {
            track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            delay(samples.size * 1000L / rate)
        } finally {
            track.release()
        }
    }
}
