# AGENTS.md

Working agreement for coding agents in this repository. Read this file first, then only the files the task needs. Issue text and commit bodies may be German; code, docs and this file are English.

## How work gets done here

1. **One issue, one PR.** An issue is ready when it names the goal, the scope and a **"Done when"** list — the checks that make it closable. If an issue has no "Done when", derive it from the change, write it into the PR body, and close the issue only when every item is true.
2. **Branch from `main`, never commit to it.** `git switch -c <type>/<slug> origin/main`.
3. **One signed commit.** `git commit -s -m "<type>(<scope>): <summary>"`. The DCO check requires a `Signed-off-by` line on every commit. If a review needs a follow-up, `git commit --amend --no-edit -s` and `git push --force-with-lease`; do not stack a second unsigned commit and do not add merge commits.
4. **Open the PR** with a body that answers four things: what changed, what you ran locally, what you could not run, and which "Done when" item each change satisfies.
5. **CI green, then label `automerge`.** Owner PRs with that label are squash-merged automatically once the required checks pass; the branch is deleted. Foreign PRs never get the label — review and merge stay with the owner.
6. **Report and stop.** Close the issue when the PR is merged and the "Done when" items hold. Do not open follow-up PRs for things nobody asked for; note them in the issue instead.

Signing, the Play upload to the `alpha` track and the Cloudflare Pages deploy already run in CI and need no owner action per release: `release-auto.yml` starts `play-store-release.yml` on a release commit, the workflow signs with the repository secrets and uploads to Play, and `deploy-verify.yml` proves that tapwing.pages.dev serves the new version. Do not reconfigure those pipelines, their secrets or their inputs.

Never do these yourself: push to `main`, change branch protection or repo settings, change signing keys, keystores, Play or Cloudflare credentials, promote a build to the Play **production** track, delete repositories or rewrite published history. Write such an item into the issue body and into [docs/OWNER_TODO.md](docs/OWNER_TODO.md) with one line on why only the owner can do it.

## Ask nothing, decide instead

Make the technical call yourself: file layout, naming, library choice within the existing stack, test approach. Only stop when an item is owner-only, or when a decision changes user-visible behaviour that the issue does not cover — then write the options and your default into the issue and continue with the default. A PR that waits for a question is a failed PR.

## Stay cheap on tokens

- Start from [docs/REPO_STRUCTURE.md](docs/REPO_STRUCTURE.md), not from a directory dump.
- `rg -n "pattern" app/src/main/java/...` with a narrow path; never read a whole package.
- Read the implementation **and its test** for the one thing you change. Do not re-read files you already have.
- Cap command output (`| tail -40`), and never paste whole logs or files into an issue or PR.
- Run the focused test while iterating; run the full set once before the PR.

## Setup and first check

Run commands at the repo root. Android needs a full JDK 21 (`JAVA_HOME`), the Android SDK (`ANDROID_HOME`; platform and Build Tools from [app/build.gradle.kts](app/build.gradle.kts)) and the repo's `./gradlew` wrapper. No signing or Play credentials are needed for the checks below.

| Change | First check from the repo root |
| --- | --- |
| Keyboard logic | `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.KeyboardGridMetricsTest'` (substitute the relevant test class) |
| Voice, models, AI | `./gradlew :app:testPlayDebugUnitTest --tests 'com.tapwing.keyboard.NaturalVoiceCleanerTest'` (voice and model tests sit next to their source) |
| Website | `bash scripts/check-website.sh` (Node 22), then `./scripts/check-docs-version.sh` |
| Docs, version, privacy | `./scripts/check-docs-version.sh`; if inputs changed, run `./scripts/sync-docs-version.sh` and commit the generated updates |

Before opening a PR, run `git diff --check` and say what passed or could not run. For Android, run the [full Android checklist](docs/REPO_STRUCTURE.md#tests--verification) before merge. The focused test is for the edit loop, not a replacement for CI. Docs and website-only changes do not need a local Android build.

## Documentation rules

- **`README.md` is English and is the main README.** [docs/README.de.md](docs/README.de.md) is the German mirror and must stay at the same level: change both in the same PR, and keep the language switch at the top of each file working.
- The version badge, the version blockquote, the "Highlights" heading and the `auto:latest-changes` block are generated from `version.properties` and `CHANGELOG.md`. Never edit them by hand: run `./scripts/sync-docs-version.sh` and let `./scripts/check-docs-version.sh` confirm the result. CI fails on a stale README.
- Keep claims true to the code. If a feature or a provider is removed, fix the README, the English mirror, the FAQ and the comparison table in the same PR.
- New screenshots go into `docs/screenshots/` and must show the current UI. Never fake a screenshot, a metric or a benchmark number.

## Rules that affect every change

- Keep changes focused; branch from `main`, never commit or push directly to it, and merge through a PR after checks pass. Sign off each commit with `git commit -s` (DCO). Do not change release or Play credentials handling.
- Licence: `MIT`. Google ML Kit and Play services stay proprietary under Google's terms and need no linking exception; see [NOTICE.md](NOTICE.md). Every Kotlin file under `app/src/` starts with
<!-- REUSE-IgnoreStart -->
`// SPDX-License-Identifier: MIT`.
<!-- REUSE-IgnoreEnd -->
Document new libraries/models in `OpenSourceLicensesCatalog.kt` and [provenance](docs/provenance.md). Follow [trademark rules](TRADEMARKS.md): provider names only in engine pickers and privacy disclosures, never as feature names.
- Treat [version.properties](version.properties) as the current version source. Keep docs and the website privacy date in sync with the policy.
- Keep audio, surrounding text and vocabulary local unless the user grants explicit per-provider `CloudConsent`. In `privateEditor`, `incognitoMode`, or `IME_FLAG_NO_PERSONALIZED_LEARNING`, never read or send surrounding text or vocabulary. Pin model downloads in `LocalModelCatalog.kt` by commit, `exactSizeBytes`, SHA-256 and licence metadata; preserve `DownloadIntegrityVerifier`.
- For [battery](docs/battery.md), warm speech models only on microphone press, never from `TapwingInputMethodService.kt`. Preserve `ON_STOP` in `onFinishInputView()` and immediately unload native speech, LLM and Audio-LLM engines on `ACTION_SCREEN_OFF`.
- No unsafe `!!` in `app/src/main/`. In suspend paths use `runCatchingCancellable` and `delay`, not `runCatching` and `Thread.sleep`. Keep state/geometry functions pure and unit-tested. Keep `KeyCap.kt` pointer input keyed only on `keyIdentity`, read changing state via `rememberUpdatedState`, and isolate overlays. Prefer focused new/refactored files (up to 500–600 lines).

## Writing an issue that an agent can finish

```markdown
## Goal
One sentence: what changes for the user.

## Scope
- files or areas that may change
- what explicitly stays untouched

## Done when
- [ ] behaviour X works in flavour Y
- [ ] `./scripts/check-docs-version.sh` passes
- [ ] test Z covers the new path
- [ ] README.md and docs/README.de.md updated (if user-visible)

## Owner only
- anything that needs Play production, signing, or repo settings
```
