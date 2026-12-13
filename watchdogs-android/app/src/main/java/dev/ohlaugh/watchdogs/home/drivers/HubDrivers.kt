package dev.ohlaugh.watchdogs.home.drivers

import android.os.Build
import dev.ohlaugh.watchdogs.core.ColorMath
import dev.ohlaugh.watchdogs.home.Cap
import dev.ohlaugh.watchdogs.home.DeviceState
import dev.ohlaugh.watchdogs.home.Driver
import dev.ohlaugh.watchdogs.home.HomeEnv
import dev.ohlaugh.watchdogs.home.Kind
import dev.ohlaugh.watchdogs.home.Net
import dev.ohlaugh.watchdogs.home.SmartDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

// ===================== Shelly =====================

/**
 * Shelly: przekaźniki i ściemniacze z otwartym API HTTP. Gen1: /relay/0?turn=on, Gen2+: RPC /rpc/Switch.Set.
 */
class ShellyDevice(id: String, name: String, model: String, host: String, private val gen: Int,
                   private val light: Boolean, private val auth: Boolean) : SmartDevice(
    id = "shelly:$id", name = name, brand = "Shelly", model = model, host = host,
    kind = if (light) Kind.LIGHT else Kind.PLUG,
    caps = if (light) setOf(Cap.POWER, Cap.BRIGHTNESS) else setOf(Cap.POWER),
    protocol = "Shelly Gen$gen · HTTP",
    lesson = (if (auth) "To Shelly ma włączone hasło – dobrze! (sterowanie stąd wymaga go podać, nie obsługujemy tego jeszcze). "
    else "To Shelly NIE ma hasła: każdy w sieci może przełączyć przekaźnik zwykłym linkiem http://$host/… " +
        "Włącz uwierzytelnianie w panelu urządzenia (Settings → Authentication). ") +
        "Shelly ma też własny panel www – przycisk niżej.",
    webUrl = "http://$host/",
) {
    private fun get(path: String): JSONObject {
        val r = Net.get("http://$host$path")
        if (r.code == 401) error("Shelly wymaga hasła")
        if (!r.ok) error("HTTP ${r.code}")
        return JSONObject(r.body)
    }

    override fun refresh(): DeviceState = if (gen == 1) {
        val o = get(if (light) "/light/0" else "/relay/0")
        DeviceState(on = o.optBoolean("ison"), brightness = o.optInt("brightness", -1).takeIf { it >= 0 })
    } else {
        val o = get(if (light) "/rpc/Light.GetStatus?id=0" else "/rpc/Switch.GetStatus?id=0")
        DeviceState(on = o.optBoolean("output"), brightness = o.optInt("brightness", -1).takeIf { it >= 0 },
            info = o.optDouble("apower", Double.NaN).takeIf { !it.isNaN() }?.let { "${it} W" })
    }
    override fun setPower(on: Boolean) {
        if (gen == 1) get((if (light) "/light/0" else "/relay/0") + "?turn=" + if (on) "on" else "off")
        else get((if (light) "/rpc/Light.Set" else "/rpc/Switch.Set") + "?id=0&on=$on")
    }
    override fun setBrightness(pct: Int) {
        if (gen == 1) get("/light/0?turn=on&brightness=$pct") else get("/rpc/Light.Set?id=0&on=true&brightness=$pct")
    }
}

object ShellyDriver : Driver {
    override val name = "Shelly"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = coroutineScope {
        val a = async { Net.mdns(env.app, "_shelly._tcp") }
        val b = async { Net.mdns(env.app, "_http._tcp").filter { it.name.startsWith("shelly", true) } }
        val hosts = (a.await() + b.await()).map { it.host }.distinct()
        hosts.map { host ->
            async(Dispatchers.IO) {
                val o = runCatching { JSONObject(Net.get("http://$host/shelly", 2000).body) }.getOrNull() ?: return@async null
                val gen = o.optInt("gen", 1)
                val model = if (gen == 1) o.optString("type") else o.optString("app", o.optString("model"))
                val light = Regex("SHRGBW|SHBDUO|SHCB|SHBLB|SHVIN|SHDM|Dimmer|RGBW|Light|Bulb", RegexOption.IGNORE_CASE).containsMatchIn(model)
                ShellyDevice(
                    id = o.optString("mac", host), name = o.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: "Shelly $model",
                    model = model, host = host, gen = gen, light = light,
                    auth = if (gen == 1) o.optBoolean("auth") else o.optBoolean("auth_en"),
                )
            }
        }.awaitAll().filterNotNull()
    }
}

// ===================== Philips Hue =====================

/** Mostek Hue przed sparowaniem – jedyne, co umie, to poprosić o klucz. */
class HueBridge(private val env: HomeEnv, val bridgeId: String, name: String, host: String) : SmartDevice(
    id = "hue:$bridgeId", name = name, brand = "Philips Hue", model = "Bridge", host = host, kind = Kind.OTHER,
    caps = setOf(Cap.PAIRING), protocol = "Hue API · HTTP",
    lesson = "Hue wymaga fizycznego naciśnięcia przycisku na mostku, żeby wydać klucz API. " +
        "To świetny wzorzec: dostęp do sieci nie wystarcza, trzeba mieć fizyczny dostęp do urządzenia.",
) {
    override val pairingHint = "Naciśnij okrągły przycisk na mostku Hue, potem w ciągu 30 s kliknij „sparuj”."
    override fun pair(): String {
        val model = Build.MODEL.replace(Regex("[^A-Za-z0-9 ]"), "").take(19)
        val r = JSONArray(Net.http("http://$host/api", "POST", """{"devicetype":"watchdogs#$model"}""").body).getJSONObject(0)
        r.optJSONObject("error")?.let { error(if (it.optInt("type") == 101) "Najpierw naciśnij przycisk na mostku" else it.optString("description")) }
        val user = r.getJSONObject("success").getString("username")
        env.saveToken("hue:$bridgeId", user)
        return "Sparowano z mostkiem. Szukam lamp – kliknij „szukaj” jeszcze raz."
    }
}

class HueLight(private val bridge: String, private val user: String, private val lightId: String, name: String, model: String,
               host: String, color: Boolean, dimmable: Boolean, plug: Boolean) : SmartDevice(
    id = "hue:$bridge:$lightId", name = name, brand = "Philips Hue", model = model, host = host,
    kind = if (plug) Kind.PLUG else Kind.LIGHT,
    caps = buildSet { add(Cap.POWER); if (dimmable) add(Cap.BRIGHTNESS); if (color) add(Cap.COLOR) },
    protocol = "Hue API · HTTP przez mostek",
    lesson = "Każda lampa Hue mówi Zigbee do mostka, a mostek wystawia REST API w LAN-ie. " +
        "Kolor wysyłamy jako współrzędne CIE xy (core/LightProtocols.kt → ColorMath.xy), a jasność jako 1–254.",
) {
    override val mergeKey get() = id
    private val base = "http://$host/api/$user/lights/$lightId"
    private fun put(body: JSONObject) {
        val r = Net.http("$base/state", "PUT", body.toString())
        if (!r.ok || r.body.contains("\"error\"")) error(runCatching {
            JSONArray(r.body).getJSONObject(0).getJSONObject("error").getString("description") }.getOrDefault("HTTP ${r.code}"))
    }
    override fun refresh(): DeviceState {
        val s = JSONObject(Net.get(base).body).getJSONObject("state")
        return DeviceState(on = s.optBoolean("on"), brightness = s.optInt("bri", -1).takeIf { it >= 0 }?.let { (it / 2.54).roundToInt() },
            info = if (s.optBoolean("reachable", true)) null else "poza zasięgiem")
    }
    override fun setPower(on: Boolean) = put(JSONObject().put("on", on))
    override fun setBrightness(pct: Int) = put(JSONObject().put("on", true).put("bri", (pct * 2.54).roundToInt().coerceIn(1, 254)))
    override fun setColor(rgb: Int, brightness: Int) {
        val (x, y) = ColorMath.xy(rgb)
        put(JSONObject().put("on", true).put("xy", JSONArray(listOf(x, y))).put("bri", (brightness * 2.54).roundToInt().coerceIn(1, 254)))
    }
}

object HueDriver : Driver {
    override val name = "Philips Hue"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.mdns(env.app, "_hue._tcp").distinctBy { it.host }.flatMap { svc ->
            val cfg = runCatching { JSONObject(Net.get("http://${svc.host}/api/config").body) }.getOrNull() ?: return@flatMap emptyList()
            val bridgeId = cfg.optString("bridgeid", svc.attrs["bridgeid"] ?: svc.host).lowercase()
            val user = env.token("hue:$bridgeId")
            val bridgeName = cfg.optString("name", "Hue Bridge")
            if (user == null) return@flatMap listOf(HueBridge(env, bridgeId, bridgeName, svc.host))
            val lights = runCatching { JSONObject(Net.get("http://${svc.host}/api/$user/lights").body) }.getOrNull()
                ?: return@flatMap listOf(HueBridge(env, bridgeId, bridgeName, svc.host))
            lights.keys().asSequence().map { lid ->
                val l = lights.getJSONObject(lid)
                val type = l.optString("type")
                HueLight(bridgeId, user, lid, l.optString("name", "Hue $lid"), l.optString("modelid", type), svc.host,
                    color = type.contains("color", true), dimmable = type.contains("dimmable", true) || type.contains("color", true),
                    plug = type.contains("plug", true) || type.contains("On/Off", true))
            }.toList()
        }
    }
}

// ===================== Tuya / Smart Life (tylko wykrywanie) =====================

class TuyaDevice(gwId: String, host: String, version: String, product: String) : SmartDevice(
    id = "tuya:$gwId", name = "Tuya $product".trim(), brand = "Tuya / Smart Life", model = "protokół $version", host = host,
    kind = Kind.OTHER, caps = emptySet(), protocol = "Tuya · UDP:6667 AES",
    lesson = "Tuya (Smart Life, LSC, Blitzwolf, Nous, wiele „no-name”) szyfruje lokalne komendy kluczem z chmury („local key”). " +
        "Ogłoszenia w sieci szyfruje jednym, publicznie znanym kluczem – dlatego widzimy ID i wersję. " +
        "Żeby sterować lokalnie, pobierz swój local key narzędziem tinytuya (python -m tinytuya wizard) – ćwiczenie na przyszłość.",
)

object TuyaDriver : Driver {
    override val name = "Tuya (wykrywanie)"
    /** Klucz, którym Tuya szyfruje rozgłoszenia: MD5("yGAdlopoPVldABfn"). Znany publicznie. */
    private val key = MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray())

    private fun decode(data: ByteArray): JSONObject? = runCatching {
        // 0x000055AA | seq | cmd | len | [retcode] payload | crc | 0x0000AA55
        val len = ((data[12].toInt() and 0xFF) shl 24) or ((data[13].toInt() and 0xFF) shl 16) or
            ((data[14].toInt() and 0xFF) shl 8) or (data[15].toInt() and 0xFF)
        val end = 16 + len - 8
        val text = runCatching { String(data.copyOfRange(20, end)).takeIf { it.trim().startsWith("{") } }.getOrNull()
            ?: run {
                val c = Cipher.getInstance("AES/ECB/PKCS5Padding")
                c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                val enc = data.copyOfRange(20, end).let { if (it.size % 16 == 0) it else data.copyOfRange(16, end) }
                String(c.doFinal(enc))
            }
        JSONObject(text)
    }.getOrNull()

    override suspend fun discover(env: HomeEnv): List<SmartDevice> = coroutineScope {
        listOf(6666, 6667).map { port -> async(Dispatchers.IO) { Net.udpListen(port, 6000) } }.awaitAll().flatten()
            .mapNotNull { u ->
                val o = decode(u.data)
                TuyaDevice(o?.optString("gwId") ?: u.from, o?.optString("ip")?.ifBlank { null } ?: u.from,
                    o?.optString("version") ?: "?", o?.optString("productKey")?.take(6) ?: "")
            }.distinctBy { it.id }
    }
}
