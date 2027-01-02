package com.r7studio.r7ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
private fun Page(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.systemBarsPadding().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                TextButton(onBack) { Text("← वापस") }
                Text(title, style = MaterialTheme.typography.headlineSmall)
            }
            content()
        }
    }
}

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    var all by remember { mutableStateOf(Store.chats(c)) }
    var find by remember { mutableStateOf("") }
    Page("Chat History", onBack) {
        item { OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), label = { Text("Chat खोजें") }) }
        items(all.filter { it.body.toString().contains(find, true) }) { s ->
            Card(Modifier.fillMaxWidth().clickable { Chat.open(c, s); onBack() }) {
                Row(Modifier.padding(12.dp)) {
                    Text(s.title, Modifier.weight(1f))
                    TextButton({ Store.delete(c, s.id); all = Store.chats(c) }) { Text("हटाएँ") }
                }
            }
        }
    }
}

@Composable
fun ProjectScreen(onBack: () -> Unit) {
    val c = LocalContext.current
    var all by remember { mutableStateOf(Store.projects(c)) }
    var editing by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    fun update(list: List<Project>) { Store.saveProjects(c, list); all = list }
    Page("Projects", onBack) {
        item {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Project का नाम") })
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Project के निर्देश") })
            Button({
                val p = Project(editing.ifEmpty { Store.newId() }, name.trim(), note)
                update(all.filter { it.id != p.id } + p)
                if (Chat.project?.id == p.id) Chat.project = p
                editing = ""; name = ""; note = ""
            }, enabled = name.isNotBlank()) { Text(if (editing.isEmpty()) "बनाएँ" else "सेव करें") }
        }
        items(all) { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton({ Chat.newChat(); Chat.project = p; onBack() }) { Text("नई chat") }
                        TextButton({ editing = p.id; name = p.name; note = p.note }) { Text("बदलें") }
                        TextButton({
                            update(all - p)
                            if (Chat.project?.id == p.id) Chat.project = null
                        }) { Text("हटाएँ") }
                    }
                    Store.chats(c).filter { it.project == p.id }.forEach { s ->
                        TextButton({ Chat.open(c, s); onBack() }) { Text("💬 " + s.title) }
                    }
                }
            }
        }
    }
}
