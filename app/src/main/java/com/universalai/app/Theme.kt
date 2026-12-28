package com.universalai.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private val Dark = darkColorScheme(
    primary = Color(0xFFA796FF), onPrimary = Color(0xFF1B0F5C),
    primaryContainer = Color(0xFF3B2F8F), onPrimaryContainer = Color(0xFFE6E0FF),
    secondary = Color(0xFF4FD8EB), onSecondary = Color(0xFF00363D),
    background = Color(0xFF0E1015), onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF14171E), onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF212633), onSurfaceVariant = Color(0xFFB4B9C6),
    error = Color(0xFFFF8A80), errorContainer = Color(0xFF5A1F1F), onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF444B5C),
)
private val Light = lightColorScheme(
    primary = Color(0xFF5B3DF5), onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E0FF), onPrimaryContainer = Color(0xFF1B0F5C),
    secondary = Color(0xFF00727F), onSecondary = Color.White,
    background = Color(0xFFF7F7FB), onBackground = Color(0xFF16181F),
    surface = Color.White, onSurface = Color(0xFF16181F),
    surfaceVariant = Color(0xFFECEDF4), onSurfaceVariant = Color(0xFF4A4F5E),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    outline = Color(0xFFB8BCCB),
)

@Composable
fun UaiTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}

fun tierColor(t: Tier): Color = when (t) {
    Tier.FREE -> Color(0xFF2E9E5B)
    Tier.PRO -> Color(0xFF7C5CF0)
    Tier.PAID -> Color(0xFFC77D00)
    Tier.PREVIEW -> Color(0xFF1E88E5)
}

private fun vec(name: String, path: String, vp: Float = 24f, eo: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, vp, vp)
        .addPath(PathParser().parsePathString(path).toNodes(),
            pathFillType = if (eo) PathFillType.EvenOdd else PathFillType.NonZero, fill = SolidColor(Color.Black)).build()

object Ic {
    val Mic = vec("mic", "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z")
    val Copy = vec("copy", "M16,1L4,1c-1.1,0 -2,0.9 -2,2v14h2L4,3h12L16,1zM19,5L8,5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2L21,7c0,-1.1 -0.9,-2 -2,-2zM19,21L8,21L8,7h11v14z")
    val History = vec("history", "M13,3c-4.97,0 -9,4.03 -9,9L1,12l3.89,3.89 0.07,0.14L9,12L6,12c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08L13.5,8L12,8z")
    val Stop = vec("stop", "M6,6h12v12H6z")
    val Pause = vec("pause", "M6,19h4L10,5L6,5v14zM14,5v14h4L18,5h-4z")
    val Volume = vec("volume", "M3,9v6h4l5,5L12,4L7,9L3,9zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z")
    val Tune = vec("tune", "M3,17v2h6v-2L3,17zM3,5v2h10L13,5L3,5zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2L3,11v2h4v2h2L9,9L7,9zM21,13v-2L11,11v2h10zM15,9h2L17,7h4L21,5h-4L17,3h-2v6z")
    val Paste = vec("paste", "M19,2h-4.18C14.4,0.84 13.3,0 12,0c-1.3,0 -2.4,0.84 -2.82,2L5,2c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2L21,4c0,-1.1 -0.9,-2 -2,-2zM12,2c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM19,20L5,20L5,4h2v3h10L17,4h2v16z")
    val Key = vec("key", "M12.65,10C11.83,7.67 9.61,6 7,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6c2.61,0 4.83,-1.67 5.65,-4H17v4h4v-4h2v-4H12.65zM7,14c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z")
    val Link = vec("link", "M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z")
    val AppMark = vec("mark", "M4.5,2.5h15a2.5,2.5 0,0 1,2.5 2.5v9.5a2.5,2.5 0,0 1,-2.5 2.5H11L6.5,21.5V17h-2A2.5,2.5 0,0 1,2 14.5V5a2.5,2.5 0,0 1,2.5 -2.5zM12,5.5c0.4,2.6 1.1,3.3 3.7,3.7c-2.6,0.4 -3.3,1.1 -3.7,3.7c-0.4,-2.6 -1.1,-3.3 -3.7,-3.7c2.6,-0.4 3.3,-1.1 3.7,-3.7z", eo = true)
}
