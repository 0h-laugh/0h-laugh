package dev.ohlaugh.watchdogs.wifi

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.core.WifiDecode
import dev.ohlaugh.watchdogs.recon.ReconEngine
import dev.ohlaugh.watchdogs.recon.WifiNet
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.Neon
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.StatusText
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.Warn

private fun secColor(sec: String) = when {
    sec.startsWith("Otwarta") || sec.startsWith("WEP") || sec.startsWith("WPA (") -> Bad
    sec.startsWith("WPA2/") || sec.startsWith("WPA3") || sec.contains("Enterprise") -> Ok
    else -> TextHi
}

@Composable
fun WifiScreen(engine: ReconEngine) {
    var status by remember { mutableStateOf<String?>(null) }
    val nets = engine.wifi
    val nets24 = nets.filter { it.freq in 2400..2500 }
    val best = WifiDecode.bestChannel24(nets24.mapNotNull { n -> n.channel?.let { it to n.rssi } })
    val open = nets.filter { secColor(it.security) == Bad }
    val hidden = nets.count { it.hidden }

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item {
            if (!engine.permissionsOk) StatusText("Brak uprawnienia do lokalizacji – Android bez niego nie pokaże sieci.", Bad)
            NeonButton("skanuj teraz") {
                status = if (engine.scanWifi()) "Skanuję…" else "Android odrzucił skan (limit 4 na 2 min). Pokazuję ostatnie wyniki."
            }
            status?.let { StatusText(it, Muted) }

            HudPanel("audyt otoczenia", color = if (open.isNotEmpty()) Warn else Ok) {
                KeyValue("Sieci", "${nets.size} (2,4 GHz: ${nets24.size}, ukryte: $hidden)")
                KeyValue("Słabo chronione", if (open.isEmpty()) "brak" else open.joinToString { it.ssid.ifEmpty { "(ukryta)" } },
                    valueColor = if (open.isEmpty()) Ok else Bad)
                KeyValue("Najlepszy kanał", "$best (2,4 GHz) – ustaw go w swoim routerze", valueColor = Accent)
                if (open.isNotEmpty()) Text(
                    "Otwarte sieci to idealne miejsce na podsłuch i „evil twin” (fałszywy hotspot o tej samej nazwie). " +
                        "Nie loguj się w nich do niczego ważnego bez VPN.",
                    color = Muted, style = MaterialTheme.typography.bodyMedium,
                )
            }

            HudPanel("zajętość kanałów 2,4 ghz") { ChannelChart(nets24, best) }
        }

        items(nets, key = { it.bssid + it.freq }) { n ->
            HudPanel(null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("●".repeat(WifiDecode.bars(n.rssi)) + "○".repeat(4 - WifiDecode.bars(n.rssi)),
                        color = Accent, style = MaterialTheme.typography.labelLarge)
                    Text(n.ssid.ifEmpty { "(ukryta sieć)" }, color = TextHi, style = MaterialTheme.typography.bodyLarge)
                }
                KeyValue("Zabezpieczenia", n.security, valueColor = secColor(n.security))
                KeyValue("Pasmo", "${WifiDecode.band(n.freq)} · kanał ${n.channel ?: "?"}" + (n.widthMhz?.let { " · $it MHz" } ?: ""))
                n.standard?.let { KeyValue("Standard", it) }
                KeyValue("Sygnał", "${n.rssi} dBm")
                KeyValue("BSSID", n.bssid, mono = true)
            }
        }

        item {
            Explainer(
                "Router co ~100 ms rozsyła ramkę „beacon” z nazwą (SSID), adresem (BSSID) i opisem szyfrowania. " +
                    "Telefon niczego nie łamie – słucha tego, co i tak leci w eter.",
                "Na 2,4 GHz kanały nachodzą na siebie; czyste są tylko 1, 6 i 11. Aplikacja liczy, który z nich jest " +
                    "najmniej zaśmiecony przez sąsiadów (core/WifiDecode.kt → bestChannel24).",
                "Pierwsze 3 bajty BSSID to OUI – identyfikator producenta. Ćwiczenie: dodaj mapę OUI → producent.",
            )
        }
    }
}

/** Słupki kropek: ile sieci (i jak silnych) siedzi na każdym kanale 1–13. */
@Composable
private fun ChannelChart(nets: List<WifiNet>, best: Int) {
    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 6.dp)) {
        val cols = 13
        val colW = size.width / cols
        val dot = 7.dp.toPx()
        val rows = (size.height / dot).toInt() - 2
        for (ch in 1..cols) {
            // "obciążenie" kanału: suma siły sygnałów sieci na tym kanale i sąsiednich
            val load = nets.filter { it.channel != null && kotlin.math.abs(it.channel!! - ch) <= 2 }
                .sumOf { (100 + it.rssi).coerceAtLeast(0) * (3 - kotlin.math.abs(it.channel!! - ch)) }
            val lit = (load / 25).coerceAtMost(rows)
            val x = colW * (ch - 0.5f)
            for (r in 0 until rows) {
                val y = size.height - dot * (r + 1.5f)
                val on = r < lit
                val color = when {
                    !on -> Muted.copy(alpha = 0.18f)
                    ch == best -> Accent
                    r > rows * 0.6f -> Bad
                    else -> Neon.copy(alpha = 0.85f)
                }
                drawCircle(color, radius = dot * 0.3f, center = Offset(x, y))
            }
        }
    }
    Text("1   2   3   4   5   6   7   8   9  10  11  12  13", color = Muted, style = MaterialTheme.typography.labelSmall)
}
