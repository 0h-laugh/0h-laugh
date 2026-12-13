package dev.ohlaugh.watchdogs.nfc

import android.nfc.NdefMessage
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import dev.ohlaugh.watchdogs.core.Apdu
import dev.ohlaugh.watchdogs.core.ChipId
import dev.ohlaugh.watchdogs.core.NdefDecode
import dev.ohlaugh.watchdogs.core.Tlv
import dev.ohlaugh.watchdogs.core.hexToBytes
import dev.ohlaugh.watchdogs.core.toAsciiPreview
import dev.ohlaugh.watchdogs.core.toHex
import dev.ohlaugh.watchdogs.core.u
import dev.ohlaugh.watchdogs.ui.Line
import dev.ohlaugh.watchdogs.ui.Section
import java.io.IOException

/**
 * Czyta wszystko, co się da, z przyłożonego tagu.
 *
 * WAŻNE: ta funkcja robi operacje I/O (radio!), więc NIE może działać w wątku UI.
 * Android wywołuje ReaderCallback w osobnym wątku – i tam ją wołamy.
 *
 * Jeden tag może obsługiwać kilka "technologii" (Tag.techList). Każdą otwieramy
 * osobno: connect() -> komendy -> close(). Na raz może być otwarta tylko jedna.
 */
object TagReader {

    fun read(tag: Tag): List<Section> {
        val sections = mutableListOf<Section>()
        val techs = tag.techList.map { it.substringAfterLast('.') }

        sections += Section(
            "Tag",
            listOf(
                Line("UID", tag.id.toHex(":"), mono = true),
                Line("Długość UID", "${tag.id.size} B"),
                Line("Technologie", techs.joinToString(", ")),
            ),
            note = if (tag.id.size == 4 && tag.id[0].u() == 0x08)
                "UID zaczyna się od 0x08 = losowy UID (generowany przy każdym zbliżeniu, np. telefon lub karta płatnicza)."
            else null,
        )

        // Każdy blok osobno w safely{}: błąd jednej technologii nie psuje reszty raportu.
        NfcA.get(tag)?.let { sections += safely("NFC-A (ISO 14443-3A)") { readNfcA(it) } }
        NfcB.get(tag)?.let { sections += safely("NFC-B") { readNfcB(it) } }
        NfcF.get(tag)?.let { sections += safely("NFC-F (FeliCa)") { readNfcF(it) } }
        NfcV.get(tag)?.let { sections += safely("NFC-V (ISO 15693)") { readNfcV(it) } }
        Ndef.get(tag)?.let { sections += safely("NDEF") { readNdef(it) } }
        MifareClassic.get(tag)?.let { sections += safely("MIFARE Classic") { readClassic(it) } }
        IsoDep.get(tag)?.let { sections += safely("ISO-DEP (karta procesorowa)") { readIsoDep(it) } }

        return listOf(verdict(techs, sections)) + sections
    }

    /** Podsumowanie po ludzku: co to jest i co możesz z tym zrobić. */
    private fun verdict(techs: List<String>, sections: List<Section>): Section {
        fun line(label: String) = sections.flatMap { it.lines }.firstOrNull { it.label == label }?.value
        val model = line("Model")
        val apps = sections.flatMap { it.lines }.filter { it.label.startsWith("Aplikacja ") }.map { it.value.substringBefore(" (AID") }
        val ndefSize = line("Pojemność")
        val (what, canDo) = when {
            apps.isNotEmpty() -> "Karta płatnicza: ${apps.joinToString()}" to
                "Telefon widzi tylko nazwę aplikacji płatniczej. Kopiowanie karty płatniczej jest niemożliwe (klucze są w chipie) i nielegalne."
            "IsoDep" in techs -> "Karta procesorowa (np. legitymacja, karta miejska, dowód, dostępowa)" to
                "To mały komputer z kryptografią. Da się odczytać identyfikator, ale nie da się jej sklonować telefonem."
            "MifareClassic" in techs || line("Chip (zgadywanie)")?.contains("Classic") == true ->
                "MIFARE Classic – stara karta (np. do biura, akademika, siłowni)" to
                    "Jej szyfrowanie złamano w 2008 r. Jeśli taką kartą otwierasz drzwi, ktoś z czytnikiem za 50 zł może ją skopiować."
            model != null -> "Naklejka/tag $model${ndefSize?.let { " ($it)" } ?: ""}" to
                "Możesz na niej zapisać link, Wi-Fi, wizytówkę albo akcję – zakładka ZAPISZ. Albo skopiować ją na inną – KLONUJ."
            "Ndef" in techs || "NdefFormatable" in techs -> "Tag NFC z formatem NDEF" to
                "Da się na nim zapisać własne dane w zakładce ZAPISZ."
            else -> "Nieznany tag" to "Zajrzyj w szczegóły poniżej."
        }
        return Section("werdykt", listOf(Line("Co to jest", what), Line("Co możesz", canDo)), color = dev.ohlaugh.watchdogs.ui.Accent)
    }

    private fun safely(title: String, block: () -> List<Section>): List<Section> =
        try {
            block()
        } catch (e: Exception) {
            listOf(Section(title, listOf(Line("Błąd", "${e.javaClass.simpleName}: ${e.message ?: "-"}")),
                note = "Najczęściej: tag odsunięty za wcześnie. Przytrzymaj go dłużej."))
        }

    // ---------------------------------------------------------------- NFC-A
    private fun readNfcA(nfcA: NfcA): List<Section> {
        val sak = nfcA.sak.toInt()
        val out = mutableListOf(
            Section(
                "NFC-A (ISO 14443-3A)",
                listOf(
                    Line("ATQA", nfcA.atqa.toHex(), mono = true),
                    Line("SAK", "%02X".format(sak), mono = true),
                    Line("Chip (zgadywanie)", ChipId.guessFromSak(sak)),
                    Line("Max ramka", "${nfcA.maxTransceiveLength} B"),
                ),
                note = "ATQA i SAK to pierwsze bajty, którymi tag odpowiada na wezwanie czytnika. " +
                    "Po nich czytnik zgaduje rodzaj chipu, zanim wyśle jakąkolwiek komendę.",
            )
        )
        if (sak == 0x00) out += readUltralight(nfcA)
        return out
    }

    /**
     * NTAG / Ultralight: pamięć podzielona na "strony" po 4 bajty.
     * Wysyłamy SUROWE komendy przez transceive():
     *   0x60           GET_VERSION – kim jesteś?
     *   0x30 <strona>  READ – zwraca 16 bajtów (4 strony naraz)
     */
    private fun readUltralight(nfcA: NfcA): List<Section> {
        nfcA.connect()
        try {
            val version = try {
                nfcA.transceive(byteArrayOf(0x60))
            } catch (e: IOException) {
                // Stare Ultralighty nie znają GET_VERSION i "zasypiają" – budzimy je ponownym połączeniem.
                nfcA.close(); nfcA.connect(); null
            }
            val model = version?.let { ChipId.ultralightFromVersion(it) }
            val pages = model?.pages ?: 16

            val dump = mutableListOf<Line>()
            var page = 0
            while (page < pages) {
                val data = try {
                    nfcA.transceive(byteArrayOf(0x30, page.toByte()))
                } catch (e: IOException) { break }
                if (data.size < 16) break // 1-bajtowa odpowiedź = NAK (odmowa, np. strona chroniona hasłem)
                for (i in 0 until 4) {
                    val p = page + i
                    if (p >= pages) break
                    val bytes = data.copyOfRange(i * 4, i * 4 + 4)
                    dump += Line("Strona %03d".format(p), "${bytes.toHex()}  ${bytes.toAsciiPreview()}", mono = true)
                }
                page += 4
            }

            return listOf(
                Section(
                    "Ultralight / NTAG",
                    listOfNotNull(
                        Line("Model", model?.name ?: "nieznany"),
                        version?.let { Line("GET_VERSION", it.toHex(), mono = true) },
                        Line("Stron", "$pages × 4 B = ${pages * 4} B"),
                    ),
                ),
                Section(
                    "Zrzut pamięci",
                    dump,
                    note = "Strony 0–2: UID i bajty kontrolne. Strona 2–3: bity blokady i Capability Container " +
                        "(E1 = tag zawiera NDEF). Od strony 4: Twoje dane w formacie TLV (03 = wiadomość NDEF, FE = koniec). " +
                        "Ostatnie strony NTAG to konfiguracja i hasło.",
                ),
            )
        } finally {
            nfcA.close()
        }
    }

    // ---------------------------------------------------------------- inne standardy
    private fun readNfcB(nfcB: NfcB) = listOf(
        Section("NFC-B", listOf(
            Line("Application data", nfcB.applicationData.toHex(), mono = true),
            Line("Protocol info", nfcB.protocolInfo.toHex(), mono = true),
        ))
    )

    private fun readNfcF(nfcF: NfcF) = listOf(
        Section("NFC-F (FeliCa)", listOf(
            Line("Manufacturer", nfcF.manufacturer.toHex(), mono = true),
            Line("System code", nfcF.systemCode.toHex(), mono = true),
        ), note = "FeliCa to japoński standard Sony (np. karty Suica).")
    )

    private fun readNfcV(nfcV: NfcV) = listOf(
        Section("NFC-V (ISO 15693)", listOf(
            Line("DSFID", "%02X".format(nfcV.dsfId.u()), mono = true),
            Line("Response flags", "%02X".format(nfcV.responseFlags.u()), mono = true),
        ), note = "ISO 15693 to tagi „daleko-zasięgowe” (do ~1 m z dużą anteną): biblioteki, narty, sensory glukozy.")
    )

    // ---------------------------------------------------------------- NDEF
    private fun readNdef(ndef: Ndef): List<Section> {
        val info = Section("NDEF", listOf(
            Line("Typ tagu", ndef.type.substringAfterLast('.')),
            Line("Pojemność", "${ndef.maxSize} B"),
            Line("Zapisywalny", if (ndef.isWritable) "tak" else "NIE (zablokowany)"),
        ))
        val msg: NdefMessage = ndef.cachedNdefMessage ?: return listOf(info.copy(note = "Tag jest pusty (brak wiadomości NDEF)."))
        val records = msg.records.mapIndexed { i, r ->
            val type = String(r.type, Charsets.US_ASCII)
            val decoded = when {
                r.tnf.toInt() == 1 && type == "T" -> NdefDecode.text(r.payload)
                r.tnf.toInt() == 1 && type == "U" -> NdefDecode.uri(r.payload)
                r.tnf.toInt() == 2 && type.startsWith("text") -> String(r.payload, Charsets.UTF_8)
                else -> null
            }
            Section("Rekord ${i + 1}", listOfNotNull(
                Line("TNF", "${r.tnf} – ${NdefDecode.tnfName(r.tnf.toInt())}"),
                Line("Typ", type),
                decoded?.let { Line("Treść", it) },
                Line("Payload", r.payload.toHex(), mono = true),
            ))
        }
        return listOf(info.copy(lines = info.lines + Line("Rozmiar wiadomości", "${msg.byteArrayLength} B"))) + records
    }

    // ---------------------------------------------------------------- MIFARE Classic
    /**
     * MIFARE Classic: 16 sektorów × 4 bloki × 16 B (wersja 1K). Każdy sektor ma 2 klucze (A, B) po 6 B,
     * zapisane w ostatnim bloku sektora ("trailer"). Szyfr Crypto1 jest złamany od 2008 roku –
     * dlatego ta karta nie powinna już służyć do niczego ważnego.
     *
     * Tu sprawdzamy tylko domyślne klucze fabryczne (to samo robi np. MIFARE Classic Tool).
     * Telefon musi mieć chip NFC firmy NXP – na wielu Samsungach ta technologia w ogóle się nie pojawi.
     */
    private fun readClassic(mc: MifareClassic): List<Section> {
        val keys = ChipId.CLASSIC_DEFAULT_KEYS.map { it.hexToBytes() }
        val head = Section("MIFARE Classic", listOf(
            Line("Rozmiar", "${mc.size} B"),
            Line("Sektory", "${mc.sectorCount}"),
            Line("Bloki", "${mc.blockCount}"),
        ))
        val sectors = mutableListOf<Section>()
        mc.connect()
        try {
            for (s in 0 until mc.sectorCount) {
                var foundKey: ByteArray? = null
                for (k in keys) {
                    if (mc.authenticateSectorWithKeyA(s, k)) { foundKey = k; break }
                    // Nieudane uwierzytelnienie wprowadza kartę w stan HALT – trzeba połączyć się ponownie.
                    mc.close(); mc.connect()
                }
                if (foundKey == null) {
                    sectors += Section("Sektor $s", listOf(Line("Klucz A", "niedomyślny – dane zaszyfrowane")))
                    continue
                }
                val first = mc.sectorToBlock(s)
                val lines = mutableListOf(Line("Klucz A", foundKey.toHex(), mono = true))
                for (b in 0 until mc.getBlockCountInSector(s)) {
                    val data = try { mc.readBlock(first + b) } catch (e: IOException) { null }
                    lines += Line("Blok ${first + b}", data?.toHex() ?: "brak dostępu", mono = data != null)
                }
                sectors += Section("Sektor $s", lines)
            }
        } finally {
            mc.close()
        }
        return listOf(head) + sectors
    }

    // ---------------------------------------------------------------- ISO-DEP / APDU
    /**
     * Karty procesorowe to małe komputery. Rozmawia się z nimi komendami APDU.
     * Wysyłamy SELECT PPSE – pytanie "jakie masz aplikacje płatnicze?".
     * Odpowiedź to TLV z identyfikatorami (AID) i nazwami aplikacji, np. "VISA DEBIT".
     * Celowo NIE czytamy numeru karty ani historii transakcji.
     */
    private fun readIsoDep(iso: IsoDep): List<Section> {
        iso.timeout = 2000
        iso.connect()
        try {
            val info = mutableListOf(
                Line("Max ramka", "${iso.maxTransceiveLength} B"),
                Line("Extended APDU", if (iso.isExtendedLengthApduSupported) "tak" else "nie"),
            )
            iso.historicalBytes?.let { info += Line("Historical bytes", "${it.toHex()}  ${it.toAsciiPreview()}", mono = true) }
            iso.hiLayerResponse?.let { info += Line("Hi-layer resp.", it.toHex(), mono = true) }

            val cmd = Apdu.select(Apdu.PPSE)
            val resp = iso.transceive(cmd)
            val sw = Apdu.statusWord(resp)
            val apduLines = mutableListOf(
                Line("Wysłano", cmd.toHex(), mono = true),
                Line("Odebrano", resp.toHex(), mono = true),
                Line("Status", sw?.let { "%04X – %s".format(it, Apdu.describeStatus(it)) } ?: "?"),
            )
            if (sw == 0x9000) {
                val tree = Tlv.parse(Apdu.body(resp))
                val aids = Tlv.find(tree, 0x4F).map { it.value.toHex("") }
                val labels = Tlv.find(tree, 0x50).map { String(it.value, Charsets.US_ASCII) }
                aids.forEachIndexed { i, aid ->
                    apduLines += Line("Aplikacja ${i + 1}", "${labels.getOrElse(i) { "?" }} (AID $aid)")
                }
            }
            return listOf(
                Section("ISO-DEP (karta procesorowa)", info,
                    note = "Historical bytes to krótki „podpis” karty, często zdradza producenta systemu operacyjnego karty."),
                Section("APDU: SELECT PPSE", apduLines,
                    note = "Status 6A82 = karta nie ma aplikacji płatniczych (np. dowód, legitymacja, karta miejska)."),
            )
        } finally {
            iso.close()
        }
    }
}
