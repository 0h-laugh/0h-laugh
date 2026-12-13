package dev.ohlaugh.watchdogs.core

/**
 * Dekodowanie najpopularniejszych rekordów NDEF (format danych na tagach NFC).
 * Specyfikacje: NFC Forum "Text RTD" i "URI RTD".
 */
object NdefDecode {

    /** Rekord tekstowy ("T"): [status][kod języka][tekst]. */
    fun text(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val status = payload[0].u()
        val utf16 = status and 0x80 != 0        // bit 7: kodowanie
        val langLen = status and 0x3F           // bity 0-5: długość kodu języka ("pl", "en")
        if (1 + langLen > payload.size) return null
        val lang = String(payload, 1, langLen, Charsets.US_ASCII)
        val text = String(payload, 1 + langLen, payload.size - 1 - langLen,
            if (utf16) Charsets.UTF_16 else Charsets.UTF_8)
        return "[$lang] $text"
    }

    /** Rekord URI ("U"): pierwszy bajt to skrót prefiksu, żeby oszczędzać miejsce na tagu. */
    fun uri(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val prefix = URI_PREFIXES.getOrElse(payload[0].u()) { "" }
        return prefix + String(payload, 1, payload.size - 1, Charsets.UTF_8)
    }

    val URI_PREFIXES = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://",
        "ftp://", "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:",
        "sips:", "tftp:", "btspp://", "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://",
        "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:", "urn:epc:",
        "urn:nfc:"
    )

    /** TNF (Type Name Format) – 3 bity nagłówka mówiące, jak czytać pole "typ". */
    fun tnfName(tnf: Int): String = when (tnf) {
        0 -> "Pusty"
        1 -> "Well-known (NFC Forum)"
        2 -> "MIME"
        3 -> "Absolutny URI"
        4 -> "Zewnętrzny"
        5 -> "Nieznany"
        6 -> "Niezmieniony (fragment)"
        else -> "Zarezerwowany"
    }
}
