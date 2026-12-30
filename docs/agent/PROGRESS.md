# Progress Tracker (`docs/agent/PROGRESS.md`)

Stand: `2026-12-29` · Release: **`v2.13.0`** (`versionCode = 35`, Tag `v2.13.0`) · Play-Track **`alpha`** veröffentlicht ([`52607458350`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52607458350))

| Task | Track | Branch | PR | Status | Metric / Ergebnis |
| --- | --- | --- | --- | --- | --- |
| Phase 0 — Baseline, Ownership, Tracking | `baseline` | `chore/agent-phase0-baseline` | `#549` (`382ebcf`) | `MERGED` | Checklist/Bundle/16KB/Release-Manifest `PASS`; Kover Instr `71.14%`; DE WER `7.37%` / EN `5.30%`; `REAL_FUTO_DE` Fused `77.00%`; AAB play `60.40 MiB` / foss `53.72 MiB`; Emulator `BLOCKED` (`SIGSEGV`) |
| Site License Metadata Fix | `site` | `fix/site-license-meta` | `#553` (`4249ec0`) | `MERGED` | Canonical `GPL-3.0-or-later` in `site/public/{,en/}index.html` |
| Track D (1/2) — Reproducible DE/EN Dictation Eval | `track-d-dictation` | `feat/track-d-dictation-eval` | `#552` (`b7109b5`) | `MERGED` | `scripts/dictation-eval/benchmark_summary.py`, `engine_comparison.md`, tests |
| Track D (2/2) — Dictation Hardening & Zero-Loss Drafts | `track-d-dictation` | `feat/track-d-dictation-hardening` | `#550` (`d675721`) | `MERGED` | Offline defaults, zero-loss draft recovery, RAM/storage model advisor, pausable verified downloads, screen-off unload |
| Track B — Autocorrect, False Splits & DE Compounds | `track-b-autocorrect` | `feat/track-b-autocorrect` | `#554` (`732b036`) | `MERGED` | DE WER `7.37% -> 6.72%` (`FC 0.1325%`), EN WER `5.30% -> 4.62%` (`FC 0.2055%`), `p95 < 0.4 ms` |
| Track C (1/2) — Swipe SKNN/CTC Latency Optimization | `track-c-swipe` | `perf/track-c-swipe-latency` | `#555` (`d751b30`) | `MERGED` | `REAL_FUTO_DE` `p95 14.64 -> 6.70 ms`, `REAL_FUTO_EN` `p95 14.79 -> 6.69 ms` (Top-1/Top-3 parity) |
| Track C (2/2) — Accidental Tap-Glide Guard & 1-Tap Alternatives | `track-c-swipe` | `feat/track-c-swipe-quality` | `#556` (`6df32a9`) | `MERGED` | `isLikelyAccidentalTapGlide` (0% false reject on 600 real FUTO traces), 1-tap alternatives race fix, `FakeHost` sync |
| Track A — StrictMode, KeyStore Main-Thread, Soak & Latency | `track-a-stability` | `feat/track-a-strictmode-soak` | `#551` (`52d4c6f`) | `MERGED` | Debug `StrictMode`, off-main KeyStore/disk/trigram IO, `saveKey`/`warmCache` race fix, native crash isolation, 20k soak (`p95 = 0.057 ms`) |
| Track E — Onboarding, Settings Hierarchy, Quiet Toolbar & A11y | `track-e-ui-a11y` | `feat/track-e-ui-a11y` | `#557` (`4a4e0c3`) | `MERGED` | 200% font-scale onboarding fix, keycap clamp `<=1.35x`, `Liquid Glass Light` WCAG AA, 48dp/36dp targets, floating double-padding fix, umlaut-folded search |
| Track F (Wave 2a, 1/2) — Flavor Network/FOSS Audit & E2E Privacy Tests | `track-f-trust-size-qa` | `feat/track-f-trust-privacy-audit` | `#558` (`1d92944`) | `MERGED` | `check-flavor-network-audit.py` in CI (`play` 8 hosts, `foss` 0 hosts), 7-case `SensitiveEditorEndToEndPrivacyTest` |
| Track F (Wave 2a, 2/2) — AAB Size Analysis, Blindtest Kit & Progress | `track-f-trust-size-qa` | `feat/track-f-size-blindtest-progress` | `#559` (`3147a25`) | `MERGED` | `SIZE_ANALYSIS.md`, `BLINDTEST.md`, `scripts/score_blindtest.py` + tests |
| Track F (Wave 2b) — Dead-Code & Stale-Doc Cleanup | `track-f-trust-size-qa` | `chore/track-f-cleanup` | `#560` (`038ac9b`) | `MERGED` | Broken link fix, updated `REPO_CLEANUP_INVENTORY.md` & `FLAVOR_PERMISSIONS_AND_COMPONENTS.md`; 0 unused Kotlin files |
| Coordinator `#67` — Size Excludes & `GeminiLiveDictation` FOSS Guard | `@coordinator` | `fix/size-excludes-and-gemini-live-foss-guard` | `#561` (`0201b94`) | `MERGED` | `playRelease.aab` `-108.5 KiB` (`60.29 MiB`), `fossRelease.aab` `-139.9 KiB` (`53.59 MiB`), `!CLOUD_ENABLED` fail-closed guard + test |
| Phase 6.1 — Integration & Upgrade QA | `release-qa` | `main` @ `0201b94` | — | `PASS` | `playDebug` `1157/1157` (1 skip), `fossDebug` `1130/1130` (2 skip), `0` lint err, Kover Instr `71.46%`, 16KB OK, 10/72 migration tests PASS |
| Phase 6.2 — Version Bump `v2.13.0` (`versionCode=35`) | `@coordinator` | `chore/release-v2.13.0-c35` | `#562` (`80f39f9`) | `MERGED` | `version.properties`, synced docs/site, `CHANGELOG.md`, DE/EN Store & Fastlane `35.txt` (`<=500` chars) |
| Phase 6.3 — Play Store Release (`dry_run` → `alpha`) | `@coordinator` | `main` (`v2.13.0`) | — | `SUCCESS` | `dry_run`: [`52604733475`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52604733475); `alpha`: [`52607458350`](https://github.com/mixxermannipro/tapwing-keyboard/actions/runs/52607458350) |
| Phase 6.4 — Final `REPORT.md` & `PROGRESS.md` | `@coordinator` | `docs/agent-final-report` | *pending* | `IN_REVIEW` | Full before/after table, merged PRs, honest gaps, max 10 owner steps |

---

## Abschlussauftrag `v2.14.0` (Start: `2026-12-29`, Basis `v2.13.0` / `versionCode = 35`)

| Phase / Spur | Branch | Status | Ergebnis / Notiz |
| --- | --- | --- | --- |
| Phase 0 — Handy-Verbindung, Basislinie & Inventar | `chore/v2.14-phase0-baseline` | `MERGED` (`#564`, `c29ed5a`) | HONOR `WKL-AN20` (Android 17/API 37, 15 GiB RAM, 120 Hz); Kaltstart `356 ms` Median; `mInputShown=true` `73 ms`; `gfxinfo` Debug `30.50%` janky (141 Frames); `PSS 324.3 MiB`; `playRelease.aab` `60.29 MiB`, `fossRelease.aab` `53.59 MiB`; `19` `allModels` + `13` Moonshine + `2` Infra; `54` `MinimalToggleRow`-Aufrufe (`55` inkl. Def.); `94,595` LOC in `app/src/main` |
| Fix — EmojiPanel Browse-UI (`#522`-Regression) | `fix/emoji-panel-render` | `MERGED` (`#565`, `46a8359`) | Doppeltes `if (searchMode) {` in `EmojiPanel.kt:158` entfernt; `EmojiPanelInstrumentedTest` grün; live auf Handy verifiziert (`🥹` eingefügt, `ABC` kehrt zurück) |
| Spur A (1/2) — Handy-Vorprüfung & Cloud auf Gemini+Groq | `feat/track-a-cloud-gemini-groq` | `MERGED` (`#566`, `28ac7c1`) | Sherpa-Eval: Ultra `6.2%` DE / `40%` kurz-DE / `1.7%` EN (`148 ms`) schlägt v3 (`9.4%` / `60%`, `202 ms`); Gemma 4 E2B: NPU/GPU-Hang, CPU-Fehler → Diktat-Bereinigung bleibt regelbasiert; Cloud reduziert auf `GEMINI_API` & `GROQ_API` (`play` `8→5` Hosts, `foss` `0`) |
| Spur A (2/2) — 3 lokale Modelle, Llamatik weg, Migration & Ultra-Hash | `feat/track-a-models-3-only` | `MERGED` (`#567`, `37c2960`) | `allModels = 3` (`Parakeet Ultra`, `FastConformer DE`, `Gemma 4 E2B`), Llamatik/Moonshine/Whisper/GGUF entfernt; `playRelease.aab` `60.29 → 47.88 MiB` (`-12.42 MiB`, `-20.6%`), `fossRelease.aab` `53.59 → 41.18 MiB` (`-12.40 MiB`, `-23.1%`); `16KB_ALIGN_OK` (`8`/`7` `.so`, 0 Llamatik/Whisper-Libs); alle 7 CI-Checks grün |
| Spur B — Einstellungen minimieren (≤ 6 Bereiche, ≤ 20 Schalter, Onboarding ≤ 3 Schritte) | `feat/track-b-settings-and-emoji-inset` | `MERGED` (`#568`, `d9b180a`) | `54 → 20` `MinimalToggleRow`-Aufrufe (davon `4` Erweitert), `5` Bereiche, `3` Onboarding-Schritte; `EmojiPanel`/Sub-Panel-Footer-Spacer live verifiziert; `1159` Unit-Tests grün |
| Spur C — Butterweiche, federnde Bewegung (3 Feder-Tokens, < 5% Jank, p95 < 16 ms) | `feat/track-c-motion-system` | `MERGED` (`#569`, `c481663`) | `TapwingMotion` auf 3 kanonische Tokens konsolidiert, 11 direkte `spring()` ersetzt, `TapwingMotionTest`; Follow-up verdrahtet `ANIMATOR_DURATION_SCALE <= 0f` |
| Spur D — Aufräumen & Tempo (Dead Code, Baseline Profile, Qualitäts-Gates) | `chore/track-d-cleanup-and-gates` | `MERGED` (`#570`, `4eb793d`) | `99` ungenutzte Strings (`870` Einträge) & 5 veraltete Doku-Stellen bereinigt (`playDebug`/`fossDebug` `79` Warnungen, `0` `UnusedResources`, `0` Errors); Qualitäts-Gates grün (EN WER gerundet `4.62%` / exakt `4.6240%`) |
| Spur C/D Polish — `ANIMATOR_DURATION_SCALE`, leere `strings_shortcuts.xml`, `D14.8`/`D14.9` | `feat/track-c-d-polish` | `IN_PROGRESS` | Getrennte System-Animations-Erkennung + Doku-Abschluss |
| Komplett-Test (`TESTMATRIX.md` + R8 `.rtest` auf Handy + 20k Soak) | — | `PENDING` | — |
| Release `v2.14.0` (`dry_run` → `alpha` + GitHub Release) | — | `PENDING` | — |
