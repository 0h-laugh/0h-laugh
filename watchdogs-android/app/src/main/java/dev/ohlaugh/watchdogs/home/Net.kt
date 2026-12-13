package dev.ohlaugh.watchdogs.home

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import dev.ohlaugh.watchdogs.core.Ssdp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

data class HttpResult(val code: Int, val body: String) {
    val ok get() = code in 200..299
}

data class Udp(val from: String, val data: ByteArray) {
    val text get() = String(data, Charsets.UTF_8)
}

data class SsdpHit(val from: String, val headers: Map<String, String>) {
    val location get() = headers["location"]
}

data class MdnsService(val name: String, val type: String, val host: String, val port: Int, val attrs: Map<String, String>)

/**
 * Narzędzia sieciowe wspólne dla wszystkich sterowników: HTTP, UDP (broadcast/multicast),
 * SSDP, mDNS i TCP. Wszystko blokujące albo suspend – nigdy na wątku UI.
 */
object Net {

    // ---------- HTTP ----------

    fun http(url: String, method: String = "GET", body: String? = null,
             headers: Map<String, String> = emptyMap(), timeoutMs: Int = 3000): HttpResult {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return HttpResult(code, text)
        } finally {
            c.disconnect()
        }
    }

    fun get(url: String, timeoutMs: Int = 3000) = http(url, timeoutMs = timeoutMs)

    // ---------- TLS bez weryfikacji (tylko LAN) ----------

    /**
     * Sprzęt domowy (Samsung, LG) ma certyfikaty "self-signed" – telefon im nie ufa.
     * W domowym LAN-ie wyłączamy sprawdzanie. Lekcja: to szyfruje transmisję, ale nie
     * chroni przed podszyciem się pod telewizor.
     */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    val lanClient: OkHttpClient by lazy {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(TrustAll), SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(ctx.socketFactory, TrustAll)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    // ---------- adresy ----------

    /** Adres rozgłoszeniowy podsieci Wi-Fi, np. 192.168.1.255 dla 192.168.1.24/24. */
    fun broadcast(context: Context): InetAddress {
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val lp = cm.getLinkProperties(cm.activeNetwork) ?: error("brak sieci")
            val la = lp.linkAddresses.first { it.address is Inet4Address }
            val ip = la.address.address
            val mask = if (la.prefixLength == 0) 0 else -1 shl (32 - la.prefixLength)
            val v = ((ip[0].toInt() and 0xFF) shl 24) or ((ip[1].toInt() and 0xFF) shl 16) or
                ((ip[2].toInt() and 0xFF) shl 8) or (ip[3].toInt() and 0xFF)
            val b = v or mask.inv()
            return InetAddress.getByAddress(byteArrayOf((b ushr 24).toByte(), (b ushr 16).toByte(), (b ushr 8).toByte(), b.toByte()))
        }
        return InetAddress.getByName("255.255.255.255")
    }

    /** Bez tej "blokady" Android odrzuca pakiety multicast, żeby oszczędzać baterię. */
    inline fun <T> multicast(context: Context, block: () -> T): T {
        val wifi = context.getSystemService(WifiManager::class.java)
        val lock = wifi.createMulticastLock("watchdogs-home").apply { setReferenceCounted(false); acquire() }
        try { return block() } finally { runCatching { lock.release() } }
    }

    // ---------- UDP ----------

    /**
     * Wysyła pakiet (zwykle broadcast/multicast) i zbiera odpowiedzi przez [listenMs].
     * UDP gubi pakiety, więc wysyłamy kilka razy, a odpowiedzi deduplikujemy po adresie nadawcy.
     */
    fun udpCollect(payload: ByteArray, dest: InetAddress, port: Int, listenMs: Long,
                   bindPort: Int = 0, repeats: Int = 2, sendTo: InetAddress? = null): List<Udp> {
        val out = LinkedHashMap<String, Udp>()
        DatagramSocket(null).use { s ->
            s.reuseAddress = true
            s.broadcast = true
            s.bind(InetSocketAddress(bindPort))
            s.soTimeout = 250
            val deadline = System.currentTimeMillis() + listenMs
            var sent = 0
            var nextSend = 0L
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                if (sent < repeats && System.currentTimeMillis() >= nextSend) {
                    runCatching { s.send(DatagramPacket(payload, payload.size, sendTo ?: dest, port)) }
                    sent++
                    nextSend = System.currentTimeMillis() + 600
                }
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val from = p.address.hostAddress ?: continue
                    out.putIfAbsent(from, Udp(from, buf.copyOf(p.length)))
                } catch (_: SocketTimeoutException) {
                }
            }
        }
        return out.values.toList()
    }

    /** Pojedyncza komenda UDP do jednego urządzenia; opcjonalnie czeka na odpowiedź. */
    fun udpSend(host: String, port: Int, payload: ByteArray, waitMs: Int = 0): ByteArray? {
        DatagramSocket().use { s ->
            val addr = InetAddress.getByName(host)
            s.send(DatagramPacket(payload, payload.size, addr, port))
            if (waitMs <= 0) return null
            s.soTimeout = waitMs
            val buf = ByteArray(4096)
            val p = DatagramPacket(buf, buf.size)
            return try { s.receive(p); buf.copyOf(p.length) } catch (_: SocketTimeoutException) { null }
        }
    }

    /** Pasywny nasłuch – niektóre urządzenia (Tuya) same co kilka sekund ogłaszają się w sieci. */
    fun udpListen(port: Int, listenMs: Long): List<Udp> {
        val out = LinkedHashMap<String, Udp>()
        runCatching {
            DatagramSocket(null).use { s ->
                s.reuseAddress = true
                s.broadcast = true
                s.bind(InetSocketAddress(port))
                s.soTimeout = 300
                val buf = ByteArray(4096)
                val deadline = System.currentTimeMillis() + listenMs
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val from = p.address.hostAddress ?: continue
                        out.putIfAbsent(from, Udp(from, buf.copyOf(p.length)))
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }
        return out.values.toList()
    }

    // ---------- SSDP ----------

    fun ssdp(context: Context, st: String, listenMs: Long = 3000, port: Int = 1900): List<SsdpHit> =
        multicast(context) {
            udpCollect(Ssdp.search(st, port = port).toByteArray(), InetAddress.getByName(Ssdp.GROUP), port, listenMs, repeats = 3)
                .map { SsdpHit(it.from, Ssdp.parse(it.text)) }
        }

    // ---------- TCP ----------

    /** Wysyła jedną linię i (opcjonalnie) czyta jedną linię odpowiedzi. */
    fun tcpLine(host: String, port: Int, line: String, readReply: Boolean = true, timeoutMs: Int = 3000): String? {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            s.getOutputStream().apply { write(line.toByteArray()); flush() }
            if (!readReply) return null
            return runCatching { BufferedReader(InputStreamReader(s.getInputStream())).readLine() }.getOrNull()
        }
    }

    // ---------- mDNS ----------

    /** NsdManager rozwiązuje adresy po jednym – jedna kolejka na całą aplikację. */
    private val resolveLock = Mutex()

    /**
     * Szuka usług danego typu (np. "_hue._tcp") przez [windowMs] i zwraca je z IP, portem i rekordem TXT.
     */
    suspend fun mdns(context: Context, type: String, windowMs: Long = 4000): List<MdnsService> = coroutineScope {
        val nsd = context.getSystemService(NsdManager::class.java)
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val results = mutableListOf<MdnsService>()
        val seen = HashSet<String>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { found.close() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        val started = runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess
        if (!started) return@coroutineScope emptyList()
        val resolver = launch {
            for (info in found) {
                if (!seen.add(info.serviceName)) continue
                resolve(nsd, info)?.let { synchronized(results) { results += it } }
            }
        }
        delay(windowMs)
        runCatching { nsd.stopServiceDiscovery(listener) }
        found.close()
        withTimeoutOrNull(6000) { resolver.join() }
        resolver.cancel()
        synchronized(results) { results.toList() }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): MdnsService? = resolveLock.withLock {
        repeat(3) {
            val done = CompletableDeferred<NsdServiceInfo?>()
            var retry = false
            runCatching {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(s: NsdServiceInfo, errorCode: Int) {
                        retry = errorCode == NsdManager.FAILURE_ALREADY_ACTIVE
                        done.complete(null)
                    }
                    override fun onServiceResolved(s: NsdServiceInfo) { done.complete(s) }
                })
            }.onFailure { done.complete(null) }
            val s = withTimeoutOrNull(3000) { done.await() }
            if (s != null) {
                val host = if (Build.VERSION.SDK_INT >= 34) {
                    s.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress ?: s.hostAddresses.firstOrNull()?.hostAddress
                } else s.host?.hostAddress
                host ?: return@withLock null
                val attrs = s.attributes.mapValues { (_, v) -> v?.let { String(it, Charsets.UTF_8) } ?: "" }
                return@withLock MdnsService(s.serviceName, info.serviceType ?: "", host, s.port, attrs)
            }
            if (!retry) return@withLock null
            delay(300)
        }
        null
    }
}
