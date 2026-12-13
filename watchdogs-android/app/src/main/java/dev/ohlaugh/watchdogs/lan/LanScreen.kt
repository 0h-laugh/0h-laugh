package dev.ohlaugh.watchdogs.lan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.core.Ports
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Meter
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.StatusText
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.Warn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun riskColor(r: Ports.Risk) = when (r) {
    Ports.Risk.DANGER -> Bad
    Ports.Risk.WARN -> Warn
    Ports.Risk.INFO -> Muted
}

@Composable
fun LanScreen() {
    val context = LocalContext.current
    val scanner = remember { LanScanner(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf(scanner.netInfo()) }
    val hosts = remember { mutableStateMapOf<String, LanHost>() }
    val mdns = remember { mutableStateListOf<Pair<String, String>>() }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scanning = job?.isActive == true

    DisposableEffect(Unit) {
        scanner.startMdns { name, type -> if (mdns.none { it.first == name && it.second == type }) mdns += name to type }
        onDispose { scanner.stopMdns(); job?.cancel() }
    }

    val sorted = hosts.values.sortedBy { h -> h.ip.split('.').last().toIntOrNull() ?: 0 }
    val findings = sorted.flatMap { h -> h.open.map { Ports.info(it) }.filter { it.risk != Ports.Risk.INFO }.map { h to it } }

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item {
            val i = info
            if (i == null) {
                StatusText("Brak połączenia z Wi-Fi. Połącz się ze swoją siecią i wróć.", Bad)
                NeonButton("sprawdź ponownie") { info = scanner.netInfo() }
                return@item
            }
            HudPanel("twoja sieć") {
                KeyValue("Twój IP", "${i.ip}/${i.prefix}", mono = true)
                KeyValue("Router", i.gateway ?: "?", mono = true)
                KeyValue("DNS", i.dns.joinToString(), mono = true)
                KeyValue("Zakres skanu", "${i.ip.substringBeforeLast('.')}.1–254")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                if (!scanning) NeonButton("skanuj sieć") {
                    hosts.clear(); done = 0; total = 0
                    job = scope.launch {
                        try {
                            scanner.scan(i, onProgress = { d, t -> done = d; total = t }, onHost = { hosts[it.ip] = it })
                        } finally {
                            job = null
                        }
                    }
                } else NeonButton("przerwij", color = Bad) { job?.cancel(); job = null }
            }
            if (total > 0) {
                Meter(done / total.toFloat(), Accent, Modifier.fillMaxWidth().height(6.dp))
                StatusText(if (done < total) "Pukam do drzwi… $done/$total adresów · znaleziono ${hosts.size}"
                    else "Gotowe. Urządzeń: ${hosts.size}", if (done < total) Muted else Ok)
            }

            if (done == total && total > 0) HudPanel("audyt", color = if (findings.any { it.second.risk == Ports.Risk.DANGER }) Bad
                else if (findings.isNotEmpty()) Warn else Ok) {
                if (findings.isEmpty()) Text("Nie widzę typowych dziur. Dobra robota.", color = Ok, style = MaterialTheme.typography.bodyMedium)
                findings.forEach { (h, p) ->
                    Text("${h.ip}:${p.port} ${p.service}", color = riskColor(p.risk), style = MaterialTheme.typography.labelLarge)
                    p.note?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }

        items(sorted, key = { it.ip }) { h ->
            HudPanel(h.guess, color = when {
                h.open.any { Ports.info(it).risk == Ports.Risk.DANGER } -> Bad
                h.isGateway || h.isSelf -> Accent
                else -> androidx.compose.ui.graphics.Color(0xFF26262E)
            }) {
                Text(h.ip, color = TextHi, style = MaterialTheme.typography.titleLarge)
                h.hostname?.let { KeyValue("Nazwa", it) }
                h.banner?.let { KeyValue("Strona www", it) }
                if (h.open.isEmpty()) KeyValue("Porty", "brak otwartych z listy")
                h.open.forEach { p -> val pi = Ports.info(p); KeyValue("Port $p", pi.service, valueColor = riskColor(pi.risk).takeIf { pi.risk != Ports.Risk.INFO }) }
            }
        }

        if (mdns.isNotEmpty()) item {
            HudPanel("ogłoszenia mdns (${mdns.size})") {
                mdns.forEach { (name, type) -> KeyValue(Ports.mdnsLabel(type), name) }
            }
        }

        item {
            Explainer(
                "Skaner sprawdza każdy adres w twojej podsieci (zwykle 254) na ~30 popularnych portach TCP. " +
                    "Odpowiedź „odmawiam” też zdradza, że urządzenie istnieje. Tak działa nmap -sT. Kod: lan/LanScanner.kt.",
                "Porty mówią, czym jest urządzenie: 62078 = iPhone, 8009 = Chromecast, 554 = kamera, 9100 = drukarka. " +
                    "Logika zgadywania jest w core/Ports.kt – dopisz własne reguły.",
                "Najgroźniejsze w domowej sieci: Telnet (23) i ADB (5555) – dają przejęcie urządzenia bez hasła. " +
                    "Często mają je tanie kamery i TV boxy.",
                "Skanuj tylko sieć, którą zarządzasz. Skanowanie cudzej sieci (np. w pracy, hotelu) bez zgody " +
                    "może być naruszeniem regulaminu albo prawa.",
            )
        }
    }
}
