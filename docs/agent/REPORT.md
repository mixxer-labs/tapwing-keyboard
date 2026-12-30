# Tapwing 2.14.0 — Abschlussbericht (`docs/agent/REPORT.md`)

Stand: `2026-12-30` · Release: **`v2.14.0`** (`versionCode = 36`, Tag `v2.14.0` auf `e493c05`) · Basis: `v2.13.0` (`versionCode = 35`)

Play-Store-Rollout (geschlossener Test, ausschließlich Track **`alpha`**) & GitHub Release:
- `dry_run=true`: [`52709217484`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52709217484) — **`success`** (`23m23s`, inkl. Tests, Lint, Kover, 16-KB-ELF-Check & SLSA-Provenance)
- Track `alpha` (`dry_run=false`): [`52712860721`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52712860721) — **`success`** (`2m09s`, Tag `v2.14.0` exakt auf `e493c0578e118170ac67e41ceae999f6eb117f96`)
- GitHub Release: [`v2.14.0`](https://github.com/mixxermannipro/tapwing-keyboard/releases/tag/v2.14.0) (nicht-draft, `Tapwing-v2.14.0-release.apk` `75,205,498 B`, `Tapwing-v2.14.0-foss-release.apk` `64,606,684 B`, `SHA256SUMS.txt`)

---

## 1. Vorher / Nachher (`v2.13.0` → `v2.14.0`)

| Metrik | Vorher (`v2.13.0`) | Nachher (`v2.14.0`) | Delta |
| --- | ---: | ---: | ---: |
| **Sichtbare lokale Modelle (`allModels` + Moonshine)** | `19` + `13` (`32`) | **`3`** (`+ 2` unsichtbare Infra) | **`-29` Modelle (`-90,6 %`)** |
| **Cloud-Anbieter (`play` Programm-Hosts)** | `8` Hosts (div. Anbieter) | **`5` Hosts** (nur **Gemini & Groq**) | **`-3` Hosts** (`foss`: **`0`**) |
| **Sichtbare `MinimalToggleRow`-Schalter** | `54` (`55` inkl. Def.) | **`20`** (davon `4` Erweitert) | **`-34` (`-63,0 %`)** |
| **Einstellungsbereiche / Onboarding-Schritte** | > 6 Bereiche | **`5` Bereiche / `3` Schritte** | Ziel erfüllt |
| **`app-play-release.aab`** | `63,222,586 B` (`60,29 MiB`) | **`50,176,493 B` (`47,85 MiB`)** | **`-12,44 MiB` (`-20,6 %`)** |
| **`app-foss-release.aab`** | `56,189,375 B` (`53,59 MiB`) | **`43,152,211 B` (`41,15 MiB`)** | **`-12,43 MiB` (`-23,2 %`)** |
| **`app-play-debug.apk`** | `420,12 MiB` | **`~288 MiB`** | **`~-132 MiB`** |
| **Native `.so`-Libs (`play` / `foss`, 16 KB)** | `16` / `15` `.so` OK | **`8` / `7` `.so` OK** | **0 Llamatik/Whisper-Libs** |
| **`app/src/main` Kotlin-Dateien / LOC** | `300` / `94,595` | **`297` / `91,189`** | **`-3` Dateien / `-3,406` LOC** |
| **Lint-Warnungen (`playDebug` / `playRelease`)** | `179` (`0` Errors) | **`79` Debug / `77` Release** (`0` Errors) | **`-100` / `-102` Warnungen** |
| **Unit-Tests `playDebug` / `fossDebug`** | `1,157` / `1,130` | **`1,164`** (`1` skip) / **`1,137`** (`3` skip) | `+7` / `+7` Tests |
| **Kover Instruction / Branch / Line** | `71,46 %` / `57,32 %` / `73,47 %` | **`71,90 %` / `57,76 %` / `73,46 %`** | `+0,44 / +0,44 / -0,01 pp` |
| **Speicher `TOTAL PSS` (0 Modelle, HONOR `WKL-AN20`)** | `324,3 MiB` (Debug) | **`145,7 MiB`** (R8 `-PtapwingTestBuild=true`) | **`-55,1 %`** |
| **`gfxinfo` Janky Frames (HONOR `WKL-AN20`, 120 Hz)** | `30,50 %` / `p95 129 ms` (Debug) | **`6,07 %` / `p50 5 ms` / `p95 19 ms`** (R8 isoliert) | **`92,88 %` ≤ `16 ms`** |
| **Kaltstart `SettingsActivity` (Median)** | `356 ms` (Debug) | **`429 ms`** (R8 `speed-profile`) | gemessen |
| **DE WER / FC (`tatoeba_de_2000`)** | `6,72 %` / `0,1325 %` | **`6,72 %` / `0,1325 %`** | gehalten |
| **EN WER / FC (`tatoeba_en_2000`)** | `4,62 %` / `0,2055 %` | **`4,62 %` (`0.04623980`) / `0,2055 %`** | gerundet gehalten |
| **Swipe Top-1 DE / EN (`REAL_FUTO`)** | `77,00 %` / `75,67 %` | **`77,00 %` (`6,86 ms`) / `75,67 %` (`7,29 ms`)** | gehalten |
| **20k-Soak (`ImeSoakTest`)** | `p95 = 0,057 ms` | **`p95 = 0,0666 ms`** | `< 16 ms` **PASS** |

---

## 2. Entfernte Bestandteile mit Begründung

- **Llamatik (`llama.cpp` + `whisper.cpp`, `-12,4 MiB` AAB), `LocalLlmEngine.kt`, `MoonshineOnnxEngine.kt`, alle GGUF-LLMs, lokale Whisper-Varianten, Parakeet v3/v2, Canary, Nemotron, Zipformer, Gemma 4 E4B (`#567`):** Reduktion von 32 unübersichtlichen Downloads auf genau 3 kuratierte Modelle (Parakeet Ultra int8 Standard, FastConformer DE int8 kompakt, Gemma 4 E2B LiteRT-LM CPU-only für explizite Schreibhilfe). Migration erfolgt sicher ohne stilles Löschen von Altdateien.
- **OpenRouter, xAI, OpenAI-kompatible / eigene Endpunkte & Cloud-Modelllisten (`#566`):** Cloud auf **Gemini** und **Groq** (standardmäßig aus unter „Erweitert“) reduziert; weniger Angriffsfläche (`play` `8 → 5` Hosts).
- **34 `MinimalToggleRow`-Schalter (`#568`):** Auf 20 sichtbare Schalter in 5 Bereichen und 3 Onboarding-Schritte vereinfacht; alle `TapwingPrefs`-Defaults und `SettingsBackupCodec`-Kompatibilität bleiben erhalten.
- **99 ungenutzte `<string>`-Namen (`870` XML-Einträge) & leere `strings_shortcuts.xml` (`#570`, `#571`):** Bereinigt (`UnusedResources = 0`, `StringFormatCount = 0`).

---

## 3. Gemergte PRs (`v2.14.0`)

| PR | Commit | Bereich |
| ---: | --- | --- |
| `#564` | `c29ed5a` | Phase 0: Geräte-Basislinie (`BASELINE.md`) & Inventar |
| `#565` | `46a8359` | Fix: `EmojiPanel` Browse-UI (`#522`-Regression) + `EmojiPanelInstrumentedTest` |
| `#566` | `28ac7c1` | Spur A (1/2): Cloud auf Gemini & Groq reduziert (`play` `8 → 5` Hosts) |
| `#567` | `37c2960` | Spur A (2/2): 3 lokale Modelle, Llamatik/Moonshine weg, Migration & Ultra-Hash |
| `#568` | `d9b180a` | Spur B: `54 → 20` Schalter, 5 Bereiche, 3 Onboarding-Schritte, Sub-Panel-Footer-Spacer |
| `#570` | `4eb793d` | Spur D: 99 ungenutzte Strings (`870` Einträge) & 5 veraltete Doku-Stellen bereinigt |
| `#569` | `c481663` | Spur C: Einheitliches 3-Feder-Motion-System (`TapwingMotion`, `TapwingMotionTest`) |
| `#571` | `0818007` | Polish: `ANIMATOR_DURATION_SCALE <= 0f`, leere `strings_shortcuts.xml`, `D14.8`/`D14.9` |
| `#572` | `e493c05` | Release Bump `v2.14.0` (`versionCode = 36`), Docs/Site/Changelogs DE & EN |

---

## 4. Testmatrix-Ergebnis & ehrlich offene Punkte

Vollständige Übersicht: [`TESTMATRIX.md`](TESTMATRIX.md).
- **25/25** Instrumentation-Tests auf HONOR `WKL-AN20` bestanden (`17.452 s`).
- **500** Monkey-Events (nur `.debug`) ohne Crash/ANR; **8/8** frische Screenshots (inkl. Hell/Dunkel/200 % Schriftgröße/`?123`/Emoji/Clipboard/Tools) geprüft und sauber.
- **Ehrlich offen / Einschränkungen:**
  1. **Echtes Mikrofon-Diktat:** Nicht automatisiert besprechbar — bitte kurz selbst testen (ruhig & laut, DE/EN/Kurzsätze).
  2. **120-Hz-`gfxinfo`-Abnahme:** Im isolierten R8-Lauf (`SettingsActivity` statisch auf `"zzzz"`, selbe PID) wurden `6,07 %` Janky Frames (`8,33 ms`-Budget) und `p95 = 19 ms` (`92,88 %` ≤ `16 ms`, `p50 = 5 ms`, `GPU p95 = 7 ms`) gemessen — knapp über dem `5 %`-/`16 ms`-Ziel bei 120 Hz.
  3. **Baseline Profile:** `BaselineProfileGenerator.kt` ist fest auf `com.tapwing.keyboard` (Produktiv-App!) verdrahtet und wurde aus Schutzgründen nicht gegen das Alltagsgerät ausgeführt; die kuratierten Dateien `baseline-prof.txt` / `startup-prof.txt` bleiben erhalten.
  4. **Exakte EN-Metriken:** `tatoeba_en_2000` liegt bei `WER = 0.04623980` (`+0,0040 pp` über `4,6200 %`) und `FC = 0.00205510` (`+0,00001 pp`) — gerundet exakt auf Basislinie (`4,62 %` / `0,2055 %`).
  5. **Gemma 4 E2B Hardware:** NPU/GPU hingen auf HONOR `WKL-AN20`, daher CPU-only für explizite Schreibhilfe; Diktat-Bereinigung bleibt regelbasiert (`NaturalVoiceCleaner`).

---

## 5. Nächste Schritte für den Owner (max. 5)

1. **Google Play Console (`alpha`):** Rollout von `2.14.0 (36)` im Track **`alpha`** freigeben / testen und bei Bedarf die Release Notes aus [`fastlane/metadata/android/de-DE/changelogs/36.txt`](../../fastlane/metadata/android/de-DE/changelogs/36.txt) / [`en-US/36.txt`](../../fastlane/metadata/android/en-US/changelogs/36.txt) prüfen.
2. **Echtes Mikrofon & Emoji testen:** Kurzer Alltagstest auf `2.14.0` (Emoji-Browse + Einfügen, Diktat DE/EN inkl. Kurzsätzen, Update-Migration von `2.12.1`/`2.13.0`).
3. **Optional Cloud-Keys:** Falls genutzt, echte Gemini-/Groq-Keys unter *Erweitert* per „Testen“ gegen ein Live-Konto verifizieren (ohne Keys hier ungetestet).
4. **Baseline Profile (optional):** `BaselineProfileGenerator.kt` auf einem isolierten Nicht-Produktivgerät oder per `.debug`-Paket konfigurierbar machen und Profil neu generieren.
5. **Vor späterem Beta-/Produktions-Rollout:** Store-Einträge (`STORE_LISTING_{DE,EN}.md`), Data Safety und 12-Tester-/14-Tage-Gate abschließen.
