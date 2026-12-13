package dev.ohlaugh.watchdogs.device

import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Process
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ohlaugh.watchdogs.ui.Bad
import dev.ohlaugh.watchdogs.ui.Explainer
import dev.ohlaugh.watchdogs.ui.InfoCard
import dev.ohlaugh.watchdogs.ui.KeyValue
import dev.ohlaugh.watchdogs.ui.Line
import dev.ohlaugh.watchdogs.ui.Ok
import dev.ohlaugh.watchdogs.ui.Section
import dev.ohlaugh.watchdogs.ui.SectionCard
import java.io.File

/** Moduły sprzętowe, które Android zgłasza przez PackageManager.hasSystemFeature(). */
private val FEATURES = listOf(
    PackageManager.FEATURE_NFC to "NFC",
    PackageManager.FEATURE_NFC_HOST_CARD_EMULATION to "Emulacja karty NFC (HCE)",
    "com.nxp.mifare" to "MIFARE Classic (chip NXP)",
    "android.hardware.se.omapi.ese" to "Secure Element (eSE)",
    "android.hardware.se.omapi.uicc" to "Secure Element na karcie SIM",
    PackageManager.FEATURE_BLUETOOTH_LE to "Bluetooth LE",
    PackageManager.FEATURE_WIFI to "Wi-Fi",
    PackageManager.FEATURE_WIFI_AWARE to "Wi-Fi Aware (bez routera)",
    PackageManager.FEATURE_WIFI_RTT to "Wi-Fi RTT (pomiar odległości)",
    "android.hardware.uwb" to "UWB (ultra-szerokopasmowe)",
    PackageManager.FEATURE_CONSUMER_IR to "Nadajnik podczerwieni (IR)",
    PackageManager.FEATURE_USB_HOST to "USB host (OTG)",
    PackageManager.FEATURE_CAMERA_FLASH to "Lampa błyskowa",
    PackageManager.FEATURE_FINGERPRINT to "Czytnik linii papilarnych",
    PackageManager.FEATURE_TELEPHONY to "Telefonia",
)

private fun readFile(path: String): String =
    runCatching { File(path).readText().trim() }.getOrElse { "brak dostępu (${it.javaClass.simpleName})" }

@Composable
fun DeviceScreen() {
    val context = LocalContext.current
    val pm = context.packageManager

    val system = remember {
        Section(
            "System",
            listOfNotNull(
                Line("Producent", Build.MANUFACTURER),
                Line("Model", "${Build.MODEL} (${Build.DEVICE})"),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Line("SoC", "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}") else null,
                Line("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"),
                Line("Łatka bezp.", Build.VERSION.SECURITY_PATCH),
                Line("ABI", Build.SUPPORTED_ABIS.joinToString()),
            ),
        )
    }

    // Android = jądro Linux + mocna piaskownica. Te wartości to pokazują.
    val linux = remember {
        Section(
            "Linux pod spodem",
            listOf(
                Line("Jądro", System.getProperty("os.version") ?: "?", mono = true),
                Line("Mój UID", "${Process.myUid()} (u${Process.myUid() / 100000}_a${Process.myUid() % 100000 - 10000})", mono = true),
                Line("Mój PID", "${Process.myPid()}", mono = true),
                Line("SELinux", readFile("/proc/self/attr/current").trimEnd('\u0000'), mono = true),
                Line("Katalog danych", context.filesDir.absolutePath, mono = true),
                Line("/proc/version", readFile("/proc/version"), mono = true),
            ),
            note = "Każda aplikacja to osobny użytkownik Linuksa (własny UID) zamknięty przez SELinux w domenie " +
                "untrusted_app. Dlatego bez roota aplikacja nie dotknie bezpośrednio /dev, sterowników radia ani " +
                "danych innych aplikacji – tylko przez API systemu.",
        )
    }

    val sensors = remember {
        context.getSystemService(SensorManager::class.java)?.getSensorList(Sensor.TYPE_ALL).orEmpty()
    }

    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        item { SectionCard(system) }
        item {
            InfoCard("Sprzęt") {
                FEATURES.forEach { (feature, label) ->
                    val has = pm.hasSystemFeature(feature)
                    KeyValue(label, if (has) "✔ jest" else "✕ brak", valueColor = if (has) Ok else Bad)
                }
            }
        }
        item { SectionCard(linux) }
        item {
            InfoCard("Czujniki (${sensors.size})") {
                sensors.forEach { KeyValue(it.name, it.stringType.substringAfterLast('.')) }
            }
        }
        item {
            Explainer(
                "Flipper Zero ma osobne anteny: sub-GHz (CC1101), RFID 125 kHz, IR, iButton. Telefon ma NFC, Bluetooth, " +
                    "Wi-Fi i UWB – ale nie ma tamtych modułów. Tego nie da się „dograć” programowo: brakuje fizycznej anteny.",
                "Root daje dostęp do sterowników (np. surowe ramki Wi-Fi), ale na Samsungu odblokowanie bootloadera " +
                    "na zawsze przepala bezpiecznik Knox (Samsung Pay i Secure Folder przestają działać).",
                "Ćwiczenie: dodaj ekran z wykresem na żywo z akcelerometru (SensorManager.registerListener).",
            )
        }
    }
}
