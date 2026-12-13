package dev.ohlaugh.watchdogs.core

import kotlin.math.pow

/**
 * Dekodowanie pakietów rozgłoszeniowych (advertising) BLE.
 *
 * Urządzenia BLE co chwilę "krzyczą" w eter krótkie pakiety. Najważniejsze pola:
 *  - Manufacturer Specific Data: 2 bajty ID firmy (Bluetooth SIG) + dane producenta,
 *  - Service UUIDs: jakie usługi urządzenie oferuje (16-bitowe skróty, np. 0x180F = bateria),
 *  - Service Data: dane przypięte do konkretnej usługi (tak nadają np. lokalizatory).
 */
object BleDecode {

    const val APPLE = 0x004C
    const val SAMSUNG = 0x0075
    const val MICROSOFT = 0x0006
    const val GOOGLE = 0x00E0

    private val COMPANIES = mapOf(
        APPLE to "Apple",
        SAMSUNG to "Samsung",
        MICROSOFT to "Microsoft",
        GOOGLE to "Google",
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

    /** Apple wkłada w pierwszy bajt swoich danych typ komunikatu ("Continuity"). */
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
        val extra = if (companyId == APPLE) appleType(data) else null
        return if (extra != null) "$base – $extra" else base
    }

    /**
     * Przybliżona odległość z siły sygnału (model "log-distance path loss"):
     *   d = 10 ^ ((moc_na_1m - RSSI) / (10 * n))
     * n ≈ 2 na otwartej przestrzeni, 2.5–4 w budynkach. To bardzo zgrubny szacunek!
     */
    fun distanceMeters(rssi: Int, measuredPowerAt1m: Int = -59, n: Double = 2.5): Double =
        10.0.pow((measuredPowerAt1m - rssi) / (10 * n))

    /** 128-bitowy UUID z bazy Bluetooth (0000xxxx-0000-1000-8000-00805f9b34fb) -> 16-bitowy skrót. */
    fun shortUuid(uuid: String): Int? {
        val m = Regex("^0000([0-9a-fA-F]{4})-0000-1000-8000-00805f9b34fb$").find(uuid) ?: return null
        return m.groupValues[1].toInt(16)
    }

    /** iBeacon: Apple 0x02 0x15 + UUID(16) + major(2) + minor(2) + moc(1). */
    data class IBeacon(val uuid: String, val major: Int, val minor: Int, val txAt1m: Int)

    fun iBeacon(appleData: ByteArray): IBeacon? {
        if (appleData.size < 23 || appleData[0].u() != 0x02 || appleData[1].u() != 0x15) return null
        val u = appleData.copyOfRange(2, 18).toHex("").lowercase()
        val uuid = "${u.substring(0, 8)}-${u.substring(8, 12)}-${u.substring(12, 16)}-${u.substring(16, 20)}-${u.substring(20)}"
        val major = (appleData[18].u() shl 8) or appleData[19].u()
        val minor = (appleData[20].u() shl 8) or appleData[21].u()
        return IBeacon(uuid, major, minor, appleData[22].toInt())
    }
}
