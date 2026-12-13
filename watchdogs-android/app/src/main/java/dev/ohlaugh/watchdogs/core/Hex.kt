package dev.ohlaugh.watchdogs.core

/*
 * Narzędzia do bajtów. Uwaga na pułapkę Kotlina/Javy: Byte jest ZE ZNAKIEM (-128..127),
 * więc 0xFF jako Byte to -1. Dlatego zawsze robimy `toInt() and 0xFF`,
 * żeby dostać wartość 0..255.
 */

/** Bajty jako tekst szesnastkowy, np. [0x04, 0xA2] -> "04 A2". */
fun ByteArray.toHex(separator: String = " "): String =
    joinToString(separator) { "%02X".format(it.toInt() and 0xFF) }

/** "04 A2 ff" / "04:A2:FF" / "04a2ff" -> bajty. */
fun String.hexToBytes(): ByteArray {
    val clean = filter { it.isLetterOrDigit() }
    require(clean.length % 2 == 0) { "Nieparzysta liczba znaków hex: $this" }
    return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}

/** Podgląd ASCII jak w hexdumpie: znaki drukowalne zostają, reszta to kropka. */
fun ByteArray.toAsciiPreview(): String =
    joinToString("") { b ->
        val v = b.toInt() and 0xFF
        if (v in 0x20..0x7E) v.toChar().toString() else "."
    }

/** Bajt bez znaku. */
fun Byte.u(): Int = toInt() and 0xFF
