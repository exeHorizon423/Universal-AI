@file:OptIn(ExperimentalMaterial3Api::class)

package com.universalai.app

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun DashboardScreen(st: AppState) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Provider.entries.forEach { st.ensureModels(it) } }
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 28.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLogo(52.dp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Universal AI", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Gemini · ChatGPT · Claude", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val c = if (st.online) "Online" to androidx.compose.ui.graphics.Color(0xFF2E9E5B)
                else "Offline" to MaterialTheme.colorScheme.error
                Text(c.first, color = c.second, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("New Chat", Icons.Filled.Add, Modifier.weight(1f)) { st.newChat(null) }
                ActionTile("Models", Ic.Tune, Modifier.weight(1f)) { st.pickForCurrentChat = false; st.go(Screen.Models) }
                ActionTile("History", Ic.History, Modifier.weight(1f)) { st.go(Screen.History) }
                ActionTile("Settings", Icons.Filled.Settings, Modifier.weight(1f)) { st.go(Screen.Settings) }
            }
        }
        items(Provider.entries.toList(), key = { it.key }) { p -> ProviderCard(st, p) }
        item {
            SectionTitle("Model Directory & Pricing")
            DirectorySection(ctx)
        }
    }
}

@Composable
private fun ActionTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun ProviderCard(st: AppState, p: Provider) {
    val state = st.keyState[p] ?: KeyState.NONE
    val list = st.models[p]
    Card(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderLogo(p, 40.dp); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (state) {
                            KeyState.VERIFIED -> list?.let { "${it.size} models available" } ?: "Loading models…"
                            KeyState.NONE -> "Add an API key to unlock models"
                            KeyState.CHECKING -> "Verifying key…"
                            KeyState.UNVERIFIED -> "Verify the key to unlock models"
                            KeyState.FAILED -> "Key check failed"
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusChip(state)
            }
            if (state == KeyState.VERIFIED && list != null) {
                Spacer(Modifier.height(8.dp))
                list.take(4).forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable { st.newChat(m) }.padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(m.name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(6.dp)); TierChip(m.tier)
                    }
                }
            } else if (state == KeyState.FAILED || st.keyMessage[p] != null) {
                Text(st.keyMessage[p] ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state == KeyState.VERIFIED) {
                    Button(onClick = { st.pickForCurrentChat = false; st.go(Screen.Models) }) { Text("All models") }
                    OutlinedButton(onClick = { st.go(Screen.Keys) }) { Text("API key") }
                } else {
                    Button(onClick = { st.go(Screen.Keys) }) { Text(if (state == KeyState.NONE) "Add API key" else "Manage key") }
                }
            }
        }
    }
}

@Composable
fun ModelsScreen(st: AppState) {
    LaunchedEffect(Unit) { Provider.entries.forEach { st.ensureModels(it) } }
    val ctx = LocalContext.current
    Scaffold(
        topBar = { UaiTopBar(if (st.pickForCurrentChat) "Choose model for this chat" else "Model Selector", { st.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp)) {
            Provider.entries.forEach { p ->
                val state = st.keyState[p] ?: KeyState.NONE
                val list = st.models[p]
                item(key = "h_" + p.key) {
                    Row(Modifier.padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProviderLogo(p, 32.dp); Spacer(Modifier.width(8.dp))
                        Text(p.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (state == KeyState.VERIFIED) {
                            if (st.refreshing[p] == true) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else IconButton(onClick = { st.refreshModels(p) }) { Icon(Icons.Filled.Refresh, "Refresh models") }
                        }
                    }
                }
                if (state != KeyState.VERIFIED) {
                    item(key = "l_" + p.key) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(10.dp))
                                Text("Locked until your API key is verified.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { st.go(Screen.Keys) }) { Text("Add key") }
                            }
                        }
                    }
                } else if (list == null) {
                    item(key = "w_" + p.key) { Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    items(list, key = { it.provider.key + it.id }) { m ->
                        Card(
                            onClick = { st.chooseModel(m) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(m.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 2)
                                    Spacer(Modifier.width(6.dp)); TierChip(m.tier)
                                }
                                Text(m.id, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Available to your key · " + m.detail + " · pricing: see official page",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item(key = "p_" + p.key) {
                        TextButton(onClick = { openUrl(ctx, p.docs[1].url, true) }) { Text("Open ${p.title} pricing") }
                    }
                }
            }
            item {
                Text("Labels are derived from official model IDs (FREE / PRO / PREVIEW for Gemini, PAID for OpenAI and Claude). " +
                    "The provider APIs do not publish prices, so use the official pricing pages in Settings → Model Directory.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

@Composable
fun KeysScreen(st: AppState) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = { UaiTopBar("API management", { st.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                Text("Keys are encrypted with the Android Keystore and never leave your device except to call the provider you chose. " +
                    "No Google sign-in is used.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(Provider.entries.toList(), key = { it.key }) { p ->
                val state = st.keyState[p] ?: KeyState.NONE
                var confirm by remember { mutableStateOf(false) }
                Card(
                    Modifier.fillMaxWidth().padding(top = 14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProviderLogo(p, 36.dp); Spacer(Modifier.width(10.dp))
                            Text(p.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                            StatusChip(state)
                        }
                        if (state != KeyState.NONE) {
                            Text("Key: " + st.vault.masked(p), fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        }
                        st.keyMessage[p]?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRowButtons {
                            OutlinedButton(onClick = { openUrl(ctx, p.keyUrl, false) }) { Icon(Ic.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Get key") }
                            Button(onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                                if (t.isNullOrBlank()) st.say("Clipboard is empty. Copy your key first.") else st.saveKey(p, t)
                            }) { Icon(Ic.Paste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Paste") }
                            if (state != KeyState.NONE) {
                                FilledTonalButton(onClick = { st.verify(p) }, enabled = state != KeyState.CHECKING) { Text("Verify") }
                                OutlinedButton(onClick = { confirm = true }) { Text("Remove") }
                            }
                        }
                    }
                }
                if (confirm) AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Remove ${p.title} key?") },
                    text = { Text("The key is deleted from this device and the models lock again.") },
                    confirmButton = { TextButton(onClick = { st.removeKey(p); confirm = false }) { Text("Remove") } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
                )
            }
        }
    }
}

@Composable
fun FlowRowButtons(content: @Composable () -> Unit) {
    // Two-per-row friendly: wrap using a simple Column of Rows is overkill; Row with scroll-free weights is enough.
    Row(
        Modifier.fillMaxWidth().horizontalScrollCompat(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
fun Modifier.horizontalScrollCompat(): Modifier =
    this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
fun DirectoryScreen(st: AppState) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = { UaiTopBar("Model Directory & Pricing", { st.back() }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item { DirectorySection(ctx) }
        }
    }
}
