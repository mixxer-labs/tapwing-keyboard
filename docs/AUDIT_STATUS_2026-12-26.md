# Tapwing Vollaudit — Statusprotokoll A01–A22 (2026-12-26)

**Audit-Referenz:** `main` @ `63251bf` (`2.11.1`, `versionCode = 31`)
**Arbeitsbranches (lokal, nicht gepusht, nicht gemerged):**
- **Wave A:** `fix/audit-wave-a-trust-and-haptics` (`006a9a7`, `67b7321`, `4163fa0`, `70a4bbd`, `5c4bbe7`)
- **Wave B:** `fix/audit-wave-b-release-and-manifest` (`a32c213`, `daccabe`, `9162cb6`)
- **Wave C/E:** `fix/audit-wave-ce-locales-and-cleanup` (`dbbbfbd`, `1fb5253`)
- **Wave D/F (aktueller HEAD):** `fix/audit-wave-df-benchmarks-and-emulator-qa` (`fe87d6e`, `82da39d`, `24349e4`, `3cfdcb8` + QA-Report-Commit)

> **Wichtige Einordnung:** Keine Produktionsfreigabe, kein Push auf `main`, keine PR-Erstellung und kein Play-Upload wurden ausgeführt. Ohne angeschlossene physische Android-Geräte und ohne Play-Console-Zugang bleiben Hardware- und Store-Nachweise ausdrücklich offen bzw. `BLOCKIERT`. Details zum API-36-Emulator- und R8-Lauf stehen in [QA_REPORT_2026-12-26_EMULATOR_WAVE_DF.md](QA_REPORT_2026-12-26_EMULATOR_WAVE_DF.md).

## Statusmatrix A01–A22

| ID | Prio | Thema | Status | Commit / Nachweis | Offene Folgeaktion |
| --- | :---: | --- | --- | --- | --- |
| **A01** | P0 | Android-Systemdiktat Fail-Closed | **PASS (JVM/Lint/R8-Smoke)** | `67b7321`, `A01VoicePrivacyFailClosedTest`, `ReleaseSmokeTest.waveACoreContractsSurviveReleaseMinification` (R8 5/5), `PRIVACY_POLICY.md`, `site/public/privacy.html` | Echten IME-Lauf ohne Modell auf Testgerät nachziehen. |
| **A02** | P0 | Vollbackup standardmäßig verschlüsselt & atomarer Restore | **PASS (JVM/Lint/R8-Smoke)** | `4163fa0`, `FullBackupArchiveCodecTest`, `FullBackupRestoreCoordinatorTest`, `ReleaseSmokeTest` (R8 5/5) | Echten SAF-Dialog (inkl. Cloud-Dateianbieter) auf Gerät testen. |
| **A03** | P0 | Android Auto Backup Consent-Reset & Doku-Abgleich | **PASS (JVM/Lint/R8-Smoke/Doku)** | `70a4bbd`, `RestoreConsentResetTest`, `ReleaseSmokeTest` (R8 5/5), `DATA_LIFECYCLE_MATRIX.md` | Echten Restore auf API 29/30 & 31+ Testinstallationen prüfen. |
| **A04** | P0 | Play-Release-Workflow gegen Drift/Race härten | **PASS (Workflow/Test)** | `daccabe`, `scripts/test_play_release_workflow.py` (6/6 OK, PyYAML OK) | Eigentümer prüft bestehenden offenen Release-PR `#497` & Draft `v2.11.2`; keinen doppelten Bump starten. |
| **A05** | P0 | Release-Kandidat als reale Rollout-Tastatur testen | **PASS (Emulator API 36 / R8 5/5), HARDWARE OFFEN** | `9162cb6`, `3cfdcb8` (test-only `app/proguard-release-smoke.pro` + XML-Gate in `release-smoke.yml`, `ReleaseSmokeTest` 5/5 auf API 36), Live-Smoke unveränderte Produktions-`proguard-rules.pro`: Play (100 MB, 16 `.so` `16KB_ALIGN_OK`, `WARM 171 ms`, 0 Crashes) & FOSS (90 MB, 15 `.so` `16KB_ALIGN_OK`, `WARM 153 ms`, 0 Crashes) | Physisches ARM64-Gerät mit 16-KB-Kernel + echte native Inferenz nachziehen. |
| **A06** | P0 | Play Console, Listing, Tester & Data Safety | **BLOCKIERT (Play Console)** | `DATA_SAFETY_AND_REVIEW.md` an `targetSdk = 37`, A01–A03 angepasst | Kein Play-Console-Zugang im Audit. Eigentümer prüft Track, 12-Tester/14-Tage-Gate, IARC, Icon (`#225`), Data Safety & Screenshots. |
| **A07** | P1 | Repräsentativer Diktat-Vergleich (Gboard / Rambler) | **BLOCKIERT (Audio/Hardware)** | `docs/dictation-vs-rambler.md` Provenienz-Notiz ergänzt; `scripts/dictation-eval` 9/9 Python-Tests OK; `DictationBenchmarkInstrumentedTest` erwartet `SKIP` ohne Corpus | Kein echtes Audio-Set/Gerät/Gboard-Rambler-Zugang. Gerätelauf nach §9 in `dictation-benchmark.md` ausführen. |
| **A08** | P1 | Editorwechsel & private Felder E2E | **PASS (Emulator API 36), HOST-APPS OFFEN** | `fe87d6e`, `EverydayKeyboardMatrixInstrumentedTest` (7/7 PASS auf API 36), `SensitiveEditorInstrumentedTest` (3/3 PASS auf API 36), `SettingsUiInstrumentedTest` (`3cfdcb8`, 1/1 PASS auf API 36) | Reale Host-Apps (WebView, Browser, Messenger, Docs) auf physischen OEM-Geräten abnehmen. |
| **A09** | P1 | Tippqualität lokal quantifizieren | **PASS (Lokal-Benchmark)** | `82da39d`, `TypingAndSwipeQualityBenchmarkTest`, `docs/TYPING_AND_SWIPE_BENCHMARK.md` (EN Typo-Treffer 6/6 = 100 %, Fehl-Autokorrekturen 0/8, Undo PASS, p50 = 0.306 ms, p95 = 4.108 ms) | Erweiterung auf größeres Korpus vor Aktivierung eines optionalen Reranker-Flags. |
| **A10** | P1 | Wischpfad (geometrisch vs. neural) | **PASS (Lokal-Benchmark)** | `82da39d`, `TypingAndSwipeQualityBenchmarkTest`, `docs/TYPING_AND_SWIPE_BENCHMARK.md` (geometrischer Pfad Top-1 = 31/40 = 77.5 %, Top-3 = 31/40 = 77.5 %, p50 = 0.451 ms, p95 = 1.775 ms) | Echte Touch-Sequenzen (Finger-up→Commit) auf physischem Gerät messen. |
| **A11** | P1 | Locale Capability Matrix & Test | **PASS** | `dbbbfbd`, `LOCALE_CAPABILITY_MATRIX.md`, `LocaleCapabilityMatrixTest` (OK) | Pseudo-Locale/RTL/200-%-Schrift visuell auf Gerät prüfen. |
| **A12** | P1 | Modelllebenszyklus & Dienste | **PASS (Fehler-Fixtures), PLAY-PACKS OFFEN** | `24349e4`, `ModelLifecycleFailureFixturesTest` (Downloadabbruch, wenig Speicher, beschädigtes Archiv) | Echte Play-Asset-Pack-Installation auf Gerät mit Store-Track prüfen. |
| **A13** | P1 | Energie & Latenz (IME + `:ai`) | **BLOCKIERT (Hardware)** | Baseline-Profile vorhanden; Emulator-Kalt/Warmstart Settings `171 ms` (Play) / `153 ms` (FOSS) | Messung gegen Gboard/Vorversion auf Mittelklasse/Low-RAM & Pixel/Samsung (PSS, CPU, Akku, Thermik). |
| **A14** | P1 | Material 3 & Barrierefreiheit | **BLOCKIERT (Hardware)** | Alle 9 UI-Locales ohne MissingTranslation; Lint 0 errors | TalkBack, Switch Access, 200 % Schrift, Querformat, Foldable/Tablet & #493/#494 auf Gerät prüfen. |
| **A15** | P1 | Play- vs. FOSS-Daten-/Rechte-Inventar | **PASS** | `a32c213`, `check-manifest-allowlist.py`, `test_manifest_allowlist.py` (4/4 OK), `FLAVOR_PERMISSIONS_AND_COMPONENTS.md`, Website aktualisiert | Bei neuen Dependencies Allowlist bewusst im PR prüfen. |
| **A16** | P1 | Sensible Daten über Lebenszyklus | **PASS (Doku + A01/A02/A03)** | `DATA_LIFECYCLE_MATRIX.md` deckt alle 6 Domänen und alle Kernfeatures ab | Crash-Recovery-Test für temporäre Dateien auf Gerät ergänzen. |
| **A17** | P2 | Große Zustandsmaschinen zerlegen | **OFFEN / P2 (bewusst zurückgestellt)** | Inventarisiert (`VoiceSessionCoordinator.kt`, `TextInputCoordinator.kt`) | Kleine getestete Extraktionen in separaten PRs nach Merge der Audit-Basis. |
| **A18** | P2 | Spezialhardware & optionale Fallbacks | **TEILWEISE (Matrix erstellt, HARDWARE OFFEN)** | `24349e4`, `docs/HARDWARE_CAPABILITY_MATRIX.md`; A21-Haptik-Fallback automatisiert | Stylus-Handwriting, 60/120 Hz & Geräte ohne AICore auf Hardware abnehmen. |
| **A19** | P2 | Reproduzierbarkeit & Lieferkette | **PASS (SBOM + Alignment + REUSE)** | `24349e4`, `scripts/generate-sbom.py` (35 Gradle-Libs, 21 gepinnte Modelle, 16 play `.so`, 15 foss `.so`), `scripts/test_sbom_and_screenshots.py`, `check-16kb-alignment.sh` (16/15 `.so` OK), `reuse lint` | Zweiten unabhängigen Build-Host-Vergleich im Release-Prozess prüfen. |
| **A20** | P2 | Betriebsdaten ohne Text-/Audiotelemetrie | **TEILWEISE (Doku erstellt, PLAY VITALS OFFEN)** | `24349e4`, `docs/OPERATIONS_AND_ROLLBACK.md`; Opt-in-Diagnose bleibt ohne Text/Audio | Android Vitals, ANR-/Crash-Monitoring & Rollback-Übung in Play Console prüfen. |
| **A21** | P1 | Honor-Haptik beim Tippen | **FIX VERIFIZIERT, HARDWARE OFFEN** | `006a9a7`, `RichHapticsEngineTest`, `RichHapticsPlayerTest`, `ReleaseSmokeTest` (R8 5/5) | Fühlbarer Test auf **Honor Magic 9 Pro Max** + zweitem OEM erforderlich (siehe Checkliste unten). |
| **A22** | P1 | Repository von vorn bis hinten aufräumen | **PASS (Inventar + Doku + Screenshot-Sync)** | `1fb5253`, `24349e4`, `REPO_CLEANUP_INVENTORY.md`, `scripts/check-screenshots-sync.sh` (18/18 identisch, keine Symlinks), `REPO_STRUCTURE.md`, `CONTRIBUTING.md`, `RELEASE_SETUP.md`, `site/public/*` | Keine getrackten Dateien ohne Freigabe gelöscht; optionale Bereinigungen warten auf Eigentümer-Go. |

## Gebündelte Eigentümer-Checkliste (nicht delegierbar)

1. **Honor Magic 9 Pro Max — A21 Haptik-Abnahme:**
   - Release-nahes Build von `fix/audit-wave-df-benchmarks-and-emulator-qa` (bzw. unveränderte Produktions-`proguard-rules.pro` APK) installieren (keine privaten Daten nötig).
   - Prüfen: App-Haptik **AN** + Android-System-Tastenhaptik **AN** → im echten Editor Buchstaben, Space, Enter, Backspace, Layer und *Vibration testen* spürbar.
   - Prüfen: App-Haptik **AUS** → still. App-Haptik **AN** + System-Tastenhaptik **AUS** → still.
   - Notieren: exakter Build/SHA, MagicOS-/Android-Version, Systemeinstellung, Ergebnis je Tastentyp + Vergleich auf einem zweiten OEM-Gerät.
2. **Release-PR `#497` & Draft `v2.11.2` (A04):**
   - Zustand in GitHub prüfen (kein doppelter `versionCode`-Bump).
   - Nach Merge der gewünschten Audit-PRs zuerst `play-store-release.yml` mit `dry_run = true`, `version_bump = none` testen.
3. **Google Play Console (A06 / A20):**
   - Paket `com.tapwing.keyboard`, Track-Status, 12-Tester/14-Tage-Nachweis, App Content, IARC, Privacy URL (`https://tapwing.pages.dev/privacy`), Data Safety (angepasst an `DATA_SAFETY_AND_REVIEW.md` + `DATA_LIFECYCLE_MATRIX.md`), sichtbares Icon (`#225`) und DE/EN-Screenshots prüfen.
4. **Echte Geräte- & Benchmark-Lanes (A05 / A07 / A08 / A13 / A14 / A18):**
   - API 29/30 Low-RAM (Direct Boot, Upgrade, Offline-Basis), API 36/37 Pixel/16-KB-ARM64-Kernel (native Inferenz + R8), OEM-Mittelklasse, Tablet/Foldable, TalkBack/200 % Schrift, sowie echtes akustisches DE/EN-Testset gegen Gboard/Rambler.
5. **Freigaben für Push / PRs / optionale Löschungen (A22):**
   - Push & PR-Erstellung der 4 lokalen Branches freigeben.
   - Siehe `docs/REPO_CLEANUP_INVENTORY.md` für optionale Bereinigungen (z. B. `fleurs_*.json`-Platzhalter nach echtem Lauf, `lint-baseline.xml`-Refresh mit 18 bereits behobenen Einträgen).

## Getrennte Abschlussbewertung

- **Umsetzung (technisch autonom lösbare Arbeit inkl. Emulator-R8-Fixes):** **fertig** (P2-Refactoring A17 bewusst in separaten PRs zurückgestellt)
- **Pflichtprüfungen (Emulator API 36 + R8 5/5 + Play/FOSS-Live-Smoke grün; physische Hardware, 16-KB-ARM64-Kernel, Play Console, echter Gboard/Rambler-Vergleich offen):** **teilweise abgeschlossen / Hardware & Store blockiert**
- **Öffentlicher Rollout:** **noch nicht empfehlbar** (erst nach A05-16-KB-ARM64-/A06-Play-Console-/A21-Honor-Abnahme und Prüfung von `#497`)
