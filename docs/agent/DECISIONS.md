# Autonomous Decisions Log (`docs/agent/DECISIONS.md`)

Chronologisches Protokoll autonomer Entscheidungen ab Phase 0.

---

## D0.1 — JDK-21-Toolchain & SDK-Pfade (`2026-12-29`)

- **Kontext:** System-Defaults zeigen ggf. nicht auf Temurin 21 / Android SDK.
- **Entscheidung:** Alle Gradle-, Java-, `adb`- und Emulator-Kommandos nutzen explizit `JAVA_HOME=/home/manuelblasaditsch/.local/share/jdks/temurin-21` (`openjdk 21.0.13.1`) und `ANDROID_HOME=/home/manuelblasaditsch/Android/sdk`. Keine Paketinstallationen.

## D0.2 — Manifest-Allowlist gegen Release-Manifeste prüfen (`2026-12-29`)

- **Kontext:** `python3 scripts/check-manifest-allowlist.py` prüft strikt die Produktions-Permissions und exportierten Komponenten. Auf `playDebug`/`fossDebug` fügt das Debug-Manifest erwartungsgemäß `DebugKeyboardMatrixActivity`, `DebugTestAutofillService`, `androidx.activity.ComponentActivity` und `.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` hinzu (`EXIT 1`).
- **Entscheidung:** Baseline-Gate gegen `merged_manifest/playRelease/...` und `merged_manifest/fossRelease/...` ausführen (`EXIT 0`), und das Verhalten für Debug-Manifeste in `BASELINE.md` dokumentieren.

## D0.3 — Beide Release-AABs im 16-KB-Check (`2026-12-29`)

- **Kontext:** `./scripts/check-16kb-alignment.sh` ohne Argumente prüft sowohl `app-play-release.aab` als auch `app-foss-release.aab` und baut ein fehlendes unsigned `fossRelease`-AAB automatisch.
- **Entscheidung:** Standardaufruf ohne Argumente belassen, damit die Phase-0-Baseline volle CI-Parität hat (`16` `.so` in `playRelease`, `15` `.so` in `fossRelease`) und beide AAB-Größen erfasst werden (`60.40 MiB` / `53.72 MiB`).

## D0.4 — Quality-Benchmarks mit `--rerun-tasks` (`2026-12-29`)

- **Kontext:** Nach der vollständigen Checkliste waren Test-Outputs im Gradle-Cache (`FROM-CACHE`), sodass ohne erneute Ausführung keine `STANDARD_OUT`-Metriken ausgegeben worden wären.
- **Entscheidung:** Die vier Phase-0-Benchmark-/Harness-Klassen mit `--rerun-tasks --info --no-daemon` ausgeführt, um echte Live-Werte von `29fdaa2` zu erfassen. Die Differenz DE WER `7.37%` vs. Doku `7.25%` (v2.12) wird unverändert berichtet (kein Verbiegen).

## D0.5 — Headless-Emulator `tapwing-local-36` nach 3 `SIGSEGV`-Versuchen als Blocker dokumentiert (`2026-12-29`)

- **Kontext:** `emulator 37.2.12.0` (`build_id 16428233`) stürzte unter `Linux 7.3.11-300.fc45.x86_64` (`/home` auf `btrfs`) in allen drei getesteten Konfigurationen mit `SIGSEGV` ab: (1) `-gpu swiftshader_indirect -no-snapshot-save`, (2) `-gpu swiftshader_indirect -no-snapshot-load -no-snapshot-save`, (3) `-gpu guest -no-snapshot-load -no-snapshot-save`.
- **Entscheidung:** Keine SDK-/System-Pakete eigenmächtig installieren oder Emulator-/AVD-Dateien des Hosts modifizieren. Stattdessen die exakten Fehlerbefunde in `BASELINE.md` und `OWNER.md` eintragen und Phase 0 ohne erfundene Emulator-Zahlen abschließen.

## D0.6 — Fehlende API-29- und API-37-System-Images (`2026-12-29`)

- **Kontext:** Unter `$ANDROID_HOME/system-images` ist ausschließlich `android-36/google_apis/x86_64` vorhanden.
- **Entscheidung:** Kein Download/Install ohne Freigabe (Regel: nichts installieren). In `OWNER.md` für Phase-6-QA (`API 29` und `API 36/37`) dokumentiert.

## D0.7 — Abgrenzung gemeinsamer Dateien in `OWNERSHIP.md` (`2026-12-29`)

- **Kontext:** Neben den expliziten Dateien aus dem Plan existieren Flavor-Implementierungen (`app/src/{play,foss}/java/...`), `util/CoroutineUtils.kt` und getrennte DataStore/Preferences-Dateien in `data/`.
- **Entscheidung:** Flavor-Kotlin-Dateien folgen ihrem Paket-Eigentümer; Flavor-Manifeste (`app/src/{play,foss}/AndroidManifest.xml`), `util/`, ProGuard-Regeln sowie Schema-/Migrationsänderungen an `TapwingPreferences*` / `StorageMigration.kt` bleiben exklusiv beim `@coordinator`.
