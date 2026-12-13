package dev.ohlaugh.watchdogs.home.drivers

import dev.ohlaugh.watchdogs.core.ColorMath
import dev.ohlaugh.watchdogs.core.Govee
import dev.ohlaugh.watchdogs.core.Kasa
import dev.ohlaugh.watchdogs.core.Lifx
import dev.ohlaugh.watchdogs.core.Wiz
import dev.ohlaugh.watchdogs.core.Yeelight
import dev.ohlaugh.watchdogs.core.rgbOf
import dev.ohlaugh.watchdogs.core.toHex
import dev.ohlaugh.watchdogs.home.Cap
import dev.ohlaugh.watchdogs.home.DeviceState
import dev.ohlaugh.watchdogs.home.Driver
import dev.ohlaugh.watchdogs.home.HomeEnv
import dev.ohlaugh.watchdogs.home.Kind
import dev.ohlaugh.watchdogs.home.Net
import dev.ohlaugh.watchdogs.home.SmartDevice
import dev.ohlaugh.watchdogs.core.Ssdp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.InetAddress
import kotlin.math.roundToInt

private val LIGHT = setOf(Cap.POWER, Cap.BRIGHTNESS, Cap.COLOR)

// ===================== WiZ (Philips/Signify, tanie żarówki z marketów) =====================

class WizLight(mac: String, name: String, model: String, host: String, plug: Boolean) : SmartDevice(
    id = "wiz:$mac", name = name, brand = "WiZ", model = model, host = host,
    kind = if (plug) Kind.PLUG else Kind.LIGHT,
    caps = if (plug) setOf(Cap.POWER) else LIGHT,
    protocol = "WiZ · UDP:38899 JSON",
    lesson = "WiZ przyjmuje komendy JSON po UDP bez żadnego hasła ani szyfrowania – każdy w sieci może zmienić kolor. " +
        "Taki jest koszt „działa od razu po wyjęciu z pudełka”. Ochrona: żarówki trzymaj w osobnej sieci IoT.",
) {
    private fun cmd(json: String): JSONObject? =
        Net.udpSend(host, Wiz.PORT, json.toByteArray(), 1500)?.let { runCatching { JSONObject(String(it)) }.getOrNull() }

    override fun refresh(): DeviceState {
        val r = cmd(Wiz.GET_PILOT)?.optJSONObject("result") ?: error("Brak odpowiedzi")
        val color = if (r.has("r")) rgbOf(r.optInt("r"), r.optInt("g"), r.optInt("b")) else null
        return DeviceState(on = r.optBoolean("state"), brightness = r.optInt("dimming", -1).takeIf { it >= 0 }, color = color,
            info = "RSSI ${r.optInt("rssi")} dBm")
    }
    override fun setPower(on: Boolean) { cmd(Wiz.setPower(on)) ?: error("Brak odpowiedzi") }
    override fun setBrightness(pct: Int) { cmd(Wiz.setBrightness(pct)) ?: error("Brak odpowiedzi") }
    override fun setColor(rgb: Int, brightness: Int) { cmd(Wiz.setColor(rgb, brightness)) ?: error("Brak odpowiedzi") }
}

object WizDriver : Driver {
    override val name = "WiZ"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.udpCollect(Wiz.GET_PILOT.toByteArray(), Net.broadcast(env.app), Wiz.PORT, 2500).mapNotNull { u ->
            val r = runCatching { JSONObject(u.text).optJSONObject("result") }.getOrNull() ?: return@mapNotNull null
            val mac = r.optString("mac").ifBlank { u.from }
            val cfg = Net.udpSend(u.from, Wiz.PORT, """{"method":"getSystemConfig","params":{}}""".toByteArray(), 1200)
                ?.let { runCatching { JSONObject(String(it)).optJSONObject("result") }.getOrNull() }
            val module = cfg?.optString("moduleName") ?: ""
            WizLight(mac, "WiZ ${mac.takeLast(4).uppercase()}", module.ifBlank { "WiZ" }, u.from,
                plug = module.contains("SOCKET", true))
        }
    }
}

// ===================== Yeelight (Xiaomi) =====================

class YeelightLamp(id: String, name: String, model: String, host: String, private val port: Int, color: Boolean,
                   private val initial: DeviceState) : SmartDevice(
    id = "yeelight:$id", name = name, brand = "Yeelight", model = model, host = host, kind = Kind.LIGHT,
    caps = if (color) LIGHT else setOf(Cap.POWER, Cap.BRIGHTNESS),
    protocol = "Yeelight · TCP:$port JSON",
    lesson = "Yeelight wymaga włączenia „LAN Control” w aplikacji – wtedy każdy w sieci steruje lampą bez hasła. " +
        "To przykład „bezpieczeństwa przez domyślne wyłączenie”: dobra praktyka, o ile nie zapomnisz, że to włączyłeś.",
) {
    private fun send(line: String) {
        val r = Net.tcpLine(host, port, line) ?: return
        if (r.contains("\"error\"")) error(JSONObject(r).optJSONObject("error")?.optString("message") ?: r)
    }
    override fun refresh(): DeviceState {
        val r = Net.tcpLine(host, port, Yeelight.cmd(9, "get_prop", "power", "bright", "rgb")) ?: return initial
        val a = JSONObject(r).optJSONArray("result") ?: return initial
        return DeviceState(on = a.optString(0) == "on", brightness = a.optString(1).toIntOrNull(), color = a.optString(2).toIntOrNull())
    }
    override fun setPower(on: Boolean) = send(Yeelight.power(on))
    override fun setBrightness(pct: Int) = send(Yeelight.brightness(pct))
    override fun setColor(rgb: Int, brightness: Int) { send(Yeelight.color(rgb)); send(Yeelight.brightness(brightness)) }
}

object YeelightDriver : Driver {
    override val name = "Yeelight"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.multicast(env.app) {
            Net.udpCollect(Ssdp.search("wifi_bulb", port = Yeelight.DISCOVERY_PORT).toByteArray(),
                InetAddress.getByName(Ssdp.GROUP), Yeelight.DISCOVERY_PORT, 2500)
        }.mapNotNull { u ->
            val h = Ssdp.parse(u.text)
            val loc = h["location"] ?: return@mapNotNull null   // yeelight://192.168.1.5:55443
            val m = Regex("//([^:]+):(\\d+)").find(loc) ?: return@mapNotNull null
            val support = h["support"] ?: ""
            YeelightLamp(
                id = h["id"] ?: loc, name = h["name"]?.takeIf { it.isNotBlank() } ?: "Yeelight ${h["model"] ?: ""}".trim(),
                model = h["model"] ?: "", host = m.groupValues[1], port = m.groupValues[2].toInt(),
                color = support.contains("set_rgb"),
                initial = DeviceState(on = h["power"] == "on", brightness = h["bright"]?.toIntOrNull(), color = h["rgb"]?.toIntOrNull()),
            )
        }
    }
}

// ===================== LIFX =====================

class LifxBulb(private val target: ByteArray, name: String, host: String) : SmartDevice(
    id = "lifx:" + target.copyOf(6).toHex().replace(" ", ""), name = name, brand = "LIFX", model = "LIFX", host = host,
    kind = Kind.LIGHT, caps = LIGHT, protocol = "LIFX LAN · UDP:56700 binarny",
    lesson = "LIFX mówi binarnym protokołem: 36 bajtów nagłówka little-endian + dane. Brak haseł w LAN-ie. " +
        "Zajrzyj do core/LightProtocols.kt – to świetne ćwiczenie z pakowania bajtów (ByteBuffer).",
) {
    private var bri = 100
    private fun send(type: Int, payload: ByteArray, wait: Boolean = false): ByteArray? =
        Net.udpSend(host, Lifx.PORT, Lifx.packet(type, target, payload, resRequired = wait), if (wait) 1500 else 0)

    override fun refresh(): DeviceState {
        val st = send(Lifx.LIGHT_GET, ByteArray(0), wait = true)?.let { Lifx.lightState(it) } ?: error("Brak odpowiedzi")
        bri = (st.bri / 655.35).roundToInt()
        return DeviceState(on = st.on, brightness = bri, info = st.label.ifBlank { null })
    }
    override fun setPower(on: Boolean) { send(Lifx.LIGHT_SET_POWER, Lifx.setPower(on)) }
    override fun setBrightness(pct: Int) { bri = pct; send(Lifx.LIGHT_SET_COLOR, Lifx.setColor(0xFFE0B0, pct)) }
    override fun setColor(rgb: Int, brightness: Int) { send(Lifx.LIGHT_SET_COLOR, Lifx.setColor(rgb, brightness)) }
}

object LifxDriver : Driver {
    override val name = "LIFX"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.udpCollect(Lifx.packet(Lifx.GET_SERVICE, resRequired = true), Net.broadcast(env.app), Lifx.PORT, 2000)
            .mapNotNull { u ->
                val h = Lifx.header(u.data)?.takeIf { it.type == Lifx.STATE_SERVICE } ?: return@mapNotNull null
                val label = Net.udpSend(u.from, Lifx.PORT, Lifx.packet(Lifx.LIGHT_GET, h.target, resRequired = true), 1200)
                    ?.let { Lifx.lightState(it)?.label }
                LifxBulb(h.target, label?.ifBlank { null } ?: "LIFX", u.from)
            }
    }
}

// ===================== Govee =====================

class GoveeLight(mac: String, sku: String, host: String) : SmartDevice(
    id = "govee:$mac", name = "Govee $sku", brand = "Govee", model = sku, host = host, kind = Kind.LIGHT, caps = LIGHT,
    protocol = "Govee LAN API · UDP:4003",
    lesson = "Govee ma oficjalne LAN API (włącz „LAN Control” w aplikacji przy urządzeniu). Komendy to JSON po UDP, bez hasła.",
) {
    private fun send(json: String) { Net.udpSend(host, Govee.CMD_PORT, json.toByteArray()) }
    override fun setPower(on: Boolean) = send(Govee.power(on))
    override fun setBrightness(pct: Int) = send(Govee.brightness(pct))
    override fun setColor(rgb: Int, brightness: Int) { send(Govee.color(rgb)); send(Govee.brightness(brightness)) }
}

object GoveeDriver : Driver {
    override val name = "Govee"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.multicast(env.app) {
            Net.udpCollect(Govee.SCAN.toByteArray(), InetAddress.getByName(Ssdp.GROUP), Govee.SCAN_PORT, 2500, bindPort = Govee.REPLY_PORT)
        }.mapNotNull { u ->
            val d = runCatching { JSONObject(u.text).getJSONObject("msg").getJSONObject("data") }.getOrNull() ?: return@mapNotNull null
            GoveeLight(d.optString("device", u.from), d.optString("sku", "?"), d.optString("ip", u.from))
        }
    }
}

// ===================== TP-Link Kasa =====================

class KasaDevice(id: String, name: String, model: String, host: String, private val bulb: Boolean, color: Boolean) : SmartDevice(
    id = "kasa:$id", name = name, brand = "TP-Link Kasa", model = model, host = host,
    kind = if (bulb) Kind.LIGHT else Kind.PLUG,
    caps = when { !bulb -> setOf(Cap.POWER); color -> LIGHT; else -> setOf(Cap.POWER, Cap.BRIGHTNESS) },
    protocol = "Kasa · UDP:9999 XOR",
    lesson = "Starsze Kasa „szyfrują” JSON XOR-em z kluczem 171 – to tylko zaciemnienie, odwracalne w 3 linijkach (core/LightProtocols.kt). " +
        "Nowsze firmware (protokół KLAP) wymagają loginu do chmury TP-Link i tu nie odpowiedzą.",
) {
    private fun cmd(json: String): JSONObject =
        Net.udpSend(host, Kasa.PORT, Kasa.encrypt(json), 1500)?.let { JSONObject(Kasa.decrypt(it)) } ?: error("Brak odpowiedzi")

    override fun refresh(): DeviceState {
        val si = cmd(Kasa.SYSINFO).getJSONObject("system").getJSONObject("get_sysinfo")
        if (!bulb) return DeviceState(on = si.optInt("relay_state") == 1, info = "RSSI ${si.optInt("rssi")} dBm")
        val ls = si.optJSONObject("light_state")
        return DeviceState(on = ls?.optInt("on_off") == 1, brightness = ls?.optInt("brightness", -1)?.takeIf { it >= 0 })
    }
    override fun setPower(on: Boolean) { cmd(if (bulb) Kasa.bulb(on = on) else Kasa.relay(on)) }
    override fun setBrightness(pct: Int) { cmd(Kasa.bulb(on = true, brightness = pct)) }
    override fun setColor(rgb: Int, brightness: Int) {
        val (h, s, _) = ColorMath.hsv(rgb)
        cmd(Kasa.bulb(on = true, brightness = brightness, hue = h.roundToInt(), saturation = (s * 100).roundToInt()))
    }
}

object KasaDriver : Driver {
    override val name = "TP-Link Kasa"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.udpCollect(Kasa.encrypt(Kasa.SYSINFO), Net.broadcast(env.app), Kasa.PORT, 2000).mapNotNull { u ->
            val si = runCatching { JSONObject(Kasa.decrypt(u.data)).getJSONObject("system").getJSONObject("get_sysinfo") }.getOrNull()
                ?: return@mapNotNull null
            val type = si.optString("mic_type", si.optString("type"))
            KasaDevice(si.optString("deviceId", u.from), si.optString("alias", "Kasa"), si.optString("model"), u.from,
                bulb = type.contains("BULB", true), color = si.optInt("is_color") == 1)
        }
    }
}
