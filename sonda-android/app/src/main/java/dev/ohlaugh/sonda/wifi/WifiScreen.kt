package dev.ohlaugh.sonda.wifi

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.ohlaugh.sonda.core.WifiDecode
import dev.ohlaugh.sonda.ui.Bad
import dev.ohlaugh.sonda.ui.Explainer
import dev.ohlaugh.sonda.ui.Line
import dev.ohlaugh.sonda.ui.Ok
import dev.ohlaugh.sonda.ui.Section
import dev.ohlaugh.sonda.ui.SectionCard
import dev.ohlaugh.sonda.ui.StatusText

data class WifiNet(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val freq: Int,
    val security: String,
    val standard: String?,
    val widthMhz: Int?,
)

@Suppress("DEPRECATION") // SSID jako String jest prostszy w nauce niż WifiSsid z API 33
private fun ScanResult.toNet() = WifiNet(
    ssid = SSID.takeIf { it.isNotEmpty() } ?: "(ukryta sieć)",
    bssid = BSSID ?: "?",
    rssi = level,
    freq = frequency,
    security = WifiDecode.security(capabilities ?: ""),
    standard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) when (wifiStandard) {
        ScanResult.WIFI_STANDARD_LEGACY -> "a/b/g"
        ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4 (n)"
        ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5 (ac)"
        ScanResult.WIFI_STANDARD_11AX -> "Wi-Fi 6 (ax)"
        8 -> "Wi-Fi 7 (be)" // ScanResult.WIFI_STANDARD_11BE
        else -> null
    } else null,
    widthMhz = when (channelWidth) {
        ScanResult.CHANNEL_WIDTH_20MHZ -> 20
        ScanResult.CHANNEL_WIDTH_40MHZ -> 40
        ScanResult.CHANNEL_WIDTH_80MHZ -> 80
        ScanResult.CHANNEL_WIDTH_160MHZ -> 160
        ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
        5 -> 320 // CHANNEL_WIDTH_320MHZ (Wi-Fi 7)
        else -> null
    },
)

@SuppressLint("MissingPermission")
@Composable
fun WifiScreen() {
    val context = LocalContext.current
    val wifi = remember { context.applicationContext.getSystemService(WifiManager::class.java) }
    val perm = Manifest.permission.ACCESS_FINE_LOCATION
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    var nets by remember { mutableStateOf<List<WifiNet>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        nets = try {
            wifi.scanResults.map { it.toNet() }.sortedByDescending { it.rssi }
        } catch (e: SecurityException) { emptyList() }
    }

    // System ogłasza "są nowe wyniki" broadcastem; nasłuchujemy go, gdy ekran jest otwarty.
    DisposableEffect(granted) {
        if (!granted) return@DisposableEffect onDispose { }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                refresh()
                status = if (i.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false))
                    "Świeże wyniki" else "Android zwrócił wyniki z pamięci (skan odrzucony)"
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        refresh()
        onDispose { context.unregisterReceiver(receiver) }
    }

    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        item {
            if (!granted) {
                Button(onClick = { launcher.launch(perm) }) { Text("Daj uprawnienie do lokalizacji") }
                StatusText("Android wymaga lokalizacji do skanowania Wi-Fi, bo lista sieci zdradza, gdzie jesteś.")
            } else {
                Button(onClick = {
                    @Suppress("DEPRECATION")
                    val started = wifi.startScan()
                    status = if (started) "Skanuję…"
                    else "Skan odrzucony – Android pozwala na 4 skany na 2 minuty. Pokazuję ostatnie wyniki."
                }) { Text("Skanuj") }
                if (!wifi.isWifiEnabled) StatusText("Wi-Fi jest wyłączone – wyniki mogą być puste.", Bad)
                status?.let { StatusText(it, Ok) }
                StatusText("Sieci: ${nets.size}")
            }
        }

        items(nets, key = { it.bssid + it.freq }) { n ->
            SectionCard(
                Section(
                    "${"▮".repeat(WifiDecode.bars(n.rssi))}${"▯".repeat(4 - WifiDecode.bars(n.rssi))}  ${n.ssid}",
                    listOfNotNull(
                        Line("BSSID", n.bssid, mono = true),
                        Line("Sygnał", "${n.rssi} dBm"),
                        Line("Pasmo", "${WifiDecode.band(n.freq)} · kanał ${WifiDecode.channel(n.freq) ?: "?"} · ${n.freq} MHz"),
                        n.widthMhz?.let { Line("Szerokość", "$it MHz") },
                        n.standard?.let { Line("Standard", it) },
                        Line("Zabezpieczenia", n.security),
                    ),
                )
            )
        }

        item {
            Explainer(
                "Router co ~100 ms wysyła ramkę „beacon” z nazwą sieci (SSID), adresem (BSSID) i opisem zabezpieczeń. " +
                    "Telefon niczego nie łamie – tylko słucha tego, co wszyscy i tak nadają.",
                "Kanały na 2,4 GHz nachodzą na siebie; nienakładające się to 1, 6 i 11. Jeśli sąsiedzi siedzą na tym " +
                    "samym kanale co Ty, Twoje Wi-Fi zwalnia. Sprawdź to i zmień kanał w routerze.",
                "Pierwsze 3 bajty BSSID to OUI – identyfikator producenta karty sieciowej.",
                "Ćwiczenie: narysuj wykres zajętości kanałów (ile sieci na kanał i jak silnych) na Canvas w Compose.",
            )
        }
    }
}
