package dev.ohlaugh.watchdogs.core

import java.io.ByteArrayOutputStream

/**
 * Protokół Google Cast (v2) na poziomie bajtów.
 *
 * Telefon łączy się z Chromecastem / Google Home przez TLS na porcie 8009.
 * Każda wiadomość to:  [4 bajty długości, big-endian] + [CastMessage zakodowany w protobuf].
 * W środku jest zwykły JSON (np. {"type":"SET_VOLUME",...}) – protobuf to tylko "koperta".
 *
 * Protobuf ręcznie, bez biblioteki, żeby zobaczyć, jak działa:
 *   każde pole = klucz (numer_pola << 3 | typ) + wartość
 *   typ 0 = varint (liczba), typ 2 = długość + bajty (tekst).
 */
object CastProto {

    data class Message(
        val sourceId: String,
        val destinationId: String,
        val namespace: String,
        val payload: String,
    )

    const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
    const val NS_MEDIA = "urn:x-cast:com.google.cast.media"

    /** Domyślny odtwarzacz Google – gra dowolny link do mp3/mp4/jpg. */
    const val DEFAULT_MEDIA_RECEIVER = "CC1AD845"

    fun encode(m: Message): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarintField(out, 1, 0)                     // protocol_version = CASTV2_1_0
        writeStringField(out, 2, m.sourceId)
        writeStringField(out, 3, m.destinationId)
        writeStringField(out, 4, m.namespace)
        writeVarintField(out, 5, 0)                     // payload_type = STRING
        writeStringField(out, 6, m.payload)
        return out.toByteArray()
    }

    /** Ramka gotowa do wysłania: długość + treść. */
    fun frame(m: Message): ByteArray {
        val body = encode(m)
        val n = body.size
        return byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()) + body
    }

    fun decode(data: ByteArray): Message {
        var i = 0
        var src = ""; var dst = ""; var ns = ""; var payload = ""
        fun varint(): Long {
            var shift = 0; var result = 0L
            while (true) {
                val b = data[i++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
        }
        while (i < data.size) {
            val key = varint().toInt()
            val field = key ushr 3
            when (key and 7) {
                0 -> varint()
                2 -> {
                    val len = varint().toInt()
                    val s = String(data, i, len, Charsets.UTF_8)
                    i += len
                    when (field) { 2 -> src = s; 3 -> dst = s; 4 -> ns = s; 6 -> payload = s }
                }
                else -> error("Nieobsługiwany typ pola protobuf: ${key and 7}")
            }
        }
        return Message(src, dst, ns, payload)
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if (v and 0x7FL.inv() == 0L) { out.write(v.toInt()); return }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    private fun writeVarintField(out: ByteArrayOutputStream, field: Int, value: Long) {
        writeVarint(out, ((field shl 3) or 0).toLong()); writeVarint(out, value)
    }

    private fun writeStringField(out: ByteArrayOutputStream, field: Int, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        writeVarint(out, ((field shl 3) or 2).toLong()); writeVarint(out, b.size.toLong()); out.write(b)
    }
}

/** Wake-on-LAN: "magiczny pakiet" = 6 × 0xFF i 16 × adres MAC karty sieciowej. */
object WakeOnLan {
    fun parseMac(mac: String): ByteArray {
        val clean = mac.filter { it.isLetterOrDigit() }
        require(clean.length == 12) { "MAC ma 12 znaków hex, np. AA:BB:CC:DD:EE:FF" }
        return clean.hexToBytes()
    }

    fun magicPacket(mac: ByteArray): ByteArray {
        require(mac.size == 6)
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }
    }
}
