package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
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
