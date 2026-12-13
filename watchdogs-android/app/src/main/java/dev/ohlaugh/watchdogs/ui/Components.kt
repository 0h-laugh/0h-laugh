package dev.ohlaugh.watchdogs.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Jeden wiersz "etykieta: wartość". mono = wartość to dane (hex) – pokaż neonem. */
data class Line(val label: String, val value: String, val mono: Boolean = false, val color: Color? = null)

/** Karta z tytułem, wierszami i opcjonalną notatką edukacyjną. */
data class Section(val title: String, val lines: List<Line>, val note: String? = null, val color: Color? = null) {
    fun asText(): String = buildString {
        appendLine("== $title ==")
        lines.forEach { appendLine("${it.label}: ${it.value}") }
    }
}

/** Linie skanowania jak na starym monitorze CRT. */
fun Modifier.scanlines(alpha: Float = 0.16f): Modifier = drawWithContent {
    drawContent()
    var y = 0f
    val step = 3.dp.toPx()
    while (y < size.height) {
        drawLine(Color.Black.copy(alpha = alpha), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += step
    }
}

/** Panel: ciemne tło, cienka ramka, tytuł monospace z kwadracikiem ■ w kolorze statusu. */
@Composable
fun HudPanel(
    title: String? = null,
    modifier: Modifier = Modifier,
    color: Color = NeonDim,
    content: @Composable () -> Unit,
) {
    val accent = if (color == NeonDim) Accent else color
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .border(1.dp, if (color == NeonDim) NeonDim else color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .background(Panel.copy(alpha = 0.92f), RoundedCornerShape(6.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (title != null) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("■ ", color = accent, style = MaterialTheme.typography.labelSmall)
                Text(title.uppercase(), color = Muted, style = MaterialTheme.typography.titleMedium)
            }
        }
        content()
    }
}

@Composable
fun SectionCard(section: Section) {
    HudPanel(section.title, color = section.color ?: NeonDim) {
        section.lines.forEach { KeyValue(it.label, it.value, it.mono, it.color) }
        section.note?.let {
            Text(it, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** Zgodność z wcześniejszym kodem. */
@Composable
fun InfoCard(title: String, content: @Composable () -> Unit) = HudPanel(title, content = content)

@Composable
fun KeyValue(label: String, value: String, mono: Boolean = false, valueColor: Color? = null) {
    Row(Modifier.fillMaxWidth()) {
        Text(label.uppercase(), color = Muted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(112.dp).padding(top = 3.dp))
        Text(value, color = valueColor ?: if (mono) Accent else TextHi,
            style = if (mono) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Rozwijana sekcja z teorią. */
@Composable
fun Explainer(vararg paragraphs: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp)) {
        Text(if (open) "− JAK TO DZIAŁA" else "+ JAK TO DZIAŁA", color = Accent,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clickable { open = !open }.padding(vertical = 6.dp))
        if (open) paragraphs.forEach {
            Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
fun StatusText(text: String, color: Color = Muted) =
    Text(text, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))

/**
 * Przycisk jak na stronach typu "START FREE": wersaliki monospace.
 * filled = biały, wypełniony (akcja główna); inaczej obrys.
 */
@Composable
fun NeonButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Neon,
    enabled: Boolean = true,
    filled: Boolean = color == Neon,
    onClick: () -> Unit,
) {
    val c = if (enabled) color else Muted
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, c),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (filled) c else Color.Transparent,
            contentColor = if (filled) Bg else c,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Muted,
        ),
    ) { Text(text.uppercase(), style = MaterialTheme.typography.labelLarge) }
}

/** Mały znacznik, np. kategoria albo filtr. */
@Composable
fun Chip(text: String, color: Color, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    Text(
        text,
        color = if (selected) Bg else color,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
            .background(if (selected) color else Color.Transparent, RoundedCornerShape(4.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

/** Tekst, który co kilka sekund "glitchuje" – rozszczepia się na kolory. */
@Composable
fun GlitchText(text: String, style: TextStyle = MaterialTheme.typography.titleLarge, color: Color = Neon) {
    var shift by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(text) {
        while (true) {
            delay(Random.nextLong(1800, 4500))
            repeat(5) { shift = Random.nextFloat() * 5f - 2.5f; delay(45) }
            shift = 0f
        }
    }
    Box {
        if (shift != 0f) {
            Text(text, style = style, color = Accent.copy(alpha = 0.8f), modifier = Modifier.offset(x = shift.dp))
            Text(text, style = style, color = Ok.copy(alpha = 0.6f), modifier = Modifier.offset(x = (-shift).dp, y = 1.dp))
        }
        Text(text, style = style, color = color)
    }
}

/** Tekst wypisywany literka po literce, jak w terminalu. */
@Composable
fun TypewriterText(text: String, color: Color = TextHi, style: TextStyle = MaterialTheme.typography.bodyMedium, charDelayMs: Long = 16) {
    var shown by remember(text) { mutableIntStateOf(0) }
    LaunchedEffect(text) {
        shown = 0
        while (shown < text.length) { delay(charDelayMs); shown++ }
    }
    Text(text.take(shown) + if (shown < text.length) "█" else "", color = color, style = style)
}

/** Mini wykres – np. historia siły sygnału. */
@Composable
fun Sparkline(values: List<Int>, color: Color = Neon, modifier: Modifier = Modifier.fillMaxWidth().height(40.dp)) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = values.min().toFloat() - 2
        val max = values.max().toFloat() + 2
        val dx = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * dx
            val y = size.height - (v - min) / (max - min) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

/** Pasek poziomu 0..1. */
@Composable
fun Meter(fraction: Float, color: Color = Neon, modifier: Modifier = Modifier.fillMaxWidth().height(10.dp)) {
    Canvas(modifier.border(1.dp, color.copy(alpha = 0.5f))) {
        drawRect(color, size = size.copy(width = size.width * fraction.coerceIn(0f, 1f)))
    }
}

/**
 * Nasz kot (z tatuażu, assets/cat.png) zbudowany z cząsteczek.
 * Nastrój = kolor i "drżenie" cząsteczek.
 */
enum class CatMood(val label: String, val agitation: Float) {
    IDLE("czuwa", 0f),
    HUNT("węszy", 0.15f),
    ALERT("ALARM", 0.7f),
    HAPPY("zadowolony", 0f),
    SLEEP("śpi", 0f),
}

fun moodColor(m: CatMood): Color = when (m) {
    CatMood.ALERT -> Bad
    CatMood.HUNT -> Warn
    CatMood.SLEEP -> Muted
    else -> TextHi
}

@Composable
fun Cat(mood: CatMood, color: Color = moodColor(mood), modifier: Modifier = Modifier.width(120.dp).height(100.dp)) {
    ParticleImage("cat.png", modifier, color, step = 2.5.dp, dotSize = 1.6.dp, agitation = mood.agitation)
}

fun minutesAgo(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60} min"
        else -> "${s / 3600} h ${s % 3600 / 60} min"
    }
}

/** Compose daje nam Context; czasem potrzebujemy samej Activity (np. dla NFC reader mode). */
tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("Brak Activity w kontekście")
}
