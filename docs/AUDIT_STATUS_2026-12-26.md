# Tapwing Vollaudit — Statusprotokoll A01–A22 (2026-12-26)

**Audit-Referenz:** `main` @ `63251bf` (`2.11.1`, `versionCode = 31`)
**Arbeitsbranches (lokal, nicht gepusht, nicht gemerged):**
- **Wave A:** `fix/audit-wave-a-trust-and-haptics` (`006a9a7`, `67b7321`, `4163fa0`, `70a4bbd`, `5c4bbe7`)
- **Wave B:** `fix/audit-wave-b-release-and-manifest` (`a32c213`, `daccabe`, `9162cb6`)
- **Wave C/E:** `fix/audit-wave-ce-locales-and-cleanup` (`dbbbfbd` + Cleanup/Ledger-Commit)

> **Wichtige Einordnung:** Keine Produktionsfreigabe, kein Push auf `main`, keine PR-Erstellung und kein Play-Upload wurden ausgeführt. Ohne angeschlossene physische Android-Geräte und ohne Play-Console-Zugang bleiben Hardware- und Store-Nachweise ausdrücklich offen bzw. `BLOCKIERT`.

## Statusmatrix A01–A22

| ID | Prio | Thema | Status | Commit / Nachweis | Offene Folgeaktion |
| --- | :---: | --- | --- | --- | --- |
| **A01** | P0 | Android-Systemdiktat Fail-Closed | **PASS (JVM/Lint/R8-Vertrag)** | `67b7321`, `A01VoicePrivacyFailClosedTest`, `PRIVACY_POLICY.md`, `site/public/privacy.html` | Echten IME-Lauf ohne Modell auf Testgerät nachziehen. |
| **A02** | P0 | Vollbackup standardmäßig verschlüsselt & atomarer Restore | **PASS (JVM/Lint/R8-Vertrag)** | `4163fa0`, `FullBackupArchiveCodecTest`, `FullBackupRestoreCoordinatorTest` | Echten SAF-Dialog (inkl. Cloud-Dateianbieter) auf Gerät testen. |
| **A03** | P0 | Android Auto Backup Consent-Reset & Doku-Abgleich | **PASS (JVM/Lint/Doku)** | `70a4bbd`, `RestoreConsentResetTest`, `DATA_LIFECYCLE_MATRIX.md` | Echten Restore auf API 29/30 & 31+ Testinstallationen prüfen. |
| **A04** | P0 | Play-Release-Workflow gegen Drift/Race härten | **PASS (Workflow/Test)** | `daccabe`, `scripts/test_play_release_workflow.py` (6/6 OK, PyYAML OK) | Eigentümer prüft bestehenden offenen Release-PR `#497` & Draft `v2.11.2`; keinen doppelten Bump starten. |
| **A05** | P0 | Release-Kandidat als reale Rollout-Tastatur testen | **FIX VERIFIZIERT, HARDWARE OFFEN** | `9162cb6`, `release-smoke.yml` erweitert, `ReleaseSmokeTest.kt` erweitert, `assemblePlayDebugAndroidTest` OK | R8-Smoke + native Inferenz + 16-KB-Split auf echtem ARM64-Gerät/16-KB-Emulator ausführen. |
| **A06** | P0 | Play Console, Listing, Tester & Data Safety | **BLOCKIERT** | `DATA_SAFETY_AND_REVIEW.md` an `targetSdk = 37`, A01–A03 angepasst | Kein Play-Console-Zugang im Audit. Eigentümer prüft Track, 12-Tester/14-Tage-Gate, IARC, Icon (`#225`), Data Safety & Screenshots. |
| **A07** | P1 | Repräsentativer Diktat-Vergleich (Gboard / Rambler) | **BLOCKIERT** | `docs/dictation-vs-rambler.md` Provenienz-Notiz ergänzt; `scripts/dictation-eval` 9/9 Python-Tests OK | Kein echtes Audio-Set/Gerät/Gboard-Rambler-Zugang. Gerätelauf nach §9 in `dictation-benchmark.md` ausführen. |
| **A08** | P1 | Editorwechsel & private Felder E2E | **BLOCKIERT (Hardware/Host-Apps)** | Bestehende Guards verifiziert; keine neuen Lecks im Code | E2E-Matrix über EditText, Compose, WebView, Browser, Messenger, Docs & begrenzte `InputConnection` auf Testgerät ausführen. |
| **A09** | P1 | Tippqualität lokal quantifizieren | **OFFEN / NÄCHSTE WELLE** | `StaticNgramStore` aktiv; `microRerankerProvider` bleibt bewusst `null` | Synthetisches DE/EN-Benchmark vor möglicher Flag-Aktivierung des Rerankers. |
| **A10** | P1 | Wischpfad (geometrisch vs. neural) | **OFFEN / NÄCHSTE WELLE** | Inventarisiert in `REPO_CLEANUP_INVENTORY.md` | Echte Touch-Sequenzen (Top-1/Top-3, p95 Finger-up→Commit) auf Gerät messen. |
| **A11** | P1 | Locale Capability Matrix & Test | **PASS** | `dbbbfbd`, `LOCALE_CAPABILITY_MATRIX.md`, `LocaleCapabilityMatrixTest` (OK) | Pseudo-Locale/RTL/200-%-Schrift visuell auf Gerät prüfen. |
| **A12** | P1 | Modelllebenszyklus & Dienste | **OFFEN / NÄCHSTE WELLE** | Play-Asset-Packs optional/off; Größen-/SHA-256-Prüfung aktiv | Fixtures für Downloadabbruch, wenig Speicher & beschädigtes Archiv ausbauen; echte Play-Pack-Installation prüfen. |
| **A13** | P1 | Energie & Latenz (IME + `:ai`) | **BLOCKIERT (Hardware)** | Baseline-Profile vorhanden | Messung gegen Gboard/Vorversion auf Mittelklasse/Low-RAM & Pixel/Samsung (PSS, CPU, Akku, Thermik). |
| **A14** | P1 | Material 3 & Barrierefreiheit | **BLOCKIERT (Hardware)** | Alle 9 UI-Locales ohne MissingTranslation; Lint 0 errors | TalkBack, Switch Access, 200 % Schrift, Querformat, Foldable/Tablet & #493/#494 auf Gerät prüfen. |
| **A15** | P1 | Play- vs. FOSS-Daten-/Rechte-Inventar | **PASS** | `a32c213`, `check-manifest-allowlist.py`, `test_manifest_allowlist.py` (4/4 OK), `FLAVOR_PERMISSIONS_AND_COMPONENTS.md`, Website aktualisiert | Bei neuen Dependencies Allowlist bewusst im PR prüfen. |
| **A16** | P1 | Sensible Daten über Lebenszyklus | **PASS (Doku + A01/A02/A03)** | `DATA_LIFECYCLE_MATRIX.md` deckt alle 6 Domänen und alle Kernfeatures ab | Crash-Recovery-Test für temporäre Dateien auf Gerät ergänzen. |
| **A17** | P2 | Große Zustandsmaschinen zerlegen | **OFFEN / P2** | Inventarisiert (`VoiceSessionCoordinator.kt`, `TextInputCoordinator.kt`) | Kleine getestete Extraktionen in separaten PRs nach stabiler Basis. |
| **A18** | P2 | Spezialhardware & optionale Fallbacks | **BLOCKIERT (Hardware)** | A21-Haptik-Fallback automatisiert | Stylus-Handwriting, 60/120 Hz & Geräte ohne AICore auf Hardware abnehmen. |
| **A19** | P2 | Reproduzierbarkeit & Lieferkette | **OFFEN / P2** | `check-16kb-alignment.sh` (16/15 `.so` OK), `reuse lint` (671/671 OK) | Zweiten unabhängigen Build-Vergleich + SBOM pro Flavor ergänzen. |
| **A20** | P2 | Betriebsdaten ohne Text-/Audiotelemetrie | **BLOCKIERT (Play Vitals)** | Opt-in-Diagnose-Konzept bleibt ohne Text/Audio | Android Vitals, ANR-/Crash-Monitoring & Rollback-Plan in Play Console prüfen. |
| **A21** | P1 | Honor-Haptik beim Tippen | **FIX VERIFIZIERT, HARDWARE OFFEN** | `006a9a7`, `RichHapticsEngineTest`, `RichHapticsPlayerTest` (System-Standard, exakte Primitivprüfung, einfacher Fallback, Test-Button) | Fühlbarer Test auf **Honor Magic 9 Pro Max** + zweitem OEM erforderlich (siehe Checkliste unten). |
| **A22** | P1 | Repository von vorn bis hinten aufräumen | **PASS (Inventar + Doku/Website)** | `REPO_CLEANUP_INVENTORY.md`; `REPO_STRUCTURE.md`, `CONTRIBUTING.md`, `RELEASE_SETUP.md`, `dictation-vs-rambler.md`, `site/public/*` bereinigt | Keine getrackten Dateien ohne Freigabe gelöscht; optionale Bereinigungen warten auf Eigentümer-Go. |

## Gebündelte Eigentümer-Checkliste (nicht delegierbar)

1. **Honor Magic 9 Pro Max — A21 Haptik-Abnahme:**
   - Release-nahes Build von `fix/audit-wave-b-release-and-manifest` installieren (keine privaten Daten nötig).
   - Prüfen: App-Haptik **AN** + Android-System-Tastenhaptik **AN** → im echten Editor Buchstaben, Space, Enter, Backspace, Layer und *Vibration testen* spürbar.
   - Prüfen: App-Haptik **AUS** → still. App-Haptik **AN** + System-Tastenhaptik **AUS** → still.
   - Notieren: exakter Build/SHA, MagicOS-/Android-Version, Systemeinstellung, Ergebnis je Tastentyp + Vergleich auf einem zweiten OEM-Gerät.
2. **Release-PR `#497` & Draft `v2.11.2` (A04):**
   - Zustand in GitHub prüfen (kein doppelter `versionCode`-Bump).
   - Nach Merge der gewünschten Audit-PRs zuerst `play-store-release.yml` mit `dry_run = true`, `version_bump = none` testen.
3. **Google Play Console (A06 / A20):**
   - Paket `com.tapwing.keyboard`, Track-Status, 12-Tester/14-Tage-Nachweis, App Content, IARC, Privacy URL (`https://tapwing.pages.dev/privacy`), Data Safety (angepasst an `DATA_SAFETY_AND_REVIEW.md` + `DATA_LIFECYCLE_MATRIX.md`), sichtbares Icon (`#225`) und DE/EN-Screenshots prüfen.
4. **Echte Geräte- & Benchmark-Lanes (A05 / A07 / A08 / A13 / A14 / A18):**
   - API 29/30 Low-RAM (Direct Boot, Upgrade, Offline-Basis), API 36/37 Pixel/16-KB-Split (native Inferenz + R8), OEM-Mittelklasse, Tablet/Foldable, TalkBack/200 % Schrift, sowie echtes akustisches DE/EN-Testset gegen Gboard/Rambler.
5. **Freigaben für optionale Löschungen/Aufräum-PRs (A22):**
   - Siehe `docs/REPO_CLEANUP_INVENTORY.md` (z. B. `fleurs_*.json`-Platzhalter nach echtem Lauf, `lint-baseline.xml`-Refresh, Screenshot-Sync-Skript).

## Getrennte Abschlussbewertung

- **Umsetzung (technisch autonom lösbare Wave A/B/C/E-Arbeit):** **fertig** (Wave C/D-Gerätebenchmarks, A09/A10-Messungen & P2-Refactorings offen)
- **Pflichtprüfungen (Hardware, R8-Gerätelauf, Play Console, echter Gboard-Vergleich):** **offen / teilweise blockiert**
- **Öffentlicher Rollout:** **noch nicht empfehlbar** (erst nach A05/A06/A21-Hardwareabnahme und Prüfung von `#497`)
