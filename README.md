<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/hero-dark.svg">
  <img src="docs/readme/hero-light.svg" width="100%" alt="Tapwing Keyboard: private Android keyboard with offline dictation, Material 3 and zero tracking">
</picture>

# Tapwing Keyboard

**A private Android keyboard that types, dictates and edits on the device.**

*Free and open-source software (MIT): 15 layouts, on-device dictation, voice editing, inline autofill and passkeys, text OCR — with no ads and no telemetry. [Deutsche Fassung](docs/README.de.md).*

[![Release](https://img.shields.io/github/v/release/mixxer-labs/tapwing-keyboard?style=flat-square&label=release&color=6750A4&logo=github&logoColor=white)](https://github.com/mixxer-labs/tapwing-keyboard/releases) [![CI](https://img.shields.io/github/actions/workflow/status/mixxer-labs/tapwing-keyboard/ci.yml?style=flat-square&label=CI&logo=githubactions&logoColor=white)](https://github.com/mixxer-labs/tapwing-keyboard/actions/workflows/ci.yml) [![Stars](https://img.shields.io/github/stars/mixxer-labs/tapwing-keyboard?style=flat-square&label=stars&color=307D5D&logo=github&logoColor=white)](https://github.com/mixxer-labs/tapwing-keyboard/stargazers) [![Contributors](https://img.shields.io/github/contributors/mixxer-labs/tapwing-keyboard?style=flat-square&label=contributors&color=6750A4)](https://github.com/mixxer-labs/tapwing-keyboard/graphs/contributors) [![Last commit](https://img.shields.io/github/last-commit/mixxer-labs/tapwing-keyboard?style=flat-square&label=last%20commit&color=307D5D)](https://github.com/mixxer-labs/tapwing-keyboard/commits/main) [![License](https://img.shields.io/github/license/mixxer-labs/tapwing-keyboard?style=flat-square&label=license&color=307D5D)](LICENSE) ![Version 2.14.0](https://img.shields.io/badge/Version-2.14.0-6750A4?style=flat-square) ![Android 10+](https://img.shields.io/badge/Android-10%2B-307D5D?style=flat-square&logo=android&logoColor=white) [![Google Play – closed test](https://img.shields.io/badge/Google%20Play-Closed%20Test-307D5D?style=flat-square&logo=googleplay&logoColor=white)](https://play.google.com/apps/testing/com.tapwing.keyboard)

[Website](https://tapwing.pages.dev/en/) · [Google Play](https://play.google.com/apps/testing/com.tapwing.keyboard) · [Releases](https://github.com/mixxer-labs/tapwing-keyboard/releases) · [Screenshots](#screenshots) · [Features](#what-you-can-do) · [Privacy](#privacy) · [Build it yourself](#build-locally) · [Deutsch](docs/README.de.md)

</div>

<a href="https://tapwing.pages.dev/en"><img src="docs/screenshots/tapwing-header.jpg" width="100%" alt="Tapwing Keyboard on a device: keyboard with word suggestions above a notes app"></a>

> Tapwing `2.14.0` (`versionCode = 36`) runs on Android 10 through Android 17 (`arm64-v8a`), including verified 16 KB ELF alignment for Google Play.

<p align="center"><a href="https://tapwing.pages.dev/en/">▶ Watch the interactive typing and dictation demo on the website</a></p>

<!-- auto:latest-changes:start -->
### Latest Changes

**2.14.0** · 2026-12-30 · [Full changelog](CHANGELOG.md)
<!-- auto:latest-changes:end -->

## Why Tapwing

- **Dictation without a cloud:** two local recognisers (Parakeet TDT 0.6B Ultra for 25 EU languages, FastConformer for German) and, optionally, the local audio LLM Gemma 4 E2B for free-form voice editing. An intent mode removes filler words, stutters and self-corrections while you speak. The cloud only runs if you enable it per provider.
- **Typing that keeps up:** 15 layouts including RTL, glide typing, layout-weighted autocorrection with one-tap undo, dictionary import from Gboard and an optional Bavarian vocabulary.
- **Passwords and addresses without detours:** inline autofill for Bitwarden, Proton Pass, 1Password and KeePassDX, passkey suggestions and smart fill for dates, times and addresses. In password, OTP and incognito fields, all of it is switched off.
- **Nothing leaves the device on its own:** no account, no ads, no analytics SDK. The core features work fully offline.
- **Verifiable instead of promised:** signed APKs with `SHA256SUMS.txt`, Sigstore attestation, a reproducible-build check and the MIT licence.

## Screenshots

| Typing (QWERTZ · dark) | Dictation & offline models | Passwords, passkeys & autofill |
| :---: | :---: | :---: |
| <img src="docs/screenshots/tippen.jpg" width="230" alt="Current dark QWERTZ keyboard with word suggestions and DE/EN spacebar" /> | <img src="docs/screenshots/diktat.jpg" width="230" alt="Speak instead of typing with local Sherpa-ONNX models" /> | <img src="docs/screenshots/werkzeuge.jpg" width="230" alt="Material 3 card for passwords, passkeys and inline autofill" /> |
| **Look & colors** | **Clipboard & OCR** | **Writing aid & correction** |
| <img src="docs/screenshots/themen.jpg" width="230" alt="Theme settings with slate, Material You, AMOLED and glass modes" /> | <img src="docs/screenshots/zwischenablage.jpg" width="230" alt="Clipboard history, auto-expiry and single-image OCR settings" /> | <img src="docs/screenshots/schreibhilfe.jpg" width="230" alt="Autocorrection, undo, calculator and snippet settings" /> |

---

## What You Can Do

| Area | What it does |
| :--- | :--- |
| **Global typing – 15 layouts** | German (`QWERTZ`, `QWERTZ CH` with an umlaut row), English (`QWERTY`, `QWERTY UK`), French (`AZERTY`), Spanish/Italian/Portuguese/Dutch/Polish (`QWERTY`), Turkish (`Türkçe Q`), Russian and Ukrainian (`ЙЦУКЕН`), Arabic (RTL) and Greek. Plus glide typing, dynamic hitboxes, rollover/chording (e.g. shift chording), layout-weighted autocorrection with one-tap proactive undo, an optional Bavarian vocabulary and safe local word learning. |
| **Emoji, stickers and deleting** | Unicode 16 catalogue (1,700+ emoji) with DE/EN search, a sticker catalogue, configurable skin tones, swipe-backspace with live word/grapheme selection and one-tap undo. |
| **Autofill, passkeys and smart fill** | Inline autofill for login and address fields (Bitwarden, Proton Pass, 1Password, KeePassDX), passkey suggestions and smart fill for dates, times and addresses — fully offline-capable and strictly excluded from password, OTP and incognito fields. |
| **Intent-based dictation (3 modes)** | Choose **Verbatim**, **Smart cleanup** (fillers, stutters, DE/EN self-corrections, punctuation, `•` bullet lists, code-switching preserved) or **Concise**, plus a regional dialect mode (Standard, Bavarian, Austrian, Swiss German, Swabian, Franconian). |
| **Free-form voice editing (offline and cloud)** | Natural commands such as *"change X to Y"*, *"make it more professional"*, *"add a matching emoji"*, and dictation plus editing in a single utterance through deterministic `VoiceEditPlan` schemas aimed at the last dictated block, with atomic one-tap undo. |
| **Device-aware engine selection** | Scales by RAM, battery saver, thermals, connectivity and privacy (`VoiceEngineTierSelector`): **local** (Sherpa-ONNX Parakeet TDT 0.6B Ultra or FastConformer German, plus Silero VAD), **local audio LLM** (**Gemma 4 E2B** via **LiteRT-LM**, from 6 GB RAM), **Gemini Nano / AICore** (**ML Kit GenAI Prompt API**) and optional **cloud with your own key** (**Gemini** Transcribe/Flash, **Groq** Whisper Large v3 Turbo and gpt-oss-20b). |
| **Writing aid, translation and OCR** | Proofread, rephrase, summarise or inline-translate using built-in rules, the local model (Gemma 4 E2B via LiteRT-LM) or cloud providers you enable per provider. On-device ML Kit text recognition from a single image you pick through the system Photo Picker, with no camera or storage permission. Tapwing also registers as a system-wide Android speech service (`RecognitionService`). |
| **Dictionaries, clipboard and Material 3 UI** | SHA-256-verified `FrequencyWords` packs, Gboard-compatible import/export, snippets (`/date`, `/time`), OTP-protected clipboard history, a **Material 3 Expressive** interface with spring animations, predictive back, live height scaling (`75%–135%`) and WCAG-AAA contrast. |

### Tapwing Keyboard compared

| Feature | Tapwing Keyboard | Gboard | FUTO Keyboard | HeliBoard |
| :--- | :---: | :---: | :---: | :---: |
| Fully usable offline (typing + dictation) | ✅ | ❌ (cloud) | ✅ | ⚠️ (external dictation) |
| Open source | ✅ MIT | ❌ | ⚠️ Source-available | ✅ |
| Tracking / ads | none | ⚠️ Google services | none | none |
| Offline voice dictation | ✅ local, optional cloud | ❌ | ✅ local | ❌ (external service required) |
| Inline autofill & passkeys | ✅ | ⚠️ (Google account) | ❌ | ⚠️ basic |
| Emoji + stickers | ✅ | ✅ | ✅ | ✅ |

_Status: December 2026, deliberately simplified — vendors may change features._

### Highlights in `2.14.x`

- **R8 release stability:** startup crashes in R8 release builds fixed with explicit ProGuard keep rules ([details in the architecture doc](docs/ARCHITECTURE.md)).
- **Intent-based dictation in the benchmark ([comparison against Google Rambler](docs/dictation-vs-rambler.md)):** in the deterministic benchmark (`scripts/dictation-eval/`), entity preservation rose to **`100 %`** (`98.75 %` before), DE/EN self-correction resolution to **`100 %`** (`31.25 %`), free offline voice editing to **`100 %`** (`36.67 %`) and prompt-injection blocking to **`100 %`** (`66.67 %`), at **`0.41 ms`** p50 latency for the local rules. *(Note: real acoustic cloud WER numbers are marked `SKIPPED_NO_API_KEY_OR_WAV_MANIFEST` in headless CI without a user API key and audio.)*
- **Local audio LLM and GenAI Prompt:** commit-pinned **Gemma 4 E2B** (`.litertlm`, Apache-2.0) with exact byte size and SHA-256 verification, the **ML Kit GenAI Prompt API**, and **Gemini Transcribe** (`/v1beta/interactions` with `custom_vocabulary` and an automatic `:generateContent` fallback).
- **Privacy and security:** separate stores for personal data and keys (`PersonalProfileStorage`, `SecureKeyStorage`), additionally protected with Android Keystore AES-256-GCM (StrongBox first, TEE fallback), the `voiceCloudSendContext` opt-in **off by default**, and strict protection in password, OTP, credit-card and incognito fields.

---

## Architecture

An `InputMethodService` as the entry point, coordinators for typing, dictation, writing tools, clipboard and autofill above it, and a Compose UI plus local stores below:

```mermaid
flowchart LR
  A["Android InputMethodManager"] --> B["TapwingInputMethodService"]
  B --> C["EditorSessionController<br/>private, password and incognito guard"]
  B --> D["TextInputCoordinator<br/>typing, shift, autocorrect, glide"]
  B --> E["VoiceSessionCoordinator<br/>dictation and cleanup"]
  B --> F["WritingToolsCoordinator<br/>rewrite and translate"]
  B --> G["ClipboardSessionController<br/>history and image OCR"]
  B --> H["InlineAutofillCoordinator<br/>autofill and passkeys"]
  B --> I["KeyboardViewHost<br/>Compose UI"]
  E --> J["Local engines<br/>Sherpa-ONNX, LiteRT-LM"]
  F --> J
  J --> K["Cloud only after opt-in<br/>per provider and per feature"]
  I --> L["Local stores<br/>DataStore, encrypted files, Keystore"]
```

State ownership, invariants and threading are documented in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Getting started

1. Install Tapwing through the [closed Google Play test](https://play.google.com/apps/testing/com.tapwing.keyboard), the [GitHub releases](https://github.com/mixxer-labs/tapwing-keyboard/releases) (signed `.apk`, also subscribable through **Obtainium**), or [your own build](#build-locally). F-Droid and IzzyOnDroid follow once Tapwing is listed there.
2. In Android, open *System → On-screen keyboard*, enable **Tapwing** and select it as the active keyboard.
3. For quick offline dictation, load one of the three local models under **Dictation**: Parakeet TDT 0.6B Ultra (default), FastConformer German (compact) or Gemma 4 E2B (writing aid, from 6 GB RAM). Optionally store your own API key in the **API vault** and release it per provider.

## Privacy

All core features process input **100 % locally on the device**. There is no advertising and no analytics tracker. Cloud features only transmit data after explicit per-provider opt-in; the editor context before the cursor (`voiceCloudSendContext`) stays disabled by default. Details are in [PRIVACY_POLICY.md](PRIVACY_POLICY.md) and [docs/play-store/DATA_SAFETY_AND_REVIEW.md](docs/play-store/DATA_SAFETY_AND_REVIEW.md).

## Security & trust

- **Guarded fields:** in password, OTP, credit-card and incognito fields, Tapwing switches off suggestions, learning and history instead of only hiding them.
- **Keys in the Keystore:** separate stores for personal data and keys, both encrypted with AES-256-GCM through the Android Keystore (StrongBox first, TEE fallback).
- **Verifiable downloads:** every release APK ships with `SHA256SUMS.txt` and a SLSA provenance attestation, verifiable with `sha256sum -c` and `gh attestation verify` (see [SECURITY.md](SECURITY.md)).
- **Hardening and oversight:** native memory hardening (Armv9 MTE, 16 KB pages), CodeQL, dependency review, Dependabot and secret scanning run on every push and every week.
- **Reporting:** please report vulnerabilities through the route described in [SECURITY.md](SECURITY.md), not as a public issue.

## Build locally

Requires **JDK 21**, **Android SDK 37** and **Build-Tools 37.0.0** (release ABI: `arm64-v8a` with verified 16 KB ELF alignment).

```bash
./scripts/check-docs-version.sh
./scripts/check-spdx-headers.sh
JAVA_HOME="$JDK21_HOME" ./gradlew :app:assemblePlayDebug :app:assembleFossDebug :app:testPlayDebugUnitTest :app:testFossDebugUnitTest :app:lintPlayDebug :app:lintFossDebug :app:lintPlayRelease :app:lintFossRelease :app:koverVerify
```

Build a release APK and a signed Play Store AAB:

```bash
./scripts/build-release.sh
```

### Verify a release APK

Every signed release APK ships with `SHA256SUMS.txt` and a SLSA provenance attestation (Sigstore). Verify integrity and origin locally:

```bash
sha256sum -c SHA256SUMS.txt
gh attestation verify Tapwing-v<version>-release.apk --owner mixxer-labs
```

Or both in one step: `./scripts/verify-reproducible-build.sh --sums SHA256SUMS.txt --attest Tapwing-v<version>-release.apk` (details in [SECURITY.md](SECURITY.md)).

Further reading: [docs/seo-and-visibility.md](docs/seo-and-visibility.md), [docs/dictation-vs-rambler.md](docs/dictation-vs-rambler.md), [docs/dictation-benchmark.md](docs/dictation-benchmark.md), [docs/provenance.md](docs/provenance.md), [docs/licensing.md](docs/licensing.md) and [PLAY_STORE_GUIDE.md](PLAY_STORE_GUIDE.md).

> The version badge, release links and the "Latest changes" block are generated from `version.properties`, `PRIVACY_POLICY.md` and `CHANGELOG.md`. After changing them, run `./scripts/sync-docs-version.sh`; CI verifies the result on every pull request.

## FAQ

<details>
<summary><strong>Does Tapwing cost money or need a subscription?</strong></summary>

No. Tapwing is free software under MIT, with no subscriptions, no ads and no accounts. Only if you choose to use a cloud feature do that provider's prices apply, with the API key you store yourself.
</details>

<details>
<summary><strong>Does it work without internet?</strong></summary>

Yes, completely. Typing, dictation with a local model, writing tools, autofill and OCR all run offline. The internet is only needed for what you switch on explicitly: cloud dictation, cloud writing tools or downloading a model.
</details>

<details>
<summary><strong>Which models do I need for dictation?</strong></summary>

No model is bundled. Under <em>Dictation</em> you download one of three models: Parakeet TDT 0.6B Ultra (25 EU languages, default), FastConformer German (compact) or Gemma 4 E2B for the writing aid (from 6 GB RAM). Size and SHA-256 are shown before the download.
</details>

<details>
<summary><strong>Why is it only a closed test on Google Play?</strong></summary>

Because Tapwing is still in alpha. The closed test is the fastest route to signed builds; in parallel every version ships as an APK in the GitHub releases, also subscribable through Obtainium. F-Droid and IzzyOnDroid follow once the listing is through.
</details>

<details>
<summary><strong>Can I build it without Google services?</strong></summary>

Yes. The <code>foss</code> flavour leaves out the proprietary Google libraries; features that need ML Kit or Play services are disabled there or replaced by local paths. The <code>play</code> flavour is the Play Store variant.
</details>

<details>
<summary><strong>How can I contribute?</strong></summary>

Bugs and wishes through the issues, code through pull requests with a DCO sign-off. The doc-version, licence-header and test checks run locally with one command each, see <a href="#build-locally">Build locally</a>.
</details>

## Acknowledgements

Tapwing stands on free prior work: [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx) for local speech recognition (Parakeet TDT and FastConformer), [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) and Gemma for the local audio LLM, [Silero VAD](https://github.com/snakers4/silero-vad) for voice activity detection, [FrequencyWords](https://github.com/hermitdave/FrequencyWords) for the dictionaries, and Jetpack Compose and Material 3 for the interface. The full list with versions and licences is in [REUSE.toml](REUSE.toml), [docs/licensing.md](docs/licensing.md) and the in-app licence view.

## Contributing

Contributions are welcome, whether a bug report, a translation, a layout or code.

- **Bugs and wishes:** [issues](https://github.com/mixxer-labs/tapwing-keyboard/issues) through the bug and feature templates.
- **Code:** pull request against `main`, one commit per topic, with `Signed-off-by` (DCO). Run `./scripts/check-docs-version.sh` and the unit tests before pushing.
- **Rules:** [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
- **What runs automatically:** [docs/REPO_AUTOMATION.md](docs/REPO_AUTOMATION.md).

## License

Tapwing is **free and open-source software under the MIT licence** ([LICENSE](LICENSE)). Google ML Kit and Google Play services are proprietary and subject to Google's terms; the historical base up to commit `299dc28b80e791e750cff20ff10694b031d6604e` is additionally available under Apache-2.0. Brand and logo are not licensed with the code, see [TRADEMARKS.md](TRADEMARKS.md).

---

<div align="center">

**Tapwing Keyboard** · free software (MIT) · built for typing without an audience

</div>
