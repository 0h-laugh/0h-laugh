package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CastProtoTest {
    @Test fun roundTrip() {
        val m = CastProto.Message("sender-0", "receiver-0", CastProto.NS_RECEIVER, """{"type":"GET_STATUS","requestId":1}""")
        assertEquals(m, CastProto.decode(CastProto.encode(m)))
    }

    @Test fun knownBytes() {
        val m = CastProto.Message("a", "b", "c", "d")
        // 08 00 | 12 01 'a' | 1A 01 'b' | 22 01 'c' | 28 00 | 32 01 'd'
        assertEquals("08 00 12 01 61 1A 01 62 22 01 63 28 00 32 01 64", CastProto.encode(m).toHex())
    }

    @Test fun frameHasLengthPrefix() {
        val f = CastProto.frame(CastProto.Message("a", "b", "c", "d"))
        assertEquals("00 00 00 10", f.copyOfRange(0, 4).toHex())
        assertEquals(20, f.size)
    }

    @Test fun longPayloadUsesMultiByteVarint() {
        val payload = "x".repeat(300)
        val m = CastProto.Message("s", "d", "n", payload)
        assertEquals(payload, CastProto.decode(CastProto.encode(m)).payload)
    }

    @Test fun wakeOnLan() {
        val p = WakeOnLan.magicPacket(WakeOnLan.parseMac("aa:bb:cc:dd:ee:ff"))
        assertEquals(102, p.size)
        assertEquals("FF FF FF FF FF FF AA BB CC DD EE FF", p.copyOfRange(0, 12).toHex())
        assertEquals("AA BB CC DD EE FF", p.copyOfRange(96, 102).toHex())
    }
}
