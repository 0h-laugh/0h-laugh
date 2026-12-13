package dev.ohlaugh.watchdogs.core

/** Pomocnicze obliczenia dla sieci Wi-Fi. */
object WifiDecode {

    /** Częstotliwość (MHz) -> numer kanału. Kanały są co 5 MHz. */
    fun channel(freqMhz: Int): Int? = when (freqMhz) {
        2484 -> 14
        in 2412..2472 -> (freqMhz - 2407) / 5
        in 5150..5895 -> (freqMhz - 5000) / 5
        in 5955..7115 -> (freqMhz - 5950) / 5
        else -> null
    }

    fun band(freqMhz: Int): String = when (freqMhz) {
        in 2400..2500 -> "2,4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> "?"
    }

    /** Pole "capabilities" z Androida wygląda np. tak: "[WPA2-PSK-CCMP][RSN-SAE-CCMP][ESS]". */
    fun security(capabilities: String): String {
        val c = capabilities.uppercase()
        return when {
            "SAE" in c || "WPA3" in c -> if ("PSK" in c) "WPA2/WPA3" else "WPA3"
            "EAP" in c -> "WPA-Enterprise"
            "WPA2" in c || "RSN" in c -> "WPA2"
            "WPA" in c -> "WPA (przestarzałe)"
            "WEP" in c -> "WEP (łamane w minuty!)"
            "OWE" in c -> "Otwarta, szyfrowana (OWE)"
            else -> "Otwarta"
        }
    }

    /** Siła sygnału jako 0..4 "kreski". */
    fun bars(rssi: Int): Int = when {
        rssi >= -55 -> 4
        rssi >= -65 -> 3
        rssi >= -75 -> 2
        rssi >= -85 -> 1
        else -> 0
    }

    /**
     * Najlepszy kanał 2,4 GHz spośród nienakładających się 1/6/11.
     * Każda sieć "zaśmieca" ±4 kanały wokół siebie, a silniejsza (wyższe RSSI) bardziej.
     * nets = lista (kanał, rssi).
     */
    fun bestChannel24(nets: List<Pair<Int, Int>>): Int =
        listOf(1, 6, 11).minBy { candidate ->
            nets.filter { it.first in 1..14 && kotlin.math.abs(it.first - candidate) <= 4 }
                .sumOf { (100 + it.second).coerceAtLeast(1) * (5 - kotlin.math.abs(it.first - candidate)) }
        }
}
