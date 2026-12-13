package dev.ohlaugh.watchdogs.core

/**
 * Gotowe "ładunki" do zapisu na tagi NFC. Czysty Kotlin – rekord NDEF składa z nich NfcTemplates.
 */
object NfcPayloads {

    enum class WifiAuth(val label: String, val authType: Int, val encType: Int) {
        WPA2("WPA2/WPA3 (hasło)", 0x0020, 0x0008),
        OPEN("Otwarta (bez hasła)", 0x0001, 0x0001),
    }

    /**
     * Rekord Wi-Fi Simple Configuration (MIME "application/vnd.wfa.wsc").
     * Telefon po przyłożeniu taga proponuje połączenie z siecią – bez wpisywania hasła.
     * Format: elementy TLV z 2-bajtowym typem i 2-bajtową długością (big-endian).
     */
    fun wifiWsc(ssid: String, password: String, auth: WifiAuth): ByteArray {
        val ssidB = ssid.toByteArray(Charsets.UTF_8)
        val keyB = password.toByteArray(Charsets.UTF_8)
        val credential =
            tlv(0x1026, byteArrayOf(0x01)) +                       // Network Index
                tlv(0x1045, ssidB) +                                 // SSID
                tlv(0x1003, u16(auth.authType)) +                    // Authentication Type
                tlv(0x100F, u16(auth.encType)) +                     // Encryption Type
                tlv(0x1027, keyB) +                                  // Network Key
                tlv(0x1020, ByteArray(6) { 0xFF.toByte() })          // MAC (FF.. = dowolny)
        return tlv(0x100E, credential)                               // Credential
    }

    /** Wizytówka vCard 3.0 – po przyłożeniu telefon proponuje dodanie kontaktu. */
    fun vCard(name: String, phone: String?, email: String?, org: String?): String = buildString {
        append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        append("FN:").append(escape(name)).append("\r\n")
        append("N:").append(escape(name)).append(";;;;\r\n")
        if (!phone.isNullOrBlank()) append("TEL;TYPE=CELL:").append(phone.trim()).append("\r\n")
        if (!email.isNullOrBlank()) append("EMAIL:").append(email.trim()).append("\r\n")
        if (!org.isNullOrBlank()) append("ORG:").append(escape(org)).append("\r\n")
        append("END:VCARD\r\n")
    }

    fun smsUri(number: String, body: String): String =
        "sms:${number.trim()}" + if (body.isNotBlank()) "?body=" + java.net.URLEncoder.encode(body, "UTF-8").replace("+", "%20") else ""

    fun geoUri(lat: Double, lon: Double): String = "geo:$lat,$lon"

    private fun escape(s: String): String {
        val bs = Char(92).toString() // znak ukośnika wstecznego
        return s.replace(bs, bs + bs).replace(",", "$bs,").replace(";", "$bs;")
    }

    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())

    private fun tlv(type: Int, value: ByteArray): ByteArray = u16(type) + u16(value.size) + value
}
