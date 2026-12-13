package dev.ohlaugh.watchdogs.home.drivers

import dev.ohlaugh.watchdogs.core.Upnp
import dev.ohlaugh.watchdogs.home.Cap
import dev.ohlaugh.watchdogs.home.CastClient
import dev.ohlaugh.watchdogs.home.DeviceState
import dev.ohlaugh.watchdogs.home.Driver
import dev.ohlaugh.watchdogs.home.HomeEnv
import dev.ohlaugh.watchdogs.home.Key
import dev.ohlaugh.watchdogs.home.Kind
import dev.ohlaugh.watchdogs.home.MediaCmd
import dev.ohlaugh.watchdogs.home.Net
import dev.ohlaugh.watchdogs.home.SmartDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.net.URLEncoder

// ===================== Google Cast =====================

class CastDevice(id: String, name: String, model: String, host: String, private val port: Int) : SmartDevice(
    id = "cast:$id", name = name, brand = "Google Cast", model = model, host = host,
    kind = when {
        model.contains("Group", true) -> Kind.SPEAKER
        model.contains("Chromecast", true) || model.contains("TV", true) -> Kind.TV
        model.contains("Hub", true) -> Kind.MEDIA
        else -> Kind.SPEAKER
    },
    caps = setOf(Cap.VOLUME, Cap.MUTE, Cap.MEDIA, Cap.PLAY_URL),
    protocol = "Cast v2 · TLS:$port",
    lesson = "Google Cast nie pyta o hasło: każdy w tym samym Wi-Fi może zmienić głośność albo wyświetlić coś na ekranie. " +
        "Ochrona: osobna sieć dla gości z izolacją klientów; w Google Home wyłącz „Pozwól innym sterować multimediami Cast”.",
) {
    override val priority = 20
    // Grupa głośników ma IP jednego z głośników – nie wolno ich scalić po adresie.
    override val mergeKey get() = id
    private val client = CastClient(host, port)
    private fun <T> io(block: suspend () -> T): T = runBlocking { block() }

    override fun refresh(): DeviceState = io {
        val s = client.status()
        DeviceState(volume = (s.volume * 100).toInt(), muted = s.muted, info = s.appName?.takeIf { it.isNotBlank() } ?: "nic nie gra")
    }
    override fun setVolume(pct: Int) { io { client.setVolume(pct / 100f) } }
    override fun setMuted(muted: Boolean) { io { client.setMuted(muted) } }
    override fun media(cmd: MediaCmd) {
        io { if (cmd == MediaCmd.STOP) client.stop() else client.pausePlay(cmd == MediaCmd.PAUSE) }
    }
    override fun playUrl(url: String, mime: String, title: String) { io { client.play(url, mime, title) } }
}

object CastDriver : Driver {
    override val name = "Google Cast"
    override suspend fun discover(env: HomeEnv) = Net.mdns(env.app, "_googlecast._tcp").map {
        CastDevice(it.attrs["id"] ?: it.name, it.attrs["fn"] ?: it.name, it.attrs["md"] ?: "Google Cast", it.host, it.port)
    }
}

// ===================== UPnP / DLNA MediaRenderer =====================

/**
 * Standard UPnP AV: większość telewizorów (Samsung, LG, Sony, Philips), Sonos, amplitunery Denon/Yamaha.
 * Głośność przez usługę RenderingControl, odtwarzanie przez AVTransport – oba to SOAP (XML przez HTTP).
 */
class UpnpRenderer(id: String, name: String, brand: String, model: String, host: String, location: String,
                   private val rc: Upnp.Service?, private val av: Upnp.Service?, private val base: String) : SmartDevice(
    id = "upnp:$id", name = name, brand = brand, model = model, host = host,
    kind = if (Regex("tv|bravia|tizen|webos|android", RegexOption.IGNORE_CASE).containsMatchIn("$model $name")) Kind.TV else Kind.SPEAKER,
    caps = buildSet {
        if (rc != null) { add(Cap.VOLUME); add(Cap.MUTE) }
        if (av != null) { add(Cap.MEDIA); add(Cap.PLAY_URL) }
    },
    protocol = "UPnP/DLNA · SOAP",
    lesson = "DLNA/UPnP powstał w 2000 r. dla „sieci zaufanej”: żadnych haseł. Opis urządzenia: $location. " +
        "Każdy w sieci może zmienić głośność albo podsunąć własny film. Ochrona: wyłącz DLNA/„udostępnianie mediów”, jeśli go nie używasz, i nie wystawiaj UPnP do internetu.",
) {
    override val priority = 60

    private fun call(s: Upnp.Service?, action: String, vararg args: Pair<String, String>): String {
        s ?: throw IllegalStateException("Brak usługi")
        val r = Net.http(Upnp.resolve(base, s.controlUrl), "POST", Upnp.soap(s.type, action, args.toList()),
            mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"${s.type}#$action\""), 4000)
        if (!r.ok) error("$action: HTTP ${r.code} ${Upnp.tag(r.body, "errorDescription") ?: ""}")
        return r.body
    }

    override fun refresh(): DeviceState {
        val vol = runCatching { Upnp.tag(call(rc, "GetVolume", "InstanceID" to "0", "Channel" to "Master"), "CurrentVolume")?.toInt() }.getOrNull()
        val mute = runCatching { Upnp.tag(call(rc, "GetMute", "InstanceID" to "0", "Channel" to "Master"), "CurrentMute") == "1" }.getOrNull()
        val state = runCatching { Upnp.tag(call(av, "GetTransportInfo", "InstanceID" to "0"), "CurrentTransportState") }.getOrNull()
        return DeviceState(volume = vol, muted = mute, info = state?.lowercase())
    }
    override fun setVolume(pct: Int) { call(rc, "SetVolume", "InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to pct.toString()) }
    override fun setMuted(muted: Boolean) { call(rc, "SetMute", "InstanceID" to "0", "Channel" to "Master", "DesiredMute" to if (muted) "1" else "0") }
    override fun media(cmd: MediaCmd) {
        when (cmd) {
            MediaCmd.PLAY -> call(av, "Play", "InstanceID" to "0", "Speed" to "1")
            MediaCmd.PAUSE -> call(av, "Pause", "InstanceID" to "0")
            MediaCmd.STOP -> call(av, "Stop", "InstanceID" to "0")
        }
    }
    override fun playUrl(url: String, mime: String, title: String) {
        val cls = when {
            mime.startsWith("audio") -> "object.item.audioItem.musicTrack"
            mime.startsWith("image") -> "object.item.imageItem.photo"
            else -> "object.item.videoItem"
        }
        val didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"><item id=\"1\" parentID=\"0\" restricted=\"1\">" +
            "<dc:title>${Upnp.escape(title)}</dc:title><upnp:class>$cls</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$mime:*\">${Upnp.escape(url)}</res></item></DIDL-Lite>"
        runCatching { call(av, "Stop", "InstanceID" to "0") }
        call(av, "SetAVTransportURI", "InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to didl)
        call(av, "Play", "InstanceID" to "0", "Speed" to "1")
    }
}

/** Pobiera XML z opisem urządzenia (adres z nagłówka LOCATION odpowiedzi SSDP). */
internal fun describe(location: String): String? = runCatching { Net.get(location, 3000).takeIf { it.ok }?.body }.getOrNull()

internal fun hostOf(url: String): String = Regex("^\\w+://([^:/]+)").find(url)?.groupValues?.get(1) ?: url

object UpnpDriver : Driver {
    override val name = "UPnP / DLNA"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = coroutineScope {
        val hits = withContext(Dispatchers.IO) { Net.ssdp(env.app, "urn:schemas-upnp-org:device:MediaRenderer:1") }
        hits.mapNotNull { it.location }.distinct().map { loc ->
            async(Dispatchers.IO) {
                val xml = describe(loc) ?: return@async null
                val manufacturer = Upnp.tag(xml, "manufacturer") ?: "?"
                // Google Cast i tak obsłużymy natywnie i lepiej.
                if (manufacturer.contains("Google", true)) return@async null
                val svc = Upnp.services(xml)
                UpnpRenderer(
                    id = Upnp.tag(xml, "UDN")?.removePrefix("uuid:") ?: loc,
                    name = Upnp.tag(xml, "friendlyName") ?: hostOf(loc),
                    brand = manufacturer,
                    model = Upnp.tag(xml, "modelName") ?: "",
                    host = hostOf(loc), location = loc,
                    rc = svc.firstOrNull { it.type.contains(":RenderingControl:") },
                    av = svc.firstOrNull { it.type.contains(":AVTransport:") },
                    base = Upnp.tag(xml, "URLBase") ?: loc,
                )
            }
        }.awaitAll().filterNotNull()
    }
}

// ===================== Roku =====================

class RokuDevice(id: String, name: String, model: String, host: String, private val tv: Boolean) : SmartDevice(
    id = "roku:$id", name = name, brand = "Roku", model = model, host = host,
    kind = if (tv) Kind.TV else Kind.MEDIA,
    caps = buildSet { add(Cap.REMOTE); add(Cap.MEDIA); if (tv) add(Cap.POWER) },
    protocol = "Roku ECP · HTTP:8060",
    lesson = "Roku External Control Protocol: zwykłe HTTP POST na port 8060, bez hasła. " +
        "Nowsze Roku OS mają ustawienie „Control by mobile apps” – w trybie „Limited” odpowiedzą 403.",
) {
    override val priority = 10
    override val keys = setOf(Key.UP, Key.DOWN, Key.LEFT, Key.RIGHT, Key.OK, Key.BACK, Key.HOME,
        Key.VOL_UP, Key.VOL_DOWN, Key.MUTE, Key.PLAY, Key.POWER)
    private fun press(k: String) {
        val r = Net.http("http://$host:8060/keypress/$k", "POST", "")
        if (!r.ok) error("Roku odpowiedział HTTP ${r.code}")
    }
    override fun refresh(): DeviceState {
        val xml = Net.get("http://$host:8060/query/device-info").body
        val power = Upnp.tag(xml, "power-mode")
        return DeviceState(on = power?.let { it == "PowerOn" }, info = power)
    }
    override fun setPower(on: Boolean) = press(if (on) "PowerOn" else "PowerOff")
    override fun media(cmd: MediaCmd) = press(if (cmd == MediaCmd.STOP) "Back" else "Play")
    override fun key(k: Key) = press(when (k) {
        Key.UP -> "Up"; Key.DOWN -> "Down"; Key.LEFT -> "Left"; Key.RIGHT -> "Right"; Key.OK -> "Select"
        Key.BACK -> "Back"; Key.HOME -> "Home"; Key.VOL_UP -> "VolumeUp"; Key.VOL_DOWN -> "VolumeDown"
        Key.MUTE -> "VolumeMute"; Key.PLAY -> "Play"; Key.POWER -> "Power"
        else -> throw IllegalArgumentException("Brak klawisza ${k.label}")
    })
}

object RokuDriver : Driver {
    override val name = "Roku"
    override suspend fun discover(env: HomeEnv): List<SmartDevice> = withContext(Dispatchers.IO) {
        Net.ssdp(env.app, "roku:ecp").mapNotNull { hit ->
            val host = hit.location?.let(::hostOf) ?: hit.from
            val xml = runCatching { Net.get("http://$host:8060/query/device-info").body }.getOrNull() ?: return@mapNotNull null
            RokuDevice(
                id = Upnp.tag(xml, "serial-number") ?: host,
                name = Upnp.tag(xml, "user-device-name") ?: Upnp.tag(xml, "friendly-device-name") ?: "Roku",
                model = Upnp.tag(xml, "model-name") ?: "",
                host = host,
                tv = Upnp.tag(xml, "is-tv") == "true",
            )
        }.distinctBy { it.id }
    }
}

internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
