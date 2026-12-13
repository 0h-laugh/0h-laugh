package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetTest {
    @Test fun ipRoundTrip() {
        assertEquals("192.168.1.42", Ipv4.fromInt(Ipv4.toInt("192.168.1.42")))
        assertEquals("10.0.0.1", Ipv4.fromBytes(byteArrayOf(10, 0, 0, 1)))
    }

    @Test fun subnetHosts() {
        val h = Ipv4.hosts("192.168.1.42", 24)
        assertEquals(254, h.size)
        assertEquals("192.168.1.1", h.first())
        assertEquals("192.168.1.254", h.last())
        // /16 zawężamy do /24
        assertEquals(254, Ipv4.hosts("10.5.7.9", 16).size)
        assertEquals("10.5.7.1", Ipv4.hosts("10.5.7.9", 16).first())
    }

    @Test fun guessDevice() {
        assertEquals("Router / brama sieci", Ports.guessDevice(setOf(80, 53), true, null, null))
        assertEquals("iPhone / iPad", Ports.guessDevice(setOf(62078), false, null, null))
        assertEquals("Kamera IP / rejestrator", Ports.guessDevice(setOf(80, 554), false, null, null))
        assertTrue(Ports.guessDevice(setOf(5555), false, null, null).contains("ADB"))
    }

    @Test fun httpBanner() {
        val resp = "HTTP/1.1 200 OK\r\nServer: lighttpd/1.4\r\nContent-Type: text/html\r\n\r\n<html><head><TITLE>\n TP-Link  Router </TITLE>"
        assertEquals("lighttpd/1.4", HttpBanner.header(resp, "server"))
        assertEquals("TP-Link Router", HttpBanner.title(resp))
    }
}

class ChannelTest {
    @Test fun bestChannelAvoidsCrowd() {
        val nets = listOf(1 to -40, 1 to -50, 2 to -60, 6 to -45, 7 to -55)
        org.junit.Assert.assertEquals(11, WifiDecode.bestChannel24(nets))
        org.junit.Assert.assertEquals(1, WifiDecode.bestChannel24(emptyList()))
    }
}
