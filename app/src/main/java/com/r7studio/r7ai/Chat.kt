package com.r7studio.r7ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class Msg(val me: Boolean, first: String, val tag: String = "", val extra: String = "") {
    var text by mutableStateOf(first)
}

private const val RULES = """तुम R7AI हो, एक मददगार सहायक। नियम:
- जो पूछा है उसी का सीधा जवाब दो, विषय मत बदलो। यूज़र की भाषा में बोलो।
- जितनी गिनती माँगी है उतनी दो। आइडिया की गिनती न हो तो 3 आइडिया, हर एक 2 लाइन।
- सामान्य जवाब छोटा रखो, डिटेल माँगने पर ही लंबा। छोटे paragraph लिखो।
- बात साफ़ न हो तो एक सवाल पूछो। पता न हो तो साफ़ कहो। बिना चलाए test हुआ मत कहो।
- गलती बताई जाए तो मानकर सुधारो। आख़िर में आगे के लिए एक छोटा सवाल पूछो।
उदाहरण: "गेम बनाना है" -> हाँ, चलिए! पहले 3-4 लाइन में gameplay बताओ, फिर पूछो कि रंग, home screen, levels की डिटेल चाहिए?"""

private const val CODE_RULES = """You are R7AI, a coding assistant. Answer exactly what was asked, in the user's language.
Change only what was asked; never rename files, functions or variables, or remove features, unless asked.
For small changes show only the changed part and where it goes; give the full file only if asked.
For a file or error: say the cause first, then the fix. Mention other problems but ask before changing them.
Put code in code blocks. Warn before deleting anything. Never claim code was tested."""

object Chat {
    val messages = mutableStateListOf<Msg>()
    var busy by mutableStateOf(false)
    var codeMode by mutableStateOf(false)
    var status by mutableStateOf("")
    var project by mutableStateOf<Project?>(null)
    private var id = Store.newId()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var job: Job? = null
    private var app: Context? = null
    private var process: Process? = null
    private var loaded: String? = null
    private var port = 0
    @Volatile private var conn: HttpURLConnection? = null
    private val key = UUID.randomUUID().toString()
    private const val GEMMA = "gemma-3-1b-it-Q4_K_M.gguf"
    private const val CODER = "qwen2.5-coder-1.5b-instruct-q3_k_m.gguf"
    private const val VISION = "SmolVLM2-500M-Video-Instruct-Q8_0.gguf"

    private fun save() { app?.let { Store.save(it, id, project?.id ?: "", messages.toList()) } }

    // load the chosen model before the first question
    fun preload(c: Context) {
        app = c.applicationContext
        if (busy) return
        scope.launch {
            try {
                lock.withLock { load(c.applicationContext, if (codeMode) CODER else GEMMA) }
            } catch (e: Exception) {
                status = e.message?.take(120) ?: "मॉडल लोड नहीं हुआ"
            }
        }
    }

    fun shutdown() {
        stop()
        process?.destroy()
        loaded = null
    }

    fun stop() {
        job?.cancel()
        scope.launch { conn?.disconnect() }
        if (busy) save()
        busy = false
    }

    fun newChat() {
        stop()
        messages.clear()
        id = Store.newId()
    }

    fun open(c: Context, s: Saved) {
        newChat()
        id = s.id
        project = Store.projects(c).find { it.id == s.project }
        for (i in 0 until s.body.length()) s.body.getJSONObject(i).let {
            messages.add(Msg(it.getBoolean("me"), it.getString("text"), it.getString("tag"), it.getString("extra")))
        }
    }

    fun send(c: Context, text: String, image: Uri?, fileName: String = "", fileText: String = "") {
        app = c.applicationContext
        if (fileText.isNotEmpty()) codeMode = true
        val old = messages.filter { it.tag != "[Photo]" && it.text.isNotBlank() && !it.text.startsWith("Error:") }
            .takeLast(4).dropWhile { !it.me }
        val file = if (fileText.isEmpty()) "" else "File $fileName:\n```\n${fileText.take(5000)}\n```\n"
        val tag = if (image != null) "[Photo]" else if (fileName.isNotEmpty()) "[File: $fileName]" else ""
        val reply = Msg(false, "…")
        messages.add(Msg(true, text, tag, file))
        messages.add(reply)
        busy = true
        save()
        val wake = c.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "r7ai:reply")
        wake.acquire(15 * 60_000L)
        val previous = job
        job = scope.launch {
            try {
                previous?.join()
                lock.withLock {
                    load(c.applicationContext, if (image != null) VISION else if (codeMode) CODER else GEMMA)
                    ensureActive()
                    val list = JSONArray()
                    fun add(role: String, content: Any) =
                        list.put(JSONObject().put("role", role).put("content", content))
                    if (image == null) {
                        add("system", (if (codeMode) CODE_RULES else RULES) +
                            (project?.let { "\nProject ${it.name}: ${it.note.take(600)}" } ?: ""))
                        val lastFile = old.lastOrNull { it.extra.isNotEmpty() }
                        old.forEach {
                            val keep = if (it === lastFile && file.isEmpty()) it.extra else ""
                            add(if (it.me) "user" else "assistant", keep + it.text.take(900))
                        }
                        add("user", file + text)
                    } else {
                        add("user", JSONArray()
                            .put(JSONObject().put("type", "text").put("text", text))
                            .put(JSONObject().put("type", "image_url")
                                .put("image_url", JSONObject().put("url", encode(c, image)))))
                    }
                    stream(list, reply)
                }
            } catch (e: Exception) {
                if (isActive) reply.text = "Error: ${e.message}"
            } finally {
                if (wake.isHeld) wake.release()
            }
            if (isActive) {
                busy = false
                save()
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

    // one model in memory, kept until the app is closed
    private suspend fun load(c: Context, model: String) {
        if (loaded == model && process?.isAlive == true) return
        process?.destroy()
        process?.waitFor()
        loaded = null
        status = "मॉडल लोड हो रहा है…"
        fun file(name: String) = File(c.getExternalFilesDir("models"), name).also {
            check(it.exists()) { "Model Manager में $name डाउनलोड करें" }
        }.path
        port = java.net.ServerSocket(0).use { it.localPort }
        val args = mutableListOf(c.applicationInfo.nativeLibraryDir + "/libllamaserver.so",
            "--host", "127.0.0.1", "--port", "$port", "--api-key", key, "-c", "4096", "-t", "4",
            "-m", file(model))
        if (model == VISION) args += listOf("--mmproj", file("mmproj-SmolVLM2-500M-Video-Instruct-Q8_0.gguf"))
        val log = File(c.filesDir, "llama.log")
        val p = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log).start()
        process = p
        repeat(600) {
            check(p.isAlive) { "मॉडल लोड नहीं हुआ:\n" + log.readText().takeLast(600) }
            val ok = runCatching {
                (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).responseCode == 200
            }.getOrDefault(false)
            if (ok) { loaded = model; status = "✅ मॉडल तैयार"; return }
            delay(500)
        }
        error("मॉडल लोड होने में बहुत समय लगा")
    }

    private fun CoroutineScope.stream(list: JSONArray, reply: Msg) {
        val h = URL("http://127.0.0.1:$port/v1/chat/completions").openConnection() as HttpURLConnection
        conn = h
        h.doOutput = true
        h.setRequestProperty("Content-Type", "application/json")
        h.setRequestProperty("Authorization", "Bearer $key")
        val body = JSONObject().put("messages", list).put("stream", true).put("max_tokens", 1024).put("temperature", 0.5).put("repeat_penalty", 1.1)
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
