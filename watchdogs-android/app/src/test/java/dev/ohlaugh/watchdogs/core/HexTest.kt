package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class HexTest {
    @Test fun toHex_handlesSignedBytes() {
        assertEquals("00 7F 80 FF", byteArrayOf(0, 0x7F, 0x80.toByte(), 0xFF.toByte()).toHex())
    }

    @Test fun hexToBytes_acceptsSeparators() {
        assertArrayEquals(byteArrayOf(0x04, 0xA2.toByte(), 0xFF.toByte()), "04:a2 FF".hexToBytes())
    }

    @Test fun asciiPreview_replacesNonPrintable() {
        assertEquals("Hi..", byteArrayOf(0x48, 0x69, 0x00, 0xFF.toByte()).toAsciiPreview())
    }
}
