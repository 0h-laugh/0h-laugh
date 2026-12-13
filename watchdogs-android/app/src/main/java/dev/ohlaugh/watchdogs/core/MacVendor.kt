package dev.ohlaugh.watchdogs.core

/**
 * Analiza adresu BLE/MAC.
 *
 * Każde urządzenie Bluetooth nadaje jakiś adres. Ale nowoczesne telefony i zegarki CELOWO
 * co kilka–kilkanaście minut losują go na nowo (RPA – Resolvable Private Address), żeby nie
 * dało się ich śledzić po stałym numerze. Po dwóch najstarszych bitach pierwszego bajtu poznajemy,
 * z jakim typem adresu mamy do czynienia – a tylko adres PUBLICZNY zdradza producenta (pierwsze 3 bajty = OUI).
 */
object MacVendor {

    enum class AddressType(val label: String, val private: Boolean) {
        PUBLIC("publiczny (stały MAC)", false),
        RANDOM_STATIC("losowy stały", true),
        RESOLVABLE("prywatny, rotujący", true),
        NON_RESOLVABLE("prywatny jednorazowy", true),
        UNKNOWN("nieznany", false),
    }

    /** Pierwszy bajt adresu -> typ (po dwóch najstarszych bitach, zgodnie ze specyfikacją Bluetooth). */
    fun addressType(mac: String): AddressType {
        val first = firstOctet(mac) ?: return AddressType.UNKNOWN
        return when (first ushr 6) {
            0b11 -> AddressType.RANDOM_STATIC
            0b01 -> AddressType.RESOLVABLE
            0b00 -> AddressType.NON_RESOLVABLE
            else -> AddressType.PUBLIC   // 0b10 nie występuje jako "random" -> traktujemy jak publiczny
        }
    }

    /**
     * Czy to adres publiczny (OUI nadane przez IEEE). Uwaga: po dwóch bitach nie odróżnimy
     * pewnie publicznego od "random" 0b10, więc producenta podajemy tylko, gdy OUI jest w naszej bazie.
     */
    fun vendor(mac: String): String? {
        val oui = oui(mac) ?: return null
        return OUI[oui]
    }

    /** Pełny opis adresu dla UI: typ + ewentualny producent. */
    fun describe(mac: String): String {
        val type = addressType(mac)
        val v = if (type == AddressType.PUBLIC || type == AddressType.RANDOM_STATIC) vendor(mac) else null
        return when {
            v != null -> "${type.label} → $v"
            else -> type.label
        }
    }

    private fun firstOctet(mac: String): Int? {
        val hex = mac.filter { it.isLetterOrDigit() }
        if (hex.length < 2) return null
        return hex.substring(0, 2).toIntOrNull(16)
    }

    private fun oui(mac: String): String? {
        val hex = mac.filter { it.isLetterOrDigit() }.uppercase()
        if (hex.length < 6) return null
        return "${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}"
    }

    /** Wycinek bazy OUI IEEE – najczęstsi producenci sprzętu domowego. Pełna baza ma dziesiątki tysięcy wpisów. */
    private val OUI: Map<String, String> = mapOf(
        "3C:22:FB" to "Apple", "A4:83:E7" to "Apple", "F0:18:98" to "Apple", "AC:BC:32" to "Apple",
        "DC:A9:04" to "Apple", "F0:B4:79" to "Apple", "90:81:2A" to "Apple", "60:FB:42" to "Apple",
        "D0:17:C2" to "Samsung", "5C:3C:27" to "Samsung", "E8:50:8B" to "Samsung", "88:36:6C" to "Samsung",
        "F4:F5:D8" to "Google", "3C:5A:B4" to "Google", "D4:F5:47" to "Google", "54:60:09" to "Google",
        "24:0A:C4" to "Espressif (ESP32)", "30:AE:A4" to "Espressif (ESP32)", "A4:CF:12" to "Espressif (ESP32)",
        "7C:9E:BD" to "Espressif (ESP32)", "EC:FA:BC" to "Espressif (ESP32)", "B4:E6:2D" to "Espressif (ESP32)",
        "B8:27:EB" to "Raspberry Pi", "DC:A6:32" to "Raspberry Pi", "E4:5F:01" to "Raspberry Pi", "28:CD:C1" to "Raspberry Pi",
        "00:0E:58" to "Sonos", "5C:AA:FD" to "Sonos", "48:A6:B8" to "Sonos", "94:9F:3E" to "Sonos",
        "FC:65:DE" to "Amazon", "44:65:0D" to "Amazon", "68:37:E9" to "Amazon", "0C:47:C9" to "Amazon",
        "28:6C:07" to "Xiaomi", "64:09:80" to "Xiaomi", "F8:A4:5F" to "Xiaomi", "50:EC:50" to "Xiaomi",
        "D0:73:D5" to "LIFX", "C4:57:6E" to "Fitbit", "10:3F:81" to "Garmin",
        "50:C7:BF" to "TP-Link", "F4:F2:6D" to "TP-Link", "A4:2B:B0" to "TP-Link", "00:31:92" to "TP-Link",
        "00:12:5A" to "Microsoft", "28:18:78" to "Microsoft", "7C:1E:52" to "Microsoft",
        "00:17:88" to "Philips Hue", "EC:B5:FA" to "Philips Hue",
    )
}
