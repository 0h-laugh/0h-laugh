package dev.ohlaugh.watchdogs.nfc

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable

/** Zapis wiadomości NDEF na tag (nadpisuje poprzednią zawartość). Wywoływać poza wątkiem UI. */
object NdefWriter {

    fun write(tag: Tag, message: NdefMessage): String {
        Ndef.get(tag)?.let { ndef ->
            ndef.connect()
            try {
                if (!ndef.isWritable) throw IllegalStateException("Tag jest tylko do odczytu")
                if (message.byteArrayLength > ndef.maxSize)
                    throw IllegalStateException("Za mało miejsca: ${message.byteArrayLength} B > ${ndef.maxSize} B")
                ndef.writeNdefMessage(message)
            } finally {
                ndef.close()
            }
            return "Zapisano ${message.byteArrayLength} B ✔"
        }

        NdefFormatable.get(tag)?.let { f ->
            f.connect()
            try { f.format(message) } catch (e: FormatException) {
                throw IllegalStateException("Nie udało się sformatować tagu")
            } finally { f.close() }
            return "Sformatowano tag i zapisano ${message.byteArrayLength} B ✔"
        }

        throw IllegalStateException("Ten tag nie obsługuje NDEF (np. karta płatnicza lub zabezpieczona)")
    }

    /** Kopiuje wiadomość NDEF z taga (do klonowania). */
    fun readMessage(tag: Tag): NdefMessage {
        val ndef = Ndef.get(tag) ?: throw IllegalStateException("Ten tag nie zawiera NDEF – nie ma czego kopiować")
        return ndef.cachedNdefMessage ?: throw IllegalStateException("Tag jest pusty")
    }
}
