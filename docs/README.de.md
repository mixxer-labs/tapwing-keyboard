<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="../docs/readme/hero-dark.svg">
  <img src="../docs/readme/hero-light.svg" width="100%" alt="Tapwing Keyboard: private Android-Tastatur mit Offline-Diktat, Material 3 und null Tracking">
</picture>

# Tapwing Keyboard

**Private Offline-Android-Tastatur mit lokalem Diktat, 15 Layouts und null Tracking.**

*Privacy-first Android keyboard — free and open-source software (MIT) with on-device dictation, Material 3 UI and zero ads or telemetry ([English README](../README.md)).*

Tippen in 15 Layouts (inkl. RTL, Kyrillisch und Griechisch), Diktat in drei Absichts-Modi, freie Sprachbearbeitung, Inline-Autofill und Passkeys, Texterkennung aus einem selbst gewählten Bild. Alles läuft auf dem Gerät, ohne Werbung und ohne Telemetrie.

[![Release](https://img.shields.io/github/v/release/mixxer-labs/tapwing-keyboard?style=flat-square&label=release&color=6750A4&logo=github&logoColor=white)](https://github.com/mixxer-labs/tapwing-keyboard/releases) [![CI](https://img.shields.io/github/actions/workflow/status/mixxer-labs/tapwing-keyboard/ci.yml?style=flat-square&label=CI&logo=githubactions&logoColor=white)](https://github.com/mixxer-labs/tapwing-keyboard/actions/workflows/ci.yml) [![Stars](https://img.shields.io/github/stars/mixxer-labs/tapwing-keyboard?style=flat-square&label=stars&color=307D5D&logo=github&logoColor=white)](https://github.com/mixxer-labs/tapwing-keyboard/stargazers) [![Contributors](https://img.shields.io/github/contributors/mixxer-labs/tapwing-keyboard?style=flat-square&label=contributors&color=6750A4)](https://github.com/mixxer-labs/tapwing-keyboard/graphs/contributors) [![Last commit](https://img.shields.io/github/last-commit/mixxer-labs/tapwing-keyboard?style=flat-square&label=last%20commit&color=307D5D)](https://github.com/mixxer-labs/tapwing-keyboard/commits/main) [![License](https://img.shields.io/github/license/mixxer-labs/tapwing-keyboard?style=flat-square&label=Lizenz&color=307D5D)](../LICENSE) ![Version 2.14.0](https://img.shields.io/badge/Version-2.14.0-6750A4?style=flat-square) ![Android 10+](https://img.shields.io/badge/Android-10%2B-307D5D?style=flat-square&logo=android&logoColor=white) [![Google Play – geschlossener Test](https://img.shields.io/badge/Google%20Play-Geschlossener%20Test-307D5D?style=flat-square&logo=googleplay&logoColor=white)](https://play.google.com/apps/testing/com.tapwing.keyboard)

[Website](https://tapwing.pages.dev) · [Google Play](https://play.google.com/apps/testing/com.tapwing.keyboard) · [Releases](https://github.com/mixxer-labs/tapwing-keyboard/releases) · [Screenshots](#screenshots) · [Funktionen](#funktionen) · [Datenschutz](#verarbeitung-und-datenschutz) · [Selbst bauen](#lokal-bauen) · [English](../README.md)

</div>

<a href="https://tapwing.pages.dev"><img src="../docs/screenshots/tapwing-header.jpg" width="100%" alt="Tapwing Keyboard auf dem Gerät: Tastatur mit Wortvorschlägen über einer Notiz-App"></a>

> Tapwing `2.14.0` (`versionCode = 36`) unterstützt Android 10 bis Android 17 (`arm64-v8a`) inklusive verifiziertem 16-KB-ELF-Alignment für Google Play.

<p align="center"><a href="https://tapwing.pages.dev/">▶ Interaktive Demo (Tippen &amp; Diktat) auf der Website ansehen</a></p>

<!-- auto:latest-changes:start -->
### Letzte Änderungen

**2.14.0** · 2026-12-30 · [Vollständiges Changelog](../CHANGELOG.md)

- **Geändert:** 3 lokale Modelle statt 19+13 (Spur A, `#567`)
- **Behoben:** Emoji-Auswahl & Fußzeilen-Abstand (`#565`, `#568`)
- **Qualität & Bekannte Einschränkungen:** Unit-Tests: `playDebug` **`1.164`** (`1` skip), `fossDebug` **`1.137`** (`3` skip), Kover…
<!-- auto:latest-changes:end -->

## Warum Tapwing?

- **Diktat ohne Cloud-Zwang:** Zwei lokale Erkennungsmodelle (Parakeet TDT 0.6B Ultra für 25 EU-Sprachen, FastConformer für Deutsch) und optional das lokale Audio-LLM Gemma 4 E2B für freie Sprachbearbeitung. Dazu ein Absichts-Modus, der Füllwörter, Stottern und Selbstkorrekturen schon beim Sprechen aufräumt. Cloud nur, wenn du sie je Anbieter ausdrücklich freischaltest.
- **Tippen, das mitdenkt:** 15 Layouts inklusive RTL, Wisch-Tippen, layout-gewichtete Autokorrektur mit 1-Tap-Undo, Wörterbuch-Import aus Gboard und ein optionales bairisches Vokabular.
- **Passwörter und Adressen ohne Umweg:** Inline-Autofill für Bitwarden, Proton Pass, 1Password und KeePassDX, Passkey-Vorschläge und Smart-Fill für Datum, Uhrzeit und Adressen. In Passwort-, OTP- und Inkognito-Feldern ist alles davon hart abgeschaltet.
- **Nichts verlässt das Gerät von allein:** kein Konto, keine Werbung, kein Analytics-SDK. Die Kernfunktionen arbeiten vollständig offline.
- **Überprüfbar statt versprochen:** signierte APKs mit `SHA256SUMS.txt`, Sigstore-Attestierung, reproduzierbarer Build-Prüfung und MIT-Lizenz.

## Screenshots

| Tippen (QWERTZ · Dunkel) | Diktat & Offline-Modelle | Passwörter, Passkeys & Autofill |
| :---: | :---: | :---: |
| <img src="../docs/screenshots/tippen.jpg" width="230" alt="Aktuelle dunkle QWERTZ-Tastatur mit Wortvorschlägen und DE/EN-Leertaste" /> | <img src="../docs/screenshots/diktat.jpg" width="230" alt="Sprechen statt Tippen mit lokalen Sherpa-ONNX-Modellen und Diktat-Bereinigung" /> | <img src="../docs/screenshots/werkzeuge.jpg" width="230" alt="Moderne Material-3-Karte für Passwörter, Passkeys und Inline-Autofill" /> |
| **Aussehen & Farben** | **Kopierte Texte & OCR** | **Schreibhilfe & Korrektur** |
| <img src="../docs/screenshots/themen.jpg" width="230" alt="Design-Einstellungen mit Schiefer, Material You, AMOLED und Glas-Modus" /> | <img src="../docs/screenshots/zwischenablage.jpg" width="230" alt="Einstellungen für Verlauf, automatisches Löschen und Einzelbild-OCR" /> | <img src="../docs/screenshots/schreibhilfe.jpg" width="230" alt="Einstellungen für Autokorrektur, Rückgängig, Rechner und Alltagskürzel" /> |

---

## Funktionen

| Bereich | Beschreibung |
| :--- | :--- |
| **Globales Tippen – 15 Layouts** | Deutsch (`QWERTZ`, `QWERTZ CH` mit Umlautreihe), Englisch (`QWERTY`, `QWERTY UK`), Französisch (`AZERTY`), Spanisch/Italienisch/Portugiesisch/Niederländisch/Polnisch (`QWERTY`), Türkisch (`Türkçe Q`), Russisch & Ukrainisch (`ЙЦУКЕН`), Arabisch (RTL) und Griechisch. Dazu Wisch-Tippen (Glide), dynamische Hitboxen, Rollover/Chording (z. B. Shift-Chord), layout-gewichtete Autokorrektur mit 1-Tap Proactive Undo, optionales **Bairisch-Vokabular** und sicheres lokales Wortlernen. |
| **Emoji, Sticker & Löschen** | Unicode-16-Katalog (über 1.700 Emojis) mit DE/EN-Suche, Sticker-Katalog, konfigurierbaren Hauttönen, Swipe-Backspace mit Live-Auswahl einzelner Wörter/Grapheme und 1-Tap-Undo. |
| **Autofill, Passkeys & Smart-Fill** | Inline-Autofill für Login-/Adressfelder (u. a. Bitwarden, Proton Pass, 1Password, KeePassDX), Passkey-Vorschläge und Smart-Fill (z. B. Datum, Uhrzeit, Adresse) – komplett ohne Cloud-Zwang, mit striktem Ausschluss in Passwort-/OTP-/Inkognito-Feldern. |
| **Absichtsbasiertes Diktat (3 Modi)** | Wahl zwischen **Wortwörtlich**, **Intelligent bereinigt** (Füllwörter, Stottern, Selbstkorrekturen, Satzzeichen, `•`-Listen, DE+EN Code-Switching) und **Prägnant & kompakt**. Regionaler **Dialekt-Modus** (Standard, Bairisch, Österreichisch, Schweizerdeutsch, Schwäbisch, Fränkisch). |
| **Freie Sprachbearbeitung (Offline & Cloud)** | Natürliche Sprachbefehle wie *„ändere X zu Y“*, *„mach das professioneller“*, *„füge ein passendes Emoji hinzu“* sowie **Diktat + Bearbeitung in einer Äußerung** über deterministische JSON-Pläne (`VoiceEditPlan`), gezielt auf den letzten diktierten Block mit atomarem 1-Tap-Undo. |
| **Automatische Engine-Wahl (`VoiceEngineTierSelector`)** | Passt sich an RAM, Akku-Sparmodus, Temperatur, Netz und Privatsphäre an: **lokal** (Sherpa-ONNX Parakeet TDT 0.6B Ultra oder FastConformer Deutsch, dazu Silero VAD), **lokales Audio-LLM** (**Gemma 4 E2B** via **LiteRT-LM**, ab 6 GB RAM), **Gemini Nano / AICore** (**ML Kit GenAI Prompt API**) sowie optional **Cloud mit eigenem Key** (**Gemini** Transcribe/Flash, **Groq** Whisper Large v3 Turbo und gpt-oss-20b). |
| **Schreibhilfe, Übersetzung & OCR** | Lokales Korrekturlesen, Umformulieren, Zusammenfassen und Inline-Übersetzen über eingebaute Regeln, das lokale Modell (Gemma 4 E2B, LiteRT-LM) oder Cloud-APIs nach ausdrücklicher Einwilligung je Anbieter. Texterkennung (OCR) aus einem einzeln gewählten Bild über den System Photo Picker (`ML Kit`, lokal) **ohne Kamera- oder Speicherberechtigungen**. Zusätzlich stellt sich Tapwing als systemweiter Android-Sprachdienst (`RecognitionService`) bereit. |
| **Wörterbuch, Zwischenablage & Design** | SHA-256-verifizierte `FrequencyWords`-Wörterbücher, Gboard-kompatibler Import/Export, Textkürzel (`/datum`, `/zeit`), OTP-Schutz für die Zwischenablage, **Material 3 Expressive** Oberfläche mit weichen Feder-Animationen, Predictive Back, Live-Höhenregler (`75%–135%`) und WCAG-AAA-Kontrast. |

### Tapwing Keyboard im Vergleich

| Feature | Tapwing Keyboard | Gboard | FUTO Keyboard | HeliBoard |
| :--- | :---: | :---: | :---: | :---: |
| Komplett offline nutzbar (Tippen + Diktat) | ✅ | ❌ (Cloud) | ✅ | ⚠️ (Diktat extern) |
| Open Source | ✅ MIT | ❌ | ⚠️ Source-available | ✅ |
| Tracking / Werbung | keine | ⚠️ Google-Dienste | keine | keine |
| Offline-Sprachdiktat | ✅ lokal & optional Cloud | ❌ | ✅ lokal | ❌ (externer Dienst nötig) |
| Inline-Autofill & Passkeys | ✅ | ⚠️ (Google-Konto) | ❌ | ⚠️ Basis |
| Emoji + Sticker | ✅ | ✅ | ✅ | ✅ |

_Stand: Dezember 2026, bewusst vereinfacht — Hersteller können Funktionen ändern._

### Highlights in `2.14.x`
- **R8-Release-Stabilität:** Behobene Startup-Crashes in R8-Release-Builds durch explizite ProGuard-Keep-Regeln ([Details in der Architektur-Doku](../docs/ARCHITECTURE.md)).
- **Absichtsbasiertes Diktat im Benchmark ([Vergleich vs. Google Rambler](../docs/dictation-vs-rambler.md)):** Im deterministischen Benchmark (`scripts/dictation-eval/`) stiegen Entitäten-Erhalt auf **`100 %`** (`98,75 %` vorher), Selbstkorrektur-Auflösung (DE/EN) auf **`100 %`** (`31,25 %` vorher), freie Offline-Sprachbearbeitung auf **`100 %`** (`36,67 %` vorher) und Prompt-Injection-Blockrate auf **`100 %`** (`66,67 %` vorher) bei **`0,41 ms`** p50-Latenz der lokalen Regeln. *(Hinweis: Echte akustische Cloud-WER-Werte sind ohne hinterlegten Nutzer-API-Key in Headless-CI als `SKIPPED_NO_API_KEY_OR_WAV_MANIFEST` markiert.)*
- **Lokales Audio-LLM & GenAI Prompt:** Commit-gepinnte **Gemma 4 E2B** (`.litertlm`, Apache-2.0) mit exakter Bytegröße und SHA-256-Prüfung, dazu **ML Kit GenAI Prompt API** und **Gemini Transcribe** (`/v1beta/interactions` mit `custom_vocabulary` und automatischem `:generateContent`-Rückfall).
- **Datenschutz & Sicherheit:** CE-/DE-Speichertrennung (`PersonalProfileStorage` & `SecureKeyStorage` zusätzlich mit Android Keystore AES-256-GCM geschützt (StrongBox-first, TEE-Fallback)), opt-in `voiceCloudSendContext` standardmäßig **Aus**, und strenger Schutz in Passwort-, OTP-, Kreditkarten- und Inkognito-Feldern.

---

## Architektur

Ein `InputMethodService` als Eingang, darüber Koordinatoren für Tippen, Diktat, Schreibhilfe, Zwischenablage und Autofill, darunter eine Compose-Oberfläche und lokale Speicher:

```mermaid
flowchart LR
  A["Android InputMethodManager"] --> B["TapwingInputMethodService"]
  B --> C["EditorSessionController<br/>Private-, Passwort- und Inkognito-Schutz"]
  B --> D["TextInputCoordinator<br/>Tippen, Shift, Autokorrektur, Wischen"]
  B --> E["VoiceSessionCoordinator<br/>Diktat und Bereinigung"]
  B --> F["WritingToolsCoordinator<br/>Umformulieren und Übersetzen"]
  B --> G["ClipboardSessionController<br/>Verlauf und Bild-OCR"]
  B --> H["InlineAutofillCoordinator<br/>Autofill und Passkeys"]
  B --> I["KeyboardViewHost<br/>Compose-Oberfläche"]
  E --> J["Lokale Engines<br/>Sherpa-ONNX, Gemma 4 E2B via LiteRT-LM"]
  F --> J
  J --> K["Cloud nur nach Opt-in<br/>je Anbieter und je Funktion"]
  I --> L["Lokale Speicher<br/>DataStore, verschlüsselte Dateien, Keystore"]
```

Details zu Zustands-Eigentum, Invarianten und Threading stehen in [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md).

## Erste Schritte

1. Tapwing über den [geschlossenen Google-Play-Test](https://play.google.com/apps/testing/com.tapwing.keyboard), die [GitHub Releases](https://github.com/mixxer-labs/tapwing-keyboard/releases) (signierte `.apk`, auch per **Obtainium** aus den GitHub Releases abonnierbar), einen [eigenen Build](#lokal-bauen) installieren. F-Droid/IzzyOnDroid folgen, sobald Tapwing in diesen Archiven gelistet ist.
2. In Android unter *System → Bildschirmtastatur* **Tapwing** aktivieren und als aktive Tastatur wählen.
3. Für schnelles Offline-Diktat unter **Diktat** eines der drei lokalen Modelle laden: Parakeet TDT 0.6B Ultra (Standard), FastConformer Deutsch (kompakt) oder Gemma 4 E2B (Schreibhilfe, ab 6 GB RAM). Optional zusätzlich einen eigenen API-Key im **API-Tresor** speichern und je Anbieter freigeben.

## Verarbeitung und Datenschutz

Alle Kernfunktionen verarbeiten Eingaben **100 % lokal auf dem Gerät**. Es gibt weder Werbung noch Analyse-Tracker. Cloud-Funktionen übertragen Daten erst nach ausdrücklicher Opt-in-Einwilligung je Anbieter; Editor-Kontext vor dem Cursor (`voiceCloudSendContext`) bleibt standardmäßig deaktiviert. Details stehen in [PRIVACY_POLICY.md](../PRIVACY_POLICY.md) und [docs/play-store/DATA_SAFETY_AND_REVIEW.md](../docs/play-store/DATA_SAFETY_AND_REVIEW.md).

## Sicherheit & Vertrauen

- **Schutz vor fremden Blicken im Feld:** In Passwort-, OTP-, Kreditkarten- und Inkognito-Feldern schaltet Tapwing Vorschläge, Lernen und Verlauf ab, statt sie nur zu verstecken.
- **Schlüssel im Keystore:** getrennte Speicher für persönliche Daten und Schlüssel, zusätzlich mit AES-256-GCM über den Android Keystore (StrongBox zuerst, TEE als Rückfall).
- **Prüfbare Downloads:** jede Release-APK mit `SHA256SUMS.txt` und SLSA-Herkunftsnachweis, verifizierbar über `sha256sum -c` und `gh attestation verify` (siehe [SECURITY.md](../SECURITY.md)).
- **Härtung und Aufsicht:** native Speicher-Härtung (Armv9 MTE, 16-KB-Seiten), CodeQL, Dependency Review, Dependabot und Secret Scanning laufen bei jedem Push und jede Woche.
- **Meldeweg:** Sicherheitslücken bitte über den in [SECURITY.md](../SECURITY.md) beschriebenen Weg, nicht als öffentliches Issue.

## Lokal bauen

Voraussetzungen: **JDK 21**, **Android SDK 37**, **Build-Tools 37.0.0** (Release-ABI: `arm64-v8a` mit verifiziertem 16-KB-ELF-Alignment).

```bash
./scripts/check-docs-version.sh
./scripts/check-spdx-headers.sh
JAVA_HOME="$JDK21_HOME" ./gradlew :app:assemblePlayDebug :app:assembleFossDebug :app:testPlayDebugUnitTest :app:testFossDebugUnitTest :app:lintPlayDebug :app:lintFossDebug :app:lintPlayRelease :app:lintFossRelease :app:koverVerify
```

Release-APK & signiertes Play-Store-AAB bauen:

```bash
./scripts/build-release.sh
```

### Release-APK prüfen

Jede signierte Release-APK liegt mit `SHA256SUMS.txt` und einer SLSA-Herkunfts-Attestierung (Sigstore) vor. Integrität und Herkunft lokal prüfen:

```bash
sha256sum -c SHA256SUMS.txt
gh attestation verify Tapwing-v<version>-release.apk --owner mixxer-labs
```

Alternativ beides in einem Schritt: `./scripts/verify-reproducible-build.sh --sums SHA256SUMS.txt --attest Tapwing-v<version>-release.apk` (Details in [SECURITY.md](../SECURITY.md)).

Weitere Details: [docs/seo-and-visibility.md](../docs/seo-and-visibility.md), [docs/dictation-vs-rambler.md](../docs/dictation-vs-rambler.md), [docs/dictation-benchmark.md](../docs/dictation-benchmark.md), [docs/provenance.md](../docs/provenance.md), [docs/licensing.md](../docs/licensing.md) und [PLAY_STORE_GUIDE.md](../PLAY_STORE_GUIDE.md).

> Versions-Badge, Release-Link und der Block „Nächste Änderungen“ werden automatisch aus `version.properties`, `PRIVACY_POLICY.md` und `CHANGELOG.md` erzeugt. Nach Änderungen genügt `./scripts/sync-docs-version.sh`; CI und GitHub Actions prüfen bzw. aktualisieren den Stand.

## Häufige Fragen

<details>
<summary><strong>Kostet Tapwing Geld oder braucht es ein Abo?</strong></summary>

Nein. Tapwing ist freie Software unter MIT. Es gibt keine Abos, keine Werbung und keine Konten. Nur wenn du eine Cloud-Funktion freiwillig nutzt, gelten die Preise des jeweiligen Anbieters, dessen eigenen API-Key du dafür hinterlegst.
</details>

<details>
<summary><strong>Funktioniert es ohne Internet?</strong></summary>

Ja, vollständig. Tippen, Diktat mit einem lokalen Modell, Schreibhilfe, Autofill und OCR laufen offline. Internet braucht nur, was du ausdrücklich einschaltest: Cloud-Diktat, Cloud-Schreibhilfe oder das Nachladen eines Modells.
</details>

<details>
<summary><strong>Welche Modelle brauche ich für das Diktat?</strong></summary>

Kein Modell ist mitgeliefert. Unter <em>Diktat</em> lädst du eines der drei Modelle: Parakeet TDT 0.6B Ultra (25 EU-Sprachen, Standard), FastConformer Deutsch (kompakt) oder Gemma 4 E2B für die Schreibhilfe (ab 6 GB RAM). Größe und SHA-256 stehen vor dem Download.
</details>

<details>
<summary><strong>Warum ist es im Play Store nur als geschlossener Test?</strong></summary>

Weil Tapwing noch in der Alpha-Phase ist. Der geschlossene Test ist der schnellste Weg an signierte Builds; parallel gibt es jede Version als APK in den GitHub Releases, abonnierbar auch über Obtainium. F-Droid und IzzyOnDroid folgen, sobald die Listung durch ist.
</details>

<details>
<summary><strong>Kann ich es ohne Google-Dienste bauen?</strong></summary>

Ja. Der Flavor <code>foss</code> lässt die proprietären Google-Bibliotheken weg; Funktionen, die ML Kit oder Play services brauchen, sind dort deaktiviert oder durch lokale Wege ersetzt. Der Flavor <code>play</code> ist die Variante für den Play Store.
</details>

<details>
<summary><strong>Wie kann ich mitmachen?</strong></summary>

Fehler und Wünsche über die Issues, Code über Pull Requests mit DCO-Sign-off. Die Prüfskripte für Doku-Version, Lizenz-Header und Tests laufen lokal mit einem Befehl, siehe <a href="#lokal-bauen">Lokal bauen</a>.
</details>

## Danksagungen

Tapwing steht auf freier Vorarbeit: [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx) für die lokale Spracherkennung (Parakeet TDT und FastConformer), [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) und Gemma für das lokale Audio-LLM, [Silero VAD](https://github.com/snakers4/silero-vad) für die Sprachaktivitätserkennung, [FrequencyWords](https://github.com/hermitdave/FrequencyWords) für die Wörterbücher sowie Jetpack Compose und Material 3 für die Oberfläche. Vollständige Liste mit Versionen und Lizenzen: [REUSE.toml](../REUSE.toml), [docs/licensing.md](../docs/licensing.md) und die Lizenzansicht in der App.

## Mitwirken

Beiträge sind willkommen, ob Fehlerbericht, Übersetzung, Layout oder Code.

- **Fehler und Wünsche:** [Issues](https://github.com/mixxer-labs/tapwing-keyboard/issues) über die Vorlagen für Bug und Feature.
- **Code:** Pull Request gegen `main`, ein Commit pro Thema, mit `Signed-off-by` (DCO). Vor dem Push `./scripts/check-docs-version.sh` und die Unit-Tests laufen lassen.
- **Regeln:** [CONTRIBUTING.md](../CONTRIBUTING.md) und [CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md).
- **Was automatisch läuft:** [docs/REPO_AUTOMATION.md](../docs/REPO_AUTOMATION.md).

## Lizenz

Tapwing ist **freie Open-Source-Software unter der MIT-Lizenz** ([LICENSE](../LICENSE)). Google ML Kit und Google Play services sind proprietär und unterliegen Googles Bedingungen; die historische Basis bis einschließlich Commit `299dc28b80e791e750cff20ff10694b031d6604e` steht zusätzlich unter Apache-2.0. Marke und Logo sind nicht mitlizenziert, siehe [TRADEMARKS.md](../TRADEMARKS.md).

---

<div align="center">

**Tapwing Keyboard** · freie Software (MIT) · gemacht fürs Tippen ohne Publikum

</div>
