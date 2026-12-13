package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TlvTest {
    // Typowa odpowiedź karty na SELECT PPSE (skrócona): 6F > A5 > BF0C > 61 > 4F (AID) + 50 (etykieta)
    private val ppse = ("6F 23 84 0E 32 50 41 59 2E 53 59 53 2E 44 44 46 30 31 A5 11 BF 0C 0E" +
        " 61 0C 4F 07 A0 00 00 00 03 10 10 50 01 56").hexToBytes()

    @Test fun parsesNestedTemplates() {
        val tree = Tlv.parse(ppse)
        assertEquals(1, tree.size)
        assertEquals(0x6F, tree[0].tag)
        assertEquals("2PAY.SYS.DDF01", String(Tlv.find(tree, 0x84).single().value))
    }

    @Test fun findsMultiByteTagsAndDeepChildren() {
        val tree = Tlv.parse(ppse)
        assertEquals(1, Tlv.find(tree, 0xBF0C).size)
        assertEquals("A0 00 00 00 03 10 10", Tlv.find(tree, 0x4F).single().value.toHex())
        assertEquals("V", String(Tlv.find(tree, 0x50).single().value))
    }

    @Test fun longLengthForm() {
        val value = ByteArray(200) { 1 }
        val data = byteArrayOf(0x53, 0x81.toByte(), 200.toByte()) + value
        assertEquals(200, Tlv.parse(data).single().value.size)
    }

    @Test fun truncatedInputDoesNotCrash() {
        assertEquals(0, Tlv.parse("6F 10 84".hexToBytes()).size)
    }
}
