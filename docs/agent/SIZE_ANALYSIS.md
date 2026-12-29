# Release AAB Size Analysis (`docs/agent/SIZE_ANALYSIS.md`)

Stand: `2026-12-29` · Basis: `origin/main` @ `6df32a9` (`v2.12.1`, `versionCode = 34`) · ABI: `arm64-v8a`

All numbers below were measured directly from freshly built release bundles:
- `app/build/outputs/bundle/playRelease/app-play-release.aab`
- `app/build/outputs/bundle/fossRelease/app-foss-release.aab`

---

## 1. Executive Summary

| Bundle | Total AAB Bytes | Total MiB | `BUNDLE-METADATA` (stripped before APK delivery) | Estimated User-Delivered Payload |
| --- | ---: | ---: | ---: | ---: |
| **`playRelease`** | `63,346,318` | `60.41 MiB` | `13,078,738 B` (`12.47 MiB`, `20.6%`) | **`~47.94 MiB`** (`50,267,580 B`) |
| **`fossRelease`** | `56,339,898` | `53.73 MiB` | `10,685,132 B` (`10.19 MiB`, `19.0%`) | **`~43.54 MiB`** (`45,654,766 B`) |
| **Delta (`play - foss`)** | `+7,006,420` | `+6.68 MiB` | `+2,393,606 B` (`+2.28 MiB`) | **`+4.40 MiB`** (`+4,612,814 B`) |

Key takeaway:
- **`BUNDLE-METADATA` (`proguard.map` + `liblitertlm_jni.so.sym`) is ~20% of the `.aab` file size**, but is **never downloaded by end users** (Google Play / `bundletool` strips it when generating APKs).
- Of the actual user-delivered payload, **native ML runtime `.so` libraries account for ~71% (`33.95 MiB` `play` / `31.21 MiB` `foss`)**, bundled language/swipe assets account for **~18% (`8.43 MiB` / `8.37 MiB`)**, and DEX accounts for **~9.5% (`4.56 MiB` `play` / `3.17 MiB` `foss`)**.

---

## 2. Category Breakdown

### 2.1 `playRelease` (`63,346,318` bytes / `60.41 MiB`)

| Category | Compressed Bytes | Compressed MiB | Share of AAB | Uncompressed Bytes | Uncompressed MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| `native (.so)` (16 libs) | `35,601,557` | `33.95 MiB` | `56.2%` | `90,224,800` | `86.05 MiB` |
| `BUNDLE-METADATA` (7 files) | `13,078,738` | `12.47 MiB` | `20.6%` | `145,014,201` | `138.30 MiB` |
| `assets` (65 files) | `8,834,551` | `8.43 MiB` | `13.9%` | `22,063,551` | `21.04 MiB` |
| `dex` (2 files) | `4,778,709` | `4.56 MiB` | `7.5%` | `10,200,644` | `9.73 MiB` |
| `root` / Java resources (196 files) | `605,311` | `0.58 MiB` | `1.0%` | `1,977,715` | `1.89 MiB` |
| `other` (manifest, proto, tables) | `243,216` | `0.23 MiB` | `0.4%` | `753,050` | `0.72 MiB` |
| `res` | `94,948` | `0.09 MiB` | `0.1%` | `190,630` | `0.18 MiB` |

### 2.2 `fossRelease` (`56,339,898` bytes / `53.73 MiB`)

| Category | Compressed Bytes | Compressed MiB | Share of AAB | Uncompressed Bytes | Uncompressed MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| `native (.so)` (15 libs) | `32,720,886` | `31.21 MiB` | `58.1%` | `83,333,312` | `79.47 MiB` |
| `BUNDLE-METADATA` (7 files) | `10,685,132` | `10.19 MiB` | `19.0%` | `107,466,836` | `102.49 MiB` |
| `assets` (63 files) | `8,772,059` | `8.37 MiB` | `15.6%` | `21,640,321` | `20.64 MiB` |
| `dex` (2 files) | `3,323,435` | `3.17 MiB` | `5.9%` | `6,823,468` | `6.51 MiB` |
| `root` / Java resources (166 files) | `556,547` | `0.53 MiB` | `1.0%` | `1,690,208` | `1.61 MiB` |
| `other` (manifest, proto, tables) | `217,642` | `0.21 MiB` | `0.4%` | `610,024` | `0.58 MiB` |
| `res` | `6,441` | `0.01 MiB` | `0.0%` | `19,546` | `0.02 MiB` |

---

## 3. Native `.so` Inventory (`arm64-v8a`)

| Library | Compressed | Uncompressed | Runtime / Owner | Flavor |
| --- | ---: | ---: | --- | --- |
| `libsherpa-onnx-jni.so` | `9,307,383 B` (`8.88 MiB`) | `24,914,464 B` | Sherpa-ONNX (offline ASR) | `play` + `foss` |
| `libllama_jni.so` | `8,913,037 B` (`8.50 MiB`) | `24,089,472 B` | Llamatik (GGUF / Whisper) | `play` + `foss` |
| `liblitertlm_jni.so` | `4,640,032 B` (`4.43 MiB`) | `10,005,592 B` | LiteRT-LM (on-device Audio-LLM) | `play` + `foss` |
| `libLiteRt.so` | `3,737,239 B` (`3.56 MiB`) | `8,660,792 B` | LiteRT-LM core | `play` + `foss` |
| `libdigitalink.so` | `2,880,671 B` (`2.75 MiB`) | `6,891,488 B` | ML Kit Digital Ink (stylus) | **`play` only** |
| `libLiteRtClGlAccelerator.so` | `2,003,005 B` (`1.91 MiB`) | `4,218,336 B` | LiteRT-LM GPU/OpenCL delegate | `play` + `foss` |
| `libllama-common.so` | `1,481,805 B` (`1.41 MiB`) | `4,159,808 B` | Llamatik | `play` + `foss` |
| `libllama.so` | `1,082,825 B` (`1.03 MiB`) | `3,076,592 B` | Llamatik | `play` + `foss` |
| `libggml-base.so` | `378,675 B` (`0.36 MiB`) | `1,000,304 B` | Llamatik / GGML | `play` + `foss` |
| `libwhisper.so` | `371,984 B` (`0.35 MiB`) | `1,087,888 B` | Llamatik / Whisper | `play` + `foss` |
| `libomp.so` | `334,806 B` (`0.32 MiB`) | `965,024 B` | OpenMP (Llamatik) | `play` + `foss` |
| `libggml-cpu.so` | `311,088 B` (`0.30 MiB`) | `776,080 B` | Llamatik / GGML CPU | `play` + `foss` |
| `liblitert_jni.so` | `97,704 B` (`0.09 MiB`) | `237,240 B` | LiteRT-LM JNI | `play` + `foss` |
| `libggml.so` | `52,808 B` (`0.05 MiB`) | `121,392 B` | Llamatik / GGML | `play` + `foss` |
| `libdatastore_shared_counter.so` | `4,253 B` | `10,376 B` | AndroidX DataStore | `play` + `foss` |
| `libandroidx.graphics.path.so` | `4,242 B` | `9,952 B` | AndroidX Graphics Path | `play` + `foss` |

Totals by ML engine family (compressed):
- **Llamatik / GGML / Whisper (8 libs):** `12.92 MiB` (`13,526,927 B`)
- **LiteRT-LM (4 libs):** `10.48 MiB` (`10,477,980 B`)
- **Sherpa-ONNX (1 lib):** `8.88 MiB` (`9,307,383 B`)
- **ML Kit Digital Ink (`play` only, 1 lib):** `2.75 MiB` (`2,880,671 B`)

---

## 4. Assets, DEX & Java Resources Breakdown

### 4.1 `base/assets/`

| Folder / File | Files | Compressed | Uncompressed | Notes |
| --- | ---: | ---: | ---: | --- |
| `dictionaries/` | 13 | `5,268,314 B` (`5.02 MiB`) | `13,858,784 B` | `de.tsv` (`820 KB`), `en.tsv` (`759 KB`), + 11 languages |
| `models/` | 3 | `1,968,969 B` (`1.88 MiB`) | `2,120,622 B` | `swipe-model.bin` (`1.97 MB` comp / `2.12 MB` uncomp) |
| `ngrams/` | 15 | `1,468,137 B` (`1.40 MiB`) | `5,394,753 B` | Bigram/trigram tables across languages |
| `manifest.json` + `packmapping.pb` | 2 | `62,492 B` (`61 KiB`) | `423,230 B` | **`play` only** (ML Kit metadata) |
| `PublicSuffixDatabase.list` | 1 | `42,484 B` (`41 KiB`) | `132,737 B` | OkHttp PSL — present in **both** `play` and `foss` |
| `layouts/` | 31 | `24,155 B` (`24 KiB`) | `133,425 B` | Keyboard layout definitions |

### 4.2 `base/dex/`

| File | `playRelease` (comp / uncomp) | `fossRelease` (comp / uncomp) |
| --- | --- | --- |
| `classes.dex` | `126,434 B` / `263,340 B` | `124,860 B` / `259,608 B` |
| `classes2.dex` | `4,652,275 B` / `9,937,304 B` | `3,198,575 B` / `6,563,860 B` |

### 4.3 `base/root/` (Java Resources)

| Group | Files | `playRelease` (comp / uncomp) | `fossRelease` (comp / uncomp) |
| --- | ---: | --- | --- |
| `emoji_*.tsv` | 12 | `418,522 B` / `1,328,593 B` | `418,522 B` / `1,328,593 B` |
| `org/apache/commons/codec/**` | 128 | `99,419 B` / `233,943 B` | `99,419 B` / `233,943 B` |
| `META-INF/third_party_licenses/**` | 2 (`play`) | `47,249 B` / `285,266 B` | `0 B` |
| `META-INF/*` (NOTICE/LICENSE/services) | 22 / 18 | `26,455 B` / `73,612 B` | `26,149 B` / `73,197 B` |
| `kotlin/**` (`.kotlin_builtins`) | 8 | `12,457 B` / `54,475 B` | `12,457 B` / `54,475 B` |

---

## 5. Safe, Feature-Preserving Size Reduction Opportunities

| # | Opportunity | Target File(s) | Measured Saving (Compressed / Uncompressed) | Risk | Action |
| --- | --- | --- | --- | --- | --- |
| **1** | **Exclude unused `commons-codec` Beider-Morse tables & `.kotlin_builtins`** (`org/apache/commons/codec/language/bm/**`, `kotlin/**/*.kotlin_builtins`) | `app/build.gradle.kts` (`packaging.resources.excludes`) | **`-111,876 B` (`-109 KiB`) comp / `-288,418 B` (`-282 KiB`) uncomp** in BOTH `play` and `foss` | Very low (zero runtime use; no `kotlin-reflect`, no Beider-Morse phonetic encoder) | Request via `@coordinator [shared-file-request]` |
| **2** | **Scope `okhttp` to `playImplementation` (or stub adapter in `foss`)** | `app/build.gradle.kts` + flavor source sets | **`-42,484 B` (`PublicSuffixDatabase.list`) + OkHttp/Okio DEX (~250–350 KiB)** in `fossRelease` | Low–Medium (requires moving OkHttp calls behind flavor-scoped transport) | Future refactor (post-Wave 2) |
| **3** | **Replace `material-icons-extended` with local `ImageVector`s for the 98 icons actually used** | `app/build.gradle.kts` + `ui/` | Smaller `classes2.dex` + significantly faster R8/debug builds (`app-play-debug.apk` currently `420 MiB`) | Low–Medium (mechanical icon extraction; zero visual change) | Future UI cleanup |
| **4** | **Move non-core bundled dictionaries/ngrams (11 non-DE/EN languages) to on-demand packs** | `app/src/main/assets/{dictionaries,ngrams}/` + `OfflineDictionaryPackManager` | Up to **`-4.8 MiB` comp / `-15.4 MiB` uncomp** if only DE/EN ship in base APK | Medium (UX trade-off: non-DE/EN users need 1-tap pack download or SAF import in `foss`) | Evaluate with user/product decision |
| **5** | **Dynamic Feature Modules / Play Feature Delivery for optional local LLM runtimes** (`Llamatik` `12.92 MiB`, `LiteRT-LM` `10.48 MiB`, `libdigitalink.so` `2.75 MiB`) | Gradle dynamic-feature modules (`play`) | Up to **`-23 to -26 MiB` compressed** off base `play` install size | High (architectural; must keep `foss` self-contained or offer split APKs) | Long-term roadmap |

### Coordinator Shared-File Request (Opportunity #1)

Exact diff for `app/build.gradle.kts` under `packaging.resources.excludes`:
```kotlin
            excludes += setOf(
                "/META-INF/*.version",
                "/META-INF/proguard/**",
                "/META-INF/maven/**",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "kotlin/**/*.kotlin_builtins",
                "org/apache/commons/codec/language/bm/**"
            )
```
Measured impact: **-111,876 bytes compressed (-288,418 bytes uncompressed)** on both `playRelease` and `fossRelease`, zero feature loss, zero license files touched (`META-INF/NOTICE*` and `META-INF/LICENSE*` remain merged).
