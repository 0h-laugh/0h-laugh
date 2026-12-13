package dev.ohlaugh.watchdogs.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.core.WakeOnLan
import dev.ohlaugh.watchdogs.core.rgbOf
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Chip
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.Neon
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

private data class Preset(val label: String, val url: String, val type: String)

private val PRESETS = listOf(
    Preset("Film testowy", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4", "video/mp4"),
    Preset("Zdjęcie", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg", "image/jpeg"),
)

private val SWATCHES = listOf(
    rgbOf(255, 214, 170), rgbOf(255, 255, 255), rgbOf(255, 40, 40), rgbOf(255, 140, 0), rgbOf(255, 230, 0),
    rgbOf(0, 230, 90), rgbOf(0, 200, 255), rgbOf(40, 60, 255), rgbOf(123, 97, 255), rgbOf(255, 0, 170),
)

private fun kindColor(k: Kind): Color = when (k) {
    Kind.LIGHT -> Warn
    Kind.PLUG -> Ok
    Kind.TV -> Accent
    Kind.SPEAKER, Kind.MEDIA -> Color(0xFF5CE1E6)
    Kind.OTHER -> Muted
}

@Composable
fun HomeControlScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hub = remember { HomeHub(context, scope) }
    var filter by remember { mutableStateOf<Kind?>(null) }

    DisposableEffect(Unit) {
        hub.discover()
        onDispose { hub.shutdown() }
    }

    val fresh = hub.newIds()
    val missing = hub.missing()
    val shown = hub.devices
        .filter { filter == null || it.kind == filter || (filter == Kind.SPEAKER && it.kind == Kind.MEDIA) }
        .sortedWith(compareBy<SmartDevice> { it.caps.isEmpty() }.thenBy { it.kind.ordinal }.thenBy { it.name })

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item { NetworkPanel(hub, fresh.size, missing) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SCENES.forEach { s -> NeonButton(s, color = if (s == "Zgaś wszystko") Neon else Accent, filled = s == "Zgaś wszystko") { hub.scene(s) } }
            }
            hub.lastScene?.let { StatusText(it, Muted) }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("wszystko ${hub.devices.size}", Neon, filter == null) { filter = null }
                listOf(Kind.LIGHT, Kind.PLUG, Kind.TV, Kind.SPEAKER, Kind.OTHER).forEach { k ->
                    val n = hub.devices.count { it.kind == k || (k == Kind.SPEAKER && it.kind == Kind.MEDIA) }
                    if (n > 0) Chip("${k.label} $n", kindColor(k), filter == k) { filter = if (filter == k) null else k }
                }
            }
        }
        if (shown.isEmpty() && !hub.scanning) item {
            StatusText("Nic nie znaleziono w tej sieci. Sprawdź, czy telefon jest w tym samym Wi-Fi co sprzęt (nie w sieci dla gości).", Warn)
        }
        items(shown, key = { it.id }) { DeviceCard(it, isNew = it.id in fresh, onPaired = { hub.discover() }) }
        item { WakeOnLanCard(context) }
        item {
            HudPanel("raport bezpieczeństwa", color = Warn) {
                val open = hub.devices.filter { it.caps.isNotEmpty() && Cap.PAIRING !in it.caps }
                Text("Bez żadnego hasła sterujesz tu ${open.size} z ${hub.devices.size} urządzeń. Tyle samo może każdy, kto zna hasło do twojego Wi-Fi " +
                    "– gość, sąsiad z twoim hasłem, zainfekowany laptop.", color = TextHi, style = MaterialTheme.typography.bodyMedium)
                Text("Najlepsza ochrona domu: osobna sieć dla IoT (żarówki, gniazdka, TV) i osobna dla gości, z izolacją klientów. " +
                    "Wtedy telefon gościa nie zobaczy ani nie przełączy niczego.", color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            Explainer(
                "Każda marka to jeden „sterownik” (home/drivers/). Wszystkie startują równolegle: mDNS (Cast, Hue, Shelly), " +
                    "SSDP/UPnP (TV, Roku, Sonos, Yeelight), broadcast UDP (WiZ, LIFX, Kasa, Govee) i nasłuch (Tuya).",
                "Każde urządzenie mówi, co umie (Cap: POWER, COLOR, VOLUME, REMOTE…), a ekran rysuje tylko te przyciski. " +
                    "Dlatego nowy sprzęt w nowym domu działa bez konfiguracji – a wyrzucony po prostu znika.",
                "Ten sam TV często odpowiada kilkoma protokołami (np. Samsung + DLNA). Centrala scala je po adresie IP w jedną kartę " +
                    "(MergedDevice): pilot idzie przez Samsunga, głośność przez DLNA.",
                "Tokeny parowania (Samsung, LG, Hue) są zapisane per urządzenie, więc w każdym domu parujesz raz. " +
                    "Lista urządzeń jest pamiętana per nazwa Wi-Fi – widzisz, co doszło, a czego już nie ma.",
                "Ćwiczenie: dopisz własny sterownik. Skopiuj WizDriver, zmień port i format JSON, dodaj do listy DRIVERS w Hub.kt.",
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkPanel(hub: HomeHub, fresh: Int, missing: List<String>) {
    HudPanel("sieć: ${hub.network}", color = if (hub.scanning) Accent else NeonDim) {
        Text(
            if (hub.scanning) "Szukam sprzętu… (${hub.devices.size})" else "Urządzenia: ${hub.devices.size}" +
                (if (fresh > 0) " · nowe: $fresh" else ""),
            color = TextHi, style = MaterialTheme.typography.titleLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DRIVERS.forEach { d ->
                val st = hub.runs[d.name] ?: DriverRun.WAITING
                val n = hub.counts[d.name] ?: 0
                val color = when {
                    st == DriverRun.RUNNING -> Accent
                    st == DriverRun.FAILED -> Bad
                    n > 0 -> Ok
                    else -> NeonDim
                }
                Chip(if (st == DriverRun.RUNNING) "${d.name} …" else "${d.name} $n", color)
            }
        }
        if (missing.isNotEmpty()) {
            StatusText("Nie odpowiada (było tu wcześniej): " + missing.take(6).joinToString(", ") + if (missing.size > 6) "…" else "", Warn)
            NeonButton("zapomnij brakujące", color = Muted, filled = false) { hub.forgetMissing() }
        }
        NeonButton(if (hub.scanning) "szukam…" else "szukaj ponownie", enabled = !hub.scanning) { hub.discover() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceCard(d: SmartDevice, isNew: Boolean, onPaired: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(DeviceState()) }
    var msg by remember { mutableStateOf<String?>(null) }
    var msgOk by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var bright by remember { mutableFloatStateOf(80f) }
    var volume by remember { mutableFloatStateOf(20f) }
    var showRemote by remember { mutableStateOf(false) }
    var showMedia by remember { mutableStateOf(false) }
    var showLesson by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }

    fun apply(s: DeviceState) {
        state = s
        s.brightness?.let { bright = it.toFloat() }
        s.volume?.let { volume = it.toFloat() }
    }

    fun run(label: String, refreshAfter: Boolean = true, action: suspend (SmartDevice) -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    val m = action(d)
                    if (refreshAfter) runCatching { d.refresh() }.getOrNull()?.let { s -> withContext(Dispatchers.Main) { apply(s) } }
                    m
                }
            }
            msg = r.fold({ it ?: "$label: OK" }, { "$label: ${it.message ?: it.javaClass.simpleName}" })
            msgOk = r.isSuccess
            busy = false
        }
    }

    suspend fun load(dev: SmartDevice) {
        val s = dev.refresh()
        withContext(Dispatchers.Main) { apply(s) }
    }

    LaunchedEffect(d.id) { if (d.caps.isNotEmpty()) run("Stan", refreshAfter = false) { load(it); "Połączono" } }

    val color = kindColor(d.kind)
    HudPanel("${d.kind.label} · ${d.brand}" + if (isNew) " · NOWE" else "", color = if (state.on == true) color else NeonDim) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(if (state.on == true) color else NeonDim, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(d.name, color = TextHi, style = MaterialTheme.typography.titleLarge)
        }
        KeyValue("Adres", d.host, mono = true)
        if (d.model.isNotBlank()) KeyValue("Model", d.model)
        KeyValue("Protokół", d.protocol)
        state.info?.let { KeyValue("Stan", it) }
        state.volume?.let { KeyValue("Głośność", "$it%" + if (state.muted == true) " (wyciszone)" else "") }

        if (Cap.POWER in d.caps) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NeonButton("włącz", color = if (state.on == true) color else Muted, filled = state.on == true) { run("Włącz") { it.setPower(true); "Włączono" } }
            NeonButton("wyłącz", color = Muted, filled = false) { run("Wyłącz") { it.setPower(false); "Wyłączono" } }
        }
        if (Cap.BRIGHTNESS in d.caps) {
            Text("Jasność ${bright.toInt()}%", color = Muted, style = MaterialTheme.typography.labelSmall)
            Slider(value = bright, onValueChange = { bright = it }, valueRange = 1f..100f,
                onValueChangeFinished = { val v = bright.toInt(); run("Jasność") { it.setBrightness(v); "Jasność $v%" } },
                colors = SliderDefaults.colors(thumbColor = TextHi, activeTrackColor = color, inactiveTrackColor = NeonDim))
        }
        if (Cap.COLOR in d.caps) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SWATCHES.forEach { c ->
                Box(Modifier.size(30.dp).background(Color(0xFF000000.toInt() or c), CircleShape)
                    .border(1.dp, if (state.color == c) TextHi else NeonDim, CircleShape)
                    .clickable { val b = bright.toInt(); run("Kolor") { it.setColor(c, b); "Kolor ustawiony" } })
            }
        }
        if (Cap.VOLUME in d.caps) {
            Text("Głośność ${volume.toInt()}%", color = Muted, style = MaterialTheme.typography.labelSmall)
            Slider(value = volume, onValueChange = { volume = it }, valueRange = 0f..100f,
                onValueChangeFinished = { val v = volume.toInt(); run("Głośność") { it.setVolume(v); "Głośność $v%" } },
                colors = SliderDefaults.colors(thumbColor = TextHi, activeTrackColor = color, inactiveTrackColor = NeonDim))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (Cap.MUTE in d.caps) NeonButton(if (state.muted == true) "dźwięk" else "wycisz", color = Muted, filled = false) {
                val m = state.muted != true; run("Wyciszenie") { it.setMuted(m); if (m) "Wyciszono" else "Dźwięk włączony" }
            }
            if (Cap.MEDIA in d.caps) {
                NeonButton("pauza", color = Muted, filled = false) { run("Pauza") { it.media(MediaCmd.PAUSE); "Pauza" } }
                NeonButton("graj", color = Muted, filled = false) { run("Graj") { it.media(MediaCmd.PLAY); "Gra" } }
                NeonButton("stop", color = Bad, filled = false) { run("Stop") { it.media(MediaCmd.STOP); "Zatrzymano" } }
            }
            if (Cap.REMOTE in d.caps) NeonButton(if (showRemote) "schowaj pilota" else "pilot", color = Accent, filled = false) { showRemote = !showRemote }
            if (Cap.PLAY_URL in d.caps) NeonButton(if (showMedia) "schowaj" else "wyślij media", color = Accent, filled = false) { showMedia = !showMedia }
            if (Cap.PAIRING in d.caps) NeonButton("sparuj", color = Warn, filled = false) {
                run("Parowanie", refreshAfter = false) { val m = it.pair(); scope.launch { onPaired() }; m }
            }
            d.webUrl?.let { w ->
                NeonButton("panel www", color = Muted, filled = false) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(w)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            if (d.caps.isNotEmpty()) NeonButton("odśwież", color = Muted, filled = false) { run("Stan", refreshAfter = false) { load(it); "Odświeżono" } }
        }
        if (Cap.PAIRING in d.caps && d.pairingHint.isNotBlank()) Text(d.pairingHint, color = Muted, style = MaterialTheme.typography.bodySmall)
        if (showRemote) Remote(d.keys) { k -> run(k.label, refreshAfter = false) { it.key(k); null } }
        if (showMedia) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PRESETS.forEach { p -> NeonButton(p.label, color = Accent, filled = false) { run(p.label, refreshAfter = false) { it.playUrl(p.url, p.type, p.label); "Wysłano: ${p.label}" } } }
            }
            OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Własny link do mp3 / mp4 / jpg") })
            if (url.startsWith("http")) NeonButton("zagraj link") {
                val type = when {
                    url.endsWith(".mp3", true) -> "audio/mpeg"
                    url.endsWith(".jpg", true) || url.endsWith(".jpeg", true) -> "image/jpeg"
                    url.endsWith(".png", true) -> "image/png"
                    else -> "video/mp4"
                }
                val u = url
                run("Link", refreshAfter = false) { it.playUrl(u, type, "Watch Dogs"); "Wysłano link" }
            }
        }
        Text(if (showLesson) "− LEKCJA" else "+ LEKCJA BEZPIECZEŃSTWA", color = Accent, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clickable { showLesson = !showLesson }.padding(vertical = 4.dp))
        if (showLesson) Text(d.lesson, color = Muted, style = MaterialTheme.typography.bodyMedium)
        msg?.let { StatusText(if (busy) "…" else it, if (msgOk) Ok else Bad) }
    }
}

@Composable
private fun Remote(keys: Set<Key>, onKey: (Key) -> Unit) {
    @Composable
    fun K(k: Key, modifier: Modifier = Modifier) {
        if (k in keys) NeonButton(k.label, modifier, color = TextHi, filled = false) { onKey(k) }
        else Spacer(modifier.width(64.dp))
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { K(Key.POWER); K(Key.SOURCE); K(Key.HOME) }
        Row { K(Key.UP) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { K(Key.LEFT); K(Key.OK); K(Key.RIGHT) }
        Row { K(Key.DOWN) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { K(Key.BACK); K(Key.PLAY); K(Key.MUTE) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { K(Key.VOL_DOWN); K(Key.VOL_UP); K(Key.CH_DOWN); K(Key.CH_UP) }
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
