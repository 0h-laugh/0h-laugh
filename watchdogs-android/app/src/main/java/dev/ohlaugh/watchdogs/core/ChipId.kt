package dev.ohlaugh.watchdogs.core

/**
 * Rozpoznawanie chipu NFC typu A.
 *
 * SAK (Select Acknowledge) to 1 bajt, którym tag odpowiada przy wyborze.
 * Mówi, czego tag się spodziewa: np. 0x08 = MIFARE Classic 1K, 0x20 = karta ISO 14443-4
 * (karta procesorowa: płatnicza, dowód, DESFire).
 */
object ChipId {

    fun guessFromSak(sak: Int): String = when (sak) {
        0x00 -> "MIFARE Ultralight / NTAG (prosta pamięć, bez szyfrowania)"
        0x08 -> "MIFARE Classic 1K"
        0x09 -> "MIFARE Classic Mini"
        0x18 -> "MIFARE Classic 4K"
        0x10 -> "MIFARE Plus 2K (SL2)"
        0x11 -> "MIFARE Plus 4K (SL2)"
        0x20 -> "Karta procesorowa ISO 14443-4 (np. płatnicza, DESFire, e-dowód)"
        0x28 -> "Emulacja Classic 1K + ISO 14443-4 (np. JCOP)"
        0x38 -> "Emulacja Classic 4K + ISO 14443-4"
        else -> "Nieznany (SAK 0x%02X)".format(sak)
    }

    data class UltralightModel(val name: String, val pages: Int)

    /**
     * Odpowiedź na komendę GET_VERSION (0x60) – 8 bajtów:
     * [0]=nagłówek [1]=producent (0x04 = NXP) [2]=typ (0x04 NTAG, 0x03 Ultralight)
     * [3]=podtyp [4]=wersja główna [5]=wersja poboczna [6]=rozmiar pamięci [7]=protokół
     */
    fun ultralightFromVersion(v: ByteArray): UltralightModel? {
        if (v.size < 8 || v[1].u() != 0x04) return null
        val type = v[2].u()
        val storage = v[6].u()
        return when (type to storage) {
            0x04 to 0x0F -> UltralightModel("NTAG213", 45)
            0x04 to 0x11 -> UltralightModel("NTAG215", 135)
            0x04 to 0x13 -> UltralightModel("NTAG216", 231)
            0x03 to 0x0B -> UltralightModel("MIFARE Ultralight EV1 (MF0UL11)", 20)
            0x03 to 0x0E -> UltralightModel("MIFARE Ultralight EV1 (MF0UL21)", 41)
            else -> null
        }
    }

    /** Domyślne klucze MIFARE Classic, które zostawiają producenci i instalatorzy. */
    val CLASSIC_DEFAULT_KEYS = listOf(
        "FFFFFFFFFFFF", // fabryczny
        "A0A1A2A3A4A5", // MAD (katalog aplikacji)
        "D3F7D3F7D3F7", // NFC Forum
        "000000000000",
    )
}
