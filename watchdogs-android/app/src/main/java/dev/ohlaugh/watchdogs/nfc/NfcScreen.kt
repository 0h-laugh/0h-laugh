package dev.ohlaugh.watchdogs.nfc

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Chip
import dev.ohlaugh.watchdogs.ui.DotWave
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.Neon
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.Section
import dev.ohlaugh.watchdogs.ui.SectionCard
import dev.ohlaugh.watchdogs.ui.StatusText
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.Warn
import dev.ohlaugh.watchdogs.ui.findActivity

private enum class Mode(val label: String) { READ("czytaj"), WRITE("zapisz"), CLONE("klonuj") }

@Composable
fun NfcScreen() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val adapter: NfcAdapter? = remember { NfcAdapter.getDefaultAdapter(context) }
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableStateOf(Mode.READ) }
    var sections by remember { mutableStateOf<List<Section>>(emptyList()) }
    var status by remember { mutableStateOf("Przyłóż tag lub kartę do środka pleców telefonu.") }
    var statusColor by remember { mutableStateOf(Muted) }

    // zapis
    var template by remember { mutableStateOf(NfcTemplate.WIFI) }
    val fields = remember { mutableStateListOf("", "", "", "") }
    var armed by remember { mutableStateOf<NdefMessage?>(null) }

    // klonowanie
    var cloneSource by remember { mutableStateOf<NdefMessage?>(null) }

    // Callback NFC żyje w osobnym wątku i dłużej niż jedna kompozycja – czyta bieżący stan przez rememberUpdatedState.
    val currentMode by rememberUpdatedState(mode)
    val currentArmed by rememberUpdatedState(armed)
    val currentSource by rememberUpdatedState(cloneSource)

    if (adapter == null) { StatusText("Ten telefon nie ma NFC.", Bad); return }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val callback = NfcAdapter.ReaderCallback { tag ->
            // wątek tła!
            val (msg, color, newSections, newSource, clearArm) = when (currentMode) {
                Mode.READ -> Outcome("Odczytano. Przyłóż kolejny, żeby nadpisać wynik.", Ok, TagReader.read(tag))
                Mode.WRITE -> {
                    val m = currentArmed
                    if (m == null) Outcome("Najpierw wypełnij pola i naciśnij UZBRÓJ.", Warn)
                    else runCatching { NdefWriter.write(tag, m) }.fold(
                        { Outcome("$it Przetestuj: zamknij aplikację i przyłóż tag.", Ok, clearArm = true) },
                        { Outcome("Błąd zapisu: ${it.message}", Bad) })
                }
                Mode.CLONE -> {
                    val src = currentSource
                    if (src == null) runCatching { NdefWriter.readMessage(tag) }.fold(
                        { Outcome("Skopiowano ${it.records.size} rekord(y), ${it.byteArrayLength} B. Teraz przyłóż PUSTY tag docelowy.", Ok, newSource = it) },
                        { Outcome("Nie da się skopiować: ${it.message}", Bad) })
                    else runCatching { NdefWriter.write(tag, src) }.fold(
                        { Outcome("Klon gotowy: $it", Ok) },
                        { Outcome("Błąd zapisu klona: ${it.message}", Bad) })
                }
            }
            activity.runOnUiThread {
                status = msg; statusColor = color
                newSections?.let { sections = it }
                newSource?.let { cloneSource = it }
                if (clearArm) armed = null
            }
            activity.getSystemService(Vibrator::class.java)
                ?.vibrate(VibrationEffect.createOneShot(if (color == Ok) 60 else 250, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> adapter.enableReaderMode(activity, callback, flags, null)
                Lifecycle.Event.ON_PAUSE -> adapter.disableReaderMode(activity)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer) // od razu dostanie ON_RESUME, jeśli ekran jest aktywny
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            adapter.disableReaderMode(activity)
        }
    }

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                Mode.entries.forEach { m ->
                    Chip(m.label.uppercase(), Accent, selected = mode == m) {
                        mode = m
                        status = when (m) {
                            Mode.READ -> "Przyłóż tag lub kartę."
                            Mode.WRITE -> "Wybierz szablon, wypełnij i UZBRÓJ – potem przyłóż tag."
                            Mode.CLONE -> "Przyłóż tag ŹRÓDŁOWY (ten, który chcesz skopiować)."
                        }
                        statusColor = Muted
                    }
                }
            }

            if (!adapter.isEnabled) {
                StatusText("NFC jest wyłączone.", Bad)
                NeonButton("włącz nfc") { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
            }

            // "Puls" pola NFC – fala kropek pokazuje, że telefon czeka na tag.
            DotWave(Modifier.fillMaxWidth().height(110.dp), color = if (statusColor == Bad) Bad else Accent, spacing = 12.dp, centerY = 0.5f, speed = 3f)
            StatusText(status, if (statusColor == Muted) TextHi else statusColor)

            when (mode) {
                Mode.READ -> {
                    if (sections.isNotEmpty()) NeonButton("kopiuj raport", color = Muted) {
                        clipboard.setText(AnnotatedString(sections.joinToString("\n") { it.asText() }))
                    }
                    HudPanel("telefon nic nie wykrywa?", color = Warn) {
                        Text("Jeśli przykładasz brelok albo kartę i telefon zupełnie nie reaguje (żadnego pyknięcia, " +
                            "pustki na ekranie) – to prawie na pewno chip 125 kHz (LF), np. do starego domofonu.",
                            color = TextHi, style = MaterialTheme.typography.bodyMedium)
                        Text("Telefon ma antenę tylko na 13,56 MHz, więc chipów 125 kHz fizycznie nie widzi – żadna " +
                            "aplikacja tego nie obejdzie. Do nich potrzebna jest osobna kopiarka LF (~30–60 zł), " +
                            "która przepisze numer na pusty brelok, naklejkę lub opaskę.",
                            color = Muted, style = MaterialTheme.typography.bodyMedium)
                        Text("Jeśli natomiast coś się pokazuje powyżej – masz chip 13,56 MHz i jesteś we właściwym miejscu.",
                            color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Mode.WRITE -> HudPanel("szablon") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NfcTemplate.entries.forEach { t ->
                            Chip(t.label, Neon, selected = template == t) {
                                template = t; armed = null; for (i in fields.indices) fields[i] = ""
                            }
                        }
                    }
                    Text(template.useCase, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                    template.fields.forEachIndexed { i, label ->
                        OutlinedTextField(
                            value = fields[i], onValueChange = { fields[i] = it; armed = null },
                            label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        if (armed == null) NeonButton("uzbrój") {
                            runCatching { template.build(fields.toList()) }.fold(
                                { armed = it; status = "UZBROJONE (${it.byteArrayLength} B). Przyłóż tag – jego zawartość zostanie nadpisana."; statusColor = Warn },
                                { status = it.message ?: "Błąd"; statusColor = Bad })
                        } else NeonButton("rozbrój", color = Muted) { armed = null; status = "Anulowano."; statusColor = Muted }
                    }
                }
                Mode.CLONE -> HudPanel("klonowanie", color = if (cloneSource != null) Ok else androidx.compose.ui.graphics.Color(0xFF26262E)) {
                    Text(
                        if (cloneSource == null) "1/2  Przyłóż tag źródłowy." else "2/2  Skopiowano. Przykładaj puste tagi – każdy dostanie kopię.",
                        color = TextHi, style = MaterialTheme.typography.bodyMedium,
                    )
                    Text("Kopiujemy zawartość NDEF (link, Wi-Fi, wizytówka…). UID i zabezpieczone karty są nie do skopiowania telefonem.",
                        color = Muted, style = MaterialTheme.typography.bodyMedium)
                    if (cloneSource != null) NeonButton("od nowa", color = Muted) { cloneSource = null; status = "Przyłóż tag źródłowy."; statusColor = Muted }
                }
            }
        }

        if (mode == Mode.READ) items(sections) { SectionCard(it) }

        item {
            Explainer(
                "ZAPISZ wgrywa na naklejkę NFC instrukcję dla telefonu: otwórz link, połącz z Wi-Fi, dodaj kontakt, " +
                    "zadzwoń… Działa na każdym telefonie z NFC, bez żadnej aplikacji. Naklejki NTAG213/215 kosztują 1–2 zł.",
                "Pomysły: tag Wi-Fi na lodówce dla gości, wizytówka w etui telefonu, tag w aucie odpalający Spotify, " +
                    "tag przy łóżku otwierający budzik.",
                "Pod spodem: format NDEF. Wi-Fi to rekord MIME application/vnd.wfa.wsc złożony z pól TLV " +
                    "(core/NfcPayloads.kt), wizytówka to tekst vCard.",
                "CZYTAJ wysyła surowe komendy do chipów: GET_VERSION (0x60) i READ (0x30) do NTAG, " +
                    "SELECT (00 A4 04 00…) do kart procesorowych. Zajrzyj do nfc/TagReader.kt.",
            )
        }
    }
}

/** Wynik obsługi taga – zbieramy wszystko i przekazujemy do wątku UI jednym ruchem. */
private data class Outcome(
    val msg: String,
    val color: androidx.compose.ui.graphics.Color,
    val sections: List<Section>? = null,
    val newSource: NdefMessage? = null,
    val clearArm: Boolean = false,
)
