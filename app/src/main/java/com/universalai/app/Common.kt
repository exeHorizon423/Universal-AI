@file:OptIn(ExperimentalMaterial3Api::class)

package com.universalai.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun openUrl(ctx: Context, url: String, inApp: Boolean) {
    val uri = Uri.parse(url)
    try {
        if (inApp) CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(ctx, uri)
        else ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Official provider logo, shown unmodified on a neutral light tile so it stays visible in dark mode. */
@Composable
fun ProviderLogo(p: Provider, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(p.logo), contentDescription = p.title, modifier = Modifier.padding(size / 6).fillMaxSize())
    }
}

@Composable
fun AppLogo(size: Dp = 48.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4))
            .background(Brush.linearGradient(listOf(Color(0xFF5B3DF5), Color(0xFF12B5CB)))),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(Ic.AppMark, null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
    }
}

@Composable
fun TierChip(t: Tier) {
    Text(
        t.label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(tierColor(t)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun StatusChip(state: KeyState) {
    val (txt, col) = when (state) {
        KeyState.NONE -> "No key" to MaterialTheme.colorScheme.outline
        KeyState.UNVERIFIED -> "Not verified" to Color(0xFFC77D00)
        KeyState.CHECKING -> "Checking…" to Color(0xFF1E88E5)
        KeyState.VERIFIED -> "Verified" to Color(0xFF2E9E5B)
        KeyState.FAILED -> "Failed" to MaterialTheme.colorScheme.error
    }
    Row(
        Modifier.clip(CircleShape).background(col.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(col))
        Spacer(Modifier.width(6.dp))
        Text(txt, color = col, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun UaiTopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { androidx.compose.material3.Icon(Icons.Filled.ArrowBack, "Back") }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
fun LinkRow(ctx: Context, l: DocLink) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(l.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(l.url.removePrefix("https://"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        TextButton(onClick = { openUrl(ctx, l.url, true) }) { Text("In-app") }
        TextButton(onClick = { openUrl(ctx, l.url, false) }) { Text("Browser") }
    }
}

@Composable
fun DirectorySection(ctx: Context) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp)) {
            Text("Official model lists and pricing pages. Prices change often, so check them here before heavy use.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Provider.entries.forEach { p ->
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProviderLogo(p, 28.dp); Spacer(Modifier.width(8.dp))
                    Text(p.title, fontWeight = FontWeight.SemiBold)
                }
                p.docs.forEach { LinkRow(ctx, it) }
            }
        }
    }
}
