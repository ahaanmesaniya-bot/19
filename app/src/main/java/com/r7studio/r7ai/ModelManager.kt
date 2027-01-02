package com.r7studio.r7ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File

private class Model(val title: String, val mb: Int, val repo: String, val file: String,
                    remote: String = file) {
    val url = "https://huggingface.co/$repo/resolve/main/$remote"
}

private const val SMOL = "ggml-org/SmolVLM2-500M-Video-Instruct-GGUF"
private val models = listOf(
    Model("Coding AI", 824, "Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF",
        "qwen2.5-coder-1.5b-instruct-q3_k_m.gguf"),
    Model("Vision AI", 437, SMOL, "SmolVLM2-500M-Video-Instruct-Q8_0.gguf"),
    Model("Vision projector", 109, SMOL, "mmproj-SmolVLM2-500M-Video-Instruct-Q8_0.gguf"),
    Model("Hindi Chat (Gemma 3)", 806, "ggml-org/gemma-3-1b-it-GGUF", "gemma-3-1b-it-Q4_K_M.gguf"),
    Model("TTS Paradee 8.5 MB (आवाज़ अभी जुड़ी नहीं)", 9, "sahilmahendrakar/Paradee-8M-v1.3",
        "paradee_int8.onnx", "onnx/paradee_int8.onnx")
)

private fun target(c: Context, m: Model) = File(c.getExternalFilesDir("models"), m.file)

private fun isGguf(f: File) = f.isFile && f.name.endsWith(".onnx") && f.length() > 1_000_000 || f.isFile && f.inputStream().use {
    val b = ByteArray(4)
    it.read(b) == 4 && String(b) == "GGUF"
}

private fun status(c: Context, m: Model): String {
    val id = c.getSharedPreferences("models", 0).getLong(m.file, -1)
    if (id >= 0) {
        val dm = c.getSystemService(DownloadManager::class.java)
        dm.query(DownloadManager.Query().setFilterById(id)).use { q ->
            if (q.moveToFirst()) {
                fun num(col: String) = q.getLong(q.getColumnIndexOrThrow(col))
                when (num(DownloadManager.COLUMN_STATUS).toInt()) {
                    DownloadManager.STATUS_FAILED -> return "डाउनलोड fail हुआ। हटाकर फिर कोशिश करें"
                    DownloadManager.STATUS_PAUSED -> return "रुका है (नेटवर्क का इंतज़ार)"
                    DownloadManager.STATUS_PENDING -> return "शुरू हो रहा है"
                    DownloadManager.STATUS_RUNNING -> return "डाउनलोड: " +
                        num(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR) / 1_000_000 + " / " + m.mb + " MB"
                }
            }
        }
    }
    val f = target(c, m)
    return when {
        !f.exists() -> "❌ अभी नहीं है"
        isGguf(f) -> "✅ फ़ाइल आ गई है"
        else -> "गलत या खराब फ़ाइल"
    }
}

private fun remove(c: Context, m: Model) {
    val prefs = c.getSharedPreferences("models", 0)
    val id = prefs.getLong(m.file, -1)
    if (id >= 0) c.getSystemService(DownloadManager::class.java).remove(id)
    prefs.edit().remove(m.file).apply()
    target(c, m).delete()
}

private fun download(c: Context, m: Model, wifiOnly: Boolean) {
    remove(c, m)
    val request = DownloadManager.Request(Uri.parse(m.url))
        .setTitle(m.title)
        .setAllowedOverMetered(!wifiOnly)
        .setDestinationInExternalFilesDir(c, "models", m.file)
    val id = c.getSystemService(DownloadManager::class.java).enqueue(request)
    c.getSharedPreferences("models", 0).edit().putLong(m.file, id).apply()
}

private fun matches(m: Model, name: String): Boolean {
    val n = name.lowercase()
    if (!n.endsWith(".gguf")) return false
    if ("gemma" in m.file) return "gemma-3-1b-it" in n
    return if ("coder" in m.file) "coder-1.5b" in n && "q3_k_m" in n
    else "smolvlm2-500m" in n && ("mmproj" in n) == m.file.startsWith("mmproj")
}

// copies what is already in Downloads, downloads the rest
private fun setup(c: Context, wifiOnly: Boolean) {
    val files = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        .walk().maxDepth(3).filter { it.isFile }.toList()
    models.take(4).forEach { m ->
        val now = status(c, m)
        if (now.startsWith("✅") || now.startsWith("डाउनलोड") || now.startsWith("रुका") ||
            now.startsWith("शुरू")) return@forEach
        val found = files.firstOrNull { matches(m, it.name) && isGguf(it) }
        if (found == null) download(c, m, wifiOnly) else {
            remove(c, m)
            val part = File(target(c, m).path + ".part")
            found.copyTo(part, overwrite = true)
            check(part.renameTo(target(c, m))) { "फ़ाइल सेव नहीं हुई" }
        }
    }
    val zip = files.firstOrNull { it.name.startsWith("kahani") && it.name.endsWith(".zip") }
    if (zip != null && !Voice.ready(c)) Voice.import(c, Uri.fromFile(zip))
}

@Composable
fun ModelManagerScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var wifiOnly by remember { mutableStateOf(true) }
    var picking by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    BackHandler(onBack = onBack)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val m = models[picking]
            error = withContext(Dispatchers.IO) {
                runCatching {
                    val part = File(target(c, m).path + ".part")
                    c.contentResolver.openInputStream(uri)!!.use { input ->
                        part.outputStream().use { input.copyTo(it) }
                    }
                    val valid = if (m.file.endsWith(".onnx")) part.length() > 1_000_000 else isGguf(part)
                    if (!valid) { part.delete(); error("यह सही मॉडल फ़ाइल नहीं है") }
                    remove(c, m)
                    check(part.renameTo(target(c, m))) { "फ़ाइल सेव नहीं हुई" }
                }.exceptionOrNull()?.message ?: ""
            }
            busy = false
        }
    }

    val voicePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = withContext(Dispatchers.IO) {
                runCatching { Voice.import(c, uri) }.exceptionOrNull()?.message ?: ""
            }
            busy = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onBack) { Text("← वापस") }
            Text("Model Manager", style = MaterialTheme.typography.headlineSmall)
            Text("कुल डाउनलोड लगभग 2.2 GB")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(wifiOnly, { wifiOnly = it })
                Text("सिर्फ़ Wi-Fi पर डाउनलोड करें")
            }
            Button(enabled = !busy, onClick = {
                if (Build.VERSION.SDK_INT < 30) error = "इस फ़ोन पर Import या Download बटन इस्तेमाल करें"
                else if (!Environment.isExternalStorageManager()) {
                    error = "All files access चालू करें, वापस आकर यही बटन फिर दबाएँ"
                    c.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + c.packageName)))
                } else scope.launch {
                    busy = true
                    error = withContext(Dispatchers.IO) {
                        runCatching { setup(c, wifiOnly) }.exceptionOrNull()?.message ?: ""
                    }
                    busy = false
                }
            }) { Text("अपने आप सब setup करें") }
            Text(remember(tick, busy) {
                if (models.take(4).all { status(c, it).startsWith("✅") }) "✅ Chat के लिए सब तैयार है"
                else "अभी पूरा तैयार नहीं"
            })
            if (busy) Text("फ़ाइल कॉपी हो रही है, ऐप बंद न करें")
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            TextButton({ voicePicker.launch(arrayOf("*/*")) }, enabled = !busy) {
                Text(if (Voice.ready(c)) "Kahani आवाज़ बदलें (zip)" else "Kahani आवाज़ import करें (zip)")
            }
            models.forEachIndexed { i, m ->
                key(m.file) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("${m.title} (${m.mb} MB)")
                            Text(remember(tick) { status(c, m) })
                            Row {
                                TextButton({ download(c, m, wifiOnly) }, enabled = !busy) { Text("Download") }
                                TextButton({ picking = i; picker.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import") }
                                TextButton({ remove(c, m) }, enabled = !busy) { Text("हटाएँ") }
                            }
                        }
                    }
                }
            }
        }
    }
}
