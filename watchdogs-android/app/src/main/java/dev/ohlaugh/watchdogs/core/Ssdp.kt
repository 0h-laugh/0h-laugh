package dev.ohlaugh.watchdogs.core

/**
 * SSDP (Simple Service Discovery Protocol) – część UPnP.
 * Telefon wysyła na adres multicast 239.255.255.250:1900 pytanie "M-SEARCH: kto jest typu X?",
 * a urządzenia odpowiadają nagłówkami w stylu HTTP, w tym LOCATION – adresem opisu urządzenia (XML).
 */
object Ssdp {
    const val GROUP = "239.255.255.250"

    fun search(st: String, mx: Int = 2, port: Int = 1900): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $GROUP:$port\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: $mx\r\n" +
            "ST: $st\r\n\r\n"

    /** Nagłówki odpowiedzi -> mapa (klucze małymi literami). */
    fun parse(response: String): Map<String, String> =
        response.lineSequence()
            .drop(1)
            .mapNotNull { line ->
                val i = line.indexOf(':')
                if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
            }
            .toMap()
}

/** UPnP: opis urządzenia w XML i sterowanie przez SOAP (XML przez HTTP POST). */
object Upnp {
    data class Service(val type: String, val controlUrl: String)

    fun tag(xml: String, name: String): String? =
        Regex("<(?:\\w+:)?$name[^>]*>(.*?)</(?:\\w+:)?$name>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()?.let(::unescape)

    fun services(xml: String): List<Service> =
        Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val body = m.groupValues[1]
            val type = tag(body, "serviceType") ?: return@mapNotNull null
            val control = tag(body, "controlURL") ?: return@mapNotNull null
            Service(type, control)
        }.toList()

    /** Łączy adres opisu z (często względnym) adresem sterowania. */
    fun resolve(base: String, path: String): String {
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        val root = Regex("^(https?://[^/]+)").find(base)?.groupValues?.get(1) ?: base
        return root + if (path.startsWith("/")) path else "/$path"
    }

    fun soap(serviceType: String, action: String, args: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
        append("<s:Body><u:").append(action).append(" xmlns:u=\"").append(serviceType).append("\">")
        args.forEach { (k, v) -> append("<").append(k).append(">").append(escape(v)).append("</").append(k).append(">") }
        append("</u:").append(action).append("></s:Body></s:Envelope>")
    }

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
