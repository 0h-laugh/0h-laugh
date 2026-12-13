package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChipIdTest {
    @Test fun ntag215FromGetVersion() {
        val m = ChipId.ultralightFromVersion("00 04 04 02 01 00 11 03".hexToBytes())
        assertEquals("NTAG215", m?.name)
        assertEquals(135, m?.pages)
    }

    @Test fun nonNxpIsUnknown() {
        assertNull(ChipId.ultralightFromVersion("00 05 04 02 01 00 11 03".hexToBytes()))
    }

    @Test fun sakGuess() {
        assertEquals("MIFARE Classic 1K", ChipId.guessFromSak(0x08))
    }
}
