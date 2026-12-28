package com.universalai.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val st = (application as UaiApp).state
        setContent {
            UaiTheme(st.theme) {
                val ctx = LocalContext.current
                var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    if (ok) pending?.invoke() else st.say("Microphone permission denied.")
                    pending = null
                }
                val requestMic: (() -> Unit) -> Unit = { action ->
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
                    else { pending = action; launcher.launch(Manifest.permission.RECORD_AUDIO) }
                }
                LaunchedEffect(st.toast) {
                    st.toast?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); st.toast = null }
                }
                BackHandler(enabled = st.stack.size > 1) { if (st.screen == Screen.Chat) st.stopVoice(); st.back() }
                Box(Modifier.fillMaxSize().then(Modifier)) {
                    Scaffold(containerColor = MaterialTheme.colorScheme.background) { _ ->
                        when (st.screen) {
                            Screen.Dashboard -> DashboardScreen(st)
                            Screen.Chat -> ChatScreen(st, requestMic)
                            Screen.Models -> ModelsScreen(st)
                            Screen.History -> HistoryScreen(st)
                            Screen.Settings -> SettingsScreen(st)
                            Screen.Keys -> KeysScreen(st)
                            Screen.Directory -> DirectoryScreen(st)
                        }
                    }
                }
            }
        }
    }
}
