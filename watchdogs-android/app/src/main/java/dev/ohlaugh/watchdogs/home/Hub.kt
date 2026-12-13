package dev.ohlaugh.watchdogs.home

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohlaugh.watchdogs.core.rgbOf
import dev.ohlaugh.watchdogs.home.drivers.CastDriver
import dev.ohlaugh.watchdogs.home.drivers.GoveeDriver
import dev.ohlaugh.watchdogs.home.drivers.HueDriver
import dev.ohlaugh.watchdogs.home.drivers.KasaDriver
import dev.ohlaugh.watchdogs.home.drivers.LgDriver
import dev.ohlaugh.watchdogs.home.drivers.LifxDriver
import dev.ohlaugh.watchdogs.home.drivers.RokuDriver
import dev.ohlaugh.watchdogs.home.drivers.SamsungDriver
import dev.ohlaugh.watchdogs.home.drivers.ShellyDriver
import dev.ohlaugh.watchdogs.home.drivers.TuyaDriver
import dev.ohlaugh.watchdogs.home.drivers.UpnpDriver
import dev.ohlaugh.watchdogs.home.drivers.WizDriver
import dev.ohlaugh.watchdogs.home.drivers.YeelightDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Wszystkie sterowniki. Nowa marka = nowy obiekt Driver dopisany tutaj. */
val DRIVERS: List<Driver> = listOf(
    CastDriver, SamsungDriver, LgDriver, RokuDriver, UpnpDriver,
    HueDriver, WizDriver, YeelightDriver, LifxDriver, GoveeDriver, ShellyDriver, KasaDriver, TuyaDriver,
)

enum class DriverRun { WAITING, RUNNING, DONE, FAILED }

/**
 * Centrala: odpala wszystkie sterowniki równolegle, scala wyniki (ten sam sprzęt widziany przez dwa protokoły
 * = jedna karta) i pamięta, co było w danej sieci – żebyś widział, co doszło, a co zniknęło.
 */
class HomeHub(context: Context, private val scope: CoroutineScope) {
    val env = HomeEnv(context)
    private val memory = env.app.getSharedPreferences("home_memory", Context.MODE_PRIVATE)

    val devices = mutableStateListOf<SmartDevice>()
    val runs = mutableStateMapOf<String, DriverRun>()
    val counts = mutableStateMapOf<String, Int>()
    var scanning by mutableStateOf(false); private set
    var network by mutableStateOf("?"); private set
    var known by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var lastScene by mutableStateOf<String?>(null)
    private var job: Job? = null

    /** Klucz sieci = nazwa Wi-Fi (SSID). Dzięki temu każdy dom ma swoją pamięć. */
    @Suppress("DEPRECATION")
    private fun networkKey(): String {
        val wifi = env.app.getSystemService(WifiManager::class.java)
        val ssid = runCatching { wifi.connectionInfo?.ssid }.getOrNull()?.trim('"')
        return ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "sieć bez nazwy"
    }

    fun discover() {
        job?.cancel()
        devices.forEach { it.close() }
        devices.clear(); counts.clear()
        DRIVERS.forEach { runs[it.name] = DriverRun.WAITING }
        network = networkKey()
        known = loadKnown(network)
        scanning = true
        job = scope.launch {
            coroutineScope {
                DRIVERS.forEach { d ->
                    launch {
                        runs[d.name] = DriverRun.RUNNING
                        val found = runCatching {
                            withTimeoutOrNull(15_000) { withContext(Dispatchers.IO) { d.discover(env) } } ?: emptyList()
                        }
                        runs[d.name] = if (found.isSuccess) DriverRun.DONE else DriverRun.FAILED
                        val list = found.getOrDefault(emptyList())
                        counts[d.name] = list.size
                        list.forEach(::add)
                    }
                }
            }
            scanning = false
            persist(network)
        }
    }

    private fun add(d: SmartDevice) {
        val i = devices.indexOfFirst { it.mergeKey == d.mergeKey || it.id == d.id }
        if (i < 0) { devices += d; return }
        val cur = devices[i]
        devices[i] = when {
            cur.id == d.id -> d
            cur is MergedDevice -> cur.plus(d)
            else -> MergedDevice(listOf(cur, d).sortedBy { it.priority })
        }
    }

    private fun allIds(d: SmartDevice): List<String> = if (d is MergedDevice) d.parts.map { it.id } else listOf(d.id)

    private fun loadKnown(net: String): Map<String, String> = runCatching {
        val o = JSONObject(memory.getString(net, "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    /** Zapamiętuje urządzenia tej sieci (id -> nazwa). Stare, których dawno nie ma, można wyczyścić. */
    private fun persist(net: String) {
        val o = JSONObject()
        known.forEach { (k, v) -> o.put(k, v) }
        devices.forEach { d -> o.put(allIds(d).first(), d.name) }
        memory.edit().putString(net, o.toString()).apply()
    }

    fun newIds(): Set<String> = if (known.isEmpty()) emptySet() else
        devices.filter { d -> allIds(d).none { it in known } }.map { it.id }.toSet()

    fun missing(): List<String> {
        if (scanning) return emptyList()
        val present = devices.flatMap(::allIds).toSet()
        return known.filterKeys { it !in present }.values.toList()
    }

    /** "Zapomnij" urządzenia, których już nie ma (np. wyrzucony sprzęt). */
    fun forgetMissing() {
        val present = devices.flatMap(::allIds).toSet()
        known = known.filterKeys { it in present }
        persist(network)
    }

    // ---------- sceny ----------

    private fun lights() = devices.filter { (it.kind == Kind.LIGHT || it.kind == Kind.PLUG) && Cap.POWER in it.caps }
    private fun colored() = devices.filter { Cap.COLOR in it.caps }
    private fun players() = devices.filter { Cap.MEDIA in it.caps }

    private suspend fun each(list: List<SmartDevice>, action: (SmartDevice) -> Unit): Int = withContext(Dispatchers.IO) {
        list.map { d -> async { runCatching { action(d) }.isSuccess } }.awaitAll().count { it }
    }

    fun scene(name: String) {
        scope.launch {
            lastScene = "$name…"
            val ok = when (name) {
                "Zgaś wszystko" -> each(lights()) { it.setPower(false) } + each(players()) { it.media(MediaCmd.PAUSE) }
                "Zapal" -> each(lights()) { d ->
                    if (Cap.COLOR in d.caps) d.setColor(rgbOf(255, 214, 170), 100)
                    else { d.setPower(true); if (Cap.BRIGHTNESS in d.caps) d.setBrightness(100) }
                }
                "Kino" -> each(lights()) { d ->
                    when {
                        Cap.COLOR in d.caps -> d.setColor(rgbOf(255, 90, 20), 8)
                        Cap.BRIGHTNESS in d.caps -> d.setBrightness(8)
                        d.kind == Kind.LIGHT -> d.setPower(false)
                        else -> Unit
                    }
                }
                "Disco" -> {
                    val palette = listOf(rgbOf(255, 0, 80), rgbOf(0, 200, 255), rgbOf(123, 97, 255), rgbOf(0, 255, 120), rgbOf(255, 180, 0))
                    var n = 0
                    repeat(16) { i ->
                        n = each(colored()) { it.setColor(palette[(i + it.id.hashCode()).mod(palette.size)], 100) }
                        delay(700)
                    }
                    n
                }
                "Alarm" -> {
                    var n = 0
                    repeat(5) {
                        n = each(colored()) { it.setColor(rgbOf(255, 0, 0), 100) }
                        delay(450)
                        each(colored()) { it.setBrightness(10) }
                        delay(450)
                    }
                    n
                }
                else -> 0
            }
            lastScene = "$name: wykonano na $ok urządz."
        }
    }

    fun shutdown() { job?.cancel(); devices.forEach { it.close() } }
}

val SCENES = listOf("Zgaś wszystko", "Zapal", "Kino", "Disco", "Alarm")
