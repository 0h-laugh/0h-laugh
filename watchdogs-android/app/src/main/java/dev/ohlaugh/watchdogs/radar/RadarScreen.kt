package dev.ohlaugh.watchdogs.radar

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.core.BleDecode
import dev.ohlaugh.watchdogs.core.Category
import dev.ohlaugh.watchdogs.core.DeviceClassifier
import dev.ohlaugh.watchdogs.core.MacVendor
import dev.ohlaugh.watchdogs.core.TrackerRisk
import dev.ohlaugh.watchdogs.core.toHex
import dev.ohlaugh.watchdogs.recon.ReconEngine
import dev.ohlaugh.watchdogs.recon.Track
import dev.ohlaugh.watchdogs.recon.WifiNet
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Chip
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.Neon
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.Sparkline
import dev.ohlaugh.watchdogs.ui.StatusText
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.Warn
import dev.ohlaugh.watchdogs.ui.categoryColor
import dev.ohlaugh.watchdogs.ui.minutesAgo
import kotlin.math.cos
import kotlin.math.sin

/** Pozycja na radarze: kąt z adresu (stały dla urządzenia), odległość od środka z siły sygnału. */
private fun angleOf(key: String): Float = ((key.hashCode() and 0x7fffffff) % 3600) / 10f
private fun radiusOf(rssi: Int): Float = ((-30 - rssi) / 70f).coerceIn(0.06f, 1f)

@Composable
fun RadarScreen(engine: ReconEngine) {
    var selected by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf<Category?>(null) }
    var showWifi by remember { mutableStateOf(true) }

    val all = engine.tracks.values.toList()
    val visible = all.filter { filter == null || it.profile.category == filter }.sortedByDescending { it.rssi }
    val counts = engine.countBy()

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (engine.bleRunning) NeonButton("stop", color = Accent) { engine.stopBle() }
                else NeonButton("skanuj", enabled = engine.permissionsOk) { engine.startBle() }
                NeonButton(if (showWifi) "wi-fi: on" else "wi-fi: off", color = Warn) { showWifi = !showWifi }
            }
            if (!engine.btEnabled) StatusText("Bluetooth jest wyłączony – włącz go w szybkich ustawieniach.", Bad)
            engine.error?.let { StatusText(it, Bad) }

            RadarView(
                tracks = visible,
                wifi = if (showWifi) engine.wifi else emptyList(),
                selected = selected,
                running = engine.bleRunning,
                onSelect = { selected = if (selected == it) null else it },
            )

            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("WSZYSTKO ${all.size}", Neon, selected = filter == null) { filter = null }
                Category.entries.filter { (counts[it] ?: 0) > 0 }.forEach { c ->
                    Chip("${c.glyph} ${c.label.uppercase()} ${counts[c]}", categoryColor(c), selected = filter == c) {
                        filter = if (filter == c) null else c
                    }
                }
            }

            selected?.let { engine.tracks[it] }?.let { ProfileCard(it, engine) }
        }

        items(visible, key = { it.address }) { t ->
            TrackRow(t, engine.now, t.address == selected) { selected = if (selected == t.address) null else t.address }
        }

        item {
            Explainer(
                "Radar pokazuje wszystko, co w pobliżu nadaje przez Bluetooth LE (kropki) i Wi-Fi (romby). " +
                    "Im bliżej środka, tym silniejszy sygnał. Kierunek jest umowny – telefon nie wie, z której strony " +
                    "przychodzi sygnał (do tego trzeba anteny kierunkowej albo UWB).",
                "Typ urządzenia aplikacja zgaduje z „podpisu” w pakietach: ID producenta, usług i nazwy. Kod: core/Advert.kt.",
                "Telefony i słuchawki co kilkanaście minut zmieniają adres MAC, żeby utrudnić śledzenie – " +
                    "dlatego to samo urządzenie może po chwili pojawić się jako nowe.",
                "W profilu („Typ adresu”) widać, czy adres jest prywatny (losowany – zielony) czy stały (żółty). " +
                    "Po dwóch najstarszych bitach pierwszego bajtu Bluetooth rozróżnia te typy. Tylko stały adres " +
                    "zdradza producenta (pierwsze 3 bajty = OUI nadane przez IEEE). Kod: core/MacVendor.kt.",
            )
        }
    }
}

@Composable
private fun RadarView(tracks: List<Track>, wifi: List<WifiNet>, selected: String?, running: Boolean, onSelect: (String) -> Unit) {
    val transition = rememberInfiniteTransition(label = "radar")
    val sweep by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "sweep")
    val pulse by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "pulse")

    val points = tracks.map { Triple(it.address, angleOf(it.address), radiusOf(it.rssi)) }

    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .padding(vertical = 8.dp)
            .pointerInput(points) {
                detectTapGestures { tap ->
                    val r = size.width / 2f * 0.94f
                    val c = Offset(size.width / 2f, size.height / 2f)
                    points.minByOrNull { (_, a, d) -> (polar(c, r, a, d) - tap).getDistance() }
                        ?.takeIf { (_, a, d) -> (polar(c, r, a, d) - tap).getDistance() < 70f }
                        ?.let { onSelect(it.first) }
                }
            }
    ) {
        // Radar jako MATRYCA KROPEK: siatka punktów w kole. Jasność kropki zależy od
        // smugi skanowania (za wiązką), pierścieni odległości i urządzeń w pobliżu.
        val r = size.minDimension / 2f * 0.94f
        val c = center
        val s = 9.dp.toPx()
        val n = (r / s).toInt()
        for (i in -n..n) for (j in -n..n) {
            val x = i * s
            val y = j * s
            val dist = kotlin.math.sqrt(x * x + y * y)
            if (dist > r) continue
            val frac = dist / r
            var a = 0.07f
            // pierścienie co 25% promienia
            listOf(0.25f, 0.5f, 0.75f, 1f).forEach { ring -> if (kotlin.math.abs(frac - ring) < s / r * 0.6f) a += 0.18f }
            if (running) {
                val ang = ((Math.toDegrees(kotlin.math.atan2(y, x).toDouble()) + 360) % 360).toFloat()
                val behind = ((sweep - ang) + 360f) % 360f
                if (behind < 70f) a += 0.55f * (1f - behind / 70f)
            }
            drawCircle(Neon.copy(alpha = a.coerceAtMost(0.9f)), radius = s * 0.17f + s * 0.12f * a, center = Offset(c.x + x, c.y + y))
        }

        // Wi-Fi: puste kółka przyciągnięte do siatki
        wifi.forEach { net ->
            val p = snap(polar(c, r, angleOf(net.bssid), radiusOf(net.rssi)), c, s)
            drawCircle(Warn.copy(alpha = 0.8f), radius = s * 0.32f, center = p, style = Stroke(1.2f.dp.toPx()))
        }

        // Urządzenia BLE: "plamy" rozświetlonych kropek wokół pozycji (jak piksele na matrycy LED)
        tracks.forEach { t ->
            val p = snap(polar(c, r, angleOf(t.address), radiusOf(t.rssi)), c, s)
            val col = categoryColor(t.profile.category)
            val spread = if (t.isTracker) 2 else 1
            for (dx in -spread..spread) for (dy in -spread..spread) {
                val d = kotlin.math.sqrt((dx * dx + dy * dy).toFloat())
                if (d > spread + 0.4f) continue
                val glow = if (t.isTracker) (1f - d / (spread + 1)) * (0.55f + 0.45f * pulse) else 1f - d / (spread + 1)
                drawCircle(col.copy(alpha = glow.coerceIn(0.15f, 1f)), radius = s * (0.22f + 0.2f * glow),
                    center = Offset(p.x + dx * s, p.y + dy * s))
            }
            if (t.address == selected) drawCircle(TextHi, radius = s * 2.4f, center = p, style = Stroke(1.dp.toPx()))
        }

        // Ty – środek
        drawCircle(Accent, radius = s * 0.45f, center = c)
        drawCircle(Accent.copy(alpha = 0.35f + 0.3f * pulse), radius = s * (0.9f + pulse), center = c, style = Stroke(1.dp.toPx()))
    }
}

private fun polar(c: Offset, r: Float, angleDeg: Float, frac: Float): Offset {
    val rad = Math.toRadians(angleDeg.toDouble())
    return c + Offset((cos(rad) * frac * r).toFloat(), (sin(rad) * frac * r).toFloat())
}

/** Przyciąga punkt do najbliższego węzła siatki – efekt matrycy. */
private fun snap(p: Offset, c: Offset, s: Float): Offset =
    Offset(c.x + kotlin.math.round((p.x - c.x) / s) * s, c.y + kotlin.math.round((p.y - c.y) / s) * s)

@Composable
private fun TrackRow(t: Track, now: Long, selected: Boolean, onClick: () -> Unit) {
    val col = categoryColor(t.profile.category)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(t.profile.category.glyph, color = col, style = MaterialTheme.typography.titleLarge)
        Column(Modifier.weight(1f)) {
            Text(t.name ?: t.profile.label, color = if (selected) Neon else TextHi, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text("${t.profile.label} · ${minutesAgo(now - t.firstSeen)}", color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Text("${t.rssi}", color = col, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun ProfileCard(t: Track, engine: ReconEngine) {
    val col = categoryColor(t.profile.category)
    HudPanel("profil // ${t.profile.category.label}", color = col) {
        Text(t.name ?: t.profile.label, color = TextHi, style = MaterialTheme.typography.titleLarge)
        KeyValue("Typ", t.profile.label)
        t.advert.manufacturer.forEach { (id, data) -> KeyValue("Producent", BleDecode.describe(id, data)) }
        KeyValue("Adres", t.address, mono = true)
        val addr = MacVendor.addressType(t.address)
        KeyValue("Typ adresu", MacVendor.describe(t.address), valueColor = if (addr.private) Ok else Warn)
        KeyValue("Sygnał", "${t.rssi} dBm  (~%.1f m)".format(BleDecode.distanceMeters(t.rssi)))
        KeyValue("Widziany", "od ${minutesAgo(engine.now - t.firstSeen)} · ${t.packets} pakietów")
        KeyValue("Połączalny", if (t.connectable) "tak" else "nie – tylko nadaje")
        t.risk(engine.now)?.let { r ->
            KeyValue("Ryzyko", r.label, valueColor = when (r) {
                TrackerRisk.Level.HIGH -> Bad; TrackerRisk.Level.MEDIUM -> Warn; TrackerRisk.Level.LOW -> Ok
            })
        }
        Sparkline(t.history, col)
        Text("WNIOSEK: ${DeviceClassifier.insight(t.profile)}", color = col, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp))
        Text(
            if (addr.private)
                "PRYWATNOŚĆ: adres jest losowany co kilka minut, żeby nie dało się śledzić tego urządzenia po MAC-u. Dobrze."
            else
                "PRYWATNOŚĆ: stały adres — to urządzenie można namierzać po MAC-u w nieskończoność. Starszy sprzęt i tani IoT tak mają.",
            color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp),
        )
        var raw by remember(t.address) { mutableStateOf(false) }
        Text(if (raw) "[-] surowe dane" else "[+] surowe dane", color = Muted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.clickable { raw = !raw }.padding(top = 6.dp))
        if (raw) {
            t.advert.manufacturer.forEach { (id, d) -> KeyValue("MFR %04X".format(id), d.toHex(), mono = true) }
            if (t.advert.services.isNotEmpty()) KeyValue("Usługi", t.advert.services.joinToString { "%04X".format(it) }, mono = true)
            t.advert.serviceData.forEach { (u, d) -> KeyValue("DATA %04X".format(u), d.toHex(), mono = true) }
            t.txPower?.let { KeyValue("Moc TX", "$it dBm") }
        }
        if (t.isTracker) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                if (t.address in engine.ignored) NeonButton("cofnij „mój”", color = Muted) { engine.ignored.remove(t.address) }
                else NeonButton("to mój tracker", color = Ok) { engine.ignored.add(t.address) }
            }
        }
    }
}
