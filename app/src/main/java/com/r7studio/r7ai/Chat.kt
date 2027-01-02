package com.r7studio.r7ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class Msg(val me: Boolean, first: String, val image: Boolean = false) {
    var text by mutableStateOf(first)
}

object Chat {
    val messages = mutableStateListOf<Msg>()
    var busy by mutableStateOf(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var app: Context? = null
    private var process: Process? = null
    private var loaded: String? = null
    @Volatile private var conn: HttpURLConnection? = null
    private val key = UUID.randomUUID().toString()
    private const val BASE = "http://127.0.0.1:8765"

    fun stop() {
        job?.cancel()
        if (busy) app?.let { KeepAlive.stop(it) }
        scope.launch { conn?.disconnect() }
        busy = false
    }

    fun send(c: Context, text: String, image: Uri?) {
        val history = messages.filter { !it.image && it.text.isNotBlank() && !it.text.startsWith("Error:") }
            .takeLast(4).dropWhile { !it.me }
        val ask = Msg(true, text, image != null)
        val reply = Msg(false, "मॉडल लोड हो रहा है…")
        messages.add(ask)
        messages.add(reply)
        busy = true
        app = c.applicationContext
        KeepAlive.start(c.applicationContext)
        val previous = job
        job = scope.launch {
            previous?.join()
            try {
                val code = Regex("html|css|javascript|kotlin|java|python|code|function|bug|error|button|website|कोड",
                    RegexOption.IGNORE_CASE).containsMatchIn(text)
                // follow-up on code stays with the coding model
                val followUp = history.lastOrNull()?.text?.contains("```") == true &&
                    text.none { it in '\u0900'..'\u097F' }
                val model = when {
                    image != null -> "SmolVLM2-500M-Video-Instruct-Q8_0.gguf"
                    code || followUp -> "qwen2.5-coder-1.5b-instruct-q3_k_m.gguf"
                    else -> "gemma-3-1b-it-Q4_K_M.gguf"
                }
                load(c.applicationContext, model)
                ensureActive()
                val list = JSONArray()
                fun add(role: String, content: Any) =
                    list.put(JSONObject().put("role", role).put("content", content))
                if (image == null) {
                    history.forEach { add(if (it.me) "user" else "assistant", it.text.takeLast(800)) }
                    add("user", text)
                } else {
                    add("user", JSONArray()
                        .put(JSONObject().put("type", "text").put("text", text))
                        .put(JSONObject().put("type", "image_url")
                            .put("image_url", JSONObject().put("url", encode(c, image)))))
                }
                stream(list, reply)
            } catch (e: Exception) {
                if (isActive) reply.text = "Error: ${e.message}"
            }
            if (isActive) {
                busy = false
                KeepAlive.stop(c.applicationContext)
            }
        }
    }

    private fun encode(c: Context, uri: Uri): String {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = maxOf(info.size.width, info.size.height)
            if (big > 768) d.setTargetSize(info.size.width * 768 / big, info.size.height * 768 / big)
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    // one model in memory at a time
    private suspend fun load(c: Context, model: String) {
        if (loaded == model && process?.isAlive == true) return
        process?.destroy()
        process?.waitFor()
        loaded = null
        fun file(name: String) = File(c.getExternalFilesDir("models"), name).also {
            check(it.exists()) { "Model Manager में $name डाउनलोड या import करें" }
        }.path
        val args = mutableListOf(c.applicationInfo.nativeLibraryDir + "/libllamaserver.so",
            "--host", "127.0.0.1", "--port", "8765", "--api-key", key, "-c", "2048", "-t", "4", "-m")
        args += file(model)
        if (model.startsWith("SmolVLM2"))
            args += listOf("--mmproj", file("mmproj-SmolVLM2-500M-Video-Instruct-Q8_0.gguf"))
        val log = File(c.filesDir, "llama.log")
        val p = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log).start()
        process = p
        repeat(600) {
            check(p.isAlive) { "मॉडल लोड नहीं हुआ:\n" + log.readText().takeLast(600) }
            val ok = runCatching {
                (URL("$BASE/health").openConnection() as HttpURLConnection).responseCode == 200
            }.getOrDefault(false)
            if (ok) { loaded = model; return }
            delay(500)
        }
        error("मॉडल लोड होने में बहुत समय लगा")
    }

    private fun CoroutineScope.stream(list: JSONArray, reply: Msg) {
        val h = URL("$BASE/v1/chat/completions").openConnection() as HttpURLConnection
        conn = h
        h.doOutput = true
        h.setRequestProperty("Content-Type", "application/json")
        h.setRequestProperty("Authorization", "Bearer $key")
        val body = JSONObject().put("messages", list).put("stream", true).put("max_tokens", 768)
        h.outputStream.use { it.write(body.toString().toByteArray()) }
        check(h.responseCode == 200) { h.errorStream?.bufferedReader()?.readText() ?: "server error" }
        val out = StringBuilder()
        h.inputStream.bufferedReader().use { r ->
            while (isActive) {
                val line = r.readLine() ?: break
                if (!line.startsWith("data: ") || line.endsWith("[DONE]")) continue
                val choices = JSONObject(line.drop(6)).optJSONArray("choices") ?: continue
                val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: continue
                if (!delta.isNull("content")) {
                    out.append(delta.getString("content"))
                    reply.text = out.toString()
                }
            }
        }
    }
}
