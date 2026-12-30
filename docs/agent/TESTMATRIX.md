# Testmatrix — Tapwing `v2.14.0` (`docs/agent/TESTMATRIX.md`)

Stand: `2026-12-30` · Release-Commit: `e493c05` (Tag `v2.14.0`, `versionCode = 36`)
Gerät: **HONOR `WKL-AN20` (`HNWKL`)**, Android `17` (API `37`), `arm64-v8a`, `15,545,452 kB` RAM, `1320 × 2868` px @ `560 dpi`, `120 Hz` (`8.33 ms` Budget).
Schutzstatus: Produktiv-App `com.tapwing.keyboard` (`v2.12.1`, `versionCode=34`) **unverändert**; `default_input_method` = `com.tapwing.keyboard/.ime.TapwingInputMethodService`, `font_scale = 1.0`, `animator_duration_scale = 1.0`, `night = yes` wiederhergestellt.

---

## 1. Automatisierte Instrumentation-Tests (`playDebug` + `playDebugAndroidTest`, `25/25 PASS`)

Befehl: `am instrument` auf HONOR `WKL-AN20` nach frischem Build & Install (`0818007` / `feat/track-c-d-polish` `9694e0f`). Laufzeit: **`17.452 s`**, **`OK (25 tests)`**.

| Testklasse | Testfälle | Ergebnis |
| --- | --- | --- |
| `EmojiPanelInstrumentedTest` | `emojiPanelBrowseModeRendersAbcAndInsertsEmoji` | **PASS** |
| `EverydayKeyboardMatrixInstrumentedTest` | `inlineAutofillCoordinatorCreatesValidRequestAndRejectsStaleResponses`, `encryptedAdaptiveDictionaryPersistsLearningWithoutOneTimeTypoPollution`, `limitedInputConnectionDegradesGracefullyWithoutCrash`, `rtlAndCombiningEmojiEditTextRoundTrip`, `encryptedClipboardStorePersistsUnicodeRejectsOtpAndPreventsResurrection`, `realEditTextInputConnectionHandlesGraphemeClustersAndBackwardsSelection`, `devicePredictionLatencyStaysFastForGermanAndEnglish` | **PASS** (7/7) |
| `SensitiveEditorInstrumentedTest` | `realEditorInfoRespectsPasswordOtpAndNoPersonalizedLearning`, `clipboardSensitiveFlagIsDetectedFromRealClipDescription`, `otpPasswordVisibleWebNumberAndEmailFieldClassification` | **PASS** (3/3) |
| `SettingsUiInstrumentedTest` | `privacyAndLicensesScreensAreReachableFromSettingsHome` | **PASS** |
| `AccessibilityAndRtlInstrumentedTest` | `onboardingWizardButtonsMeet48DpAndStayVisibleUnder200PercentFontAndRtl`, `interactiveTargetMeets48DpAndExposesTalkBackLabelUnder200PercentFontAndRtl` | **PASS** (2/2) |
| `StorageSecurityInstrumentedTest` | `personalProfileStorageRoundTripAndClearDoNotResurrect` | **PASS** |
| `ReleaseSmokeTest` | `settingsLaunchesAndNavigates`, `proguardSensitiveClassesSurviveReleaseMinification`, `waveACoreContractsSurviveReleaseMinification`, `keyboardPageTransitionsAndShiftStateMachineSurviveRelease`, `imeServiceIsDeclaredDirectBootAwareAndInitializes` | **PASS** (5/5) |
| `SuggestionStripHoldToTalkInstrumentedTest` | `quickDragOutOfBoundsDoesNotStartHoldOrTap`, `holdWhenStartReturnsFalseDoesNotFireRelease`, `holdPastThresholdSurvivesVoiceToolbarSwapAndReleasesOnce`, `quickTapTriggersTapNotHold` | **PASS** (4/4) |
| `DictationPipelineInstrumentedTest` | `onDeviceVoicePipelinePreservesProperNamesAndSignals` | **PASS** |

---

## 2. Manuelle / UI- & Screenshot-Prüfungen (HONOR `WKL-AN20`)

| Bereich | Prüfpunkt | Ergebnis | Beleg / Notiz |
| --- | --- | --- | --- |
| **Layouts & Panels** | `QWERTY`/`QWERTZ`, Zahlenreihe `1–0`, `?123` Symbole, `Emoji` Browse-Panel, `Clipboard`, `Tools`-Grid | **PASS** | Screenshots `final_keyboard_dark.png`, `final_keyboard_123.png`, `final_keyboard_emoji.png`, `final_keyboard_clipboard.png`, `final_keyboard_tools.png` — scharf, null Überlappung |
| **Emoji-Fix & Fußzeile** | Emoji öffnen, Browse-Ansicht sichtbar, Emoji einfügen (`🥹`), `ABC`-Rückkehr, Abstand zum System-Globus unten links | **PASS** | `#565` + `#568` (`44 dp` `computeSubPanelFooterSpacerDp`); `EmojiPanelInstrumentedTest` + `trackb_emoji.png` + `final_keyboard_emoji.png` |
| **Themes & Schriftgrad** | Dunkelmodus, Hellmodus, `200 %` System-Schriftgröße | **PASS** | `final_settings_dark.png`, `final_settings_light.png`, `final_settings_font200.png` — keine Abschneidungen, 3-Schritt-Onboarding-Karte lesbar (`Step 2 of 3 · Select`) |
| **System-Globus** | Zentrierter `cd_switch_language`-Globus vs. Android-System-Globus unten links | **PASS** | Sauber getrennt in Hell- & Dunkelmodus (`preview_keyboard_light.png`, `final_keyboard_dark.png`) |
| **Animationen entfernen** | `animator_duration_scale = 0.0` | **PASS** | Tastatur öffnet & reagiert ohne Absturz (`shouldReduceAnimations` per `TapwingMotionTest` unit-getestet); Skala auf `1.0` zurückgesetzt |
| **Process Death** | `am kill com.tapwing.keyboard.debug` → Fokus auf `field_single_line` | **PASS** | `mInputShown=true`, `0` Crashes in `logcat -b crash` |
| **Monkey-Test** | `500` Events (`--throttle 50`) **nur** gegen `com.tapwing.keyboard.debug` | **PASS** | `0` Crashes, `0` ANRs |
| **Feldtypen** | Text, Cursor/Selektion, Multiline, Passwort/Inkognito (`IME_FLAG_NO_PERSONALIZED_LEARNING`), Login, OTP, E-Mail, URL, Zahl, WebView | **PASS (Instr.)** | `SensitiveEditorInstrumentedTest` & `EverydayKeyboardMatrixInstrumentedTest` |
| **Modelle & Cloud** | 3 lokale Modelle (Ultra, FastConformer DE, Gemma 4 E2B), Migration entfernter IDs, sichere Altdatei-Bereinigung, Gemini/Groq-Vertrag | **PASS (Unit + CI)** | `LocalModelMigrationAndCleanupTest`, `LocalAudioLlmAndCatalogTest`, `CloudGeminiGroqContractTest`, `LocalModelValidationTest`; Play-Host-Audit `8 → 5`, FOSS `0` |
| **Einstellungen** | 20 sichtbare `MinimalToggleRow`-Schalter (4 unter Erweitert), 5 Bereiche, 3 Onboarding-Schritte, Wirkung jeder verbleibenden Einstellung | **PASS (Unit + UI)** | `SettingsEffectVerificationTest` (`#568`) |
| **Diktat (akustisch / WAV)** | Sherpa-ONNX Eval auf HONOR `WKL-AN20`: Ultra vs. v3 vs. FastConformer | **PASS (Vorprüfung Spur A)** | Ultra `6,2 %` DE / `40 %` kurz-DE / `1,7 %` EN (`148 ms` warm p50) |
| **Diktat (echtes Mikrofon)** | Menschliches Besprechen in ruhiger/lauter Umgebung & Raumakustik | **OFFEN (Owner)** | Nicht automatisiert durchführbar |

---

## 3. R8-Release-Testbuild & Performance-Gate (`-PtapwingTestBuild=true`)

Build: `app/build/outputs/apk/play/release/app-play-release.apk` (`75,170,567 B`, `71.69 MiB`, `versionName=2.13.0-test`, R8-minifiziert, `applicationIdSuffix = ".debug"`, `lintVitalRelease`: `0` Errors / `0` Warnings).

| Metrik | Debug-Basislinie (`v2.13.0`) | R8 (`-PtapwingTestBuild=true`) | Hinweis |
| --- | ---: | ---: | --- |
| Crashes (`logcat -b crash`) | `0` | **`0`** | `SettingsActivity` & IME sauber |
| `TOTAL PSS` (0 Modelle) | `324,3 MiB` (`332,092 kB`) | **`145,7 MiB` (`149,196 kB`)** | **`-55,1 %`** |
| Kaltstart `SettingsActivity` (Median, 3 Läufe) | `356 ms` (Debug) | `432 ms` (Roh) / **`429 ms`** (`speed-profile`) | `410 / 429 / 429 ms` |
| Tastatur sichtbar (`mInputShown=true`) | `73 ms` (warm) | `352 ms` (erster Start nach Install) | — |
| `gfxinfo` (uncompiliert, 40 Taps + 2 Swipes, Live-Suche) | `30,50 %` janky (`p95 129 ms`) | `11,45 %` janky (`p50 6 ms`, `p95 24 ms`, `GPU p95 2 ms`) | `393` Frames |
| `gfxinfo` (`speed-profile`, 40 Taps, Live-Suche) | — | `8,14 %` janky (`p50 8 ms`, `p95 16 ms`, `max 27 ms`) | `295` Frames |
| `gfxinfo` (`speed` AOT, 40 Taps, Live-Suche) | — | `6,74 %` janky (`p50 5 ms`, `p95 19 ms`, `GPU p95 2 ms`) | `282` Frames |
| **`gfxinfo` isoliert** (statische leere Suche `"zzzz"`, 40 Taps + 2 Swipes) | — | **`6,07 %` janky** (`23/379`, `p50 5 ms`, `p90 13 ms`, `p95 19 ms`, `p99 42 ms`, `GPU p50/p95 2/7 ms`) | **`92,88 %` (`352/379`) ≤ `16 ms`**; 120-Hz-Budget = `8,33 ms` |

*Ehrliche Einordnung:* `DebugKeyboardMatrixActivity` existiert im Release-Build nicht; die Messung lief daher im selben Prozess (`com.tapwing.keyboard.debug`) über `SettingsActivity`s Suchfeld (im isolierten Lauf vorab mit `"zzzz"` auf statischer Leeransicht). Auf dem 120-Hz-Display (`8,33 ms` Vsync-Budget) liegen `p50 = 5 ms` und `GPU p95 = 7 ms`, während `23/379` (`6,07 %`) als Janky und `27/379` (`7,12 %`) über `16 ms` gemessen wurden.

---

## 4. Pre-Release-Qualitäts- & Sicherheits-Gates (`0818007`)

| Gate | Ergebnis |
| --- | --- |
| Unit-Tests `playDebug` / `fossDebug` | **`1,164`** (`1` skip, `0` fail) / **`1,137`** (`3` skip, `0` fail) |
| Kover Instruction / Branch / Line | **`71,90 %`** / **`57,76 %`** / **`73,46 %`** (`koverVerify`: **PASS**) |
| Lint (`play`/`foss`, Debug & Release) | **`0` Errors** (`79` Debug / `77` Release Warnungen, `1` Hint; `lintVitalRelease`: `0`/`0`) |
| `check-16kb-alignment.sh` | **`16KB_ALIGN_OK`** (`play`: `8` `.so`, `foss`: `7` `.so`, 0 Llamatik/Whisper-Libs) |
| `check-flavor-network-audit.py --foss-aab` | **PASS** (`play`: **`5`** Hosts, `foss`: **`0`** Hosts) |
| `check-manifest-allowlist.py` | **PASS** (`play`: `9P`/`8C`, `foss`: `3P`/`6C`) |
| DE WER / FC (`tatoeba_de_2000`) | **`6,72 %`** (`0.06719658`) / **`0,1325 %`** (`0.00132479`) — **PASS** |
| EN WER / FC (`tatoeba_en_2000`) | **`4,62 %`** (`0.04623980`, exakt `+0,0040 pp`) / **`0,2055 %`** (`0.00205510`, exakt `+0,00001 pp`) — gerundet **PASS** |
| Swipe Top-1 DE / EN (`REAL_FUTO`) | **`77,00 %`** (`p95 = 6,86 ms`) / **`75,67 %`** (`p95 = 7,29 ms`) — **PASS** |
| 20k-Soak (`ImeSoakTest`) | **`p95 = 0,0666 ms`** (`p50 = 0,0090 ms`, `p99 = 0,3960 ms`) — **PASS** |
