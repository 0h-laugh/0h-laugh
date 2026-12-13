package dev.ohlaugh.watchdogs.core

/**
 * Porty TCP: "drzwi", na których urządzenie w sieci słucha połączeń.
 * Po zestawie otwartych portów można zgadnąć, czym jest urządzenie, i ocenić ryzyko.
 */
object Ports {
    enum class Risk { INFO, WARN, DANGER }

    data class Port(val port: Int, val service: String, val risk: Risk = Risk.INFO, val note: String? = null)

    val COMMON: List<Port> = listOf(
        Port(21, "FTP", Risk.WARN, "Przesyła hasła otwartym tekstem."),
        Port(22, "SSH"),
        Port(23, "Telnet", Risk.DANGER, "Nieszyfrowany zdalny dostęp – ulubiony cel botnetów (Mirai)."),
        Port(53, "DNS"),
        Port(80, "HTTP (panel www)", Risk.WARN, "Panel bez szyfrowania – hasło leci otwartym tekstem."),
        Port(139, "NetBIOS"),
        Port(443, "HTTPS"),
        Port(445, "SMB (udział plików)", Risk.WARN, "Udostępnione pliki. Sprawdź, czy wymagają hasła."),
        Port(515, "Drukarka (LPD)"),
        Port(548, "AFP (Apple)"),
        Port(554, "RTSP (strumień kamery)", Risk.WARN, "Podgląd z kamery. Sprawdź, czy wymaga hasła i czy nie ma domyślnego."),
        Port(631, "IPP (drukarka)"),
        Port(1883, "MQTT", Risk.WARN, "Smart home bez szyfrowania – często bez hasła."),
        Port(1900, "UPnP"),
        Port(3000, "Serwer deweloperski"),
        Port(3389, "Pulpit zdalny (RDP)", Risk.WARN, "Zdalny pulpit Windows."),
        Port(5000, "UPnP / AirPlay / Synology"),
        Port(5555, "ADB (debugowanie Androida)", Risk.DANGER, "Otwarte ADB = pełna kontrola nad urządzeniem (TV box, telefon) bez hasła!"),
        Port(7000, "AirPlay"),
        Port(8008, "Chromecast"),
        Port(8009, "Chromecast (sterowanie)"),
        Port(8080, "HTTP (alternatywny)", Risk.WARN, "Panel www bez szyfrowania."),
        Port(8123, "Home Assistant"),
        Port(8443, "HTTPS (alternatywny)"),
        Port(8883, "MQTT (TLS)"),
        Port(9100, "Drukarka (RAW)"),
        Port(32400, "Plex"),
        Port(49152, "UPnP (usługa)"),
        Port(62078, "iPhone (synchronizacja)"),
    )

    private val BY_PORT = COMMON.associateBy { it.port }

    fun info(port: Int): Port = BY_PORT[port] ?: Port(port, "port $port")

    /** Zgadywanie typu urządzenia po otwartych portach i nazwie hosta. */
    fun guessDevice(open: Set<Int>, isGateway: Boolean, hostname: String?, httpHint: String?): String {
        val h = (hostname.orEmpty() + " " + httpHint.orEmpty()).lowercase()
        return when {
            isGateway -> "Router / brama sieci"
            62078 in open -> "iPhone / iPad"
            8008 in open || 8009 in open -> "Chromecast / Google TV / głośnik Google"
            5555 in open -> "Android (TV box / telefon) z otwartym ADB"
            554 in open -> "Kamera IP / rejestrator"
            9100 in open || 631 in open || 515 in open -> "Drukarka"
            8123 in open -> "Home Assistant"
            32400 in open -> "Serwer Plex"
            1883 in open || 8883 in open -> "Broker MQTT (smart home)"
            "synology" in h || "nas" in h || (445 in open && 5000 in open) -> "NAS (dysk sieciowy)"
            "ubuntu" in h || "debian" in h || "apache" in h || "nginx" in h -> "Serwer Linux z WWW"
            7000 in open && 548 in open -> "Mac"
            7000 in open -> "Urządzenie AirPlay (Apple TV / Mac / głośnik)"
            3389 in open || 139 in open || 445 in open -> "Komputer z Windows"
            22 in open && 80 !in open -> "Linux / serwer / Raspberry Pi"
            "android" in h || "galaxy" in h || "pixel" in h -> "Telefon z Androidem"
            "iphone" in h || "ipad" in h -> "iPhone / iPad"
            "tv" in h || "bravia" in h || "lg" in h -> "Telewizor"
            80 in open || 443 in open -> "Urządzenie z panelem www (IoT?)"
            else -> "Urządzenie (brak otwartych portów z listy)"
        }
    }

    /** Ładne nazwy typów usług mDNS (Bonjour / Zeroconf). */
    fun mdnsLabel(type: String): String = when {
        type.startsWith("_googlecast") -> "Chromecast / Google Cast"
        type.startsWith("_airplay") -> "AirPlay"
        type.startsWith("_raop") -> "AirPlay audio"
        type.startsWith("_ipp") || type.startsWith("_printer") || type.startsWith("_pdl") -> "Drukarka"
        type.startsWith("_hap") -> "HomeKit"
        type.startsWith("_spotify") -> "Spotify Connect"
        type.startsWith("_smb") -> "Udział plików (SMB)"
        type.startsWith("_ssh") -> "SSH"
        type.startsWith("_http") -> "Serwer www"
        type.startsWith("_home-assistant") -> "Home Assistant"
        type.startsWith("_companion-link") -> "Urządzenie Apple"
        type.startsWith("_androidtvremote") -> "Android TV"
        type.startsWith("_sonos") -> "Sonos"
        else -> type
    }

    val MDNS_TYPES = listOf(
        "_googlecast._tcp", "_airplay._tcp", "_raop._tcp", "_ipp._tcp", "_printer._tcp", "_hap._tcp",
        "_spotify-connect._tcp", "_smb._tcp", "_ssh._tcp", "_http._tcp", "_home-assistant._tcp",
        "_companion-link._tcp", "_androidtvremote2._tcp", "_sonos._tcp",
    )
}

/** Wyciąganie informacji z surowej odpowiedzi HTTP ("banner grabbing"). */
object HttpBanner {
    fun header(response: String, name: String): String? =
        response.lineSequence()
            .takeWhile { it.isNotBlank() }
            .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()

    fun title(response: String): String? =
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(response)?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
}
