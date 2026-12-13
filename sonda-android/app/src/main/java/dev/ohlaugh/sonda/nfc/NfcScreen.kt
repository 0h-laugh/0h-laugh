package dev.ohlaugh.sonda.nfc

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import dev.ohlaugh.sonda.ui.Bad
import dev.ohlaugh.sonda.ui.Explainer
import dev.ohlaugh.sonda.ui.InfoCard
import dev.ohlaugh.sonda.ui.Ok
import dev.ohlaugh.sonda.ui.Section
import dev.ohlaugh.sonda.ui.SectionCard
import dev.ohlaugh.sonda.ui.StatusText
import dev.ohlaugh.sonda.ui.findActivity

@Composable
fun NfcScreen() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val adapter: NfcAdapter? = remember { NfcAdapter.getDefaultAdapter(context) }
    val clipboard = LocalClipboardManager.current

    var sections by remember { mutableStateOf<List<Section>>(emptyList()) }
    var status by remember { mutableStateOf("Przyłóż tag lub kartę do tyłu telefonu (środek obudowy).") }
    var statusOk by remember { mutableStateOf(true) }
    var writeText by remember { mutableStateOf("") }
    var writeArmed by remember { mutableStateOf(false) }

    // Callback NFC żyje dłużej niż jedno "przerysowanie" ekranu, więc czyta aktualne
    // wartości przez rememberUpdatedState (inaczej widziałby stare, zamrożone wartości).
    val pendingWrite by rememberUpdatedState(if (writeArmed) writeText else null)

    if (adapter == null) {
        StatusText("Ten telefon nie ma NFC.", Bad); return
    }

    // Reader mode: nasza aplikacja przejmuje NFC na wyłączność, dopóki jest na ekranie.
    // Włączamy go w ON_RESUME i wyłączamy w ON_PAUSE (wymóg Androida).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val callback = NfcAdapter.ReaderCallback { tag ->
            // UWAGA: to działa w wątku tła (binder thread), nie w wątku UI.
            val toWrite = pendingWrite
            if (toWrite != null) {
                val result = runCatching { NdefWriter.write(tag, toWrite) }
                activity.runOnUiThread {
                    status = result.getOrElse { "Błąd zapisu: ${it.message}" }
                    statusOk = result.isSuccess
                    if (result.isSuccess) writeArmed = false
                }
            } else {
                val report = TagReader.read(tag)
                activity.runOnUiThread {
                    sections = report
                    status = "Odczytano tag. Przyłóż kolejny, żeby nadpisać wynik."
                    statusOk = true
                }
            }
            vibrate(activity)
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
        // Dodanie obserwatora do aktywnego cyklu życia od razu wywoła ON_RESUME.
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            adapter.disableReaderMode(activity)
        }
    }

    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        item {
            if (!adapter.isEnabled) {
                StatusText("NFC jest wyłączone.", Bad)
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) {
                    Text("Otwórz ustawienia NFC")
                }
            } else {
                StatusText(status, if (statusOk) Ok else Bad)
            }

            InfoCard("Zapis na tag") {
                OutlinedTextField(
                    value = writeText, onValueChange = { writeText = it; writeArmed = false },
                    label = { Text("Link (https://…) albo tekst") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    if (!writeArmed) {
                        Button(enabled = writeText.isNotBlank(), onClick = {
                            writeArmed = true; status = "Tryb ZAPISU: przyłóż tag, który chcesz nadpisać."; statusOk = true
                        }) { Text("Zapisz na następny tag") }
                    } else {
                        OutlinedButton(onClick = { writeArmed = false; status = "Anulowano zapis."; statusOk = true }) {
                            Text("Anuluj zapis")
                        }
                    }
                }
            }

            if (sections.isNotEmpty()) {
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(sections.joinToString("\n") { it.asText() })) },
                    modifier = Modifier.padding(vertical = 6.dp),
                ) { Text("Kopiuj raport") }
            }
        }

        items(sections) { SectionCard(it) }

        item {
            Explainer(
                "NFC to radio 13,56 MHz o zasięgu kilku cm. Telefon wytwarza pole magnetyczne, które ZASILA tag " +
                    "(tagi nie mają baterii), a tag odpowiada, zmieniając obciążenie tego pola.",
                "Warstwy: najniżej NFC-A/B/F/V (jak tag „gada” radiowo), wyżej protokoły chipów (Ultralight, Classic, " +
                    "ISO-DEP z komendami APDU), a na samej górze NDEF – uniwersalny format wiadomości (link, tekst).",
                "Ta aplikacja wysyła prawdziwe surowe komendy: GET_VERSION (0x60) i READ (0x30) do tagów NTAG " +
                    "oraz SELECT (00 A4 04 00…) do kart procesorowych. Zajrzyj do TagReader.kt.",
                "Ćwiczenie: kup naklejki NTAG215, zapisz na nich link, a potem porównaj zrzut pamięci przed i po zapisie. " +
                    "Znajdź bajty 03 (początek NDEF) i FE (koniec).",
            )
        }
    }
}

private fun vibrate(activity: android.app.Activity) {
    val v = activity.getSystemService(Vibrator::class.java) ?: return
    v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
}
