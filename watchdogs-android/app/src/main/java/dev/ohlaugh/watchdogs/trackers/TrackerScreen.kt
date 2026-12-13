package dev.ohlaugh.watchdogs.trackers

import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.core.BleDecode
import dev.ohlaugh.watchdogs.core.TrackerRisk
import dev.ohlaugh.watchdogs.recon.ReconEngine
import dev.ohlaugh.watchdogs.recon.Track
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Cat
import dev.ohlaugh.watchdogs.ui.CatMood
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.HudPanel
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Meter
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.Sparkline
import dev.ohlaugh.watchdogs.ui.StatusText
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.TypewriterText
import dev.ohlaugh.watchdogs.ui.Warn
import dev.ohlaugh.watchdogs.ui.minutesAgo

private fun riskColor(r: TrackerRisk.Level?) = when (r) {
    TrackerRisk.Level.HIGH -> Bad
    TrackerRisk.Level.MEDIUM -> Warn
    else -> Ok
}

@Composable
fun TrackerScreen(engine: ReconEngine) {
    var hunting by remember { mutableStateOf<String?>(null) }
    val trackers = engine.tracks.values.filter { it.isTracker }.sortedByDescending { it.risk(engine.now)?.ordinal ?: -1 }
    val active = engine.activeTrackers
    val top = engine.highestRisk()

    hunting?.let { addr ->
        val t = engine.tracks[addr]
        if (t != null) { HuntMode(t, engine.now) { hunting = null }; return }
        else hunting = null
    }

    LazyColumn(Modifier.padding(horizontal = 14.dp)) {
        item {
            HudPanel("status ochrony", color = riskColor(top)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Cat(when (top) {
                        TrackerRisk.Level.HIGH -> CatMood.ALERT
                        TrackerRisk.Level.MEDIUM -> CatMood.HUNT
                        else -> if (engine.bleRunning) CatMood.HAPPY else CatMood.SLEEP
                    }, riskColor(top))
                    TypewriterText(
                        when {
                            !engine.bleRunning -> "Skaner śpi. Włącz go, żebym mógł węszyć."
                            top == TrackerRisk.Level.HIGH -> "UWAGA: lokalizator jedzie z tobą od dłuższego czasu. Sprawdź torbę, kieszenie, auto."
                            top == TrackerRisk.Level.MEDIUM -> "Widzę lokalizator od kilku minut. Obserwuję go."
                            active.isNotEmpty() -> "Widzę ${active.size} lokalizator(y) w pobliżu. Na razie nic podejrzanego."
                            else -> "Czysto. Żadnego ogona."
                        },
                        color = riskColor(top),
                    )
                }
            }
            if (!engine.bleRunning) NeonButton("włącz skaner", enabled = engine.permissionsOk) { engine.startBle() }
            StatusText("Lokalizatorów: ${trackers.size} (moje: ${engine.ignored.size})")
        }

        items(trackers, key = { it.address }) { t ->
            val risk = t.risk(engine.now)
            val mine = t.address in engine.ignored
            HudPanel(t.profile.tracker?.label ?: "Lokalizator", color = if (mine) Muted else riskColor(risk)) {
                KeyValue("Ryzyko", if (mine) "mój – ignoruję" else risk?.label ?: "-", valueColor = if (mine) Muted else riskColor(risk))
                KeyValue("W pobliżu od", minutesAgo(t.lastSeen - t.firstSeen))
                KeyValue("Ostatnio", "${minutesAgo(engine.now - t.lastSeen)} temu")
                KeyValue("Sygnał", "${t.rssi} dBm (~%.1f m)".format(BleDecode.distanceMeters(t.rssi)))
                if (t.profile.tracker?.name == "APPLE_FIND_MY")
                    KeyValue("Właściciel", if (t.profile.separatedFromOwner) "DALEKO (tryb zgubiony/śledzący)" else "w pobliżu",
                        valueColor = if (t.profile.separatedFromOwner) Warn else Ok)
                KeyValue("Adres", t.address, mono = true)
                Sparkline(t.history, riskColor(risk))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("namierz", color = Bad) { hunting = t.address }
                    if (mine) NeonButton("nie mój", color = Muted) { engine.ignored.remove(t.address) }
                    else NeonButton("mój", color = Ok) { engine.ignored.add(t.address) }
                }
            }
        }

        item {
            Explainer(
                "Lokalizatory (AirTag, SmartTag, Tile, tagi Google) nadają przez BLE, żeby telefony obcych ludzi " +
                    "przekazywały ich pozycję właścicielowi. To samo, co pomaga znaleźć klucze, może posłużyć do śledzenia.",
                "Aplikacja rozpoznaje je po podpisie: Apple Find My = dane producenta 0x004C typu 0x12, Samsung = usługa 0xFD5A, " +
                    "Tile = 0xFEED, Google = ramka Eddystone 0x40/0x41.",
                "AirTag oddalony od właściciela nadaje dłuższy pakiet (25 B) i przez 24 h ten sam adres. Jeśli taki tag " +
                    "widzisz przez kilkanaście minut, przemieszczając się – coś jedzie z tobą.",
                "Ograniczenie: skan działa, gdy aplikacja jest otwarta. Ćwiczenie: przenieś skanowanie do Foreground Service, " +
                    "żeby pilnowało w tle i wysyłało powiadomienie.",
            )
        }
    }
}

/** Tryb namierzania: duży wskaźnik "ciepło-zimno" i wibracje, im bliżej, tym częściej. */
@Composable
private fun HuntMode(t: Track, now: Long, onExit: () -> Unit) {
    val context = LocalContext.current
    val avg = t.history.takeLast(3).ifEmpty { listOf(t.rssi) }.average()
    val prev = t.history.dropLast(3).takeLast(5).ifEmpty { listOf(t.rssi) }.average()
    val fraction = ((avg + 100) / 60).toFloat().coerceIn(0f, 1f)
    val color = when {
        fraction > 0.75f -> Bad
        fraction > 0.45f -> Warn
        else -> Ok
    }

    LaunchedEffect(t.lastSeen) {
        val v = context.getSystemService(Vibrator::class.java) ?: return@LaunchedEffect
        if (fraction > 0.45f) v.vibrate(VibrationEffect.createOneShot((20 + 80 * fraction).toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
    }

    Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("NAMIERZANIE", color = color, style = MaterialTheme.typography.titleLarge)
        Text(t.profile.tracker?.label ?: "", color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        Text("${avg.toInt()} dBm", color = color, style = MaterialTheme.typography.displaySmall)
        Meter(fraction, color, Modifier.fillMaxWidth().height(28.dp))
        Text(
            when {
                avg - prev > 2 -> "CIEPLEJ ▲"
                prev - avg > 2 -> "ZIMNIEJ ▼"
                else -> "…"
            },
            color = TextHi, style = MaterialTheme.typography.titleLarge,
        )
        Text("~%.1f m · sygnał sprzed ${minutesAgo(now - t.lastSeen)}".format(BleDecode.distanceMeters(avg.toInt())),
            color = Muted, style = MaterialTheme.typography.bodyMedium)
        Sparkline(t.history, color, Modifier.fillMaxWidth().height(80.dp))
        Text("Chodź powoli z telefonem i obserwuj liczbę. Bliżej zera = bliżej taga. Zaglądaj do toreb, " +
            "kieszeni kurtek, pod siedzenia i do bagażnika.", color = Muted, style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center)
        NeonButton("wróć") { onExit() }
        Text("adres ${t.address}", color = Muted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.clickable { onExit() })
    }
}
