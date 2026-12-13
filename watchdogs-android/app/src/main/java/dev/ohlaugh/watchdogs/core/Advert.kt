package dev.ohlaugh.watchdogs.core

/**
 * Jeden pakiet rozgłoszeniowy BLE w postaci niezależnej od Androida –
 * dzięki temu klasyfikację i wykrywanie trackerów testujemy na zwykłej JVM.
 */
data class Advert(
    val name: String?,
    /** ID firmy -> dane producenta */
    val manufacturer: Map<Int, ByteArray> = emptyMap(),
    /** 16-bitowe UUID usług */
    val services: List<Int> = emptyList(),
    /** 16-bitowe UUID usługi -> dane usługi */
    val serviceData: Map<Int, ByteArray> = emptyMap(),
)

enum class Category(val label: String, val glyph: String) {
    TRACKER("Lokalizator", "⌖"),
    PHONE("Telefon / tablet", "▣"),
    AUDIO("Słuchawki / głośnik", "♫"),
    WEARABLE("Zegarek / opaska", "◷"),
    COMPUTER("Komputer / peryferia", "⌨"),
    TV_MEDIA("TV / multimedia", "▭"),
    SMART_HOME("Smart home / IoT", "⌂"),
    CAR("Samochód", "⛟"),
    BEACON("Beacon", "◎"),
    UNKNOWN("Nieznane", "?"),
}

enum class TrackerKind(val label: String) {
    APPLE_FIND_MY("Apple Find My (AirTag lub urządzenie Apple)"),
    SAMSUNG_SMARTTAG("Samsung Galaxy SmartTag"),
    TILE("Tile"),
    GOOGLE_FIND_MY("Google Find My Device (tag)"),
}

/** Wynik analizy: co to za urządzenie i czy jest lokalizatorem. */
data class Profile(
    val category: Category,
    val label: String,
    val tracker: TrackerKind? = null,
    /** Apple Find My: true = urządzenie ODDZIELONE od właściciela (tryb, w którym AirTag może śledzić). */
    val separatedFromOwner: Boolean = false,
)

object DeviceClassifier {

    private const val UUID_SMARTTAG = 0xFD5A
    private val UUID_TILE = setOf(0xFEED, 0xFEEC)
    private const val UUID_EDDYSTONE = 0xFEAA
    private const val UUID_FAST_PAIR = 0xFE2C
    private const val UUID_HEART_RATE = 0x180D
    private const val UUID_HID = 0x1812

    private val NAME_RULES: List<Pair<Regex, Category>> = listOf(
        Regex("airpods|buds|headphone|earbud|jbl|bose|sony wh|sony wf|wh-|wf-|soundcore|marshall|beats|sonos|speaker|głośnik", RegexOption.IGNORE_CASE) to Category.AUDIO,
        Regex("watch|band|fit|amazfit|garmin|mi smart|forerunner|fenix|polar|whoop|oura", RegexOption.IGNORE_CASE) to Category.WEARABLE,
        Regex("\\[tv]|tv|bravia|chromecast|fire ?tv|roku|soundbar|projector", RegexOption.IGNORE_CASE) to Category.TV_MEDIA,
        Regex("keyboard|mouse|mx |logi|pen|laptop|desktop|macbook|thinkpad|surface|-pc$", RegexOption.IGNORE_CASE) to Category.COMPUTER,
        Regex("iphone|ipad|galaxy|pixel|redmi|xiaomi|oneplus|motorola|phone", RegexOption.IGNORE_CASE) to Category.PHONE,
        Regex("tesla|bmw|audi|vw |toyota|ford|car|obd", RegexOption.IGNORE_CASE) to Category.CAR,
        Regex("tag|tile|chipolo|smarttag", RegexOption.IGNORE_CASE) to Category.TRACKER,
        Regex("esp32|esp-|bulb|lamp|light|plug|switch|sensor|thermo|hue|tuya|yeelight|govee|lock|door", RegexOption.IGNORE_CASE) to Category.SMART_HOME,
    )

    fun detectTracker(a: Advert): Pair<TrackerKind, Boolean>? {
        a.manufacturer[BleDecode.APPLE]?.let { d ->
            // Find My: typ 0x12. Długość 0x19 (25 B) = tryb "oddzielony od właściciela" (pełny klucz publiczny),
            // krótki pakiet = właściciel jest w pobliżu.
            if (d.isNotEmpty() && d[0].u() == 0x12) return TrackerKind.APPLE_FIND_MY to (d.size >= 2 && d[1].u() == 0x19)
        }
        if (UUID_SMARTTAG in a.services || a.serviceData.containsKey(UUID_SMARTTAG)) return TrackerKind.SAMSUNG_SMARTTAG to false
        if (a.services.any { it in UUID_TILE } || a.serviceData.keys.any { it in UUID_TILE }) return TrackerKind.TILE to false
        a.serviceData[UUID_EDDYSTONE]?.let { d ->
            // Sieć Google Find My Device nadaje ramki Eddystone typu 0x40 / 0x41.
            if (d.isNotEmpty() && (d[0].u() == 0x40 || d[0].u() == 0x41)) return TrackerKind.GOOGLE_FIND_MY to false
        }
        return null
    }

    fun classify(a: Advert): Profile {
        detectTracker(a)?.let { (kind, separated) ->
            return Profile(Category.TRACKER, kind.label, kind, separated)
        }

        a.manufacturer[BleDecode.APPLE]?.let { d ->
            BleDecode.iBeacon(d)?.let { return Profile(Category.BEACON, "iBeacon ${it.major}/${it.minor}") }
            val type = if (d.isNotEmpty()) d[0].u() else -1
            return when (type) {
                0x07 -> Profile(Category.AUDIO, "AirPods / Beats")
                0x09 -> Profile(Category.TV_MEDIA, "Apple TV / AirPlay")
                0x10, 0x0C, 0x0F, 0x05 -> Profile(Category.PHONE, "iPhone / iPad / Mac")
                else -> Profile(Category.PHONE, "Urządzenie Apple")
            }
        }

        val name = a.name.orEmpty()
        if (name.isNotBlank()) {
            NAME_RULES.firstOrNull { it.first.containsMatchIn(name) }?.let { return Profile(it.second, name) }
        }

        if (UUID_HEART_RATE in a.services) return Profile(Category.WEARABLE, "Czujnik tętna")
        if (UUID_HID in a.services) return Profile(Category.COMPUTER, "Klawiatura / mysz / pilot")
        if (UUID_FAST_PAIR in a.services || a.serviceData.containsKey(UUID_FAST_PAIR))
            return Profile(Category.AUDIO, "Akcesorium Google Fast Pair")
        if (a.serviceData.containsKey(UUID_EDDYSTONE) || UUID_EDDYSTONE in a.services)
            return Profile(Category.BEACON, "Eddystone beacon")

        val companies = a.manufacturer.keys
        return when {
            BleDecode.MICROSOFT in companies -> Profile(Category.COMPUTER, "Komputer z Windows")
            BleDecode.SAMSUNG in companies -> Profile(Category.PHONE, "Urządzenie Samsung")
            BleDecode.GOOGLE in companies -> Profile(Category.PHONE, "Urządzenie Google")
            0x0087 in companies || 0x0157 in companies || 0x038F in companies -> Profile(Category.WEARABLE, BleDecode.companyName(companies.first()))
            0x02E5 in companies || 0x0059 in companies -> Profile(Category.SMART_HOME, "DIY / IoT (${BleDecode.companyName(companies.first())})")
            companies.isNotEmpty() -> Profile(Category.UNKNOWN, BleDecode.companyName(companies.first()))
            name.isNotBlank() -> Profile(Category.UNKNOWN, name)
            else -> Profile(Category.UNKNOWN, "Anonimowe urządzenie")
        }
    }

    /** Krótki "wniosek" w stylu profilera – co ten sygnał mówi o otoczeniu. */
    fun insight(p: Profile): String = when (p.category) {
        Category.TRACKER -> if (p.separatedFromOwner)
            "Lokalizator oddalony od właściciela. Jeśli jedzie z tobą dłużej – sprawdź torbę, kurtkę, auto."
        else "Lokalizator. Jego właściciel jest prawdopodobnie w pobliżu."
        Category.PHONE -> "Ktoś w pobliżu ma przy sobie ten telefon/tablet."
        Category.AUDIO -> "Ktoś w pobliżu nosi słuchawki albo gra głośnik."
        Category.WEARABLE -> "Urządzenie noszone na ciele – zwykle jedzie razem z właścicielem."
        Category.COMPUTER -> "Komputer albo peryferia. Raczej stoi w miejscu."
        Category.TV_MEDIA -> "Sprzęt RTV – wskazuje mieszkanie lub lokal obok."
        Category.SMART_HOME -> "Urządzenie IoT. Często słabo zabezpieczone."
        Category.CAR -> "Samochód lub moduł samochodowy."
        Category.BEACON -> "Beacon – znacznik pozycji używany przez sklepy, muzea, aplikacje."
        Category.UNKNOWN -> "Brak podpisu producenta. Może być wszystkim."
    }
}

/**
 * Ocena, czy lokalizator może Cię śledzić. Zasada: tracker, który widzimy nieprzerwanie
 * przez dłuższy czas (zwłaszcza gdy się przemieszczasz), jest podejrzany.
 */
object TrackerRisk {
    enum class Level(val label: String) { LOW("niskie"), MEDIUM("średnie"), HIGH("WYSOKIE") }

    fun assess(firstSeenMs: Long, lastSeenMs: Long, nowMs: Long, separated: Boolean, kind: TrackerKind): Level {
        val presentMin = (lastSeenMs - firstSeenMs) / 60_000.0
        val stillHere = nowMs - lastSeenMs < 90_000
        if (!stillHere) return Level.LOW
        // AirTag przy właścicielu zmienia adres co ~15 min, więc długo widziany "przy właścicielu" = ktoś obok Ciebie.
        val strongSignal = kind != TrackerKind.APPLE_FIND_MY || separated
        return when {
            presentMin >= 10 && strongSignal -> Level.HIGH
            presentMin >= 3 -> Level.MEDIUM
            else -> Level.LOW
        }
    }
}
