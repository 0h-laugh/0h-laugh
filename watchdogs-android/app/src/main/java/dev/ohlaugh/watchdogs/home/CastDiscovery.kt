package dev.ohlaugh.watchdogs.home

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper

data class CastDevice(
    val id: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
) {
    val isGroup get() = model.contains("Group", ignoreCase = true)
}

/**
 * Znajduje urządzenia Google Cast przez mDNS (_googlecast._tcp) i "rozwiązuje" je:
 * z ogłoszenia dostajemy IP, port i rekord TXT z przyjazną nazwą (fn) i modelem (md).
 * NsdManager na starszych Androidach rozwiązuje tylko jedną usługę naraz, więc robimy kolejkę.
 */
class CastDiscovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null

    fun start(onDevice: (CastDevice) -> Unit) {
        stop()
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                main.post { queue.addLast(info); next(onDevice) }
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        listener = l
        runCatching { nsd.discoverServices("_googlecast._tcp", NsdManager.PROTOCOL_DNS_SD, l) }
    }

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        queue.clear()
        resolving = false
    }

    @Suppress("DEPRECATION") // resolveService ma nowszy odpowiednik od API 34, ale ten działa wszędzie
    private fun next(onDevice: (CastDevice) -> Unit) {
        if (resolving) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                main.post { resolving = false; next(onDevice) }
            }
            override fun onServiceResolved(s: NsdServiceInfo) {
                val attrs = s.attributes
                fun attr(k: String) = attrs[k]?.let { String(it, Charsets.UTF_8) }
                val host = if (Build.VERSION.SDK_INT >= 34) s.hostAddresses.firstOrNull()?.hostAddress else s.host?.hostAddress
                val dev = host?.let {
                    CastDevice(
                        id = attr("id") ?: s.serviceName,
                        name = attr("fn") ?: s.serviceName,
                        model = attr("md") ?: "Google Cast",
                        host = it,
                        port = s.port,
                    )
                }
                main.post {
                    dev?.let(onDevice)
                    resolving = false
                    next(onDevice)
                }
            }
        })
    }
}
