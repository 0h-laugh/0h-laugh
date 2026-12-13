package dev.ohlaugh.watchdogs.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import dev.ohlaugh.watchdogs.core.NfcPayloads

/**
 * Gotowe szablony tagów NFC. Każdy opisuje, CO robi telefon po przyłożeniu do naklejki,
 * i jakie pola trzeba wypełnić.
 */
enum class NfcTemplate(val label: String, val useCase: String, val fields: List<String>) {
    WIFI("Wi-Fi dla gości", "Goście przykładają telefon i łączą się z siecią bez przepisywania hasła.",
        listOf("Nazwa sieci (SSID)", "Hasło (puste = otwarta)")),
    LINK("Link", "Otwiera stronę: portfolio, menu, GitHub, playlistę.", listOf("Adres https://…")),
    CONTACT("Wizytówka", "Telefon proponuje dodanie Cię do kontaktów.", listOf("Imię i nazwisko", "Telefon", "E-mail", "Firma")),
    CALL("Połączenie", "Od razu wybiera numer – np. naklejka „zadzwoń do mamy”.", listOf("Numer telefonu")),
    SMS("SMS", "Otwiera gotowego SMS-a – np. „jestem w domu”.", listOf("Numer", "Treść")),
    EMAIL("E-mail", "Otwiera nowego maila do wskazanej osoby.", listOf("Adres e-mail")),
    GEO("Lokalizacja", "Otwiera mapę w danym punkcie – np. tag w aucie z adresem warsztatu.", listOf("Szerokość (np. 52.2297)", "Długość (np. 21.0122)")),
    TEXT("Notatka", "Zwykły tekst, odczytywany aplikacją do NFC.", listOf("Tekst")),
    APP("Uruchom aplikację", "Otwiera wskazaną aplikację (np. Spotify w aucie).", listOf("Nazwa pakietu, np. com.spotify.music"));

    /** Buduje wiadomość NDEF albo rzuca wyjątek z czytelnym opisem błędu. */
    fun build(v: List<String>): NdefMessage {
        fun f(i: Int) = v.getOrElse(i) { "" }.trim()
        val record: NdefRecord = when (this) {
            WIFI -> {
                require(f(0).isNotEmpty()) { "Podaj nazwę sieci" }
                val auth = if (f(1).isEmpty()) NfcPayloads.WifiAuth.OPEN else NfcPayloads.WifiAuth.WPA2
                NdefRecord.createMime("application/vnd.wfa.wsc", NfcPayloads.wifiWsc(f(0), f(1), auth))
            }
            LINK -> {
                val url = f(0).let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
                require(url.length > 8) { "Podaj adres" }
                NdefRecord.createUri(url)
            }
            CONTACT -> {
                require(f(0).isNotEmpty()) { "Podaj imię" }
                NdefRecord.createMime("text/vcard", NfcPayloads.vCard(f(0), f(1), f(2), f(3)).toByteArray(Charsets.UTF_8))
            }
            CALL -> { require(f(0).isNotEmpty()) { "Podaj numer" }; NdefRecord.createUri("tel:" + f(0).replace(" ", "")) }
            SMS -> { require(f(0).isNotEmpty()) { "Podaj numer" }; NdefRecord.createUri(NfcPayloads.smsUri(f(0).replace(" ", ""), f(1))) }
            EMAIL -> { require("@" in f(0)) { "Podaj e-mail" }; NdefRecord.createUri("mailto:" + f(0)) }
            GEO -> {
                val lat = f(0).replace(',', '.').toDoubleOrNull() ?: throw IllegalArgumentException("Zła szerokość")
                val lon = f(1).replace(',', '.').toDoubleOrNull() ?: throw IllegalArgumentException("Zła długość")
                NdefRecord.createUri(NfcPayloads.geoUri(lat, lon))
            }
            TEXT -> { require(f(0).isNotEmpty()) { "Wpisz tekst" }; NdefRecord.createTextRecord("pl", f(0)) }
            APP -> { require(f(0).contains('.')) { "Podaj nazwę pakietu" }; NdefRecord.createApplicationRecord(f(0)) }
        }
        return NdefMessage(record)
    }
}
