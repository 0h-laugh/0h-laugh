package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiAndBleTest {
    @Test fun channels() {
        assertEquals(1, WifiDecode.channel(2412))
        assertEquals(13, WifiDecode.channel(2472))
        assertEquals(14, WifiDecode.channel(2484))
        assertEquals(36, WifiDecode.channel(5180))
        assertEquals(1, WifiDecode.channel(5955))
    }

    @Test fun security() {
        assertEquals("WPA2", WifiDecode.security("[WPA2-PSK-CCMP][ESS]"))
        assertEquals("WPA2/WPA3", WifiDecode.security("[WPA2-PSK+SAE-CCMP][RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals("Otwarta", WifiDecode.security("[ESS]"))
    }

    @Test fun appleFindMy() {
        assertEquals("Apple – Find My (np. AirTag lub zgubione urządzenie)",
            BleDecode.describe(0x004C, byteArrayOf(0x12, 0x19)))
    }

    @Test fun distanceGrowsAsSignalDrops() {
        assertEquals(1.0, BleDecode.distanceMeters(-59), 0.001)
        assertTrue(BleDecode.distanceMeters(-80) > BleDecode.distanceMeters(-60))
    }
}

class MacVendorTest {
    @Test fun addressTypeByTopBits() {
        assertEquals(MacVendor.AddressType.RANDOM_STATIC, MacVendor.addressType("C3:22:FB:11:22:33")) // 0xC3 = 11000011
        assertEquals(MacVendor.AddressType.RESOLVABLE, MacVendor.addressType("5A:11:22:33:44:55"))     // 0x5A = 01011010
        assertEquals(MacVendor.AddressType.NON_RESOLVABLE, MacVendor.addressType("12:34:56:78:9A:BC")) // 0x12 = 00010010
        assertEquals(MacVendor.AddressType.PUBLIC, MacVendor.addressType("B8:27:EB:00:11:22"))         // 0xB8 = 10111000
        assertEquals(MacVendor.AddressType.UNKNOWN, MacVendor.addressType(""))
    }

    @Test fun ouiVendorLookup() {
        assertEquals("Raspberry Pi", MacVendor.vendor("B8:27:EB:0A:0B:0C"))
        assertEquals("Sonos", MacVendor.vendor("00:0e:58:aa:bb:cc"))
        assertEquals("Espressif (ESP32)", MacVendor.vendor("24-0A-C4-11-22-33"))
        assertNull(MacVendor.vendor("FE:FE:FE:00:00:00"))
    }

    @Test fun describeCombinesTypeAndVendor() {
        assertEquals("publiczny (stały MAC) → Raspberry Pi", MacVendor.describe("B8:27:EB:0A:0B:0C"))
        assertEquals("prywatny, rotujący", MacVendor.describe("5A:11:22:33:44:55"))
    }
}
