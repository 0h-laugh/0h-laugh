package dev.ohlaugh.sonda.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.ohlaugh.sonda.core.BleDecode
import dev.ohlaugh.sonda.core.toHex
import dev.ohlaugh.sonda.ui.Bad
import dev.ohlaugh.sonda.ui.Explainer
import dev.ohlaugh.sonda.ui.Line
import dev.ohlaugh.sonda.ui.Ok
import dev.ohlaugh.sonda.ui.Section
import dev.ohlaugh.sonda.ui.SectionCard
import dev.ohlaugh.sonda.ui.StatusText

/** To, co zapamiętujemy z jednego pakietu rozgłoszeniowego. */
data class BleDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val txPower: Int?,
    val connectable: Boolean,
    val manufacturer: List<String>,
    val services: List<String>,
    val lastSeen: Long,
    val packets: Int,
)

private fun blePermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

private fun hasAll(context: Context, perms: Array<String>) =
    perms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

@SuppressLint("MissingPermission") // uprawnienia sprawdzamy ręcznie (granted) przed skanowaniem
@Composable
fun BleScreen() {
    val context = LocalContext.current
    val perms = remember { blePermissions() }
    var granted by remember { mutableStateOf(hasAll(context, perms)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasAll(context, perms)
    }

    val adapter = remember { context.getSystemService(BluetoothManager::class.java)?.adapter }
    val devices = remember { mutableStateMapOf<String, BleDevice>() }
    var scanning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val callback = remember {
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val prev = devices[result.device.address]
                devices[result.device.address] = toDevice(result, (prev?.packets ?: 0) + 1)
            }

            override fun onScanFailed(errorCode: Int) {
                error = when (errorCode) {
                    SCAN_FAILED_ALREADY_STARTED -> "Skan już trwa"
                    SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
                        "System odmówił (zbyt częste skany? Android pozwala na 5 startów na 30 s)"
                    else -> "Błąd skanowania: $errorCode"
                }
                scanning = false
            }
        }
    }

    // Skan działa tylko, gdy scanning == true i ekran jest widoczny. onDispose sprząta przy wyjściu.
    DisposableEffect(scanning, granted) {
        val scanner = adapter?.bluetoothLeScanner
        if (scanning && granted && scanner != null) {
            error = null
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            try { scanner.startScan(null, settings, callback) } catch (e: SecurityException) { error = e.message }
        }
        onDispose {
            if (scanning && scanner != null) runCatching { scanner.stopScan(callback) }
        }
    }

    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        item {
            when {
                adapter == null -> StatusText("Ten telefon nie ma Bluetooth.", Bad)
                !granted -> Button(onClick = { launcher.launch(perms) }) { Text("Daj uprawnienia do Bluetooth") }
                !adapter.isEnabled -> Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }) { Text("Włącz Bluetooth") }
                else -> Button(onClick = { scanning = !scanning }) {
                    Text(if (scanning) "Zatrzymaj skan" else "Skanuj")
                }
            }
            error?.let { StatusText(it, Bad) }
            if (scanning || devices.isNotEmpty())
                StatusText("Urządzeń: ${devices.size}" + if (scanning) " · skanuję…" else "", Ok)
        }

        items(devices.values.sortedByDescending { it.rssi }, key = { it.address }) { d ->
            SectionCard(
                Section(
                    d.name ?: "(bez nazwy)",
                    buildList {
                        add(Line("Adres", d.address, mono = true))
                        add(Line("Sygnał", "${d.rssi} dBm · ~%.1f m".format(BleDecode.distanceMeters(d.rssi))))
                        d.txPower?.let { add(Line("Moc nadawania", "$it dBm")) }
                        add(Line("Połączalne", if (d.connectable) "tak" else "nie (tylko nadaje)"))
                        d.manufacturer.forEach { add(Line("Producent", it)) }
                        if (d.services.isNotEmpty()) add(Line("Usługi", d.services.joinToString(", "), mono = true))
                        add(Line("Pakietów", "${d.packets}"))
                    },
                )
            )
        }

        item {
            Explainer(
                "Urządzenia BLE co kilkadziesiąt-kilkaset ms rozgłaszają krótkie pakiety (do 31 B), nawet gdy nikt " +
                    "się z nimi nie łączy. Tak słuchawki, zegarki i lokalizatory dają znać, że istnieją.",
                "Adres MAC zwykle jest LOSOWY i zmienia się co kilkanaście minut – to ochrona prywatności, żeby nie " +
                    "dało się Cię śledzić po słuchawkach. Dlatego to samo urządzenie może pojawić się kilka razy.",
                "„Producent” to pole Manufacturer Specific Data: 2 bajty ID firmy + jej własne dane. Apple w pierwszym " +
                    "bajcie wpisuje typ komunikatu – stąd widać np. AirTagi (Find My).",
                "Odległość liczona z RSSI jest bardzo przybliżona: ciało, ściany i odbicia zmieniają sygnał o 10–20 dB.",
                "Ćwiczenie: dopisz w BleDecode.kt rozpoznawanie iBeaconów (UUID, major, minor) albo połącz się z " +
                    "urządzeniem przez connectGatt() i odczytaj poziom baterii (usługa 0x180F).",
            )
        }
    }
}

@SuppressLint("MissingPermission")
private fun toDevice(r: ScanResult, packets: Int): BleDevice {
    val record = r.scanRecord
    val mfr = mutableListOf<String>()
    record?.manufacturerSpecificData?.let { sparse ->
        for (i in 0 until sparse.size()) {
            val id = sparse.keyAt(i)
            val data = sparse.valueAt(i) ?: ByteArray(0)
            mfr += "${BleDecode.describe(id, data)}  [${data.toHex()}]"
        }
    }
    val name = record?.deviceName ?: runCatching { r.device.name }.getOrNull()
    val tx = if (r.txPower != ScanResult.TX_POWER_NOT_PRESENT) r.txPower
        else record?.txPowerLevel?.takeIf { it != Int.MIN_VALUE }
    return BleDevice(
        address = r.device.address,
        name = name,
        rssi = r.rssi,
        txPower = tx,
        connectable = r.isConnectable,
        manufacturer = mfr,
        services = record?.serviceUuids?.map { it.toString().removeSuffix("-0000-1000-8000-00805f9b34fb").removePrefix("0000") }
            ?: emptyList(),
        lastSeen = System.currentTimeMillis(),
        packets = packets,
    )
}
