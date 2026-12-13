package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val BACKSLASH = "\\"

class NfcPayloadsTest {
    @Test fun wifiWscStructure() {
        val p = NfcPayloads.wifiWsc("Dom", "haslo123", NfcPayloads.WifiAuth.WPA2)
        // Credential 0x100E na początku, długość = reszta
        assertEquals("10 0E", p.copyOfRange(0, 2).toHex())
        val len = (p[2].u() shl 8) or p[3].u()
        assertEquals(p.size - 4, len)
        val hex = p.toHex("")
        assertTrue(hex.contains("10450003" + "Dom".toByteArray().toHex("")))
        assertTrue(hex.contains("100300020020"))
        assertTrue(hex.contains("10270008" + "haslo123".toByteArray().toHex("")))
    }

    @Test fun vCard() {
        val v = NfcPayloads.vCard("Olaf; Dev", "+48 123", null, null)
        assertTrue(v.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\n"))
        assertTrue(v.contains("FN:Olaf" + BACKSLASH + "; Dev\r\n"))
        assertTrue(v.contains("TEL;TYPE=CELL:+48 123\r\n"))
        assertTrue(v.endsWith("END:VCARD\r\n"))
    }

    @Test fun smsUri() {
        assertEquals("sms:123?body=Hej%20tam", NfcPayloads.smsUri("123", "Hej tam"))
    }
}
