# Repository Cleanup Inventory (A22)

**Stand:** `2026-12-26` · Basis: `main` @ `63251bf`, Wave A (`5c4bbe7`), Wave B (`9162cb6`), Wave C/E (`fix/audit-wave-ce-locales-and-cleanup`).

> **Sicherheitsregel:** In diesem Audit wurden **keine getrackten Dateien gelöscht**. Alle Löschkandidaten sind als `entfernen (wartet auf Freigabe)` oder `archivieren` markiert.

## Inventar nach Bereich

| Bereich / Pfad | Referenzen & Befund | Entscheidung | Begründung |
| --- | --- | --- | --- |
| `app/src/main/`, `app/src/play/`, `app/src/foss/` | Zwei produktive Auslieferungsvarianten (`play`, `foss`); Manifeste über `scripts/check-manifest-allowlist.py` geprüft. | **behalten** | Aktive Kernmodule; `foss` trennt Netzwerkberechtigungen sauber ab. |
| `app/src/main/AndroidManifest.xml`, `app/src/play/AndroidManifest.xml`, `app/src/foss/AndroidManifest.xml` | Alle exportierten Komponenten & Permissions inventarisiert in [`FLAVOR_PERMISSIONS_AND_COMPONENTS.md`](FLAVOR_PERMISSIONS_AND_COMPONENTS.md). | **behalten** | Durch CI-Allowlist gegen Drift abgesichert. |
| `app/src/main/java/.../dictionary/NeuralSwipeDecoder.kt` | Im Produktionspfad von `TextInputCoordinator.kt` nicht instanziiert (nur geometrisches `SwipeGestureDecoder.decodeSwipe` aktiv). | **behalten (experimental)** / später **verbinden** | Nur anschließen, wenn gehaltener A10-Touch-Datensatz Verbesserung ohne Latenz-/RAM-Regression belegt. |
| `app/src/main/java/.../dictionary/SknnSwipeModelRunner.kt` | Im Produktionspfad nicht instanziiert; nur unit-testbar. | **behalten (experimental)** / später **verbinden** | Gleiche A10-Evidenzschwelle wie `NeuralSwipeDecoder`. |
| `app/src/main/java/.../ime/TextInputCoordinator.kt` (`microRerankerProvider`) | Optional, standardmäßig `null` in Produktverdrahtung (`TapwingInputMethodService.kt`). | **behalten (flag-gated)** / später **verbinden** | Erst nach quantifiziertem A09-Tippvergleich (DE/EN) hinter Flag aktivieren. |
| `app/src/main/java/.../voice/VoiceSessionCoordinator.kt` (>3.200 Z.), `ime/TextInputCoordinator.kt` (~2.390 Z.) | Große Zustandsmaschinen (A17). | **schrittweise zerlegen (P2)** | Keine Großrefactorings vor stabiler Basis; je PR eine enge Grenze extrahieren. |
| `app/src/main/assets/layouts/*.json` (30 Dateien) | 15 in `allTypingLocales`, 14 in `additionalLayoutLocales`, 2 Alternate (`colemak`, `dvorak`). | **behalten** | Getestet durch `LocaleCapabilityMatrixTest.kt` und dokumentiert in [`LOCALE_CAPABILITY_MATRIX.md`](LOCALE_CAPABILITY_MATRIX.md). |
| `app/src/main/assets/dictionaries/*.tsv.gz` (13), `ngrams/*.tsv.gz` (2) | Alle 13 decken `allTypingLocales` ab; N-Grams decken `de`, `en` ab. | **behalten** | Durch `LocaleCapabilityMatrixTest.kt` abgesichert. |
| `app/src/main/res/values-{de,es,fr,it,nl,pl,pt,tr}/strings.xml` | 8 Übersetzungen + Default `values/` (`en`); `ru`, `uk`, `ar`, `el` nutzen EN-Fallback. | **behalten** | Wave-A-Strings in allen 9 UI-Locales vollständig; `lint*` 0 errors. |
| `docs/REPO_STRUCTURE.md` | Enthielt veralteten `Site-Deploy`-Verweis unter `.github/workflows/`. | **aktualisiert (behalten)** | Korrigiert auf Cloudflare Pages + Verweise auf neue Audit-Matrizen. |
| `CONTRIBUTING.md` | Enthielt veraltete Verweise auf `Sync Docs & Version`-Bot und `Deploy Website`-Workers-Workflow. | **aktualisiert (behalten)** | Korrigiert auf PR-basierten Sync und Cloudflare Pages. |
| `docs/play-store/RELEASE_SETUP.md` | Empfahl nicht vorhandene `release-launcher.html` und PAT-Speicherung im Browser. | **aktualisiert (behalten)** | Ersetzt durch `play-store-release.yml` (`dry_run = true`, `version_bump = none`). |
| `docs/dictation-vs-rambler.md` | Leitete Vergleich aus bytegleichen `fleurs_*.json` ab. | **aktualisiert (archivieren / historisch)** | Datierter Provenienz-Hinweis ergänzt (`2026-12-06` / Notiz `2026-12-26`). |
| `scripts/dictation-eval/fleurs_baseline.json` & `fleurs_after.json` | Byteidentisch (`SKIPPED_NO_API_KEY_OR_WAV_MANIFEST`). | **behalten als Placeholder** (oder nach echtem Lauf **archivieren/entfernen (wartet auf Freigabe)**) | Keine echte Messung; bis zum ersten echten FLEURS-Gerätelauf nicht als Verbesserung zitieren. |
| `docs/screenshots/*`, `site/public/assets/screenshots/*`, `fastlane/metadata/android/{de-DE,en-US}/images/phoneScreenshots/*` | Bytegleiche Duplikate (z. B. `diktat.jpg` SHA-256 `61e412e9...` an 4 Orten). | **generieren (Sync-Skript statt Symlink)** | Kanonische Quelle `docs/screenshots/` beibehalten; keinen blinden Symlink zwischen Pages/Fastlane setzen. |
| `docs/QA_REPORT_2026-12-26.md` | Historischer Emulator-QA-Bericht für `bcd2c8a` (älter als #493/#494). | **behalten (archivieren / historisch)** | Wichtige Audit-Historie; nicht als Beleg für aktuellen SHA verwenden. |
| `.github/workflows/ci.yml` | Nutzte Inline-FOSS-only-Python-Check. | **aktualisiert (behalten)** | Ersetzt durch `scripts/check-manifest-allowlist.py` für beide Flavors (`play` + `foss`). |
| `.github/workflows/play-store-release.yml` | Fehlende Concurrency, `actions: write`, `git push -f`, `--clobber`, kein Conflict-Check. | **aktualisiert (behalten)** | In A04 gehärtet; alle 5 Signing-/Play-Secrets unverändert. |
| `.github/workflows/release-smoke.yml` | Trigger zu eng (normale Kotlin-/Manifest-Änderungen ausgelassen). | **aktualisiert (behalten)** | Erweitert auf `app/src/{main,play,foss}/**` (A05). |
| `site/public/{index.html,en/index.html,llms.txt,llms-full.txt}` | F-Droid-Texte erwähnten nur ML Kit statt des separaten FOSS-Builds; `llms.txt` beschrieb noch automatischen System-Fallback. | **aktualisiert (behalten)** | Präzisiert auf Play vs. FOSS + Fail-Closed-System-Fallback (A01/A15). |
| `LICENSE`, `LICENSE-EXCEPTION.md`, `TRADEMARKS.md`, `NOTICE*`, `REUSE.toml`, `scripts/verify-reproducible-build.sh`, `scripts/check-16kb-alignment.sh` | Lizenz-, Marken- und Integritätsbasis. | **behalten** | Darf durch Cleanup nicht verändert oder entfernt werden. |
| `app/lint-baseline.xml` | Lint meldet 3 (Debug/Release) bzw. 18 (lintVital) bereits behobene Baseline-Einträge. | **später bereinigen (wartet auf Freigabe)** | Keine Eile; nach Wave C/D gezielt per `updateLintBaseline` gegen Review bereinigen. |
| `app/src/androidTest/java/.../ReleaseSmokeTest.kt` | Enthält `createAndroidComposeRule` Deprecation-Warnungen (nur Warnung). | **behalten (später migrieren)** | Funktioniert; Wave-A-R8-Vertragstest ergänzt (A05). |

## Bewusst beibehaltene Reste / Nächste Aufräumschritte
- Keine getrackten Dateien ohne ausdrückliche Freigabe gelöscht.
- Optionales Sync-Skript für `docs/screenshots/` → `site/public/assets/screenshots/` & `fastlane/.../phoneScreenshots/` kann als kleiner Folge-PR erstellt werden.
- Für `fleurs_baseline.json` / `fleurs_after.json` nach echtem akustischem Gerätelauf entscheiden, ob die Platzhalter entfernt oder in `docs/archive/` verschoben werden.
