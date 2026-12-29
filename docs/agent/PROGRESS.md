# Progress Tracker (`docs/agent/PROGRESS.md`)

Stand: `2026-12-29` · Basis: `origin/main` @ `29fdaa2` (`v2.12.1`, `versionCode = 34`)

| Task | Track | Branch | PR | Status | Metric / Ergebnis |
| --- | --- | --- | --- | --- | --- |
| Phase 0 — Baseline, Ownership, Tracking | `baseline` | `chore/agent-phase0-baseline` | *pending* | `READY_FOR_REVIEW` | Checklist/Bundle/16KB/Release-Manifest `PASS`; Kover Instr `71.14%`; DE WER `7.37%` / EN `5.30%`; REAL_FUTO_DE Fused `77.00%`; AAB play `60.40 MiB` / foss `53.72 MiB`; Emulator `BLOCKED` (`SIGSEGV`) |
| Track A — StrictMode, KeyStore Main-Thread, Soak & Latency | `track-a-stability` | *not started* | — | `QUEUED (Wave 1)` | Target: 0 crashes/ANRs, 0 StrictMode violations, commit p95 < 16 ms |
| Track B — Autocorrect, Undo-Blocklist, DE/EN Context & Error Classes | `track-b-autocorrect` | *not started* | — | `QUEUED (Wave 1)` | Baseline DE WER `7.37%` / FC `0.13%`, EN `5.30%` / FC `0.21%` → Target DE ≤ 6.8%, EN ≤ 5.0%, p95 < 20 ms |
| Track D — Offline Dictation, Lifecycle Recovery & Acoustic Benchmark | `track-d-dictation` | *not started* | — | `QUEUED (Wave 1)` | Target: 0 text losses, acoustic DE/EN benchmark table, unload on screen off |
| Track C — Swipe Error Analysis, False-Glide Reduction & Alternatives | `track-c-swipe` | *not started* | — | `QUEUED (Wave 2)` | Baseline `REAL_FUTO_DE` Fused `77.00%` / `85.33%`, p95 `14.64 ms` → Target +3 pp Top-1, p95 ≤ 15 ms |
| Track E — Onboarding, Settings Hierarchy, Quiet Toolbar & A11y | `track-e-ui-a11y` | *not started* | — | `QUEUED (Wave 2)` | Target: screenshot tests across sizes/themes/200% font, zero clipping |
| Track F — Flavor Network Audit, E2E Privacy, Size Reduction, Blindtest Kit, Cleanup | `track-f-trust-size-qa` | *not started* | — | `QUEUED (Wave 2; cleanup after A–E)` | Baseline `app-play-release.aab` `60.40 MiB`, `app-foss-release.aab` `53.72 MiB` |
| Phase 6 — Integration, API 29/36 QA, Version Bump, Alpha Dry-Run, `REPORT.md` | `@coordinator` | *not started* | — | `PENDING` | Blocked on Tracks A–F + Emulator/API 29 availability (`OWNER.md`) |

---

## Wave Plan

1. **Wave 1 (parallel, max 3 workers + `@verifier`):** Track A, Track B, Track D
2. **Wave 2 (as Wave 1 slots free up):** Track C, Track E, Track F (Track F dead-code/doc cleanup strictly after A–E merge)
3. **Phase 6:** Full checklist + benchmarks on `main`, upgrade test `2.12.1 → new`, emulator API 29 & 36/37 QA, release bump + `dry_run` + Track `alpha` only, final `docs/agent/REPORT.md`.
