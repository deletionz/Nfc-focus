# NFC Focus

Android-App, die ausgewählte Apps sperrt – entsperren nur durch Antippen eines (signierten) NFC-Tags.
Komplett offline, keine Cloud.

## Module

| Modul | Inhalt |
|---|---|
| `core` | Reines Kotlin: Tag-Signaturen (Ed25519), Sperr-Engine, Zeitpläne, Limits, Notfall-Unlocks, Statistik. Vollständig unit-getestet. |
| `app` | Android-App (Compose): NFC, Accessibility-Sperrdienst, Sperrbildschirm, UI. |
| `tagtool` | PC-Tool (Windows/Linux): Schlüssel erzeugen, Tags per USB-Leser (ACR122U) beschreiben, prüfen, schützen. |

## App-Varianten

| Variante | Paket | Zweck |
|---|---|---|
| `customer` | `app.nfcfocus` | App für Kunden |
| `admin` | `app.nfcfocus.admin` | Zusätzlich **Tag-Writer** (eigenes Icon) mit Schlüssel im Android-Keystore – nur für dich |

## Build & Test

    ./gradlew test                 # alle Tests
    ./gradlew :app:assembleCustomerDebug :app:assembleAdminDebug

Fertige Downloads (APKs, `tagtool` für Windows mit eingebautem Java, Linux-ZIP) baut GitHub Actions
bei jedem Push: Repo → Actions → letzter Lauf → Artifacts.

Release-Builds brauchen den eigenen Public Key, siehe `dev-keys/README.md`.

## Tag-Format

NDEF-Message mit
1. External Record `nfcfocus.app:tag`, Payload: `version(1) | serial(4) | ed25519_sig(64)`
2. Android Application Record (öffnet die App beim Scannen)

Signiert wird `"NFCF" | version | uidLen | uid | serial` → Signatur ist an die Hardware-UID gebunden.

## Debug: Tag-Scan simulieren

    uid=04A1B2C3D4E5F6
    payload=$(tagtool/build/install/tagtool/bin/tagtool sign dev-keys/DEV-ONLY.privkey $uid 1)
    adb shell am broadcast -n app.nfcfocus.debug/app.nfcfocus.debug.DebugTagReceiver --es uid $uid --es payload $payload

## Ersteinrichtung auf dem Handy (sideload)

1. APK installieren.
2. App → Einrichtung → „Sperrdienst aktivieren“. Ist der Schalter ausgegraut:
   App-Info → ⋮ → **Eingeschränkte Einstellungen zulassen**, dann erneut.
3. Akku → „Nicht eingeschränkt“ (Samsung beendet sonst den Dienst).
