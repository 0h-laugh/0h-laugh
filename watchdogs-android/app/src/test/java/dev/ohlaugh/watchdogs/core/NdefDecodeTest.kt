package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Test

class NdefDecodeTest {
    @Test fun textRecordUtf8() {
        val payload = byteArrayOf(0x02) + "pl".toByteArray() + "Cześć".toByteArray(Charsets.UTF_8)
        assertEquals("[pl] Cześć", NdefDecode.text(payload))
    }

    @Test fun uriRecordWithPrefix() {
        val payload = byteArrayOf(0x04) + "github.com/0h-laugh".toByteArray()
        assertEquals("https://github.com/0h-laugh", NdefDecode.uri(payload))
    }

    @Test fun brokenTextRecordReturnsNull() {
        assertEquals(null, NdefDecode.text(byteArrayOf(0x3F)))
    }
}
