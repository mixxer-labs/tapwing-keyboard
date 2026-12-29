# Progress Tracker (`docs/agent/PROGRESS.md`)

Stand: `2026-12-29` · Basis: `origin/main` @ `6df32a9` (`v2.12.1`, `versionCode = 34`)

| Task | Track | Branch | PR | Status | Metric / Ergebnis |
| --- | --- | --- | --- | --- | --- |
| Phase 0 — Baseline, Ownership, Tracking | `baseline` | `chore/agent-phase0-baseline` | `#549` (`382ebcf`) | `MERGED` | Checklist/Bundle/16KB/Release-Manifest `PASS`; Kover Instr `71.14%`; DE WER `7.37%` / EN `5.30%`; `REAL_FUTO_DE` Fused `77.00%`; AAB play `60.40 MiB` / foss `53.72 MiB`; Emulator `BLOCKED` (`SIGSEGV`) |
| Site License Metadata Fix | `site` | `fix/site-license-meta` | `#553` (`4249ec0`) | `MERGED` | Canonical `GPL-3.0-or-later` in website meta descriptions |
| Track D (1/2) — Reproducible DE/EN Dictation Eval | `track-d-dictation` | `feat/track-d-dictation-eval` | `#552` (`b7109b5`) | `MERGED` | Reproducible DE/EN engine comparison summary & unit tests under `scripts/dictation-eval/` |
| Track D (2/2) — Dictation Hardening & Zero-Loss Drafts | `track-d-dictation` | `feat/track-d-dictation-hardening` | `#550` (`d675721`) | `MERGED` | Hardened offline defaults, zero-loss voice draft recovery, RAM/storage model selector, pausable verified downloads, screen-off unload |
| Track B — Autocorrect, False Splits & DE Compounds | `track-b-autocorrect` | `feat/track-b-autocorrect` | `#554` (`732b036`) | `MERGED` | Prevented false splits & rare casing hijacks, tightened DE 3-part compound guard |
| Track C (1/2) — Swipe SKNN/CTC Latency Optimization | `track-c-swipe` | `perf/track-c-swipe-latency` | `#555` (`d751b30`) | `MERGED` | Vectorized SKNN row-major GEMV & optimized CTC prefix beam search |
| Track C (2/2) — Accidental Tap-Glide Guard & 1-Tap Alternatives | `track-c-swipe` | `feat/track-c-swipe-quality` | `#556` (`6df32a9`) | `MERGED` | Accidental tap-glide guard & reliable 1-tap post-swipe alternatives |
| Track A — StrictMode, KeyStore Main-Thread, Soak & Latency | `track-a-stability` | `feat/track-a-strictmode-soak` | `#551` | `IN_REVIEW` | StrictMode/Main-Thread IO audit, native crash isolation, 20k-keystroke soak test; fixing 1 Track D interaction test |
| Track E — Onboarding, Settings Hierarchy, Quiet Toolbar & A11y | `track-e-ui-a11y` | `feat/track-e-ui-a11y` | `#557` | `IN_REVIEW` | Simplified onboarding, Basic/Advanced settings + search, quiet toolbar, A11y/200% font & RTL checks |
| Track F (Wave 2a, 1/2) — Flavor Network/FOSS Audit & E2E Privacy Tests | `track-f-trust-size-qa` | `feat/track-f-trust-privacy-audit` | `#558` | `IN_REVIEW` | `scripts/check-flavor-network-audit.py` + CI gate + `FlavorNetworkAuditTest` + `SensitiveEditorEndToEndPrivacyTest` (`play` 8 hosts, `foss` 0 hosts / 0 proprietary `.so`) |
| Track F (Wave 2a, 2/2) — AAB Size Analysis, Blindtest Kit & Progress | `track-f-trust-size-qa` | `feat/track-f-size-blindtest-progress` | *pending* | `IN_PROGRESS` | `SIZE_ANALYSIS.md` (`play` `60.41 MiB` / `foss` `53.73 MiB`, `-109 KiB` safe packaging request), `BLINDTEST.md` + `scripts/score_blindtest.py` |
| Track F (Wave 2b) — Dead-Code & Stale-Doc Cleanup | `track-f-trust-size-qa` | *not started* | — | `QUEUED (after #551 & #557 merge)` | Strictly waits until Tracks A & E merge to `main` |
| Phase 6 — Integration, API 29/36 QA, Version Bump, Alpha Dry-Run, `REPORT.md` | `@coordinator` | *not started* | — | `PENDING` | Blocked on Tracks A–F + Emulator/API 29 availability (`OWNER.md`) |

---

## Wave Plan

1. **Wave 1 (parallel, max 3 workers + `@verifier`):** Track A (`#551`), Track B (`#554` merged), Track D (`#552`, `#550` merged)
2. **Wave 2 (as Wave 1 slots free up):** Track C (`#555`, `#556` merged), Track E (`#557`), Track F Wave 2a (`#558`, size/blindtest PR); Wave 2b dead-code/doc cleanup strictly after `#551` & `#557` merge
3. **Phase 6:** Full checklist + benchmarks on `main`, upgrade test `2.12.1 → new`, emulator API 29 & 36/37 QA, release bump + `dry_run` + Track `alpha` only, final `docs/agent/REPORT.md`.
