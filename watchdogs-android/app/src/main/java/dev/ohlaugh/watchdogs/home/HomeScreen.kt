package dev.ohlaugh.watchdogs.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.core.WakeOnLan
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.NeonDim
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.StatusText
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.Warn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Przykładowe media do testów – publiczne próbki Google do Cast. */
private data class Preset(val label: String, val url: String, val type: String)

private val PRESETS = listOf(
    Preset("Film testowy", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4", "video/mp4"),
    Preset("Zdjęcie", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg", "image/jpeg"),
)

@Composable
fun HomeControlScreen() {
    val context = LocalContext.current
    val discovery = remember { CastDiscovery(context.applicationContext) }
    val devices = remember { mutableStateMapOf<String, CastDevice>() }

    DisposableEffect(Unit) {
        discovery.start { devices[it.id] = it }
        onDispose { discovery.stop() }
    }

    val sorted = devices.values.sortedWith(compareBy<CastDevice> { it.isGroup }.thenBy { it.name })

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item {
            StatusText(if (devices.isEmpty()) "Szukam głośników i telewizorów w twoim Wi-Fi…" else "Urządzenia Google Cast: ${devices.size}", Muted)
        }
        items(sorted, key = { it.id }) { CastCard(it) }
        item { WakeOnLanCard(context) }
        item {
            HudPanel("raport bezpieczeństwa", color = Warn) {
                Text("Google Cast nie pyta o hasło. Każde urządzenie w tym samym Wi-Fi może zmienić głośność, " +
                    "zatrzymać muzykę albo wyświetlić coś na TV – dokładnie tak, jak robi to ta aplikacja.",
                    color = TextHi, style = MaterialTheme.typography.bodyMedium)
                Text("Jak się zabezpieczyć: gości wpuszczaj do osobnej sieci (Wi-Fi dla gości z izolacją urządzeń), " +
                    "a w aplikacji Google Home wyłącz „Pozwól innym sterować multimediami Cast”.",
                    color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            Explainer(
                "Urządzenia Cast ogłaszają się w sieci przez mDNS (_googlecast._tcp): podają IP, port i nazwę, " +
                    "np. „Salon”. Kod: home/CastDiscovery.kt.",
                "Sterowanie to połączenie TLS na port 8009. Każda wiadomość to 4 bajty długości + koperta protobuf " +
                    "z JSON-em w środku, np. {\"type\":\"SET_VOLUME\",\"volume\":{\"level\":0.3}}. " +
                    "Protobuf napisaliśmy ręcznie w core/CastProto.kt – zobacz testy, jak wyglądają bajty.",
                "Odtwarzanie: LAUNCH uruchamia na urządzeniu „Default Media Receiver” (aplikacja Google o id CC1AD845), " +
                    "a LOAD każe mu zagrać podany link. Dlatego zagrasz każdy publiczny plik mp3/mp4/jpg.",
                "Ćwiczenie: dodaj odczyt, co teraz gra (MEDIA_STATUS → metadata.title) i pasek postępu utworu.",
            )
        }
    }
}

@Composable
private fun CastCard(d: CastDevice) {
    val scope = rememberCoroutineScope()
    val client = remember(d.host, d.port) { CastClient(d.host, d.port) }
    var status by remember { mutableStateOf<CastStatus?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var msgOk by remember { mutableStateOf(true) }
    var volume by remember { mutableFloatStateOf(0.3f) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun run(label: String, action: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val r = runCatching { action() }
            msg = r.getOrElse { "$label: ${it.message ?: it.javaClass.simpleName}" }
            msgOk = r.isSuccess
            busy = false
        }
    }
    fun applyStatus(s: CastStatus): String { status = s; volume = s.volume; return "OK" }

    LaunchedEffect(d.host, d.port) { run("Status") { applyStatus(client.status()); "Połączono" } }

    HudPanel(if (d.isGroup) "grupa głośników" else d.model, color = if (status != null) Accent else NeonDim) {
        Text(d.name, color = TextHi, style = MaterialTheme.typography.titleLarge)
        KeyValue("Adres", "${d.host}:${d.port}", mono = true)
        status?.let { s ->
            KeyValue("Teraz", s.appName?.takeIf { it.isNotBlank() } ?: "nic nie gra")
            KeyValue("Głośność", "${(s.volume * 100).toInt()}%" + if (s.muted) " (wyciszone)" else "")
        }
        Slider(
            value = volume, onValueChange = { volume = it },
            onValueChangeFinished = { run("Głośność") { applyStatus(client.setVolume(volume)); "Głośność ${(volume * 100).toInt()}%" } },
            colors = SliderDefaults.colors(thumbColor = TextHi, activeTrackColor = Accent, inactiveTrackColor = NeonDim),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NeonButton(if (status?.muted == true) "dźwięk" else "wycisz", color = Muted, filled = false) {
                val m = status?.muted != true
                run("Wyciszenie") { applyStatus(client.setMuted(m)); if (m) "Wyciszono" else "Dźwięk włączony" }
            }
            NeonButton("pauza", color = Muted, filled = false) { run("Pauza") { "Stan: " + client.pausePlay(true) } }
            NeonButton("graj", color = Muted, filled = false) { run("Wznów") { "Stan: " + client.pausePlay(false) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NeonButton("stop", color = Bad, filled = false) { run("Stop") { applyStatus(client.stop()); "Zatrzymano aplikację" } }
            NeonButton("odśwież", color = Muted, filled = false) { run("Status") { applyStatus(client.status()); "Odświeżono" } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PRESETS.forEach { p ->
                NeonButton(p.label, color = Accent, filled = false) {
                    run(p.label) { "Odtwarzanie: " + client.play(p.url, p.type, p.label) }
                }
            }
        }
        OutlinedTextField(
            value = url, onValueChange = { url = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Własny link do mp3 / mp4 / jpg") },
        )
        if (url.startsWith("http")) NeonButton("zagraj link") {
            val type = when {
                url.endsWith(".mp3", true) -> "audio/mpeg"
                url.endsWith(".jpg", true) || url.endsWith(".jpeg", true) -> "image/jpeg"
                url.endsWith(".png", true) -> "image/png"
                else -> "video/mp4"
            }
            run("Link") { "Odtwarzanie: " + client.play(url, type, "Watch Dogs") }
        }
        msg?.let { StatusText(if (busy) "…" else it, if (msgOk) Ok else Bad) }
    }
}

@Composable
private fun WakeOnLanCard(context: Context) {
    val prefs = remember { context.getSharedPreferences("home", Context.MODE_PRIVATE) }
    var mac by remember { mutableStateOf(prefs.getString("wol_mac", "") ?: "") }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    HudPanel("wake-on-lan") {
        Text("Budzi komputer, NAS albo TV, który obsługuje Wake-on-LAN (włącz to w BIOS-ie / ustawieniach TV). " +
            "Wpisz adres MAC jego karty sieciowej.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(value = mac, onValueChange = { mac = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("MAC, np. AA:BB:CC:DD:EE:FF") })
        NeonButton("obudź") {
            scope.launch {
                msg = runCatching {
                    val packet = WakeOnLan.magicPacket(WakeOnLan.parseMac(mac))
                    withContext(Dispatchers.IO) {
                        DatagramSocket().use { s ->
                            s.broadcast = true
                            listOf(7, 9).forEach { port ->
                                s.send(DatagramPacket(packet, packet.size, InetAddress.getByName("255.255.255.255"), port))
                            }
                        }
                    }
                    prefs.edit().putString("wol_mac", mac).apply()
                    "Wysłano magiczny pakiet (102 B) na porty 7 i 9."
                }.getOrElse { "Błąd: ${it.message}" }
            }
        }
        msg?.let { StatusText(it, if (it.startsWith("Błąd")) Bad else Ok) }
    }
}
