# Sonda 📡

Natywna aplikacja na Androida (Kotlin + Jetpack Compose) w stylu kieszonkowych multinarzędzi
dla hakerów sprzętowych. Pokazuje i dekoduje sygnały wokół telefonu: tagi i karty NFC,
urządzenia Bluetooth LE, sieci Wi-Fi oraz to, co telefon ma w środku.

Projekt jest **do nauki**: kod jest celowo prosty i skomentowany po polsku, a każdy ekran ma
sekcję „Jak to działa?” i ćwiczenie do zrobienia samemu.

> Używaj tylko na własnych urządzeniach, kartach i sieciach albo za zgodą właściciela.

## Moduły (v0.1)

| Moduł | Co robi | Czego uczy |
|---|---|---|
| **NFC** | UID, ATQA/SAK, zrzut pamięci NTAG, NDEF, sektory MIFARE Classic (domyślne klucze), APDU `SELECT PPSE`, zapis linku/tekstu | warstwy protokołów, surowe komendy `transceive()`, APDU, BER-TLV |
| **Bluetooth** | skaner BLE: RSSI, odległość, producent (np. AirTag/Find My), usługi | pakiety rozgłoszeniowe, losowe MAC, uprawnienia runtime |
| **Wi-Fi** | sieci, kanały, pasmo, szerokość, standard, zabezpieczenia | ramki beacon, kanały, BroadcastReceiver, limity systemu |
| **Telefon** | moduły sprzętowe, czujniki, UID/SELinux procesu, jądro | jak Android (Linux) zamyka aplikacje w piaskownicy |

## Jak zainstalować na telefonie (bez komputera)

1. Każdy push do repo uruchamia **GitHub Actions** (`.github/workflows/sonda-android.yml`):
   testy jednostkowe + budowa APK.
2. Wejdź na GitHub → zakładka **Actions** → ostatni zielony przebieg „Sonda (Android)”.
3. Na dole w **Artifacts** pobierz `sonda-debug-apk` (to ZIP z plikiem `app-debug.apk`).
4. Rozpakuj ZIP w aplikacji Pliki, kliknij APK i zezwól na instalację z tego źródła.

APK jest podpisany stałym kluczem debug (`app/debug.keystore`), więc kolejne wersje instalują się
jako aktualizacja.

## Budowanie na komputerze

```bash
cd sonda-android
./gradlew testDebugUnitTest   # testy logiki (bez telefonu)
./gradlew installDebug        # instalacja na telefonie podłączonym kablem (debugowanie USB)
```

Wymagane: JDK 17 i Android SDK (najprościej: Android Studio).

## Struktura kodu

```
app/src/main/java/dev/ohlaugh/sonda/
├── MainActivity.kt        # nawigacja: enum Screen + when(screen)
├── core/                  # CZYSTY Kotlin, bez Androida → testowalny na zwykłej JVM
│   ├── Hex.kt             #   bajty ↔ hex (uwaga: Byte w Kotlinie ma znak!)
│   ├── Tlv.kt             #   parser BER-TLV (karty płatnicze, dowody, paszporty)
│   ├── Apdu.kt            #   komendy do kart procesorowych + kody statusu
│   ├── NdefDecode.kt      #   rekordy NDEF (tekst, URI)
│   ├── ChipId.kt          #   rozpoznawanie chipów po SAK i GET_VERSION
│   ├── WifiDecode.kt      #   kanały, pasma, zabezpieczenia
│   └── BleDecode.kt       #   producenci BLE, typy Apple, odległość z RSSI
├── nfc/                   # TagReader (I/O z tagiem), NdefWriter, NfcScreen (UI)
├── ble/  wifi/  device/   # ekrany pozostałych modułów
└── ui/                    # motyw i wspólne komponenty
```

Zasada: **logika (parsowanie bajtów) w `core/`, I/O z radiem w `nfc/…`, wygląd w `*Screen.kt`.**
Dzięki temu najtrudniejsze rzeczy testujesz bez telefonu (`app/src/test/`).

## Ścieżka nauki: zadania dla Ciebie

Rób po kolei. Każde to osobny commit. Najpierw test w `app/src/test/`, potem kod.

1. **iBeacon** – w `BleDecode.kt` rozpoznaj pakiet Apple typu `0x02` i wyciągnij UUID, major, minor.
2. **Wykres kanałów Wi-Fi** – `Canvas` w Compose: ile sieci i jak silnych jest na każdym kanale.
3. **Bateria BLE** – `connectGatt()` z wybranym urządzeniem i odczyt charakterystyki `0x2A19`.
4. **Czujniki na żywo** – nowy moduł: akcelerometr/magnetometr na wykresie (`SensorManager`).
5. **Morse latarką** – `CameraManager.setTorchMode()` + odbiornik z kamery (jasność klatek).
6. **Archiwum** – zapisuj odczyty do bazy Room i eksportuj jako JSON.
7. **HCE – telefon udaje kartę NFC** – `HostApduService` odpowiadający na własny AID;
   przetestuj, czytając go drugim telefonem z Sondą. To prawdziwa emulacja karty procesorowej.
8. **Sprzęt zewnętrzny** – ESP32 + CC1101 (sub-GHz) sterowany z Sondy przez BLE. Tu zaczyna się
   prawdziwy „Flipper”: własny firmware w C++ + protokół komunikacji z aplikacją.

## Czego telefon nie zrobi (i dlaczego)

- **Sub-GHz (433/868 MHz), RFID 125 kHz, IR, iButton** – telefon nie ma tych anten. Galaxy S25 nie ma IR.
- **Klonowanie UID / emulacja MIFARE Classic** – Android emuluje tylko karty ISO-DEP (HCE) z losowym UID.
- **Tryb monitora Wi-Fi, surowe ramki** – wymaga roota i zmodyfikowanego sterownika.
- **Odczyt kart płatniczych poza katalogiem aplikacji** – celowo pominięty w tym projekcie.
