package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ApduTest {
    @Test fun selectPpse() {
        assertEquals(
            "00 A4 04 00 0E 32 50 41 59 2E 53 59 53 2E 44 44 46 30 31 00",
            Apdu.select(Apdu.PPSE).toHex()
        )
    }

    @Test fun statusWordAndBody() {
        val resp = "6F 00 90 00".hexToBytes()
        assertEquals(0x9000, Apdu.statusWord(resp))
        assertEquals("6F 00", Apdu.body(resp).toHex())
        assertEquals("OK", Apdu.describeStatus(0x9000))
        assertEquals("Nie znaleziono aplikacji/pliku", Apdu.describeStatus(0x6A82))
    }
}
