package dev.ohlaugh.sonda.nfc

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable

/** Zapis jednego rekordu (link albo tekst) na tag. Wywoływać poza wątkiem UI. */
object NdefWriter {

    fun write(tag: Tag, content: String): String {
        val record = if (content.startsWith("http://") || content.startsWith("https://") ||
            content.startsWith("tel:") || content.startsWith("mailto:"))
            NdefRecord.createUri(content)
        else
            NdefRecord.createTextRecord("pl", content)
        val message = NdefMessage(record)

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
}
