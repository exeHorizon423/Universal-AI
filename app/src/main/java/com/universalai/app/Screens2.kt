@file:OptIn(ExperimentalMaterial3Api::class)

package com.universalai.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

@Composable
private fun MiniIcon(icon: ImageVector, desc: String, tint: androidx.compose.ui.graphics.Color? = null, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Icon(icon, desc, Modifier.size(18.dp), tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun RichText(text: String, color: androidx.compose.ui.graphics.Color) {
    val parts = text.split("```")
    Column {
        parts.forEachIndexed { i, p ->
            if (i % 2 == 1) {
                val code = p.substringAfter('\n', p).trimEnd()
                Text(code, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = color,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp))
                        .background(color.copy(alpha = 0.10f)).padding(8.dp))
            } else if (p.isNotBlank()) Text(p.trim('\n'), color = color)
        }
    }
}

@Composable
fun ChatScreen(st: AppState, requestMic: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    val last = st.messages.lastOrNull()
    LaunchedEffect(st.messages.size, (last?.text?.length ?: 0) / 40) {
        if (st.messages.isNotEmpty()) list.scrollToItem(st.messages.lastIndex)
    }
    var editing by remember { mutableStateOf<Msg?>(null) }
    val model = st.chatModel
    val locked = model == null || !st.unlocked(model.provider)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        model?.let { ProviderLogo(it.provider, 28.dp); Spacer(Modifier.width(8.dp)) }
                        Column {
                            Text(st.chatTitle, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                            Text(model?.name ?: "No model selected", maxLines = 1, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = { st.stopVoice(); st.back() }) { Icon(Icons.Filled.ArrowBack, "Back") } },
                actions = {
                    TextButton(onClick = { st.pickForCurrentChat = true; st.go(Screen.Models) }) { Text("Model") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            if (locked) {
                Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (model == null) "Choose a model to start chatting." else "${model.provider.title} key is not verified.",
                            Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = {
                            if (model == null) { st.pickForCurrentChat = true; st.go(Screen.Models) } else st.go(Screen.Keys)
                        }) { Text(if (model == null) "Models" else "Keys") }
                    }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(12.dp, 8.dp)) {
                if (st.messages.isEmpty()) item {
                    Text("Say something to ${model?.name ?: "your model"}.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp))
                }
                items(st.messages, key = { it.id }) { m ->
                    Bubble(st, m, isLast = m.id == last?.id, onEdit = { editing = m }, ctx = ctx)
                }
            }
            if (st.ttsState != Tts.State.IDLE) TtsBar(st)
            InputBar(st, requestMic, locked)
        }
    }
    editing?.let { m ->
        var t by remember(m.id) { mutableStateOf(m.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit message") },
            text = {
                Column {
                    OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), maxLines = 8)
                    Text("Later messages are removed and the reply is regenerated.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { st.editUser(m.id, t); editing = null }) { Text("Resend") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Bubble(st: AppState, m: Msg, isLast: Boolean, onEdit: () -> Unit, ctx: Context) {
    val user = m.role == Role.USER
    val cs = MaterialTheme.colorScheme
    val bg = when { m.error -> cs.errorContainer; user -> cs.primaryContainer; else -> cs.surfaceVariant }
    val fg = when { m.error -> cs.onErrorContainer; user -> cs.onPrimaryContainer; else -> cs.onSurface }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
        Column(Modifier.widthIn(max = 560.dp).clip(RoundedCornerShape(16.dp)).background(bg).padding(12.dp)) {
            if (m.text.isEmpty() && st.streaming && isLast) LinearProgressIndicator(Modifier.width(60.dp))
            else SelectionContainer { RichText(m.text, fg) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniIcon(Ic.Copy, "Copy") {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("message", m.text)); st.say("Copied")
            }
            if (!user && !m.error && m.text.isNotEmpty()) {
                val active = st.speakingId == m.id
                MiniIcon(if (active && st.ttsState == Tts.State.SPEAKING) Ic.Pause else Ic.Volume, "Speak") { st.speakMessage(m) }
            }
            if (user && !st.streaming) MiniIcon(Icons.Filled.Edit, "Edit") { onEdit() }
            if (isLast && !user && !st.streaming) MiniIcon(Icons.Filled.Refresh, if (m.error) "Retry" else "Regenerate") { st.regenerate() }
            if (!st.streaming) MiniIcon(Icons.Filled.Delete, "Delete") { st.deleteMessage(m.id) }
        }
    }
}

@Composable
private fun TtsBar(st: AppState) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (st.ttsState == Tts.State.SPEAKING) st.tts.pause() else st.tts.resume() }) {
            Icon(if (st.ttsState == Tts.State.SPEAKING) Ic.Pause else Icons.Filled.PlayArrow, "Play/Pause")
        }
        IconButton(onClick = { st.ttsStop() }) { Icon(Ic.Stop, "Stop") }
        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
            FilterChip(selected = st.speed == s, onClick = { st.setSpeedValue(s) }, label = { Text("${s}x", fontSize = 11.sp) },
                modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

@Composable
private fun InputBar(st: AppState, requestMic: (() -> Unit) -> Unit, locked: Boolean) {
    Column(Modifier.fillMaxWidth().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = false, onClick = { st.setStt(if (st.sttLang == "bn") "en" else "bn") },
                label = { Text(if (st.sttLang == "bn") "বাংলা" else "English", fontSize = 12.sp) })
            Spacer(Modifier.width(6.dp))
            FilterChip(selected = st.voiceMode, onClick = { requestMic { st.toggleVoiceMode() } },
                leadingIcon = { Icon(Ic.Volume, null, Modifier.size(16.dp)) },
                label = { Text(if (st.voiceMode) "Voice mode ON" else "Voice mode", fontSize = 12.sp) })
            if (st.listening) Text("  Listening…", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            IconButton(onClick = { requestMic { st.toggleDictation() } }, enabled = !st.voiceMode) {
                Icon(Ic.Mic, "Dictate", tint = if (st.listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            OutlinedTextField(
                st.input, { st.input = it }, Modifier.weight(1f), maxLines = 5,
                placeholder = { Text("Message") }, shape = RoundedCornerShape(20.dp),
            )
            Spacer(Modifier.width(4.dp))
            if (st.streaming) {
                FilledIconButton(onClick = { st.stopGeneration() }) { Icon(Ic.Stop, "Stop") }
            } else {
                FilledIconButton(onClick = { st.send(st.input) }, enabled = st.input.isNotBlank() && !locked) {
                    Icon(Icons.Filled.Send, "Send")
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(st: AppState) {
    LaunchedEffect(Unit) { st.refreshHistory() }
    var rename by remember { mutableStateOf<ChatMeta?>(null) }
    var del by remember { mutableStateOf<ChatMeta?>(null) }
    val q = st.historyQuery.trim().lowercase()
    val shown = if (q.isEmpty()) st.history.toList()
    else st.history.filter { it.title.lowercase().contains(q) || it.blob.contains(q) }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Scaffold(topBar = { UaiTopBar("History", { st.back() }) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(st.historyQuery, { st.historyQuery = it }, Modifier.fillMaxWidth().padding(12.dp),
                leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text("Search conversations") },
                singleLine = true, shape = RoundedCornerShape(20.dp))
            if (shown.isEmpty()) Text(if (q.isEmpty()) "No conversations yet." else "No matches.",
                Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.id }) { c ->
                    val p = Provider.fromKey(c.provider)
                    Row(Modifier.fillMaxWidth().clickable { st.openChat(c.id) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (p != null) ProviderLogo(p, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.title, maxLines = 1, fontWeight = FontWeight.Medium)
                            Text("${c.modelName} · ${c.count} msgs · ${df.format(Date(c.updated))}", maxLines = 1,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        MiniIcon(Icons.Filled.Edit, "Rename") { rename = c }
                        MiniIcon(Icons.Filled.Delete, "Delete") { del = c }
                    }
                }
            }
        }
    }
    rename?.let { c ->
        var t by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(onDismissRequest = { rename = null }, title = { Text("Rename chat") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { st.renameChat(c.id, t); rename = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } })
    }
    del?.let { c ->
        AlertDialog(onDismissRequest = { del = null }, title = { Text("Delete chat?") },
            text = { Text("\"${c.title}\" will be removed from this device.") },
            confirmButton = { TextButton(onClick = { st.deleteChat(c.id); del = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { del = null }) { Text("Cancel") } })
    }
}

@Composable
fun SettingsScreen(st: AppState) {
    val ctx = LocalContext.current
    var confirmHist by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }
    val size = remember(st.history.size) { st.store.sizeBytes() }
    LaunchedEffect(Unit) { st.refreshHistory() }
    Scaffold(topBar = { UaiTopBar("Settings", { st.back() }) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item {
                SectionTitle("Appearance")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (k, l) ->
                        FilterChip(selected = st.theme == k, onClick = { st.setThemeMode(k) }, label = { Text(l) })
                    }
                }
                SectionTitle("API management")
                OutlinedButton(onClick = { st.go(Screen.Keys) }, Modifier.fillMaxWidth()) { Text("Gemini · ChatGPT · Claude keys") }
                SectionTitle("Model Directory & Pricing")
                OutlinedButton(onClick = { st.go(Screen.Directory) }, Modifier.fillMaxWidth()) { Text("Open official model and pricing links") }
                SectionTitle("Voice settings")
                Text("Speech-to-text language", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(st.sttLang == "bn", { st.setStt("bn") }, { Text("বাংলা") })
                    FilterChip(st.sttLang == "en", { st.setStt("en") }, { Text("English") })
                }
                Text("Text-to-speech language", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(st.ttsLang == "auto", { st.setTts("auto") }, { Text("Auto") })
                    FilterChip(st.ttsLang == "bn", { st.setTts("bn") }, { Text("বাংলা") })
                    FilterChip(st.ttsLang == "en", { st.setTts("en") }, { Text("English") })
                }
                Text("Speech speed: ${"%.2f".format(st.speed)}x", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                Slider(st.speed, { st.setSpeedValue((Math.round(it * 20) / 20f)) }, valueRange = 0.5f..2f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        st.tts.speak(if (st.ttsLang == "bn") "এটি একটি পরীক্ষা।" else "This is a voice test.", st.ttsLang, st.speed)
                    }) { Text("Test voice") }
                    OutlinedButton(onClick = {
                        runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { st.say("System voice settings not available.") }
                    }) { Text("Voice data") }
                }
                Text("Speech uses the voice engines built into Android. Offline use and Bengali depend on the engine and language packs installed on your device.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp))
                SectionTitle("Language settings")
                Text("Chat language follows what you type or speak. Choose the voice languages above.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SectionTitle("Chat history")
                Text("${st.history.size} conversations")
                OutlinedButton(onClick = { st.go(Screen.History) }) { Text("Open history") }
                OutlinedButton(onClick = { confirmHist = true }) { Text("Delete all chats") }
                SectionTitle("Privacy and storage")
                Text("Chats are stored only on this device (${size / 1024} KB). API keys are encrypted with the Android Keystore. " +
                    "Messages are sent only to the provider you pick for that chat.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { confirmAll = true }) { Text("Erase all data and keys") }
            }
        }
    }
    if (confirmHist) AlertDialog(onDismissRequest = { confirmHist = false }, title = { Text("Delete all chats?") },
        confirmButton = { TextButton(onClick = { st.deleteAllChats(); confirmHist = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmHist = false }) { Text("Cancel") } })
    if (confirmAll) AlertDialog(onDismissRequest = { confirmAll = false }, title = { Text("Erase everything?") },
        text = { Text("Chats, API keys and settings are removed from this device.") },
        confirmButton = { TextButton(onClick = { st.wipeEverything(); confirmAll = false }) { Text("Erase") } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel") } })
}
