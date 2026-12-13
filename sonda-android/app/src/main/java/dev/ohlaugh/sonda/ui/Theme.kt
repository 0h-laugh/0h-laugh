package dev.ohlaugh.sonda.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

val Amber = Color(0xFFFF9D2E)
val AmberDim = Color(0xFFA8641A)
val Bg = Color(0xFF0B0B0B)
val Panel = Color(0xFF151515)
val Muted = Color(0xFF9B8F82)
val Ok = Color(0xFF7BD88F)
val Bad = Color(0xFFFF6B6B)

private val colors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF1A1006),
    secondary = AmberDim,
    background = Bg,
    onBackground = Color(0xFFF2E6D8),
    surface = Bg,
    onSurface = Color(0xFFF2E6D8),
    surfaceVariant = Panel,
    onSurfaceVariant = Muted,
    error = Bad,
)

private val mono = FontFamily.Monospace
private val typography = Typography(
    titleLarge = TextStyle(fontFamily = mono, fontSize = 20.sp, letterSpacing = 3.sp),
    titleMedium = TextStyle(fontFamily = mono, fontSize = 15.sp),
    bodyMedium = TextStyle(fontFamily = mono, fontSize = 13.sp),
    bodySmall = TextStyle(fontFamily = mono, fontSize = 11.sp),
    labelLarge = TextStyle(fontFamily = mono, fontSize = 14.sp),
)

@Composable
fun SondaTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
