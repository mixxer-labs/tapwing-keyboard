# Eigentümer-Aufgaben (`docs/OWNER_TODO.md`)

Stand: `2026-12-28` · Konsolidiert aus `TAPWING_AUDIT_2026-12-27.md` sowie den archivierten/bereinigten Berichten (`AUDIT_STATUS_2026-12-26.md`, `CODE_REVIEW.md`, `QA_REPORT_2026-12-26*.md`)

> **Status:** Die autonomen Code-, Qualitäts-, Test-, Refactoring- und Cleanup-Aufgaben der Audit-Phasen 0–3 sind auf `main` abgeschlossen (`#503`–`#533`). Es verbleiben ausschließlich die unten aufgeführten Eigentümer-, Hardware-, Store- und CI-Aufgaben.

Diese Liste sammelt alle Punkte, die **nicht autonom durch den Coding-Agenten** abgeschlossen werden dürfen oder Hardware-, Zugangs- bzw. Rechtsprüfungen durch den Eigentümer erfordern.

## 0. Was ohne dich läuft (Stand 2026-12-31)

Diese Schritte brauchen **keine** Aktion mehr pro Release:

| Schritt | Läuft automatisch über | Nachweis |
| --- | --- | --- |
| Signatur der Release-AAB | `play-store-release.yml` mit den Secrets `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD` | Lauf vom 30.12. 09:34 (`success`) |
| Upload in den Play-Track `alpha` | `release-auto.yml` startet `play-store-release.yml` bei einem Release-Commit auf `main` | Läufe 28.–30.12. alle `success` |
| Deploy der Website | Cloudflare-Pages-Git-Integration auf jedem Merge nach `main` | `deploy-verify.yml` prüft die Live-Version |
| Prüfsummen, Attestierung, Release-Notes | derselbe Release-Lauf | GitHub-Release mit `SHA256SUMS.txt` und Sigstore |

**Nur der Play-Track `production` bleibt manuell.** Das ist eine bewusste Entscheidung, keine Lücke: `Play Store Release` mit `track=production` starten, wenn ein Alpha-Build sich bewährt hat.

## 0b. Zugangsdaten (eingerichtet, nur zur Übersicht)

Diese Repo-Secrets sind gesetzt und werden von den Workflows genutzt. Sie bleiben unverändert; Agenten lesen sie nie und ändern sie nie.

| Secret | Wofür |
| --- | --- |
| `PLAY_SERVICE_ACCOUNT_JSON` | Play-Upload über den Service Account (Release-Manager-Recht auf die App) |
| `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD` | Signatur der Release-AAB |
| `CLOUDFLARE_API_TOKEN` | IndexNow-Ping nach dem Deploy; optional für Deploys direkt aus Actions |

Bei einer Rotation bleiben die Namen gleich, damit die Workflows unverändert weiterlaufen. Der Produktions-Track wird weiterhin bewusst von Hand freigegeben (`Play Store Release` mit `track = production`).

---

## 1. Offene Release- & Branch-Entscheidungen (T0.1)

- **Offener Release-Branch / PR `#497` (`origin/chore/release-v2.11.2-c32`, Commit `2999b7e`):**
  - Bump auf `v2.11.2` (`versionCode = 32`).
  - Bewusst **nicht** autonom gemerged: Releases, Tags, Version-Bumps und Play-Uploads sind Sache des Eigentümers.
  - Vor einem Release: Zustand des Draft-Release `v2.11.2` prüfen, keinen doppelten `versionCode`-Bump auslösen und `play-store-release.yml` zuerst mit `dry_run = true`, `version_bump = none` testen.
- **Wave A / B / C / E / D / F:** Bereits auf `main` gemerged (`#498`, `#502`, `#500`, `#501`, Stand `eb76121`). Kein erneuter Merge erforderlich.

---

## 2. Physische Geräte-QA & Nutzer-Blindtest (Audit §7)

1. **Alltags-QA auf mindestens zwei echten Geräten:**
   - Tippen, Wischen, Diktat und Haptik auf mindestens zwei physischen Android-Geräten (unterschiedliche OEMs) prüfen.
   - **Honor Magic 9 Pro Max (A21 Haptik-Abnahme):**
     - Release-nahes Build mit unveränderter `proguard-rules.pro` installieren.
     - Prüfen: App-Haptik **AN** + System-Tastenhaptik **AN** → Buchstaben, Space, Enter, Backspace, Layer und *Vibration testen* fühlbar.
     - Prüfen: App-Haptik **AUS** → still; App-Haptik **AN** + System-Tastenhaptik **AUS** → still.
     - Exakten Build/SHA, MagicOS-/Android-Version und Ergebnis je Tastentyp dokumentieren.
2. **Blindtest gegen Gboard:**
   - Mindestens 5 Testpersonen tippen dieselben Sätze mit Tapwing und Gboard.
   - WPM und Fehlerquote vergleichen. Erst danach öffentlich „besser als“-Aussagen treffen.

---

## 3. Google Play Console & Rollout (A06 / A20)

- Paket `com.tapwing.keyboard`: Track-Status, 12-Tester-/14-Tage-Gate, App Content, IARC, Privacy-URL (`https://tapwing.pages.dev/privacy`), sichtbares Launcher-Icon (`#225`) und DE/EN-Screenshots prüfen.
- Data Safety gegen `docs/play-store/DATA_SAFETY_AND_REVIEW.md` und `docs/DATA_LIFECYCLE_MATRIX.md` abgleichen.
- Android Vitals, ANR-/Crash-Monitoring und Rollback-Übung gemäß `docs/OPERATIONS_AND_ROLLBACK.md` prüfen.
- Release `2.11.2` und folgende erst nach grüner Hardware- und Store-Prüfung freigeben.

---

## 4. Rechtliches / Lizenzen

- **CleverKeys-Swipe-Modell (T1.5):** Nicht übernommen. Mit der MIT-Lizenz entfällt der frühere GPL-Konflikt; eine Lizenzprüfung der Gewichte bleibt trotzdem sinnvoll, bevor sie gebündelt werden. Falls das Modell jemals evaluiert werden soll, vorab juristisch klären.

---

## 5. Übernommene offene Hardware-/Store-Punkte (früher A01–A22)

| ID | Thema | Was auf Hardware / im Store offen ist |
| --- | --- | --- |
| **A01** | Android-Systemdiktat Fail-Closed | Echten IME-Lauf ohne geladenes Modell auf physischem Testgerät nachziehen. |
| **A02** | Vollbackup verschlüsselt & Restore | Echten SAF-Dialog (inkl. Cloud-Dateianbieter) auf Gerät testen. |
| **A03** | Android Auto Backup Consent-Reset | Echten Restore auf API 29/30 und 31+ Testinstallationen prüfen. |
| **A05** | Release-Kandidat / 16-KB-Alignment | Physisches ARM64-Gerät mit 16-KB-Kernel und echte native Inferenz prüfen. |
| **A07** | Diktat-Benchmark vs. Gboard/Rambler | Repräsentatives akustisches DE/EN-Testset auf Gerät nach `docs/dictation-benchmark.md` §9 ausführen. |
| **A08** | Editorwechsel & private Felder | Reale Host-Apps (WebView, Browser, Messenger, Docs) auf OEM-Geräten abnehmen. |
| **A12** | Play-Asset-Packs | Echte Play-Asset-Pack-Installation auf Gerät mit Store-Track prüfen. |
| **A13** | Energie & Latenz (IME + `:ai`) | PSS, CPU, Akku und Thermik gegen Gboard/Vorversion auf Mittelklasse/Low-RAM sowie Pixel/Samsung messen; Baseline Profiles & Macrobenchmark (`imeOpenAndKeyPressFrames`) auf Zielgerät ausführen: `./gradlew :baselineprofile:connectedAndroidTest`. |
| **A14** | Material 3 & Barrierefreiheit | TalkBack, Switch Access, 200-%-Schrift, Querformat, Foldable/Tablet und Pseudo-Locale/RTL visuell auf Gerät prüfen; Instrumentation-Suite ausführen: `./gradlew :app:connectedPlayDebugAndroidTest`. |
| **A16** | Sensible Daten über Lebenszyklus | Crash-Recovery-Test für temporäre Dateien auf Gerät ergänzen. |
| **A18** | Spezialhardware & Fallbacks | Stylus-Handwriting, 60/120 Hz und Geräte ohne AICore auf Hardware abnehmen. |
| **A19** | Reproduzierbarkeit | Zweiten unabhängigen Build-Host-Vergleich im Release-Prozess prüfen. |

---

## 6. Offene GitHub-CI-/Scanner-Konfiguration (früher `CODE_REVIEW.md` §3)

- **`CodeQL Security Scan` (`.github/workflows/codeql.yml`):** Autobuild schlug bisher mit `KotlinVersionTooRecentError` fehl, da CodeQL Kotlin `2.5.0` noch nicht unterstützt. Nach CodeQL-Bundle-Update erneut testen; kein Toolchain-Downgrade. Übergangsweise sichern Android Lint (`abortOnError = true`), Unit-Tests und Dependabot-Alerts ab.
- **`Dependency Review` (`.github/workflows/dependency-review.yml`):** GitHub *Dependency graph* unter **Settings → Code security and analysis** aktivieren (Owner-Einstellung).
