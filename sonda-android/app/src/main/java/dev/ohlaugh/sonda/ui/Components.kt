package dev.ohlaugh.sonda.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable

/** Jeden wiersz "etykieta: wartość". mono = wartość to dane (hex), pokaż na pomarańczowo. */
data class Line(val label: String, val value: String, val mono: Boolean = false)

/** Karta z tytułem, wierszami i opcjonalną notatką edukacyjną. */
data class Section(val title: String, val lines: List<Line>, val note: String? = null) {
    fun asText(): String = buildString {
        appendLine("== $title ==")
        lines.forEach { appendLine("${it.label}: ${it.value}") }
    }
}

@Composable
fun SectionCard(section: Section) {
    InfoCard(section.title) {
        section.lines.forEach { KeyValue(it.label, it.value, it.mono) }
        section.note?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Amber, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun KeyValue(label: String, value: String, mono: Boolean = false, valueColor: Color? = null) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
        Text(value, color = valueColor ?: if (mono) Amber else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Rozwijana sekcja "Jak to działa?" – teoria do każdego modułu. */
@Composable
fun Explainer(vararg paragraphs: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(if (open) "▾ Jak to działa?" else "▸ Jak to działa?", color = Amber,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.clickable { open = !open }.padding(vertical = 6.dp))
        if (open) paragraphs.forEach {
            Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
fun StatusText(text: String, color: Color = Muted) =
    Text(text, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))

/** Compose daje nam Context; czasem potrzebujemy samej Activity (np. dla NFC reader mode). */
tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("Brak Activity w kontekście")
}
