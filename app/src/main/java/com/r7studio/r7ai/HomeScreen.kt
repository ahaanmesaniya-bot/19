@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.r7studio.r7ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import android.net.Uri
import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlinx.coroutines.launch

private val sections = listOf("Search Chats", "Projects", "File Manager",
    "Model Manager", "Allow permissions", "Chat History", "Settings")
private val prompts = listOf("Help me make an HTML5 game",
    "Explain my Kotlin error", "Check this screenshot")

@Composable
fun HomeScreen() {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    fun notice(text: String) { scope.launch { snack.showSnackbar(text) } }
    val messages = Chat.messages
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val tts = remember { TextToSpeech(context.applicationContext) {} }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    fun speak(text: String) {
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
    var menu by remember { mutableStateOf(false) }
    var tray by remember { mutableStateOf(false) }
    var showModels by rememberSaveable { mutableStateOf(false) }

    fun newChat() { Chat.stop(); messages.clear(); input = ""; image = null }

    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    if (showModels) { ModelManagerScreen { showModels = false }; return }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Text("R7AI", Modifier.padding(24.dp), style = MaterialTheme.typography.headlineSmall)
            LazyColumn {
                items(listOf("New Chat") + sections) { name ->
                    NavigationDrawerItem(label = { Text(name) }, selected = false, onClick = {
                        if (name == "New Chat") newChat() else if (name == "Model Manager") showModels = true else notice("$name अभी बना नहीं है")
                        scope.launch { drawer.close() }
                    }, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
        }
    }) {
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            topBar = {
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(14.dp, 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Round(Icons.Default.Menu, "Menu") { scope.launch { drawer.open() } }
                    Row(Modifier.weight(1f).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.logo), null,
                            Modifier.size(32.dp).clip(CircleShape))
                        Text("R7AI", Modifier.padding(start = 8.dp), fontSize = 21.sp,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Round(Icons.Default.Edit, "New chat") { newChat() }
                    Spacer(Modifier.width(6.dp))
                    Box {
                        Round(Icons.Default.MoreVert, "More") { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            listOf("Projects", "Allow permissions").forEach { n ->
                                DropdownMenuItem({ Text(n) }, { menu = false; notice("$n अभी बना नहीं है") })
                            }
                        }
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
                                listOf("Camera", "Photo", "File").forEach { n ->
                                    DropdownMenuItem({ Text(n) }, { tray = false
                                        if (n == "Photo") photo.launch("image/*") else notice("$n अभी उपलब्ध नहीं") })
                                }
                            }
                        }
                        TextField(input, { input = it }, Modifier.weight(1f),
                            placeholder = { Text(if (image == null) "Ask R7AI…" else "Photo जुड़ी है, सवाल लिखें") }, maxLines = 5,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent))
                        Round(if (Chat.busy) Icons.Default.Close else Icons.AutoMirrored.Filled.Send,
                            if (Chat.busy) "Stop" else "Send", Sun, Ink) {
                            if (Chat.busy) Chat.stop()
                            else if (input.isNotBlank()) {
                                Chat.send(context, input.trim(), image); input = ""; image = null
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
                    item {
                        Text("What shall we do today?", fontSize = 30.sp, lineHeight = 39.sp,
                            fontWeight = FontWeight.Bold)
                    }
                    items(prompts) { p ->
                        Text(p, Modifier.clickable { input = p }.padding(vertical = 9.dp),
                            fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else items(messages) { m ->
                    Box(Modifier.fillMaxWidth(), if (m.me) Alignment.CenterEnd else Alignment.CenterStart) {
                        if (!m.me) Column { Text(m.text, Modifier.clickable {
                            clipboard.setText(AnnotatedString(m.text)); notice("Copy हो गया")
                        }.padding(4.dp))
                            Row {
                                TextButton({ speak(m.text) }) { Text("▶ सुनें") }
                                TextButton({ tts.stop(); Voice.stop() }) { Text("■ रोकें") }
                            } } else Text((if (m.image) "[Photo] " else "") + m.text, Modifier.widthIn(max = 300.dp)
                            .background(Brush.linearGradient(listOf(Teal, Color(0xFF14877C))),
                                RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                            .padding(15.dp, 9.dp), color = Color.White)
                    }
                }
            }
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
