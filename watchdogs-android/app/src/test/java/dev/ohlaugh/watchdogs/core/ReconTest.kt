package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun airTagSeparated() {
        val a = Advert(null, manufacturer = mapOf(0x004C to bytes(0x12, 0x19, 0x10) + ByteArray(24)))
        val p = DeviceClassifier.classify(a)
        assertEquals(Category.TRACKER, p.category)
        assertEquals(TrackerKind.APPLE_FIND_MY, p.tracker)
        assertTrue(p.separatedFromOwner)
    }

    @Test fun findMyNearOwner() {
        val p = DeviceClassifier.classify(Advert(null, manufacturer = mapOf(0x004C to bytes(0x12, 0x02, 0x00, 0x01))))
        assertEquals(TrackerKind.APPLE_FIND_MY, p.tracker)
        assertFalse(p.separatedFromOwner)
    }

    @Test fun smartTagAndTile() {
        assertEquals(TrackerKind.SAMSUNG_SMARTTAG, DeviceClassifier.classify(Advert(null, services = listOf(0xFD5A))).tracker)
        assertEquals(TrackerKind.TILE, DeviceClassifier.classify(Advert(null, serviceData = mapOf(0xFEED to bytes(1)))).tracker)
    }

    @Test fun googleFindMyVsPlainEddystone() {
        assertEquals(TrackerKind.GOOGLE_FIND_MY,
            DeviceClassifier.classify(Advert(null, serviceData = mapOf(0xFEAA to bytes(0x41, 0x00)))).tracker)
        val eddy = DeviceClassifier.classify(Advert(null, serviceData = mapOf(0xFEAA to bytes(0x10, 0x00))))
        assertNull(eddy.tracker)
        assertEquals(Category.BEACON, eddy.category)
    }

    @Test fun categoriesFromNamesAndVendors() {
        assertEquals(Category.AUDIO, DeviceClassifier.classify(Advert("Galaxy Buds2 Pro")).category)
        assertEquals(Category.WEARABLE, DeviceClassifier.classify(Advert("Amazfit Bip")).category)
        assertEquals(Category.AUDIO, DeviceClassifier.classify(Advert(null, manufacturer = mapOf(0x004C to bytes(0x07, 0x19)))).category)
        assertEquals(Category.COMPUTER, DeviceClassifier.classify(Advert(null, manufacturer = mapOf(0x0006 to bytes(1, 9)))).category)
    }

    @Test fun iBeacon() {
        val d = bytes(0x02, 0x15) + ByteArray(16) { it.toByte() } + bytes(0x00, 0x01, 0x00, 0x02, 0xC5)
        val b = BleDecode.iBeacon(d)!!
        assertEquals("00010203-0405-0607-0809-0a0b0c0d0e0f", b.uuid)
        assertEquals(1, b.major); assertEquals(2, b.minor); assertEquals(-59, b.txAt1m)
    }

    @Test fun trackerRisk() {
        val min = 60_000L
        val now = 100 * min
        assertEquals(TrackerRisk.Level.HIGH, TrackerRisk.assess(now - 15 * min, now, now, true, TrackerKind.APPLE_FIND_MY))
        assertEquals(TrackerRisk.Level.MEDIUM, TrackerRisk.assess(now - 15 * min, now, now, false, TrackerKind.APPLE_FIND_MY))
        assertEquals(TrackerRisk.Level.LOW, TrackerRisk.assess(now - 15 * min, now - 5 * min, now, true, TrackerKind.TILE))
    }

    @Test fun shortUuid() {
        assertEquals(0xFD5A, BleDecode.shortUuid("0000fd5a-0000-1000-8000-00805f9b34fb"))
        assertNull(BleDecode.shortUuid("6e400001-b5a3-f393-e0a9-e50e24dcca9e"))
    }
}
