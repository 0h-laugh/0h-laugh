package dev.ohlaugh.watchdogs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeProtocolsTest {
    @Test fun ssdpSearchAndParse() {
        val s = Ssdp.search("roku:ecp")
        assertTrue(s.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(s.contains("ST: roku:ecp\r\n"))
        assertTrue(s.endsWith("\r\n\r\n"))
        val h = Ssdp.parse("HTTP/1.1 200 OK\r\nCache-Control: max-age=3600\r\nLOCATION: http://192.168.1.5:8060/\r\nST: roku:ecp\r\n\r\n")
        assertEquals("http://192.168.1.5:8060/", h["location"])
        assertEquals("roku:ecp", h["st"])
    }

    @Test fun upnpDescriptionAndSoap() {
        val xml = """<root><device><friendlyName>Salon &amp; TV</friendlyName><manufacturer>Sony</manufacturer>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
            <controlURL>/upnp/control/rc</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>http://10.0.0.2:52323/av</controlURL></service></serviceList></device></root>"""
        assertEquals("Salon & TV", Upnp.tag(xml, "friendlyName"))
        val svc = Upnp.services(xml)
        assertEquals(2, svc.size)
        assertEquals("http://10.0.0.2:1400/upnp/control/rc", Upnp.resolve("http://10.0.0.2:1400/xml/desc.xml", svc[0].controlUrl))
        assertEquals("http://10.0.0.2:52323/av", Upnp.resolve("http://10.0.0.2:1400/x", svc[1].controlUrl))
        assertEquals("42", Upnp.tag("<s:Body><u:GetVolumeResponse><CurrentVolume>42</CurrentVolume></u:GetVolumeResponse>", "CurrentVolume"))
        val soap = Upnp.soap("urn:x:RenderingControl:1", "SetVolume", listOf("InstanceID" to "0", "DesiredVolume" to "30"))
        assertTrue(soap.contains("<u:SetVolume xmlns:u=\"urn:x:RenderingControl:1\"><InstanceID>0</InstanceID><DesiredVolume>30</DesiredVolume></u:SetVolume>"))
    }

    @Test fun kasaXorRoundTrip() {
        val enc = Kasa.encrypt(Kasa.SYSINFO)
        assertEquals(0xD0, enc[0].toInt() and 0xFF) // '{' (0x7B) xor 171 (0xAB) = 0xD0
        assertEquals(Kasa.SYSINFO, Kasa.decrypt(enc))
    }

    @Test fun wizAndGoveeJson() {
        assertEquals("""{"method":"setPilot","params":{"state":true,"r":255,"g":0,"b":128,"dimming":50}}""", Wiz.setColor(rgbOf(255, 0, 128), 50))
        assertEquals("""{"msg":{"cmd":"turn","data":{"value":1}}}""", Govee.power(true))
        assertEquals("""{"id":1,"method":"set_power","params":["on","smooth",300]}""" + "\r\n", Yeelight.power(true))
    }

    @Test fun colorMath() {
        val (h, s, v) = ColorMath.hsv(rgbOf(0, 0, 255))
        assertEquals(240f, h, 0.01f); assertEquals(1f, s, 0.001f); assertEquals(1f, v, 0.001f)
        val (x, y) = ColorMath.xy(rgbOf(255, 0, 0))
        assertEquals(0.64, x, 0.01); assertEquals(0.33, y, 0.01)
    }

    @Test fun lifxPackets() {
        val p = Lifx.packet(Lifx.GET_SERVICE)
        assertEquals(36, p.size)
        assertEquals("24 00 00 34", p.copyOfRange(0, 4).toHex()) // size=36, protocol 1024 + addressable + tagged
        assertEquals(2, Lifx.header(p)!!.type)
        val target = byteArrayOf(1, 2, 3, 4, 5, 6, 0, 0)
        val q = Lifx.packet(Lifx.LIGHT_SET_POWER, target, Lifx.setPower(true))
        assertEquals("24 00 00 34".length, 11)
        assertEquals("2A 00 00 14", q.copyOfRange(0, 4).toHex()) // 42 B, nie-tagged
        assertEquals("01 02 03 04 05 06 00 00", q.copyOfRange(8, 16).toHex())
        // LightState: 36 B nagłówka + 52 B danych z etykietą "Salon"
        val payload = ByteArray(52); payload[10] = 0xFF.toByte(); payload[11] = 0xFF.toByte()
        "Salon".toByteArray().copyInto(payload, 12)
        val st = Lifx.lightState(Lifx.packet(Lifx.LIGHT_STATE, target, payload))!!
        assertEquals("Salon", st.label); assertTrue(st.on)
    }
}
