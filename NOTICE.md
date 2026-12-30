# Third-Party Notices

Tapwing itself is licensed under the MIT License (see [LICENSE](LICENSE)).
Copyright (c) 2026 Manuel Blasaditsch.

The following bundled data files and models are **not** covered by the MIT
license. They keep the licenses of their upstream projects. The MIT license
applies to the source code, not to these files.

| Path | Content | License | Attribution |
| --- | --- | --- | --- |
| `app/src/main/assets/dictionaries/*.tsv.gz` | Word-frequency dictionaries for 13 languages | CC-BY-SA-4.0 (data), MIT (code of FrequencyWords) | [hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords), Tatoeba contributors, German nouns from [gambolputty/german-nouns](https://github.com/gambolputty/german-nouns) (German Wiktionary) |
| `app/src/main/assets/ngrams/*.tsv.gz` | Bigram and trigram tables | CC-BY-2.0-FR | Tatoeba contributors (tatoeba.org) |
| Neural next-word models (en, es, fr, de) — downloaded at runtime, not bundled in this repository | ODC-By-1.0 AND CC-BY-2.0-FR | Destin Moss (youcoded.ai); FineWeb / FineWeb-2 (Hugging Face); Tatoeba contributors |
| `app/src/main/assets/models/swipe-model.bin` | Neural swipe model | MIT | Destin Moss (youcoded.ai); training data from the FUTO swipe dataset, Copyright (c) 2025 FUTO (MIT, see `FUTO-SWIPE-DATA-LICENSE.txt`) |
| `app/src/main/assets/models/silero_vad*` | Voice activity detection | MIT | Copyright (c) 2020-present Silero Team |

Full license texts are in [`LICENSES/`](LICENSES/). The app shows the same
information under **Settings → System → Open-Source & Model Licenses**.

## Runtime libraries

Bundled runtime libraries (AndroidX, Jetpack Compose, Kotlin Coroutines,
OkHttp, Apache Commons Compress, Sherpa-ONNX, ONNX Runtime, Silero) keep
their own licenses (Apache-2.0 or MIT) and are listed in
`app/src/main/java/com/tapwing/keyboard/ai/OpenSourceLicensesCatalog.kt`.

Google ML Kit and Google Play services libraries are proprietary and are
governed by Google's terms. Under the MIT license no additional GPL linking
exception is required.

## Downloadable models

Speech and language models that users download inside the app are not part of
this repository. Each download keeps its upstream license, which the app shows
before download.
