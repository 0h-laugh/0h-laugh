package dev.ohlaugh.watchdogs.home

import android.annotation.SuppressLint
import dev.ohlaugh.watchdogs.core.CastProto
import dev.ohlaugh.watchdogs.core.CastProto.NS_CONNECTION
import dev.ohlaugh.watchdogs.core.CastProto.NS_HEARTBEAT
import dev.ohlaugh.watchdogs.core.CastProto.NS_MEDIA
import dev.ohlaugh.watchdogs.core.CastProto.NS_RECEIVER
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

data class CastStatus(
    val volume: Float,
    val muted: Boolean,
    val appName: String?,
    val appId: String?,
    val sessionId: String?,
    val transportId: String?,
)

/**
 * Minimalny klient Google Cast napisany od zera (bez Google Cast SDK).
 *
 * Każda operacja: otwórz TLS -> CONNECT -> komenda -> poczekaj na odpowiedź -> zamknij.
 * Odtwarzanie trwa dalej po rozłączeniu – gra już sam Chromecast.
 */
class CastClient(private val host: String, private val port: Int) {

    private var socket: SSLSocket? = null
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    private var requestId = 1

    /**
     * Chromecast ma certyfikat podpisany przez urząd Google dla urządzeń, którego telefon nie zna,
     * więc akceptujemy dowolny. To świadoma decyzja dla sieci domowej – i lekcja: TLS bez sprawdzania
     * certyfikatu szyfruje, ale nie chroni przed podszyciem się pod urządzenie.
     */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun open() {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(TrustAll), SecureRandom())
        val s = ctx.socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(host, port), 3000)
        s.soTimeout = 6000
        s.startHandshake()
        socket = s
        input = DataInputStream(s.inputStream)
        output = DataOutputStream(s.outputStream)
        send("receiver-0", NS_CONNECTION, JSONObject().put("type", "CONNECT"))
    }

    private fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun send(destination: String, namespace: String, json: JSONObject) {
        output.write(CastProto.frame(CastProto.Message("sender-0", destination, namespace, json.toString())))
        output.flush()
    }

    private fun receive(): CastProto.Message {
        val len = input.readInt()
        require(len in 1..65536) { "Dziwna długość ramki: $len" }
        val buf = ByteArray(len)
        input.readFully(buf)
        return CastProto.decode(buf)
    }

    /** Wysyła komendę z requestId i czeka na odpowiedź spełniającą warunek. Odpowiada na PING-i. */
    private fun request(destination: String, namespace: String, json: JSONObject,
                        accept: (JSONObject) -> Boolean = { true }): JSONObject {
        val id = requestId++
        send(destination, namespace, json.put("requestId", id))
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            val m = receive()
            if (m.namespace == NS_HEARTBEAT) {
                if (m.payload.contains("PING")) send(m.sourceId, NS_HEARTBEAT, JSONObject().put("type", "PONG"))
                continue
            }
            val obj = runCatching { JSONObject(m.payload) }.getOrNull() ?: continue
            if (obj.optString("type") in setOf("INVALID_REQUEST", "LAUNCH_ERROR", "LOAD_FAILED", "INVALID_PLAYER_STATE")) {
                error("Urządzenie odpowiedziało: ${obj.optString("type")} ${obj.optString("reason")}")
            }
            if ((obj.optInt("requestId", -1) == id || obj.optInt("requestId", -1) == 0) && accept(obj)) return obj
        }
        error("Brak odpowiedzi w 8 s")
    }

    private fun parseStatus(obj: JSONObject): CastStatus {
        val st = obj.getJSONObject("status")
        val vol = st.optJSONObject("volume")
        val app = st.optJSONArray("applications")?.optJSONObject(0)
        return CastStatus(
            volume = vol?.optDouble("level", 0.0)?.toFloat() ?: 0f,
            muted = vol?.optBoolean("muted", false) ?: false,
            appName = app?.optString("displayName"),
            appId = app?.optString("appId"),
            sessionId = app?.optString("sessionId"),
            transportId = app?.optString("transportId"),
        )
    }

    private suspend fun <T> session(block: () -> T): T = withContext(Dispatchers.IO) {
        try { open(); block() } finally { close() }
    }

    private fun receiverStatus(): CastStatus = parseStatus(
        request("receiver-0", NS_RECEIVER, JSONObject().put("type", "GET_STATUS")) { it.optString("type") == "RECEIVER_STATUS" })

    suspend fun status(): CastStatus = session { receiverStatus() }

    suspend fun setVolume(level: Float): CastStatus = session {
        parseStatus(request("receiver-0", NS_RECEIVER, JSONObject()
            .put("type", "SET_VOLUME").put("volume", JSONObject().put("level", level.coerceIn(0f, 1f).toDouble()))
        ) { it.optString("type") == "RECEIVER_STATUS" })
    }

    suspend fun setMuted(muted: Boolean): CastStatus = session {
        parseStatus(request("receiver-0", NS_RECEIVER, JSONObject()
            .put("type", "SET_VOLUME").put("volume", JSONObject().put("muted", muted))
        ) { it.optString("type") == "RECEIVER_STATUS" })
    }

    /** Zamyka aplikację, która teraz gra (YouTube, Spotify…). */
    suspend fun stop(): CastStatus = session {
        val st = receiverStatus()
        val sid = st.sessionId ?: return@session st
        parseStatus(request("receiver-0", NS_RECEIVER, JSONObject().put("type", "STOP").put("sessionId", sid)) {
            it.optString("type") == "RECEIVER_STATUS"
        })
    }

    /** Uruchamia domyślny odtwarzacz Google i każe mu zagrać link (mp3, mp4, jpg…). */
    suspend fun play(url: String, contentType: String, title: String): String = session {
        val launched = request("receiver-0", NS_RECEIVER, JSONObject()
            .put("type", "LAUNCH").put("appId", CastProto.DEFAULT_MEDIA_RECEIVER)
        ) { obj ->
            obj.optString("type") == "RECEIVER_STATUS" &&
                obj.optJSONObject("status")?.optJSONArray("applications")?.optJSONObject(0)
                    ?.optString("appId") == CastProto.DEFAULT_MEDIA_RECEIVER
        }
        val transport = parseStatus(launched).transportId ?: error("Odtwarzacz nie wystartował")
        // Rozmawiamy teraz bezpośrednio z uruchomioną aplikacją (transportId).
        send(transport, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
        val media = JSONObject()
            .put("contentId", url)
            .put("streamType", "BUFFERED")
            .put("contentType", contentType)
            .put("metadata", JSONObject().put("metadataType", 0).put("title", title))
        val res = request(transport, NS_MEDIA, JSONObject().put("type", "LOAD").put("media", media).put("autoplay", true)) {
            it.optString("type") == "MEDIA_STATUS"
        }
        res.optJSONArray("status")?.optJSONObject(0)?.optString("playerState") ?: "LOADING"
    }

    /** Pauza / wznowienie tego, co gra w aplikacji obsługującej standardowe sterowanie mediami. */
    suspend fun pausePlay(pause: Boolean): String = session {
        val transport = receiverStatus().transportId ?: error("Nic nie gra")
        send(transport, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
        val st = request(transport, NS_MEDIA, JSONObject().put("type", "GET_STATUS")) { it.optString("type") == "MEDIA_STATUS" }
        val msid = st.optJSONArray("status")?.optJSONObject(0)?.optInt("mediaSessionId") ?: error("Aplikacja nie udostępnia sterowania")
        val r = request(transport, NS_MEDIA, JSONObject().put("type", if (pause) "PAUSE" else "PLAY").put("mediaSessionId", msid)) {
            it.optString("type") == "MEDIA_STATUS"
        }
        r.optJSONArray("status")?.optJSONObject(0)?.optString("playerState") ?: "?"
    }
}
