package dev.ohlaugh.watchdogs.core

/**
 * Parser BER-TLV (Tag-Length-Value) – format, w którym odpowiadają karty
 * płatnicze (EMV), dowody osobiste, paszporty i wiele kart ISO 7816.
 *
 * Każdy element to:  TAG | DŁUGOŚĆ | WARTOŚĆ
 *  - TAG: 1+ bajtów. Jeśli 5 najniższych bitów pierwszego bajtu = 11111, tag ma kolejne bajty
 *    (dopóki najwyższy bit kolejnego bajtu = 1).
 *    Bit 0x20 pierwszego bajtu mówi, czy wartość sama zawiera TLV (element "złożony").
 *  - DŁUGOŚĆ: jeśli < 0x80 to po prostu długość; jeśli 0x81/0x82… to długość zapisana
 *    jest w kolejnych 1/2… bajtach.
 */
class Tlv(val tag: Int, val value: ByteArray, val children: List<Tlv>) {
    val tagHex: String get() = "%X".format(tag)
    override fun toString() = "Tlv($tagHex, ${value.toHex()})"

    companion object {
        fun parse(data: ByteArray): List<Tlv> {
            val out = mutableListOf<Tlv>()
            var i = 0
            while (i < data.size) {
                // 0x00 i 0xFF to wypełnienie między elementami
                if (data[i].u() == 0x00 || data[i].u() == 0xFF) { i++; continue }

                val first = data[i].u()
                var tag = first
                i++
                if (first and 0x1F == 0x1F) {
                    do {
                        if (i >= data.size) return out
                        val b = data[i++].u()
                        tag = (tag shl 8) or b
                    } while (b and 0x80 != 0)
                }

                if (i >= data.size) return out
                var len = data[i++].u()
                if (len and 0x80 != 0) {
                    val n = len and 0x7F
                    if (n == 0 || n > 3 || i + n > data.size) return out
                    len = 0
                    repeat(n) { len = (len shl 8) or data[i++].u() }
                }
                if (i + len > data.size) return out

                val value = data.copyOfRange(i, i + len)
                i += len
                val constructed = first and 0x20 != 0
                out += Tlv(tag, value, if (constructed) parse(value) else emptyList())
            }
            return out
        }

        /** Szuka wszystkich elementów o danym tagu, w całym drzewie. */
        fun find(list: List<Tlv>, tag: Int): List<Tlv> =
            list.flatMap { (if (it.tag == tag) listOf(it) else emptyList()) + find(it.children, tag) }
    }
}
