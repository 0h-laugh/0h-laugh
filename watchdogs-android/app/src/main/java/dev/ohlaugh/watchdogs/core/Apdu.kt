package dev.ohlaugh.watchdogs.core

/**
 * APDU to "komenda" wysyłana do karty procesorowej (ISO 7816-4):
 *   CLA INS P1 P2 [Lc DANE] [Le]
 * Karta odpowiada: [DANE] SW1 SW2, gdzie SW1 SW2 = status (90 00 = OK).
 */
object Apdu {
    /** SELECT po nazwie (AID): CLA=00, INS=A4 (SELECT), P1=04 (po nazwie), P2=00. */
    fun select(aid: ByteArray): ByteArray =
        byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid + byteArrayOf(0x00)

    /** "2PAY.SYS.DDF01" – katalog aplikacji płatniczych zbliżeniowych (PPSE). */
    val PPSE: ByteArray = "2PAY.SYS.DDF01".toByteArray(Charsets.US_ASCII)

    fun statusWord(response: ByteArray): Int? =
        if (response.size < 2) null
        else (response[response.size - 2].u() shl 8) or response[response.size - 1].u()

    fun body(response: ByteArray): ByteArray =
        if (response.size < 2) ByteArray(0) else response.copyOfRange(0, response.size - 2)

    fun describeStatus(sw: Int): String = when {
        sw == 0x9000 -> "OK"
        sw shr 8 == 0x61 -> "OK, czeka jeszcze ${sw and 0xFF} B danych"
        sw == 0x6A82 -> "Nie znaleziono aplikacji/pliku"
        sw == 0x6A81 -> "Funkcja nieobsługiwana"
        sw == 0x6982 -> "Brak uprawnień (wymagane uwierzytelnienie)"
        sw == 0x6985 -> "Warunki użycia niespełnione"
        sw == 0x6D00 -> "Nieznana instrukcja (INS)"
        sw == 0x6E00 -> "Nieobsługiwana klasa (CLA)"
        sw == 0x6700 -> "Zła długość"
        sw shr 8 == 0x6C -> "Zła długość, karta chce ${sw and 0xFF} B"
        else -> "Nieznany status"
    }
}
