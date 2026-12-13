package dev.ohlaugh.watchdogs.home.drivers

import android.util.Base64
import dev.ohlaugh.watchdogs.core.Upnp
import dev.ohlaugh.watchdogs.core.WakeOnLan
import dev.ohlaugh.watchdogs.home.Cap
import dev.ohlaugh.watchdogs.home.DeviceState
import dev.ohlaugh.watchdogs.home.Driver
import dev.ohlaugh.watchdogs.home.HomeEnv
import dev.ohlaugh.watchdogs.home.Key
import dev.ohlaugh.watchdogs.home.Kind
import dev.ohlaugh.watchdogs.home.MediaCmd
import dev.ohlaugh.watchdogs.home.Net
import dev.ohlaugh.watchdogs.home.SmartDevice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Magiczny pakiet WoL na broadcast – budzi TV, który "śpi" z włączoną kartą sieciową. */
internal fun wake(mac: String) {
    val p = WakeOnLan.magicPacket(WakeOnLan.parseMac(mac))
    DatagramSocket().use { s ->
        s.broadcast = true
        listOf(7, 9).forEach { s.send(DatagramPacket(p, p.size, InetAddress.getByName("255.255.255.255"), it)) }
    }
}

// ===================== Samsung Tizen (2016+) =====================

/**
 * Pilot Samsunga: WebSocket na wss://TV:8002, kanał samsung.remote.control.
 * Za pierwszym razem TV pyta na ekranie „Zezwolić?” i odsyła token – zapisujemy go per urządzenie,
 * więc w każdym domu parujesz raz.
 */
class SamsungTv(private val env: HomeEnv, private val uid: String, name: String, model: String, host: String,
                private val mac: String?, private val secure: Boolean) : SmartDevice(
    id = "samsung:$uid", name = name, brand = "Samsung", model = model, host = host, kind = Kind.TV,
    caps = setOf(Cap.POWER, Cap.REMOTE, Cap.PAIRING),
    protocol = if (secure) "Tizen WebSocket · wss:8002" else "Tizen WebSocket · ws:8001",
    lesson = "Samsung pyta na ekranie o zgodę i wydaje token – to dobra praktyka (jak parowanie Bluetooth). " +
        "Ale REST API na porcie 8001 (/api/v2/) bez żadnego hasła zdradza model, MAC i stan zasilania każdemu w sieci." +
        (mac?.let { " Włączanie działa przez Wake-on-LAN na MAC $it – włącz w TV „Włącz przez Wi-Fi/sieć”." } ?: ""),
) {
    override val priority = 10
    override val keys = Key.entries.toSet() - Key.PLAY
    override val pairingHint = "Kliknij i potwierdź „Zezwól” na ekranie telewizora (30 s)."
    private val tokenKey = "samsung:$uid"
    @Volatile private var ws: WebSocket? = null
    @Volatile private var ready: CompletableDeferred<Unit>? = null
    @Volatile private var powerState: String? = null

    private fun socket(waitMs: Long = 8000): WebSocket = runBlocking {
        ws?.let { s -> if (ready?.isCompleted == true && ready?.isCancelled == false) return@runBlocking s }
        val name = Base64.encodeToString("WatchDogs".toByteArray(), Base64.NO_WRAP)
        val token = env.token(tokenKey)
        val url = (if (secure) "wss://$host:8002" else "ws://$host:8001") +
            "/api/v2/channels/samsung.remote.control?name=$name" + (token?.let { "&token=$it" } ?: "")
        val d = CompletableDeferred<Unit>()
        ready = d
        val socket = Net.lanClient.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (o.optString("event")) {
                    "ms.channel.connect" -> {
                        o.optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }?.let { env.saveToken(tokenKey, it) }
                        d.complete(Unit)
                    }
                    "ms.channel.unauthorized" -> d.completeExceptionally(IllegalStateException("TV odmówił – zaakceptuj połączenie na ekranie"))
                    "ms.channel.timeOut" -> d.completeExceptionally(IllegalStateException("Nikt nie potwierdził na ekranie TV"))
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                d.completeExceptionally(t); ws = null
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { ws = null }
        })
        ws = socket
        try {
            withTimeout(waitMs) { d.await() }
        } catch (e: Exception) {
            socket.cancel(); ws = null
            throw IllegalStateException(e.message ?: "TV nie odpowiada")
        }
        socket
    }

    private fun send(code: String) {
        val msg = JSONObject().put("method", "ms.remote.control").put("params", JSONObject()
            .put("Cmd", "Click").put("DataOfCmd", code).put("Option", "false").put("TypeOfRemote", "SendRemoteKey"))
        if (!socket().send(msg.toString())) { ws = null; socket().send(msg.toString()) }
    }

    override fun refresh(): DeviceState {
        val d = JSONObject(Net.get("http://$host:8001/api/v2/").body).optJSONObject("device")
        powerState = d?.optString("PowerState")?.takeIf { it.isNotBlank() }
        val paired = env.token(tokenKey) != null || !secure
        return DeviceState(on = powerState?.let { it == "on" }, info = (powerState ?: "włączony") + if (paired) "" else " · niesparowany")
    }

    override fun setPower(on: Boolean) {
        if (on) {
            mac?.let { runCatching { wake(it) } }
            if (powerState == "standby") send("KEY_POWER")
        } else if (powerState != "standby") send("KEY_POWER")
    }

    override fun key(k: Key) = send(when (k) {
        Key.UP -> "KEY_UP"; Key.DOWN -> "KEY_DOWN"; Key.LEFT -> "KEY_LEFT"; Key.RIGHT -> "KEY_RIGHT"
        Key.OK -> "KEY_ENTER"; Key.BACK -> "KEY_RETURN"; Key.HOME -> "KEY_HOME"; Key.VOL_UP -> "KEY_VOLUP"
        Key.VOL_DOWN -> "KEY_VOLDOWN"; Key.MUTE -> "KEY_MUTE"; Key.CH_UP -> "KEY_CHUP"; Key.CH_DOWN -> "KEY_CHDOWN"
        Key.POWER -> "KEY_POWER"; Key.SOURCE -> "KEY_SOURCE"; Key.PLAY -> "KEY_PLAY"
    })

    override fun pair(): String {
        env.forget(tokenKey)
        ws?.cancel(); ws = null
        socket(waitMs = 30_000)
        return if (env.token(tokenKey) != null) "Sparowano – token zapisany na stałe." else "Połączono (ten model nie używa tokenów)."
    }

    override fun close() { ws?.cancel(); ws = null }
}

object SamsungDriver : Driver {
    override val name = "Samsung TV"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        val hosts = (Net.ssdp(env.app, "urn:samsung.com:device:RemoteControlReceiver:1") +
            Net.ssdp(env.app, "urn:dial-multiscreen-org:service:dial:1", 2000))
            .map { it.location?.let(::hostOf) ?: it.from }.distinct()
        hosts.mapNotNull { host ->
            val r = runCatching { Net.get("http://$host:8001/api/v2/", 2000) }.getOrNull()?.takeIf { it.ok } ?: return@mapNotNull null
            val o = runCatching { JSONObject(r.body) }.getOrNull() ?: return@mapNotNull null
            val d = o.optJSONObject("device") ?: return@mapNotNull null
            SamsungTv(
                env, uid = d.optString("duid").ifBlank { o.optString("id", host) },
                name = d.optString("name").ifBlank { o.optString("name", "Samsung TV") }.let { Upnp.unescape(it) },
                model = d.optString("modelName"), host = host,
                mac = d.optString("wifiMac").takeIf { it.length >= 12 },
                secure = d.optString("TokenAuthSupport") == "true",
            )
        }
    }
}

// ===================== LG webOS =====================

/**
 * LG webOS: WebSocket (wss:3001 albo ws:3000) z protokołem SSAP – JSON z adresami typu ssap://audio/setVolume.
 * Pierwsze połączenie wyświetla na TV prośbę o zgodę, TV oddaje "client-key".
 */
class LgTv(private val env: HomeEnv, private val uid: String, name: String, model: String, host: String) : SmartDevice(
    id = "webos:$uid", name = name, brand = "LG", model = model, host = host, kind = Kind.TV,
    caps = setOf(Cap.POWER, Cap.VOLUME, Cap.MUTE, Cap.MEDIA, Cap.REMOTE, Cap.PAIRING),
    protocol = "webOS SSAP · WebSocket:3001",
    lesson = "LG wymaga zgody na ekranie i zapamiętuje „client-key” – kto go ukradnie z telefonu, steruje TV bez pytania. " +
        "Włączenie z uśpienia działa tylko przez Wake-on-LAN (opcja „Włącz przez Wi-Fi” w ustawieniach TV).",
) {
    override val priority = 10
    override val keys = setOf(Key.VOL_UP, Key.VOL_DOWN, Key.MUTE, Key.CH_UP, Key.CH_DOWN, Key.POWER)
    override val pairingHint = "Kliknij i potwierdź prośbę na ekranie telewizora."
    private val keyName = "webos:$uid"
    private val ids = AtomicInteger(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var registered = false

    private fun connect(waitMs: Long): WebSocket = runBlocking {
        ws?.let { if (registered) return@runBlocking it }
        val reg = CompletableDeferred<Unit>()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val payload = JSONObject().put("forcePairing", false).put("pairingType", "PROMPT")
                    .put("manifest", JSONObject().put("manifestVersion", 1).put("permissions", JSONArray(listOf(
                        "LAUNCH", "CONTROL_AUDIO", "CONTROL_POWER", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV",
                        "READ_INSTALLED_APPS", "READ_CURRENT_CHANNEL", "READ_RUNNING_APPS"))))
                env.token(keyName)?.let { payload.put("client-key", it) }
                webSocket.send(JSONObject().put("type", "register").put("id", "reg0").put("payload", payload).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                when {
                    o.optString("type") == "registered" -> {
                        o.optJSONObject("payload")?.optString("client-key")?.takeIf { it.isNotBlank() }?.let { env.saveToken(keyName, it) }
                        registered = true; reg.complete(Unit)
                    }
                    o.optString("id") == "reg0" && o.optString("type") == "error" -> reg.completeExceptionally(IllegalStateException(o.optString("error")))
                    else -> pending.remove(o.optString("id"))?.complete(o)
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                reg.completeExceptionally(t); ws = null; registered = false
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { ws = null; registered = false }
        }
        val socket = runCatching {
            val s = Net.lanClient.newWebSocket(Request.Builder().url("wss://$host:3001").build(), listener)
            ws = s
            withTimeout(waitMs) { reg.await() }
            s
        }.getOrElse {
            ws?.cancel()
            // starsze modele: bez TLS na porcie 3000
            val retry = CompletableDeferred<Unit>()
            val l2 = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen(webSocket, response)
                override fun onMessage(webSocket: WebSocket, text: String) {
                    listener.onMessage(webSocket, text); if (registered) retry.complete(Unit)
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { retry.completeExceptionally(t); ws = null }
            }
            val s = Net.lanClient.newWebSocket(Request.Builder().url("ws://$host:3000").build(), l2)
            ws = s
            try { withTimeout(waitMs) { retry.await() } } catch (e: Exception) { s.cancel(); ws = null; throw IllegalStateException("LG nie odpowiada: ${e.message}") }
            s
        }
        socket
    }

    private fun request(uri: String, payload: JSONObject? = null): JSONObject = runBlocking {
        val socket = connect(10_000)
        val id = "wd" + ids.getAndIncrement()
        val d = CompletableDeferred<JSONObject>()
        pending[id] = d
        socket.send(JSONObject().put("type", "request").put("id", id).put("uri", uri).apply { payload?.let { put("payload", it) } }.toString())
        val r = withTimeout(5000) { d.await() }
        if (r.optString("type") == "error") error(r.optString("error"))
        r.optJSONObject("payload") ?: JSONObject()
    }

    override fun refresh(): DeviceState {
        if (env.token(keyName) == null) return DeviceState(info = "niesparowany")
        val p = request("ssap://audio/getVolume")
        val vs = p.optJSONObject("volumeStatus")
        return DeviceState(on = true,
            volume = (vs?.optInt("volume") ?: p.optInt("volume", -1)).takeIf { it >= 0 },
            muted = vs?.optBoolean("muteStatus") ?: p.optBoolean("muted"))
    }
    override fun setPower(on: Boolean) {
        if (on) throw IllegalStateException("LG włączysz tylko przez Wake-on-LAN (karta niżej)")
        request("ssap://system/turnOff")
    }
    override fun setVolume(pct: Int) { request("ssap://audio/setVolume", JSONObject().put("volume", pct)) }
    override fun setMuted(muted: Boolean) { request("ssap://audio/setMute", JSONObject().put("mute", muted)) }
    override fun media(cmd: MediaCmd) { request("ssap://media.controls/" + cmd.name.lowercase()) }
    override fun key(k: Key) {
        when (k) {
            Key.VOL_UP -> request("ssap://audio/volumeUp")
            Key.VOL_DOWN -> request("ssap://audio/volumeDown")
            Key.MUTE -> request("ssap://audio/setMute", JSONObject().put("mute", true))
            Key.CH_UP -> request("ssap://tv/channelUp")
            Key.CH_DOWN -> request("ssap://tv/channelDown")
            Key.POWER -> request("ssap://system/turnOff")
            else -> throw IllegalArgumentException("Brak klawisza ${k.label}")
        }
    }
    override fun pair(): String {
        env.forget(keyName); ws?.cancel(); ws = null; registered = false
        connect(40_000)
        return "Sparowano z LG – klucz zapisany."
    }
    override fun close() { ws?.cancel(); ws = null; registered = false }
}

object LgDriver : Driver {
    override val name = "LG webOS"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.ssdp(env.app, "urn:lge-com:service:webos-second-screen:1").mapNotNull { hit ->
            val loc = hit.location ?: return@mapNotNull null
            val xml = describe(loc) ?: ""
            LgTv(env, uid = Upnp.tag(xml, "UDN")?.removePrefix("uuid:") ?: hit.from,
                name = Upnp.tag(xml, "friendlyName") ?: "LG TV", model = Upnp.tag(xml, "modelName") ?: "webOS",
                host = hostOf(loc))
        }.distinctBy { it.id }
    }
}
