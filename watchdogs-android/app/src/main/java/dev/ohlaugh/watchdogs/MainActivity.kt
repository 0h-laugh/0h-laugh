package dev.ohlaugh.watchdogs

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ohlaugh.watchdogs.core.TrackerRisk
import dev.ohlaugh.watchdogs.device.DeviceScreen
import dev.ohlaugh.watchdogs.home.HomeControlScreen
import dev.ohlaugh.watchdogs.lan.LanScreen
import dev.ohlaugh.watchdogs.nfc.NfcScreen
import dev.ohlaugh.watchdogs.radar.RadarScreen
import dev.ohlaugh.watchdogs.recon.ReconEngine
import dev.ohlaugh.watchdogs.trackers.TrackerScreen
import dev.ohlaugh.watchdogs.ui.Accent
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Bg
import dev.ohlaugh.watchdogs.ui.Cat
import dev.ohlaugh.watchdogs.ui.CatMood
import dev.ohlaugh.watchdogs.ui.moodColor
import dev.ohlaugh.watchdogs.ui.DotWave
import dev.ohlaugh.watchdogs.ui.Muted
import dev.ohlaugh.watchdogs.ui.Neon
import dev.ohlaugh.watchdogs.ui.NeonButton
import dev.ohlaugh.watchdogs.ui.NeonDim
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.Panel
import dev.ohlaugh.watchdogs.ui.ParticleText
import dev.ohlaugh.watchdogs.ui.AppTheme
import dev.ohlaugh.watchdogs.ui.TextHi
import dev.ohlaugh.watchdogs.ui.TypewriterText
import dev.ohlaugh.watchdogs.ui.Warn
import dev.ohlaugh.watchdogs.ui.grain
import dev.ohlaugh.watchdogs.wifi.WifiScreen
import kotlinx.coroutines.delay

const val APP_NAME = "WATCH_DOGS"

/** Moduły. Nowy moduł = wpis tutaj + gałąź w `when` w Content(). */
enum class Screen(val title: String, val tag: String, val description: String) {
    Home(APP_NAME, "", ""),
    SmartHome("Dom", "13 PROTOKOŁÓW · AUTO-WYKRYWANIE", "Uniwersalny pilot: sam znajduje światła, gniazdka, TV i głośniki w każdej sieci i daje do nich przyciski. Sceny, pilot TV, Wake-on-LAN."),
    Radar("Radar", "BLUETOOTH LE · WI-FI", "Mapa wszystkiego, co nadaje wokół ciebie. Profil każdego urządzenia."),
    Trackers("Anty-śledzenie", "AIRTAG · SMARTTAG · TILE", "Wykrywa lokalizatory, które jadą z tobą, i pomaga je namierzyć."),
    Lan("Skaner sieci", "TCP · MDNS · AUDYT", "Kto siedzi w twoim Wi-Fi, jakie ma otwarte porty i co jest dziurawe."),
    Wifi("Wi-Fi", "BEACONY · KANAŁY", "Sieci w okolicy, ich zabezpieczenia i najlepszy kanał dla twojego routera."),
    Nfc("NFC", "13,56 MHZ · NDEF · APDU", "Czytaj karty, programuj naklejki (Wi-Fi, wizytówka, akcje), klonuj tagi."),
    Device("System", "LINUX · SELINUX · SPRZĘT", "Co naprawdę siedzi w twoim telefonie i jak Android pilnuje aplikacji."),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { App() } }
    }
}

@Composable
fun App() {
    val context = LocalContext.current
    val engine = remember { ReconEngine(context) }
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    var booted by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        engine.refreshPermissions()
        engine.onForeground()
    }

    // Skanery działają tylko, gdy aplikacja jest na ekranie (oszczędzamy baterię, a Android i tak by je ubił).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> engine.onForeground()
                Lifecycle.Event.ON_STOP -> engine.onBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs); engine.onBackground() }
    }
    LaunchedEffect(Unit) { while (true) { delay(2000); engine.tick() } }

    Box(Modifier.fillMaxSize().background(Bg).grain()) {
        if (!booted) {
            BootScreen { booted = true }
            return@Box
        }
        Column(Modifier.safeDrawingPadding()) {
            if (screen != Screen.Home) TopBar(screen, engine) { screen = Screen.Home }
            Box(Modifier.weight(1f)) {
                when (screen) {
                    Screen.Home -> HomeScreen(engine, onOpen = { screen = it }) {
                        permLauncher.launch(ReconEngine.requiredPermissions())
                    }
                    Screen.SmartHome -> HomeControlScreen()
                    Screen.Radar -> RadarScreen(engine)
                    Screen.Trackers -> TrackerScreen(engine)
                    Screen.Lan -> LanScreen()
                    Screen.Wifi -> WifiScreen(engine)
                    Screen.Nfc -> NfcScreen()
                    Screen.Device -> DeviceScreen()
                }
            }
        }
    }
}

@Composable
private fun TopBar(screen: Screen, engine: ReconEngine, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("←", color = TextHi, style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.clickable(onClick = onBack).padding(end = 14.dp))
        Column(Modifier.weight(1f)) {
            Text("$APP_NAME / ${screen.tag}", color = Muted, style = MaterialTheme.typography.labelSmall)
            Text(screen.title, color = TextHi, style = MaterialTheme.typography.headlineMedium)
        }
        Text("■", color = if (engine.bleRunning) Ok else Muted, style = MaterialTheme.typography.labelSmall)
        Text(if (engine.bleRunning) " LIVE" else " OFF", color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

/** Ekran startowy: logo składa się z cząsteczek, a w tle "ładuje się system". */
@Composable
private fun BootScreen(onDone: () -> Unit) {
    val lines = listOf(
        "> init watch_dogs.sys",
        "> radio: bluetooth le ........ ok",
        "> radio: wi-fi ............... ok",
        "> radio: nfc 13.56 mhz ....... ok",
        "> network: tcp/mdns .......... ok",
        "> kot: obudzony",
    )
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (shown < lines.size) { delay(320); shown++ }
        delay(700)
        onDone()
    }
    Column(
        Modifier.fillMaxSize().clickable(onClick = onDone).safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Cat(CatMood.IDLE, TextHi, Modifier.fillMaxWidth().height(220.dp))
        ParticleText("WATCH\nDOGS", Modifier.fillMaxWidth().height(150.dp), color = TextHi, step = 3.dp, dotSize = 1.8.dp)
        Spacer(Modifier.height(24.dp))
        lines.take(shown).forEach { Text(it, color = if (it.endsWith("ok")) Muted else Accent, style = MaterialTheme.typography.labelLarge) }
    }
}

@Composable
private fun HomeScreen(engine: ReconEngine, onOpen: (Screen) -> Unit, onPermissions: () -> Unit) {
    val risk = engine.highestRisk()
    val devices = engine.tracks.size
    val mood = when {
        !engine.bleRunning -> CatMood.SLEEP
        risk == TrackerRisk.Level.HIGH -> CatMood.ALERT
        risk == TrackerRisk.Level.MEDIUM -> CatMood.HUNT
        devices > 0 -> CatMood.HAPPY
        else -> CatMood.IDLE
    }
    val catColor = moodColor(mood)
    val message = when {
        !engine.permissionsOk -> "Daj mi uprawnienia, to zacznę węszyć."
        !engine.btEnabled -> "Włącz Bluetooth – bez niego jestem ślepy."
        risk == TrackerRisk.Level.HIGH -> "Coś jedzie z tobą. Sprawdź zakładkę Anty-śledzenie."
        devices == 0 -> "Nasłuchuję…"
        else -> "Widzę $devices urządzeń i ${engine.wifi.size} sieci. Żadnego ogona."
    }

    LazyColumn {
        item {
            Box(Modifier.fillMaxWidth().height(340.dp)) {
                DotWave(Modifier.fillMaxSize(), color = Accent, spacing = 15.dp, centerY = 0.45f)
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    ParticleText(APP_NAME, Modifier.fillMaxWidth().height(70.dp), color = TextHi, step = 3.dp, dotSize = 1.8.dp)
                    // Nasz kot z cząsteczek. Dotknij go – kropki uciekną spod palca. W alarmie drży.
                    Cat(mood, catColor, Modifier.fillMaxWidth().height(200.dp))
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                TypewriterText(message, color = catColor, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(12.dp))
                if (!engine.permissionsOk) {
                    NeonButton("nadaj uprawnienia", onClick = onPermissions)
                    Spacer(Modifier.height(12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("URZĄDZENIA", "$devices", TextHi, Modifier.weight(1f))
                    Stat("SIECI", "${engine.wifi.size}", TextHi, Modifier.weight(1f))
                    Stat("TRACKERY", "${engine.activeTrackers.size}", when (risk) {
                        TrackerRisk.Level.HIGH -> Bad; TrackerRisk.Level.MEDIUM -> Warn; else -> Ok
                    }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(18.dp))
            }
        }
        items(Screen.entries.filter { it != Screen.Home }) { s -> ModuleRow(s) { onOpen(s) } }
        item {
            Text(
                "■ Używaj na swoich urządzeniach i sieciach albo za zgodą właściciela.",
                color = Muted, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(16.dp).padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier.border(1.dp, NeonDim, RoundedCornerShape(6.dp)).background(Panel.copy(alpha = 0.9f), RoundedCornerShape(6.dp)).padding(12.dp)
    ) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(value, color = color, style = MaterialTheme.typography.displaySmall)
    }
}

/** Wiersz modułu w stylu stron "pick a quickstart": mała etykieta, duży tytuł, opis, strzałka. */
@Composable
private fun ModuleRow(s: Screen, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(s.tag, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(s.title, color = TextHi, style = MaterialTheme.typography.headlineMedium)
        Text(s.description, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
        Text("OTWÓRZ →", color = Neon, style = MaterialTheme.typography.labelLarge)
    }
}
