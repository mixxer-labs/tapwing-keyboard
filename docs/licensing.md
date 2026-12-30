# Tapwing Licensing

Tapwing is free and open-source software licensed under the **MIT License**.
Copyright (c) 2026 Manuel Blasaditsch. The full text is in [LICENSE](../LICENSE).

## What MIT covers

The MIT license covers the source code of this repository: Kotlin sources,
Gradle build logic, scripts, tests and the documentation written for this
project. You may use, modify, merge, publish, distribute, sublicense and sell
copies, as long as the copyright notice and the license text stay with the
software.

## What MIT does not cover

Some bundled data files and models come from other projects and keep their own
licenses. They are listed in [NOTICE.md](../NOTICE.md) and annotated per path in
[REUSE.toml](../REUSE.toml):

- Dictionaries: CC-BY-SA-4.0 (FrequencyWords, Tatoeba, German Wiktionary).
- N-gram tables: CC-BY-2.0-FR (Tatoeba).
- Neural next-word models (downloaded at runtime, not part of this repository):
  ODC-By-1.0 AND CC-BY-2.0-FR.
- Swipe model: MIT (trained by Destin Moss on the FUTO swipe dataset).
- Silero VAD: MIT.

If you redistribute the app or the data, keep the attributions from
`NOTICE.md` and the license texts in `LICENSES/`.

## Trademarks

The name **Tapwing** and the Tapwing logo are not licensed under MIT. See
[TRADEMARKS.md](../TRADEMARKS.md) for fork naming and branding rules.

## History

Up to and including commit `2999b7ea6d6f50f4d9ca2396b0768aec2a5e0df2`
(`v2.11.2`) the project was published under `GPL-3.0-or-later`; earlier
revisions up to `299dc28b80e791e750cff20ff10694b031d6604e` were additionally
available under `Apache-2.0`. Those revisions keep their original licenses.
Releases published under GPL stay GPL; the MIT license applies from the commit
that introduced this file onward.

## Machine-readable metadata

License information per file lives in [REUSE.toml](../REUSE.toml) and in SPDX
headers. `reuse lint` and `scripts/check-spdx-headers.sh` verify it in CI.
