@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.r7studio.r7ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import android.net.Uri
import android.speech.tts.TextToSpeech
import java.util.Locale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch

private val menuItems = listOf("\uf044" to "New Chat", "\uf1da" to "Chat History", "\uf07b" to "Projects",
    "\uf2db" to "Model Manager", "\uf15b" to "File Manager", "\uf3ed" to "Allow permissions", "\uf013" to "Settings")
private val prompts = listOf("मुझे 3 गेम आइडिया दो", "Explain my Kotlin error", "इस file में क्या दिक्कत है?")

@Composable
fun HomeScreen() {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    fun notice(text: String) { scope.launch { snack.showSnackbar(text) } }
    val messages = Chat.messages
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var image by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf("") }
    var fileText by remember { mutableStateOf("") }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { image = it }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val buffer = CharArray(5001)
            val n = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.read(buffer) }
            val t = String(buffer, 0, maxOf(n, 0))
            if (t.isBlank() || '\u0000' in t) notice("सिर्फ़ text/code file पढ़ सकता हूँ")
            else {
                fileText = t
                fileName = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "file"
                if (n > 5000) notice("File बड़ी है, पहले 5000 अक्षर ही पढ़े जाएँगे")
            }
        }.onFailure { notice("File नहीं खुली") }
    }
    val tts = remember { TextToSpeech(context.applicationContext) {} }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    fun speak(raw: String) {
        val text = raw.replace(Regex("```[\\s\\S]*?```"), " ").replace(Regex("[*#`_]"), "")
        val hindi = text.any { it in '\u0900'..'\u097F' }
        if (tts.setLanguage(Locale(if (hindi) "hi" else "en", "IN")) < 0) {
            notice("फ़ोन की TTS settings में voice data install करें"); return
        }
        tts.stop()
        if (hindi && Voice.ready(context)) { Voice.speak(context, text) { notice(it) }; return }
        Voice.stop()
        text.chunked(3500).forEach { tts.speak(it, TextToSpeech.QUEUE_ADD, null, "r7") }
    }
    var image by remember { mutableStateOf<Uri?>(null) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { image = it }
    var input by rememberSaveable { mutableStateOf("") }
    var tray by remember { mutableStateOf(false) }
    var screen by rememberSaveable { mutableStateOf("home") }
    LaunchedEffect(screen) { if (screen == "home") Chat.preload(context) }
    fun newChat() { Chat.newChat(); input = ""; image = null; fileName = ""; fileText = "" }

    if (screen == "models") { ModelManagerScreen { screen = "home" }; return }
    if (screen == "history") { HistoryScreen { screen = "home" }; return }
    if (screen == "projects") { ProjectScreen { screen = "home" }; return }
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    val icons = FontFamily(Font(R.font.fa))

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Text("R7AI", Modifier.padding(24.dp), style = MaterialTheme.typography.headlineSmall)
            menuItems.forEach { (icon, name) ->
                NavigationDrawerItem(icon = { Text(icon, fontFamily = icons, fontSize = 18.sp) },
                    label = { Text(name) }, selected = false, modifier = Modifier.padding(horizontal = 12.dp),
                    onClick = {
                        when (name) {
                            "New Chat" -> { Chat.project = null; newChat() }
                            "Chat History" -> screen = "history"
                            "Projects" -> screen = "projects"
                            "Model Manager" -> screen = "models"
                            else -> notice("$name अभी बना नहीं है")
                        }
                        scope.launch { drawer.close() }
                    })
            }
        }
    }) {
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            topBar = {
                Column(Modifier.statusBarsPadding().padding(horizontal = 14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Round(Icons.Default.Menu, "Menu") { scope.launch { drawer.open() } }
                        Image(painterResource(R.drawable.logo), null,
                            Modifier.padding(start = 10.dp).size(32.dp).clip(CircleShape))
                        Text(Chat.project?.name ?: "R7AI", Modifier.weight(1f).padding(start = 8.dp), fontSize = 21.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.primary)
                        Round(Icons.Default.Edit, "New chat") { newChat() }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(false to "बातचीत", true to "Coding").forEach { (code, label) ->
                            FilterChip(selected = Chat.codeMode == code, enabled = !Chat.busy,
                                onClick = { Chat.codeMode = code; Chat.preload(context) }, label = { Text(label) })
                        }
                        Text(Chat.status, fontSize = 12.sp, maxLines = 2)
                    }
                }
            },
            bottomBar = {
                Surface(Modifier.navigationBarsPadding().imePadding().padding(12.dp, 8.dp),
                    shape = RoundedCornerShape(28.dp), shadowElevation = 8.dp) {
                    Row(Modifier.padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Round(Icons.Default.Add, "Attach") { tray = true }
                            DropdownMenu(tray, { tray = false }) {
                                DropdownMenuItem({ Text("Photo") }, { tray = false; photo.launch("image/*") })
                                DropdownMenuItem({ Text("File") }, { tray = false; filePicker.launch(arrayOf("*/*")) })
                            }
                        }
                        TextField(input, { input = it }, Modifier.weight(1f), maxLines = 5,
                            placeholder = { Text(if (image != null) "Photo जुड़ी है" else fileName.ifEmpty { "Ask R7AI…" }) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent))
                        Round(if (Chat.busy) Icons.Default.Close else Icons.AutoMirrored.Filled.Send,
                            if (Chat.busy) "Stop" else "Send", Sun, Ink) {
                            if (Chat.busy) Chat.stop()
                            else if (input.isNotBlank()) {
                                Chat.send(context, input.trim(), image, fileName, fileText)
                                input = ""; image = null; fileName = ""; fileText = ""
                            }
                        }
                    }
                }
            }
        ) { pad ->
            val listState = rememberLazyListState()
            LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
                if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex, 100000)
            }
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp,
                    if (messages.isEmpty()) Alignment.Bottom else Alignment.Top)) {
                if (messages.isEmpty()) {
                    item { Text("What shall we do today?", fontSize = 30.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold) }
                    items(prompts) { p ->
                        Text(p, Modifier.clickable { input = p }.padding(vertical = 9.dp), fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else items(messages) { m ->
                    if (m.me) Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
                        Text("${m.tag} ${m.text}".trim(), Modifier.widthIn(max = 300.dp)
                            .background(Brush.linearGradient(listOf(Teal, Color(0xFF14877C))),
                                RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                            .padding(15.dp, 9.dp), color = Color.White)
                    } else Column(Modifier.fillMaxWidth().clickable {
                        clipboard.setText(AnnotatedString(m.text)); notice("Copy हो गया")
                    }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Reply(m.text)
                        Row {
                            TextButton({ speak(m.text) }) { Text("▶ सुनें") }
                            TextButton({ tts.stop(); Voice.stop() }) { Text("■ रोकें") }
                        }
                    }
                }
            }
        }
    }
}

// code in boxes, long text in short paragraphs
@Composable
private fun Reply(text: String) {
    text.split("```").forEachIndexed { i, part ->
        if (i % 2 == 1) Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), shadowElevation = 2.dp) {
            Text(part.substringAfter('\n').trimEnd(), Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
                fontFamily = FontFamily.Monospace, fontSize = 13.sp, softWrap = false)
        } else part.replace("**", "").split("\n\n").filter { it.isNotBlank() }.forEach { block ->
            val short = if (block.length < 350 || '\n' in block) listOf(block)
                else block.split(Regex("(?<=[।.!?]) ")).chunked(3).map { it.joinToString(" ") }
            short.forEach { Text(it.trim(), lineHeight = 25.sp) }
        }
    }
}

@Composable
private fun Round(icon: ImageVector, label: String,
                  color: Color = MaterialTheme.colorScheme.surface,
                  tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Surface(onClick, Modifier.size(44.dp), shape = CircleShape, color = color,
        contentColor = tint, shadowElevation = 4.dp) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(20.dp)) }
    }
}
