# Locale Capability Matrix (A11)

**Stand:** `2026-12-26` · Automated consistency check: [`LocaleCapabilityMatrixTest.kt`](../app/src/test/java/com/tapwing/keyboard/LocaleCapabilityMatrixTest.kt)

A layout JSON file under `app/src/main/assets/layouts/` is **not** proof of full language support. This matrix separates primary launch locales, secondary typing locales, and layout-only entries across UI strings, dictionaries, N-grams, swipe, offline voice, and optional cloud capabilities.

## 1. Primary Launch Locales (`allTypingLocales`, full offline baseline)

| Code | Base | Layout | UI Strings (`values-*`) | Dictionary Asset | Static N-Grams | Geometric Swipe | Offline Speech | Optional Cloud (Play only) |
| --- | --- | --- | :---: | :---: | :---: | :---: | --- | --- |
| `de` | `de` | QWERTZ (`de.json`) | Yes (`values-de`) | `de.tsv.gz` | `de.tsv.gz` | Yes | Sherpa / Whisper (download) | Opt-in + per-provider consent |
| `de_CH` | `de` | QWERTZ CH (`de_CH.json`) | Yes (`values-de`) | `de.tsv.gz` | `de.tsv.gz` | Yes | Sherpa / Whisper (download) | Opt-in + per-provider consent |
| `en` | `en` | QWERTY (`en.json`) | Yes (`values`) | `en.tsv.gz` | `en.tsv.gz` | Yes | Sherpa / Whisper (download) | Opt-in + per-provider consent |
| `en_GB` | `en` | QWERTY UK (`en_GB.json`) | Yes (`values`) | `en.tsv.gz` | `en.tsv.gz` | Yes | Sherpa / Whisper (download) | Opt-in + per-provider consent |

## 2. Secondary Typing Locales (`allTypingLocales`, dictionary bundled)

| Code | Base | Layout | UI Strings | Dictionary Asset | Static N-Grams | RTL | Offline Speech |
| --- | --- | --- | :---: | :---: | :---: | :---: | --- |
| `fr` | `fr` | AZERTY (`fr.json`) | Yes (`values-fr`) | `fr.tsv.gz` | No | No | Multilingual model required |
| `es` | `es` | QWERTY (`es.json`) | Yes (`values-es`) | `es.tsv.gz` | No | No | Multilingual model required |
| `it` | `it` | QWERTY (`it.json`) | Yes (`values-it`) | `it.tsv.gz` | No | No | Multilingual model required |
| `pt` | `pt` | QWERTY (`pt.json`) | Yes (`values-pt`) | `pt.tsv.gz` | No | No | Multilingual model required |
| `nl` | `nl` | QWERTY (`nl.json`) | Yes (`values-nl`) | `nl.tsv.gz` | No | No | Multilingual model required |
| `pl` | `pl` | QWERTY (`pl.json`) | Yes (`values-pl`) | `pl.tsv.gz` | No | No | Multilingual model required |
| `tr` | `tr` | Türkçe Q (`tr.json`) | Yes (`values-tr`) | `tr.tsv.gz` | No | No | Multilingual model required |
| `ru` | `ru` | ЙЦУКЕН (`ru.json`) | EN fallback | `ru.tsv.gz` | No | No | Multilingual model required |
| `uk` | `uk` | ЙЦУКЕН UA (`uk.json`) | EN fallback | `uk.tsv.gz` | No | No | Multilingual model required |
| `ar` | `ar` | العربية (`ar.json`) | EN fallback | `ar.tsv.gz` | No | **Yes** | Multilingual model required |
| `el` | `el` | Ελληνικά (`el.json`) | EN fallback | `el.tsv.gz` | No | No | Multilingual model required |

## 3. Layout-Only Locales & Alternate Key Maps (Not in `allTypingLocales`)

These JSON files exist under `app/src/main/assets/layouts/` and are intentionally excluded from the normal enabled-locale picker until bundled dictionary, prediction, and localized undo support are verified:

- `KeyboardLocales.additionalLayoutLocales`: `cs`, `sk`, `hr`, `sr_Latn`, `hu`, `ro`, `da`, `sv`, `nb`, `fi`, `id`, `vi`, `fa`, `he`
- Alternate key maps: `colemak.json`, `dvorak.json`

## 4. Flavor Differences

- **`play` flavor:** Supports optional on-device ML Kit OCR (single image via `PickVisualMedia`), optional ML Kit GenAI Prompt (AICore devices), user-initiated SHA-256-verified model/dictionary downloads, and opt-in cloud dictation/AI with explicit per-provider `CloudConsent`.
- **`foss` flavor:** Zero network permissions (`INTERNET` and `ACCESS_NETWORK_STATE` stripped), zero Google Play Services / ML Kit / AICore dependencies; strictly offline typing, dictionaries, and locally imported models.
