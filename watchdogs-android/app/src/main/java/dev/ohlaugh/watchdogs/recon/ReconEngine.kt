package dev.ohlaugh.watchdogs.recon

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.ohlaugh.watchdogs.core.Advert
import dev.ohlaugh.watchdogs.core.BleDecode
import dev.ohlaugh.watchdogs.core.Category
import dev.ohlaugh.watchdogs.core.DeviceClassifier
import dev.ohlaugh.watchdogs.core.Profile
import dev.ohlaugh.watchdogs.core.TrackerRisk
import dev.ohlaugh.watchdogs.core.WifiDecode
import kotlin.math.abs

/** Wszystko, co wiemy o jednym nadajniku BLE. Niezmienny obiekt = Compose łatwo wykrywa zmiany. */
data class Track(
    val address: String,
    val name: String?,
    val profile: Profile,
    val advert: Advert,
    val rssi: Int,
    val txPower: Int?,
    val connectable: Boolean,
    val firstSeen: Long,
    val lastSeen: Long,
    val packets: Int,
    /** Historia RSSI, próbka co ~1 s. */
    val history: List<Int>,
    val lastSample: Long,
) {
    val isTracker get() = profile.tracker != null
    fun risk(now: Long): TrackerRisk.Level? =
        profile.tracker?.let { TrackerRisk.assess(firstSeen, lastSeen, now, profile.separatedFromOwner, it) }
}

data class WifiNet(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val freq: Int,
    val security: String,
    val standard: String?,
    val widthMhz: Int?,
) {
    val channel get() = WifiDecode.channel(freq)
    val hidden get() = ssid.isEmpty()
}

/**
 * Silnik rekonesansu: jeden wspólny skaner BLE i Wi-Fi dla całej aplikacji
 * (radar, wykrywacz trackerów, ekran główny). Stan trzymamy w obiektach "snapshot state",
 * więc każdy ekran Compose odświeża się sam, gdy coś się zmieni.
 *
 * Callbacki BLE i broadcasty Wi-Fi przychodzą w wątku głównym, więc możemy od razu zmieniać stan.
 */
class ReconEngine(context: Context) {
    private val app = context.applicationContext
    private val btAdapter get() = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val wifiManager = app.getSystemService(WifiManager::class.java)

    val tracks = mutableStateMapOf<String, Track>()
    var wifi by mutableStateOf<List<WifiNet>>(emptyList()); private set
    var bleRunning by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    var permissionsOk by mutableStateOf(hasPermissions(app)); private set

    /** Lokalizatory oznaczone jako "moje" – nie alarmujemy o nich. */
    val ignored = mutableStateListOf<String>()

    private var wantBle = true
    private var receiverOn = false
    private var lastWifiScan = 0L

    val btEnabled: Boolean get() = btAdapter?.isEnabled == true

    // ---------------------------------------------------------------- BLE
    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = onAdvert(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::onAdvert)
        override fun onScanFailed(errorCode: Int) {
            bleRunning = false
            error = when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> null
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
                    "Android odrzucił skan (limit: 5 startów na 30 s). Odczekaj chwilę."
                else -> "Błąd skanowania BLE: $errorCode"
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun onAdvert(r: ScanResult) {
        val t = System.currentTimeMillis()
        val rec = r.scanRecord
        val mfr = buildMap {
            rec?.manufacturerSpecificData?.let { sa -> for (i in 0 until sa.size()) put(sa.keyAt(i), sa.valueAt(i) ?: ByteArray(0)) }
        }
        val services = rec?.serviceUuids.orEmpty().mapNotNull { BleDecode.shortUuid(it.toString()) }
        val sdata = buildMap {
            rec?.serviceData?.forEach { (k, v) -> BleDecode.shortUuid(k.toString())?.let { put(it, v ?: ByteArray(0)) } }
        }
        val name = rec?.deviceName ?: runCatching { r.device.name }.getOrNull()
        val advert = Advert(name, mfr, services, sdata)
        val addr = r.device.address
        val old = tracks[addr]

        // Ograniczamy liczbę aktualizacji: dziesiątki pakietów na sekundę zamęczyłyby UI.
        if (old != null && t - old.lastSeen < 700 && abs(old.rssi - r.rssi) < 4) return

        val sample = old == null || t - old.lastSample >= 1000
        tracks[addr] = Track(
            address = addr,
            name = name ?: old?.name,
            profile = DeviceClassifier.classify(advert),
            advert = advert,
            rssi = r.rssi,
            txPower = if (r.txPower != ScanResult.TX_POWER_NOT_PRESENT) r.txPower else null,
            connectable = r.isConnectable,
            firstSeen = old?.firstSeen ?: t,
            lastSeen = t,
            packets = (old?.packets ?: 0) + 1,
            history = if (sample) ((old?.history ?: emptyList()) + r.rssi).takeLast(90) else old!!.history,
            lastSample = if (sample) t else old!!.lastSample,
        )
    }

    @SuppressLint("MissingPermission")
    fun startBle() {
        wantBle = true
        refreshPermissions()
        val scanner = btAdapter?.bluetoothLeScanner
        if (!permissionsOk || bleRunning || scanner == null || !btEnabled) return
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, callback)
            bleRunning = true
            error = null
        } catch (e: Exception) {
            error = e.message
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBle(userRequested: Boolean = true) {
        if (userRequested) wantBle = false
        if (bleRunning) runCatching { btAdapter?.bluetoothLeScanner?.stopScan(callback) }
        bleRunning = false
    }

    // ---------------------------------------------------------------- Wi-Fi
    private val wifiReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = refreshWifi()
    }

    @SuppressLint("MissingPermission")
    fun refreshWifi() {
        wifi = try {
            wifiManager.scanResults.map { it.toNet() }.sortedByDescending { it.rssi }
        } catch (e: SecurityException) { emptyList() }
    }

    /** Zwraca false, gdy Android odrzucił skan (limit 4 skany / 2 min). */
    fun scanWifi(): Boolean {
        lastWifiScan = System.currentTimeMillis()
        @Suppress("DEPRECATION")
        return runCatching { wifiManager.startScan() }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- cykl życia
    fun onForeground() {
        refreshPermissions()
        if (!receiverOn) {
            ContextCompat.registerReceiver(app, wifiReceiver,
                IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverOn = true
        }
        if (permissionsOk) { refreshWifi(); scanWifi() }
        if (wantBle) startBle()
    }

    fun onBackground() {
        stopBle(userRequested = false)
        if (receiverOn) { runCatching { app.unregisterReceiver(wifiReceiver) }; receiverOn = false }
    }

    /** Wołane co ~2 s: czyści stare wpisy, ponawia skan Wi-Fi, pilnuje BLE. */
    fun tick() {
        now = System.currentTimeMillis()
        val stale = tracks.values.filter { tr ->
            val age = now - tr.lastSeen
            if (tr.isTracker) age > 30 * 60_000 else age > 90_000
        }
        stale.forEach { tracks.remove(it.address) }
        if (permissionsOk && now - lastWifiScan > 35_000) scanWifi()
        if (wantBle && !bleRunning && btEnabled) startBle()
    }

    fun refreshPermissions() { permissionsOk = hasPermissions(app) }

    fun clear() = tracks.clear()

    // ---------------------------------------------------------------- pomocnicze
    val activeTrackers: List<Track> get() = tracks.values.filter { it.isTracker && it.address !in ignored }

    fun highestRisk(): TrackerRisk.Level? = activeTrackers.mapNotNull { it.risk(now) }.maxByOrNull { it.ordinal }

    fun countBy(): Map<Category, Int> = tracks.values.groupingBy { it.profile.category }.eachCount()

    companion object {
        fun requiredPermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

        fun hasPermissions(c: Context) = requiredPermissions().all {
            ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}

@Suppress("DEPRECATION")
private fun android.net.wifi.ScanResult.toNet() = WifiNet(
    ssid = SSID.orEmpty(),
    bssid = BSSID ?: "?",
    rssi = level,
    freq = frequency,
    security = WifiDecode.security(capabilities ?: ""),
    standard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) when (wifiStandard) {
        android.net.wifi.ScanResult.WIFI_STANDARD_LEGACY -> "a/b/g"
        android.net.wifi.ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4"
        android.net.wifi.ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5"
        android.net.wifi.ScanResult.WIFI_STANDARD_11AX -> "Wi-Fi 6"
        8 -> "Wi-Fi 7"
        else -> null
    } else null,
    widthMhz = when (channelWidth) {
        android.net.wifi.ScanResult.CHANNEL_WIDTH_20MHZ -> 20
        android.net.wifi.ScanResult.CHANNEL_WIDTH_40MHZ -> 40
        android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ -> 80
        android.net.wifi.ScanResult.CHANNEL_WIDTH_160MHZ, android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
        5 -> 320
        else -> null
    },
)
