package dev.ohlaugh.watchdogs.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Kolor jako 0xRRGGBB. */
fun rgbOf(r: Int, g: Int, b: Int) = (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
fun Int.red() = (this shr 16) and 0xFF
fun Int.green() = (this shr 8) and 0xFF
fun Int.blue() = this and 0xFF

object ColorMath {
    /** RGB -> HSV: odcień 0..360, nasycenie i jasność 0..1. */
    fun hsv(rgb: Int): Triple<Float, Float, Float> {
        val r = rgb.red() / 255f; val g = rgb.green() / 255f; val b = rgb.blue() / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0) it + 360f else it }
        return Triple(h, if (mx == 0f) 0f else d / mx, mx)
    }

    /**
     * RGB -> współrzędne CIE xy (tak kolory przyjmuje Philips Hue).
     * Korekcja gamma sRGB, potem macierz do przestrzeni XYZ, potem x = X/(X+Y+Z), y = Y/(X+Y+Z).
     */
    fun xy(rgb: Int): Pair<Double, Double> {
        fun lin(c: Int): Double { val v = c / 255.0; return if (v > 0.04045) ((v + 0.055) / 1.055).pow(2.4) else v / 12.92 }
        val r = lin(rgb.red()); val g = lin(rgb.green()); val b = lin(rgb.blue())
        val x = r * 0.4124 + g * 0.3576 + b * 0.1805
        val y = r * 0.2126 + g * 0.7152 + b * 0.0722
        val z = r * 0.0193 + g * 0.1192 + b * 0.9505
        val sum = x + y + z
        return if (sum == 0.0) 0.3227 to 0.329 else (x / sum) to (y / sum)
    }
}

/** WiZ: UDP 38899, czysty JSON, bez żadnej autoryzacji. */
object Wiz {
    const val PORT = 38899
    const val GET_PILOT = """{"method":"getPilot","params":{}}"""
    fun setPower(on: Boolean) = """{"method":"setPilot","params":{"state":$on}}"""
    fun setBrightness(pct: Int) = """{"method":"setPilot","params":{"state":true,"dimming":${pct.coerceIn(10, 100)}}}"""
    fun setColor(rgb: Int, pct: Int) =
        """{"method":"setPilot","params":{"state":true,"r":${rgb.red()},"g":${rgb.green()},"b":${rgb.blue()},"dimming":${pct.coerceIn(10, 100)}}}"""
}

/** Yeelight: TCP 55443, JSON linia po linii (wymaga włączonego "LAN Control" w aplikacji Yeelight). */
object Yeelight {
    const val PORT = 55443
    const val DISCOVERY_PORT = 1982
    fun cmd(id: Int, method: String, vararg params: Any): String =
        """{"id":$id,"method":"$method","params":[${params.joinToString(",") { if (it is String) "\"$it\"" else it.toString() }}]}""" + "\r\n"
    fun power(on: Boolean) = cmd(1, "set_power", if (on) "on" else "off", "smooth", 300)
    fun brightness(pct: Int) = cmd(2, "set_bright", pct.coerceIn(1, 100), "smooth", 300)
    fun color(rgb: Int) = cmd(3, "set_rgb", rgb and 0xFFFFFF, "smooth", 300)
}

/** Govee LAN API: multicast 239.255.255.250:4001, odpowiedzi na port 4002, komendy na 4003. */
object Govee {
    const val SCAN_PORT = 4001
    const val REPLY_PORT = 4002
    const val CMD_PORT = 4003
    const val SCAN = """{"msg":{"cmd":"scan","data":{"account_topic":"reserve"}}}"""
    const val STATUS = """{"msg":{"cmd":"devStatus","data":{}}}"""
    fun power(on: Boolean) = """{"msg":{"cmd":"turn","data":{"value":${if (on) 1 else 0}}}}"""
    fun brightness(pct: Int) = """{"msg":{"cmd":"brightness","data":{"value":${pct.coerceIn(1, 100)}}}}"""
    fun color(rgb: Int) =
        """{"msg":{"cmd":"colorwc","data":{"color":{"r":${rgb.red()},"g":${rgb.green()},"b":${rgb.blue()}},"colorTemInKelvin":0}}}"""
}

/**
 * TP-Link Kasa (starsze firmware): UDP/TCP 9999, JSON "zaszyfrowany" XOR-em z kluczem startowym 171,
 * gdzie każdy kolejny klucz to poprzedni zaszyfrowany bajt. To nie jest szyfrowanie – tylko zaciemnienie.
 */
object Kasa {
    const val PORT = 9999
    const val SYSINFO = """{"system":{"get_sysinfo":{}}}"""
    fun relay(on: Boolean) = """{"system":{"set_relay_state":{"state":${if (on) 1 else 0}}}}"""
    fun bulb(on: Boolean? = null, brightness: Int? = null, hue: Int? = null, saturation: Int? = null): String {
        val parts = listOfNotNull(
            on?.let { "\"on_off\":${if (it) 1 else 0}" },
            brightness?.let { "\"brightness\":${it.coerceIn(1, 100)}" },
            hue?.let { "\"hue\":$it,\"color_temp\":0" },
            saturation?.let { "\"saturation\":$it" },
        )
        return """{"smartlife.iot.smartbulb.lightingservice":{"transition_light_state":{${parts.joinToString(",")}}}}"""
    }

    fun encrypt(text: String): ByteArray {
        var key = 171
        return text.toByteArray(Charsets.UTF_8).map { b -> val c = key xor (b.toInt() and 0xFF); key = c; c.toByte() }.toByteArray()
    }

    fun decrypt(data: ByteArray): String {
        var key = 171
        val out = data.map { b -> val c = b.toInt() and 0xFF; val p = key xor c; key = c; p.toByte() }.toByteArray()
        return String(out, Charsets.UTF_8)
    }
}

/**
 * LIFX LAN: UDP 56700, binarny protokół little-endian. Nagłówek 36 B + ładunek.
 * Świetne ćwiczenie z pakowania bajtów.
 */
object Lifx {
    const val PORT = 56700
    const val GET_SERVICE = 2
    const val STATE_SERVICE = 3
    const val LIGHT_GET = 101
    const val LIGHT_SET_COLOR = 102
    const val LIGHT_STATE = 107
    const val LIGHT_SET_POWER = 117

    fun packet(type: Int, target: ByteArray = ByteArray(8), payload: ByteArray = ByteArray(0), source: Int = 0x57444f47, seq: Int = 0,
               resRequired: Boolean = false, ackRequired: Boolean = false): ByteArray {
        val size = 36 + payload.size
        val tagged = target.all { it == 0.toByte() }
        val b = java.nio.ByteBuffer.allocate(size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putShort(size.toShort())
        b.putShort((1024 or (1 shl 12) or (if (tagged) 1 shl 13 else 0)).toShort()) // protocol=1024, addressable, tagged
        b.putInt(source)
        b.put(target.copyOf(8))
        b.put(ByteArray(6))
        b.put(((if (resRequired) 1 else 0) or (if (ackRequired) 2 else 0)).toByte())
        b.put(seq.toByte())
        b.putLong(0)
        b.putShort(type.toShort())
        b.putShort(0)
        b.put(payload)
        return b.array()
    }

    data class Header(val size: Int, val target: ByteArray, val type: Int)

    fun header(data: ByteArray): Header? {
        if (data.size < 36) return null
        val b = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val size = b.getShort(0).toInt() and 0xFFFF
        return Header(size, data.copyOfRange(8, 16), b.getShort(32).toInt() and 0xFFFF)
    }

    data class LightState(val hue: Int, val sat: Int, val bri: Int, val kelvin: Int, val on: Boolean, val label: String)

    fun lightState(data: ByteArray): LightState? {
        val h = header(data) ?: return null
        if (h.type != LIGHT_STATE || data.size < 36 + 52) return null
        val b = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val p = 36
        val label = String(data, p + 12, 32, Charsets.UTF_8).trimEnd('\u0000')
        return LightState(b.getShort(p).toInt() and 0xFFFF, b.getShort(p + 2).toInt() and 0xFFFF,
            b.getShort(p + 4).toInt() and 0xFFFF, b.getShort(p + 6).toInt() and 0xFFFF,
            (b.getShort(p + 10).toInt() and 0xFFFF) > 0, label)
    }

    fun setPower(on: Boolean): ByteArray {
        val b = java.nio.ByteBuffer.allocate(6).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putShort(if (on) 0xFFFF.toShort() else 0); b.putInt(300)
        return b.array()
    }

    /** HSBK: odcień, nasycenie, jasność 0..65535, temperatura 2500..9000 K. */
    fun setColor(rgb: Int, brightnessPct: Int): ByteArray {
        val (h, s, _) = ColorMath.hsv(rgb)
        val b = java.nio.ByteBuffer.allocate(13).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put(0)
        b.putShort((h / 360f * 65535).toInt().toShort())
        b.putShort((s * 65535).toInt().toShort())
        b.putShort((brightnessPct.coerceIn(1, 100) / 100f * 65535).toInt().toShort())
        b.putShort(3500)
        b.putInt(300)
        return b.array()
    }
}
