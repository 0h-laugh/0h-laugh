package dev.ohlaugh.sonda.core

import kotlin.math.pow

/**
 * Dekodowanie pakietów rozgłoszeniowych (advertising) BLE.
 *
 * Urządzenia BLE co chwilę "krzyczą" w eter krótkie pakiety. Jedno z pól to
 * Manufacturer Specific Data: 2 bajty ID firmy (przydzielane przez Bluetooth SIG,
 * zapisane little-endian) + dowolne dane producenta.
 */
object BleDecode {

    private val COMPANIES = mapOf(
        0x004C to "Apple",
        0x0075 to "Samsung",
        0x0006 to "Microsoft",
        0x00E0 to "Google",
        0x0059 to "Nordic Semiconductor",
        0x02E5 to "Espressif (ESP32)",
        0x0087 to "Garmin",
        0x0499 to "Ruuvi",
        0x0157 to "Huami (Amazfit)",
        0x038F to "Xiaomi",
        0x0171 to "Amazon",
        0x012D to "Sony",
    )

    fun companyName(id: Int): String = COMPANIES[id] ?: "Firma 0x%04X".format(id)

    /** Apple wkłada w pierwszy bajt swoich danych typ komunikatu. */
    fun appleType(data: ByteArray): String? {
        if (data.isEmpty()) return null
        return when (data[0].u()) {
            0x02 -> "iBeacon"
            0x05 -> "AirDrop"
            0x07 -> "AirPods (parowanie)"
            0x09 -> "AirPlay"
            0x0C -> "Handoff"
            0x0F -> "Nearby Action"
            0x10 -> "Nearby Info (iPhone/iPad/Mac)"
            0x12 -> "Find My (np. AirTag lub zgubione urządzenie)"
            else -> "Typ 0x%02X".format(data[0].u())
        }
    }

    fun describe(companyId: Int, data: ByteArray): String {
        val base = companyName(companyId)
        val extra = if (companyId == 0x004C) appleType(data) else null
        return if (extra != null) "$base – $extra" else base
    }

    /**
     * Przybliżona odległość z siły sygnału (model "log-distance path loss"):
     *   d = 10 ^ ((moc_na_1m - RSSI) / (10 * n))
     * n ≈ 2 na otwartej przestrzeni, 2.5–4 w budynkach. To bardzo zgrubny szacunek!
     */
    fun distanceMeters(rssi: Int, measuredPowerAt1m: Int = -59, n: Double = 2.5): Double =
        10.0.pow((measuredPowerAt1m - rssi) / (10 * n))
}
