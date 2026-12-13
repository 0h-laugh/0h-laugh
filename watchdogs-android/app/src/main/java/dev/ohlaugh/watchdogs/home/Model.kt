package dev.ohlaugh.watchdogs.home

import android.content.Context

/** Co to za sprzęt – decyduje o ikonie, filtrze i scenach. */
enum class Kind(val label: String) { LIGHT("Światło"), PLUG("Gniazdko"), TV("TV"), SPEAKER("Audio"), MEDIA("Media"), OTHER("Inne") }

/** Możliwości urządzenia. Ekran rysuje tylko te kontrolki, które urządzenie deklaruje. */
enum class Cap { POWER, BRIGHTNESS, COLOR, VOLUME, MUTE, MEDIA, REMOTE, PLAY_URL, PAIRING }

enum class MediaCmd { PLAY, PAUSE, STOP }

/** Przyciski pilota – każdy driver tłumaczy je na swoje kody (KEY_VOLUP, VolumeUp, …). */
enum class Key(val label: String) {
    UP("▲"), DOWN("▼"), LEFT("◀"), RIGHT("▶"), OK("OK"), BACK("wstecz"), HOME("home"),
    VOL_UP("vol+"), VOL_DOWN("vol−"), MUTE("mute"), CH_UP("ch+"), CH_DOWN("ch−"), POWER("power"),
    PLAY("▶︎‖"), SOURCE("źródło"),
}

/** Stan odczytany z urządzenia. null = urządzenie tego nie mówi. */
data class DeviceState(
    val on: Boolean? = null,
    val brightness: Int? = null,     // 0..100
    val color: Int? = null,          // 0xRRGGBB
    val volume: Int? = null,         // 0..100
    val muted: Boolean? = null,
    val info: String? = null,
) {
    /** Łączy dwa stany: wygrywa pierwsza znana wartość. */
    fun or(o: DeviceState) = DeviceState(on ?: o.on, brightness ?: o.brightness, color ?: o.color,
        volume ?: o.volume, muted ?: o.muted, listOfNotNull(info, o.info).joinToString(" · ").ifBlank { null })
}

class Unsupported(what: String) : Exception("To urządzenie nie obsługuje: $what")

/**
 * Wspólny interfejs każdego sprzętu – niezależnie od producenta.
 * To klasyczny wzorzec "adapter": ekran mówi setPower(true), a WiZ zamienia to na JSON po UDP,
 * Hue na HTTP PUT, Samsung na WebSocket. Nowa marka = nowa podklasa, reszta aplikacji się nie zmienia.
 * Wszystkie metody są blokujące (sieć) – wołaj je z Dispatchers.IO.
 */
abstract class SmartDevice(
    val id: String,
    val name: String,
    val brand: String,
    val model: String,
    val host: String,
    val kind: Kind,
    val caps: Set<Cap>,
    val protocol: String,
    val lesson: String,
    val webUrl: String? = null,
) {
    /** Kolejność przy łączeniu kilku sterowników tego samego sprzętu (mniej = ważniejszy). */
    open val priority: Int = 50
    /** Urządzenia z tym samym kluczem to jeden fizyczny sprzęt (np. TV widziany przez Samsunga i przez DLNA). */
    open val mergeKey: String get() = host
    open val keys: Set<Key> = emptySet()
    open val pairingHint: String = ""

    open fun refresh(): DeviceState = DeviceState()
    open fun setPower(on: Boolean): Unit = throw Unsupported("włącz/wyłącz")
    open fun setBrightness(pct: Int): Unit = throw Unsupported("jasność")
    open fun setColor(rgb: Int, brightness: Int): Unit = throw Unsupported("kolor")
    open fun setVolume(pct: Int): Unit = throw Unsupported("głośność")
    open fun setMuted(muted: Boolean): Unit = throw Unsupported("wyciszenie")
    open fun media(cmd: MediaCmd): Unit = throw Unsupported("sterowanie odtwarzaniem")
    open fun key(k: Key): Unit = throw Unsupported("pilot")
    open fun playUrl(url: String, mime: String, title: String): Unit = throw Unsupported("odtwarzanie linku")
    /** Zwraca komunikat dla użytkownika. */
    open fun pair(): String = throw Unsupported("parowanie")
    open fun close() = Unit
}

/**
 * Jeden fizyczny sprzęt widziany przez kilka protokołów naraz.
 * Każda komenda idzie do pierwszego sterownika, który ją umie.
 */
class MergedDevice(val parts: List<SmartDevice>) : SmartDevice(
    id = parts.first().id,
    name = parts.first().name,
    brand = parts.first().brand,
    model = parts.first().model,
    host = parts.first().host,
    kind = parts.first().kind,
    caps = parts.flatMap { it.caps }.toSet(),
    protocol = parts.joinToString(" + ") { it.protocol },
    lesson = parts.joinToString("\n\n") { it.lesson },
    webUrl = parts.firstNotNullOfOrNull { it.webUrl },
) {
    override val priority get() = parts.first().priority
    override val mergeKey get() = parts.first().mergeKey
    override val keys get() = parts.flatMap { it.keys }.toSet()
    override val pairingHint get() = parts.firstOrNull { Cap.PAIRING in it.caps }?.pairingHint ?: ""

    private fun via(cap: Cap): SmartDevice = parts.firstOrNull { cap in it.caps } ?: throw Unsupported(cap.name)

    override fun refresh() = parts.fold(DeviceState()) { acc, p -> acc.or(runCatching { p.refresh() }.getOrDefault(DeviceState())) }
    override fun setPower(on: Boolean) = via(Cap.POWER).setPower(on)
    override fun setBrightness(pct: Int) = via(Cap.BRIGHTNESS).setBrightness(pct)
    override fun setColor(rgb: Int, brightness: Int) = via(Cap.COLOR).setColor(rgb, brightness)
    override fun setVolume(pct: Int) = via(Cap.VOLUME).setVolume(pct)
    override fun setMuted(muted: Boolean) = via(Cap.MUTE).setMuted(muted)
    override fun media(cmd: MediaCmd) = via(Cap.MEDIA).media(cmd)
    override fun key(k: Key) = (parts.firstOrNull { k in it.keys } ?: via(Cap.REMOTE)).key(k)
    override fun playUrl(url: String, mime: String, title: String) = via(Cap.PLAY_URL).playUrl(url, mime, title)
    override fun pair() = via(Cap.PAIRING).pair()
    override fun close() = parts.forEach { it.close() }

    fun plus(d: SmartDevice) = MergedDevice((parts.filter { it.id != d.id } + d).sortedBy { it.priority })
}

/** Środowisko dla sterowników: kontekst Androida + pamięć tokenów parowania. */
class HomeEnv(context: Context) {
    val app: Context = context.applicationContext
    private val tokens = app.getSharedPreferences("home_tokens", Context.MODE_PRIVATE)

    /** Tokeny są per urządzenie (id/bridgeid/uuid), więc działają w każdym domu jednocześnie. */
    fun token(key: String): String? = tokens.getString(key, null)
    fun saveToken(key: String, value: String) = tokens.edit().putString(key, value).apply()
    fun forget(key: String) = tokens.edit().remove(key).apply()
}

/** Sterownik = umie znaleźć w sieci jedną rodzinę sprzętu. */
interface Driver {
    val name: String
    /** Blokujące; wywoływane równolegle z innymi sterownikami, każdy z własnym limitem czasu. */
    suspend fun discover(env: HomeEnv): List<SmartDevice>
}
