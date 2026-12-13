package dev.ohlaugh.watchdogs.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.ohlaugh.watchdogs.core.Category

// Paleta: prawie czarne tło, białe/szare kropki i jeden fioletowy akcent.
// Zmieniasz tu – zmienia się cała aplikacja. (Nazwy zmiennych zostały z pierwszej wersji.)
val Bg = Color(0xFF08080A)
val Panel = Color(0xFF0F0F12)
val PanelHi = Color(0xFF16161B)
val Neon = Color(0xFFEDEDF2)          // główny kolor: złamana biel
val NeonDim = Color(0xFF26262E)       // ramki, siatka
val Accent = Color(0xFF7B61FF)        // fiolet
val Warn = Color(0xFFFFB547)
val Ok = Color(0xFF3DDC84)
val Bad = Color(0xFFFF4D6A)
val Muted = Color(0xFF7A7A86)
val TextHi = Color(0xFFEDEDF2)

fun categoryColor(c: Category): Color = when (c) {
    Category.TRACKER -> Bad
    Category.PHONE -> Color(0xFF9E8CFF)
    Category.AUDIO -> Color(0xFF5CE1E6)
    Category.WEARABLE -> Ok
    Category.COMPUTER -> Color(0xFF8C9EFF)
    Category.TV_MEDIA -> Warn
    Category.SMART_HOME -> Color(0xFFB388FF)
    Category.CAR -> Color(0xFFFF8A65)
    Category.BEACON -> Color(0xFFFFEE58)
    Category.UNKNOWN -> Muted
}

private val colors = darkColorScheme(
    primary = Neon,
    onPrimary = Bg,
    secondary = Accent,
    background = Bg,
    onBackground = TextHi,
    surface = Bg,
    onSurface = TextHi,
    surfaceVariant = Panel,
    onSurfaceVariant = Muted,
    outline = NeonDim,
    error = Bad,
)

private val mono = FontFamily.Monospace
private val sans = FontFamily.SansSerif
// Nagłówki: duży, lekki sans. Etykiety i dane: monospace, wersaliki, rozstrzelone.
private val typography = Typography(
    displaySmall = TextStyle(fontFamily = sans, fontSize = 40.sp, fontWeight = FontWeight.Light),
    headlineMedium = TextStyle(fontFamily = sans, fontSize = 30.sp, fontWeight = FontWeight.Normal),
    titleLarge = TextStyle(fontFamily = sans, fontSize = 22.sp, fontWeight = FontWeight.Normal),
    titleMedium = TextStyle(fontFamily = mono, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp),
    bodyLarge = TextStyle(fontFamily = sans, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = sans, fontSize = 14.sp),
    bodySmall = TextStyle(fontFamily = mono, fontSize = 11.sp),
    labelLarge = TextStyle(fontFamily = mono, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp),
    labelSmall = TextStyle(fontFamily = mono, fontSize = 10.sp, letterSpacing = 1.2.sp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
