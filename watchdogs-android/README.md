# WATCH_DOGS 🐈‍⬛

Prywatne narzędzie na Androida (Kotlin + Jetpack Compose) do rekonesansu sygnałów wokół telefonu:
Bluetooth LE, Wi-Fi, sieć lokalna i NFC. Maskotka: kot z tatuażu, zbudowany z cząsteczek.

> Projekt na własny użytek. Używaj tylko na swoich urządzeniach, kartach i sieciach albo za zgodą właściciela.

## Instalacja

**https://github.com/0h-laugh/0h-laugh/releases/download/watchdogs-latest/watchdogs.apk**

Każdy push buduje APK w GitHub Actions i publikuje go pod tym linkiem.

## Moduły

| Moduł | Co robi |
|---|---|
| **Radar** | Matryca kropek z każdym nadajnikiem BLE i siecią Wi-Fi w pobliżu. Klasyfikacja urządzeń (telefon, słuchawki, zegarek, TV, IoT…), profil z historią sygnału i „wnioskiem”. |
| **Anty-śledzenie** | Wykrywa AirTagi / Find My, Samsung SmartTag, Tile i tagi Google. Ocenia ryzyko (jak długo tag jedzie z tobą) i ma tryb namierzania „ciepło–zimno”. |
| **Skaner sieci** | Kto jest w twoim Wi-Fi: skan TCP podsieci, zgadywanie typu urządzenia po portach, nazwy hostów, tytuły paneli www, ogłoszenia mDNS i audyt (Telnet, ADB, kamery RTSP…). |
| **Wi-Fi** | Sieci w okolicy, zabezpieczenia, wykres zajętości kanałów i najlepszy kanał dla twojego routera. |
| **NFC** | Czytanie kart z werdyktem „co to jest”, surowe komendy (NTAG, MIFARE, APDU), programowanie naklejek (Wi-Fi dla gości, wizytówka, połączenie, SMS, lokalizacja, aplikacja) i klonowanie tagów NDEF. |
| **System** | Sprzęt, czujniki i to, jak Android (Linux + SELinux) zamyka aplikację w piaskownicy. |

## Kod

```
app/src/main/java/dev/ohlaugh/watchdogs/
├── MainActivity.kt      # start, ekran główny, nawigacja
├── core/                # czysty Kotlin, testy w app/src/test (bez telefonu)
│   ├── Advert.kt        #   klasyfikacja BLE, wykrywanie trackerów, ocena ryzyka
│   ├── Ports.kt         #   porty, zgadywanie urządzeń, banner HTTP, mDNS
│   ├── Ipv4.kt          #   podsieci
│   ├── NfcPayloads.kt   #   rekord Wi-Fi (WSC), vCard, SMS
│   └── …                #   Hex, Tlv, Apdu, ChipId, NdefDecode, WifiDecode, BleDecode
├── recon/ReconEngine.kt # wspólny skaner BLE + Wi-Fi
├── radar/ trackers/ lan/ wifi/ nfc/ device/   # ekrany
└── ui/                  # motyw, komponenty, silnik cząsteczek (Particles.kt)
app/src/main/assets/cat.png   # kot – maska, z której składają się cząsteczki
```

Logika w `core/` jest oddzielona od Androida, więc testujesz ją bez telefonu: `./gradlew testDebugUnitTest`.

## Zadania (żeby uczyć się, a nie tylko klikać)

1. **Skan w tle** – przenieś wykrywanie trackerów do Foreground Service z powiadomieniem.
2. **OUI** – mapa pierwszych 3 bajtów BSSID/MAC → producent.
3. **GATT** – połącz się z urządzeniem BLE (`connectGatt`) i odczytaj baterię (0x2A19).
4. **Historia** – zapisuj odczyty w Room i pokaż oś czasu „kto był w pobliżu”.
5. **HCE** – telefon udaje kartę NFC (`HostApduService`) – czytaj go drugim telefonem.
6. **Sprzęt** – ESP32 + CC1101 (sub-GHz) sterowany z aplikacji przez BLE.

## Ograniczenia telefonu

Bez dodatkowego sprzętu nie ma: sub-GHz (433/868 MHz), RFID 125 kHz, podczerwieni (Galaxy S25 jej nie ma),
emulacji kart MIFARE ani trybu monitora Wi-Fi. Kart płatniczych nie da się skopiować.
