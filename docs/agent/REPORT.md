# Tapwing 2.13.0 — Abschlussbericht (`docs/agent/REPORT.md`)

Stand: `2026-12-29` · Release: **`v2.13.0`** (`versionCode = 35`, Tag `v2.13.0` auf `main`) · Basis: `v2.12.1` (`29fdaa2`, `versionCode = 34`)

Play-Store-Rollout (geschlossener Test, ausschließlich Track **`alpha`**):
- `dry_run=true`: [`52604733475`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52604733475) — **`success`** (`14m44s`, inkl. 16-KB-ELF-Check & SLSA-Provenance-Attestation)
- Track `alpha` (`dry_run=false`): [`52607458350`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52607458350) — **`success`** (`4m27s`, Release-Tag `v2.13.0` erstellt)

---

## 1. Vorher / Nachher (frisch gemessen)

Quelle Basislinie: [`BASELINE.md`](BASELINE.md) (`29fdaa2`, `v2.12.1`). Quelle Abschlussmessung: Phase-6.1-`release-qa` auf `0201b94` (identischer App-Code wie `v2.13.0`, da `#562` nur Version/Docs/Changelogs aktualisiert).

| Metrik | Vorher (`2.12.1`) | Nachher (`2.13.0`) | Delta | Ziel / Bewertung |
| --- | ---: | ---: | ---: | --- |
| **DE WER** (`tatoeba_de_2000`, `n=2.000`) | `7,37 %` | **`6,72 %`** | `-0,65 pp` | Ziel `<= 6,8 %` **erreicht** |
| **DE Fehlkorrekturrate (FC)** | `0,1325 %` | **`0,1325 %`** | `0,00 pp` | `<= Basislinie` **erreicht** |
| **DE Top-1 / Top-3 / Savings** | `33,42 %` / `33,80 %` / `39,16 %` | **`33,94 %` / `34,20 %` / `39,26 %`** | `+0,52 / +0,40 / +0,10 pp` | verbessert |
| **DE Latenz `p50` / `p95`** | `0,042 / 0,417 ms` | **`0,043 / 0,352 ms`** | `-0,065 ms p95` | `< 20 ms` **erreicht** |
| **EN WER** (`tatoeba_en_2000`, `n=2.000`) | `5,30 %` | **`4,62 %`** | `-0,68 pp` | Ziel `<= 5,0 %` **erreicht** |
| **EN Fehlkorrekturrate (FC)** | `0,2055 %` | **`0,2055 %`** | `0,00 pp` | `<= Basislinie` **erreicht** |
| **EN Top-1 / Top-3 / Savings** | `28,24 %` / `28,75 %` / `39,09 %` | **`28,68 %` / `28,96 %` / `39,11 %`** | `+0,44 / +0,21 / +0,02 pp` | verbessert |
| **EN Latenz `p50` / `p95`** | `0,036 / 0,246 ms` | **`0,035 / 0,213 ms`** | `-0,033 ms p95` | `< 20 ms` **erreicht** |
| **Swipe `REAL_FUTO_DE` (Fused, `n=300`)** | `77,00 %` / `85,33 %` | **`77,00 %` / `85,33 %`** | `0,00 pp` | Basis gehalten (`+3 pp` offen) |
| **Swipe `REAL_FUTO_DE` `p50` / `p95`** | `12,63 / 14,64 ms` | **`4,98 / 6,70 ms`** | **`-7,94 ms p95` (`-54,2 %`)** | `<= 15 ms` **erreicht** |
| **Swipe `REAL_FUTO_EN` (Fused, `n=300`)** | `75,67 %` / `84,67 %` *(Doku v2.12; Track C gemessen `14,79 ms p95`)* | **`75,67 %` / `84,67 %`** | `0,00 pp` | Basis gehalten (`+3 pp` offen) |
| **Swipe `REAL_FUTO_EN` `p50` / `p95`** | `12,38 / 14,79 ms` *(Track C Basis `b7109b5`)* | **`4,93 / 6,69 ms`** | **`-8,10 ms p95` (`-54,8 %`)** | `<= 15 ms` **erreicht** |
| **Swipe Benchmark `N=426` (Clean/Noisy)** | `99,1 %` / `100,0 %` | **`99,1 %` / `100,0 %`** | `0,00 pp` | gehalten |
| **20.000-Anschläge-Soak (`ImeSoakTest`)** | *(neu in Spur A)* | **`0` Crashes, `p50 0,014 ms / p95 0,057 ms`** | neu | `< 16 ms` **erreicht** |
| **Unit-Tests `playDebug` / `fossDebug`** | `1.108` / `1.081` (`1` skip) | **`1.157`** (`1` skip) / **`1.130`** (`2` skip) | **`+49` / `+49` Tests** | `0` Failures, `0` Errors |
| **Lint Errors (4 Varianten)** | `0` (`78/78/76/76` warn) | **`0`** (`80/80/78/78` warn, `1` hint) | `0` Errors | **PASS** |
| **Kover Instruction / Branch / Line** | `71,14 %` / `56,69 %` / `73,03 %` | **`71,46 %` / `57,32 %` / `73,47 %`** | `+0,32 / +0,63 / +0,44 pp` | `koverVerify` **PASS** |
| **16-KB ELF Alignment (`play` / `foss`)** | `16` / `15` `.so` OK | **`16` / `15` `.so` OK** | — | **`16KB_ALIGN_OK`** |
| **Manifest & FOSS-Netzwerk-Audit** | `play` 9P/8C; `foss` 3P/6C | **`play` 9P/8C/8 Hosts; `foss` 3P/6C/`0` Hosts** | automatisiert in CI | **PASS** |
| **`app-play-release.aab`** | `63,333,713 B` (`60,40 MiB`) | **`63,222,647 B` (`60,29 MiB`)** | **`-111,066 B` (`-108,5 KiB`)** | reduziert |
| **`app-foss-release.aab`** | `56,332,693 B` (`53,72 MiB`) | **`56,189,423 B` (`53,59 MiB`)** | **`-143,270 B` (`-139,9 KiB`)** | reduziert |
| **`app-play-debug.apk` / `app-foss-debug.apk`** | `440,574,426 B` / `402,291,077 B` | **`440,525,903 B` / `402,258,938 B`** | `-48,5 KiB` / `-32,1 KiB` | reduziert |
| **Upgrade-Migration (`2.12.1 → 2.13.0`)** | — | **`10` Suites / `72` Tests PASS** | `0` Failures | kein Datenverlust |

---

## 2. Gemergte PRs (`#549`–`#562`)

| PR | Commit | Spur | Inhalt |
| ---: | --- | --- | --- |
| `#549` | `382ebcf` | Phase 0 | `BASELINE.md`, `OWNERSHIP.md`, `PROGRESS.md`, `DECISIONS.md`, `OWNER.md` |
| `#553` | `4249ec0` | Site | Vorbestehenden `LicenseConsistencyTest`-Fehler in `site/public/{,en/}index.html` behoben (`GPL-3.0-or-later`) |
| `#552` | `b7109b5` | Spur D (1/2) | Reproduzierbarer DE/EN-Diktat-Eval-Vergleich (`scripts/dictation-eval/benchmark_summary.py`, `engine_comparison.md`) |
| `#555` | `d751b30` | Spur C (1/2) | Vektorisiertes row-major `SKNN`-`GEMV` + CTC-Beam-Search-Optimierung (`p95` halbiert) |
| `#554` | `732b036` | Spur B | Root-Cause-Fix `d34df43` (3-teilige DE-Komposita), `SpaceRepair`/`packCanonical`-Härtung (`DE 6,72 %`, `EN 4,62 %`) |
| `#550` | `d675721` | Spur D (2/2) | `DictationDefaultsPolicy`, RAM-only Null-Textverlust-Entwürfe, RAM/Speicher-Modell-Empfehlung, pausierbare/verifizierte Downloads, Screen-Off-Unload |
| `#556` | `6df32a9` | Spur C (2/2) | `isLikelyAccidentalTapGlide`, Fix 1-Tap-Alternativen-Race, Top-8-Fusionspool, `SwipePreviewBigramAndUndoTest.FakeHost`-Sync |
| `#551` | `52d4c6f` | Spur A | Debug-`StrictMode`, Main-Thread-KeyStore/Disk-IO-Fixes (`VoiceSessionStartExt`, `CloudTransparencyLog`, `trigramCache`, `saveKey`/`warmCache`-Race), native Crash-Isolation, `ImeSoakTest` (20k) |
| `#557` | `4a4e0c3` | Spur E | Onboarding-200-%-Fix, KeyCap-Schrift-Clamp `<= 1,35x`, `Liquid Glass Light` WCAG-AA-Kontrast, Touch-Targets `48dp`/`36dp`, Floating-Double-Padding-Fix, Umlaut-Faltung in `SettingsCatalog.search` |
| `#558` | `1d92944` | Spur F (2a 1/2) | `scripts/check-flavor-network-audit.py` + CI-Gate + `FlavorNetworkAuditTest` + `SensitiveEditorEndToEndPrivacyTest` |
| `#559` | `3147a25` | Spur F (2a 2/2) | `SIZE_ANALYSIS.md`, `BLINDTEST.md` + `scripts/score_blindtest.py`, `PROGRESS.md` |
| `#560` | `038ac9b` | Spur F (2b) | Kaputten Link in `docs/dictation-benchmark.md` gefixt, `REPO_CLEANUP_INVENTORY.md` & `FLAVOR_PERMISSIONS_AND_COMPONENTS.md` aktualisiert |
| `#561` | `0201b94` | Coordinator | `#67`: `packaging.resources.excludes` (`-108,5 KiB` Play / `-139,9 KiB` FOSS) + `GeminiLiveDictation` `CLOUD_ENABLED`-Guard in `foss` |
| `#562` | `80f39f9` | Release | `version.properties` → `2.13.0` (`versionCode=35`), `sync-docs-version.sh`, `CHANGELOG.md`, DE/EN-Store- & Fastlane-Changelogs |

---

## 3. Nicht erreichte Ziele & ehrlich offene / blockierte Punkte

- **Swipe Top-1 `+3 pp`-Ziel (Spur C):** Mit den eingefrorenen `SKNN`-v1-Gewichten bleiben `REAL_FUTO_DE` (`77,00 %`) und `REAL_FUTO_EN` (`75,67 %`) auf Basislinie ohne Regression (kein lokales Modell-Retraining mit größerem lizenziertem Datensatz durchgeführt). ES/FR neural blieb korrekt deaktiviert (kein lizenzsauberer realer In-Repo-Datensatz mit `>= +5 pp`).
- **Akustische Audio-WER/RAM-Zahlen je Engine (Spur D):** In `scripts/dictation-eval/engine_comparison.md` ehrlich als `unmeasured` markiert (benötigt Modell-Downloads / Hardware-Audio).
- **Host-Emulator & API 29/37 (blockiert):** `tapwing-local-36` (`emulator 37.2.12.0`, `/home` auf `btrfs`) stürzte beim Start mit `SIGSEGV` ab; API-29-/37-Images fehlen lokal. Kaltstart, `dumpsys gfxinfo`, `dumpsys meminfo`, Macrobenchmark-Lauf und manuelle Emulator-QA bleiben daher lokal ungetestet. *Ausgleich:* GitHub Actions `R8 Release Smoke Test (emulator)` lief auf jedem Android-PR grün (`#550`, `#551`, `#554`, `#555`, `#556`, `#557`, `#561`).
- **Menschlicher Blindtest gegen Gboard:** Kit und Auswertungsskript sind fertig ([`BLINDTEST.md`](BLINDTEST.md), `scripts/score_blindtest.py`), Durchführung mit ≥ 5 Testpersonen ist offen.

---

## 4. Nächste Owner-Schritte (max. 10)

1. **Google Play Console (`alpha`):** Rollout von `2.13.0 (35)` im geschlossenen Test prüfen und die vorbereiteten Release Notes aus [`docs/play-store/STORE_LISTING_DE.md`](../play-store/STORE_LISTING_DE.md) (437 Z.) / [`STORE_LISTING_EN.md`](../play-store/STORE_LISTING_EN.md) (493 Z.) einfügen.
2. **Physische Geräte-QA:** Upgrade `2.12.1 → 2.13.0` auf mind. 2 OEMs (inkl. Honor Haptik, Gesten-/3-Button-Navigation, Fold/Querformat, 200 % Schrift, TalkBack) gegen [`docs/OWNER_TODO.md`](../OWNER_TODO.md) A01–A19 abnehmen.
3. **Blindtest gegen Gboard:** Mit ≥ 5 Personen gemäß [`BLINDTEST.md`](BLINDTEST.md) durchführen und mit `python3 scripts/score_blindtest.py` auswerten.
4. **Akustischer Diktat-Benchmark:** Echte DE/EN-Audio-Läufe (Common Voice / lokale Modelle) auf Testgerät mit `scripts/dictation-eval/run_acoustic_eval.py` nachmessen.
5. **Lokaler Emulator:** Android Emulator `37.2.12.0` / AVD-Config aktualisieren (bzw. API-29-Image installieren), um Macrobenchmark & `gfxinfo`/`meminfo` lokal zu messen.
6. **Rechtliche Prüfung:** CleverKeys-Modell-Status (`GPL-3.0` vs. `LICENSE-EXCEPTION.md`) klären ([`docs/OWNER_TODO.md`](../OWNER_TODO.md) §4).
7. **GitHub-CI-Einstellungen:** CodeQL (Kotlin `2.5.0`) & Dependency Review prüfen ([`docs/OWNER_TODO.md`](../OWNER_TODO.md) §6).
8. **Store-Freigaben vor Produktion:** Data Safety, IARC, Datenschutzerklärungs-URL und 12-Tester-/14-Tage-Gate abschließen (siehe [`docs/OWNER_TODO.md`](../OWNER_TODO.md) §3).
