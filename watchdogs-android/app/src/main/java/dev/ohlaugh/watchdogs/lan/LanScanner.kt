package dev.ohlaugh.watchdogs.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import dev.ohlaugh.watchdogs.core.HttpBanner
import dev.ohlaugh.watchdogs.core.Ipv4
import dev.ohlaugh.watchdogs.core.Ports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

data class NetInfo(val ip: String, val prefix: Int, val gateway: String?, val dns: List<String>)

data class LanHost(
    val ip: String,
    val open: List<Int>,
    val hostname: String?,
    val banner: String?,
    val isGateway: Boolean,
    val isSelf: Boolean,
    val guess: String,
)

/**
 * Skaner sieci lokalnej (tylko TWOJEJ – tej, do której telefon jest podłączony).
 *
 * Android 10+ nie pozwala czytać tablicy ARP (/proc/net/arp), więc urządzenia znajdujemy "pukając":
 * próbujemy otworzyć połączenie TCP na popularne porty każdego adresu w podsieci.
 *  - połączenie udane          -> port OTWARTY, host żyje
 *  - "Connection refused"      -> port zamknięty, ale host ŻYJE (ktoś odpowiedział odmową)
 *  - cisza (timeout)           -> nikogo nie ma albo firewall
 * To jest dokładnie to, co robi `nmap -sT`.
 */
class LanScanner(private val context: Context) {

    fun netInfo(): NetInfo? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val net = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(net) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        val lp = cm.getLinkProperties(net) ?: return null
        val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        return NetInfo(la.address.hostAddress ?: return null, la.prefixLength, gw, lp.dnsServers.mapNotNull { it.hostAddress })
    }

    private enum class Probe { OPEN, REFUSED, SILENT }

    private fun probe(ip: String, port: Int, timeoutMs: Int): Probe = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
        Probe.OPEN
    } catch (e: ConnectException) {
        val m = e.message.orEmpty()
        if ("ECONNREFUSED" in m || "refused" in m.lowercase()) Probe.REFUSED else Probe.SILENT
    } catch (e: Exception) {
        Probe.SILENT
    }

    /** "Banner grabbing": wysyłamy najprostsze zapytanie HTTP i czytamy, co serwer o sobie mówi. */
    private fun httpBanner(ip: String, port: Int): String? = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, port), 800)
            s.soTimeout = 1500
            s.getOutputStream().write("GET / HTTP/1.0\r\nHost: $ip\r\nUser-Agent: WatchDogs\r\n\r\n".toByteArray())
            val buf = ByteArray(16 * 1024)
            var n = 0
            val input = s.getInputStream()
            while (n < buf.size) {
                val r = input.read(buf, n, buf.size - n)
                if (r <= 0) break
                n += r
            }
            val resp = String(buf, 0, n, Charsets.ISO_8859_1)
            HttpBanner.title(resp) ?: HttpBanner.header(resp, "Server")
        }
    }.getOrNull()

    suspend fun scan(info: NetInfo, onProgress: (Int, Int) -> Unit, onHost: (LanHost) -> Unit) = coroutineScope {
        val hosts = Ipv4.hosts(info.ip, info.prefix)
        val ports = Ports.COMMON.map { it.port }
        val limiter = Semaphore(96) // maks. 96 połączeń naraz – więcej zapchałoby router
        val done = AtomicInteger()

        // Paczkami po 24 adresy – pasek postępu rośnie równo, a router nie dostaje 7 tys. połączeń naraz.
        for (batch in hosts.chunked(24)) {
            batch.map { ip ->
                async(Dispatchers.IO) {
                    val results = ports.map { port -> async { limiter.withPermit { port to probe(ip, port, 400) } } }.awaitAll()
                    val open = results.filter { it.second == Probe.OPEN }.map { it.first }
                    val alive = ip == info.ip || ip == info.gateway || results.any { it.second != Probe.SILENT }
                    if (alive) {
                        val hostname = withTimeoutOrNull(2500) {
                            runInterruptible { InetAddress.getByName(ip).canonicalHostName }
                        }?.takeIf { it != ip }
                        val bannerPort = listOf(80, 8080, 443).firstOrNull { it in open && it != 443 }
                        val banner = bannerPort?.let { httpBanner(ip, it) }
                        val isGw = ip == info.gateway
                        val host = LanHost(ip, open, hostname, banner, isGw, ip == info.ip,
                            if (ip == info.ip) "Ten telefon" else Ports.guessDevice(open.toSet(), isGw, hostname, banner))
                        withContext(Dispatchers.Main) { onHost(host) }
                    }
                    val d = done.incrementAndGet()
                    withContext(Dispatchers.Main) { onProgress(d, hosts.size) }
                }
            }.awaitAll()
        }
    }

    // ---------------------------------------------------------------- mDNS
    private val nsd by lazy { context.getSystemService(NsdManager::class.java) }
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()

    /**
     * mDNS (Bonjour/Zeroconf): urządzenia same ogłaszają w sieci, kim są i co oferują,
     * np. "Salon TV" typu _googlecast._tcp. Nie trzeba niczego skanować – wystarczy słuchać.
     */
    fun startMdns(onFound: (name: String, type: String) -> Unit) {
        stopMdns()
        val main = Handler(Looper.getMainLooper())
        Ports.MDNS_TYPES.forEach { type ->
            val l = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) {
                    main.post { onFound(info.serviceName, info.serviceType.trim('.')) }
                }
                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
            runCatching {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l)
                listeners += l
            }
        }
    }

    fun stopMdns() {
        listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
        listeners.clear()
    }
}
