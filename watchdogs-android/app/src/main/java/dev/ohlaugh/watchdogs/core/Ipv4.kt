package dev.ohlaugh.watchdogs.core

/** Adresy IPv4 to po prostu 32-bitowe liczby. Maska /24 = pierwsze 24 bity to sieć. */
object Ipv4 {
    fun toInt(ip: String): Int {
        val p = ip.split('.').map { it.toInt() }
        require(p.size == 4 && p.all { it in 0..255 }) { "Zły adres IPv4: $ip" }
        return (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
    }

    fun fromInt(v: Int): String = "${v ushr 24 and 0xFF}.${v ushr 16 and 0xFF}.${v ushr 8 and 0xFF}.${v and 0xFF}"

    fun fromBytes(b: ByteArray): String = b.joinToString(".") { it.u().toString() }

    /**
     * Wszystkie adresy hostów w podsieci (bez adresu sieci i rozgłoszeniowego).
     * Sieci większe niż /24 (np. /16 = 65 tys. adresów) zawężamy do /24 wokół własnego IP,
     * żeby skan trwał sekundy, a nie godziny.
     */
    fun hosts(ip: String, prefix: Int): List<String> {
        val p = prefix.coerceIn(24, 30)
        val mask = if (p == 0) 0 else -1 shl (32 - p)
        val network = toInt(ip) and mask
        val size = 1 shl (32 - p)
        return (1 until size - 1).map { fromInt(network + it) }
    }
}
