package com.orbssexp.phonecam.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.orbssexp.phonecam.R

val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

private val Bg = Color(0xFF0E0E0F)
private val Surface = Color(0xFF1A1A1C)
private val Accent = Color(0xFFE8872B)

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1A1000),
    background = Bg,
    onBackground = Color(0xFFECECEE),
    surface = Bg,
    onSurface = Color(0xFFECECEE),
    surfaceVariant = Surface,
    onSurfaceVariant = Color(0xFFA8A8AE),
    outline = Color(0xFF3A3A3E),
    error = Color(0xFFFF7A70),
)

private fun mono(size: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = PlexMono, fontWeight = weight, fontSize = size.sp, lineHeight = (size * 1.4).sp)

private val Type = Typography(
    headlineMedium = mono(24, FontWeight.SemiBold),
    titleMedium = mono(16, FontWeight.Medium),
    bodyLarge = mono(15),
    bodyMedium = mono(14),
    bodySmall = mono(12),
    labelLarge = mono(14, FontWeight.Medium),
)

@Composable
fun PhoneCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
