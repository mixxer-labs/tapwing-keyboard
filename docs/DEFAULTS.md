# Tapwing Defaults & Begründungen (`docs/DEFAULTS.md`)

Stand: `2026-12-28` · Zielversion: `2.12.0` (`versionCode = 32`) · Quelle: [`TapwingPreferenceModels.kt`](../app/src/main/java/com/tapwing/keyboard/data/TapwingPreferenceModels.kt)

> **Migrationsregel:** Neue Defaults gelten **ausschließlich für Neuinstallationen**. Bestehende `2.11.1`-Installationen werden über `DEFAULTS_MIGRATION_VERSION = 1` ([`TapwingPreferences.kt`](../app/src/main/java/com/tapwing/keyboard/data/TapwingPreferences.kt)) erkannt; fehlende Alt-Schlüssel (`THEME_MODE`, `DARK_MODE`, `SHOW_SPACEBAR_LABEL`) werden einmalig auf den bisherigen Stand (`SLATE`, `DARK`, `false`) gesetzt, gespeicherte Nutzerentscheidungen niemals überschrieben.

---

## 1. Empirische Entscheidungen (gemessen)

| Einstellung | Entscheidung ab Werk | Messung / Begründung |
| --- | --- | --- |
| `showGermanUmlautKeys` (DE) | `false` (Umlaute per Long-Press) | Mit separaten ä/ö/ü-Tasten schrumpft die mittlere/untere Tastenbreite auf 400 dp Display von ~40 dp (10 Tasten) auf ~36,4 dp (11 Tasten, −9 % Trefferbreite pro Buchstabe). Für Neunutzer überwiegt die größere Trefferfläche für alle 26 Buchstaben; Power-User können die Umlauttasten jederzeit einschalten. |
| `roundedExpressiveKeys` / `classicRectKeys` | `roundedExpressiveKeys = true`, `classicRectKeys = false` | Bei gleicher Gesamthöhe (`265 dp`, 5 Reihen) liefert `classicRectKeys` 3 dp höhere sichtbare Kappe (`51 dp` vs. `48 dp` bei 2.5 dp vs. 1.0 dp Innenabstand), aber `TouchModel` und `BoardTouchCoordinator` nutzen die **gesamte** Row-Slot-Hitbox (`53 dp`), nicht nur die gemalte Kappe. Die volle Trefferfläche ist daher identisch; die runden Material-3-Tasten bleiben Standard, klassische Rechtecke sind 1-Tap-Option. |
| `longPressDelayMs` | `280 ms` | Bereich `150–500 ms`. `280 ms` liegt bewusst über typischen Tipppausen/Rollover-Kontakten (< 180 ms) und unter AOSP-Standard (`300–400 ms`), sodass Umlaute und Zweitzeichen flott erscheinen, ohne Fehlauslösungen zu provozieren. |
| `dictationProvider` | `AiProviderType.GROQ_API` (fail-closed!) | **Sicherheitsprüfung:** Sowohl `ExternalVoiceSessionRunner` als auch `VoicePipelinePolicy.createPlan(...)` erzwingen vor jedem Cloud-Aufruf `CloudProviderPolicy.consentOrNull(...) != null` **und** gültigen API-Schlüssel. Ohne explizite Einwilligung sind `cloudAudioAllowed`, `cloudCleanupAllowed` und `cloudCursorContextAllowed` `false` — durch Unit-Test `defaultGroqDictationProviderNeverSendsDataWithoutConsent` abgesichert. |
| `themeMode` & `darkMode` | **System**: `ThemeMode.DYNAMIC` (API 31+) / `ThemeMode.SLATE` (API 29–30), `DarkModePreference.SYSTEM` | Vorher fest `SLATE` + `DARK`. Folgt nun ab Werk dem System-Theme und Hell/Dunkel-Modus; auf Android 12+ automatisch Material You. Bestandsnutzer behalten `SLATE`/`DARK`. |
| `showSpacebarLanguageLabel` | **System**: `enabledLocales.size > 1` | Vorher fest `false`. Bei genau einer aktiven Sprache bleibt die Leertaste ruhig und leer; ab zwei Sprachen zeigt sie automatisch das aktive Sprachlabel. Bestandsnutzer behalten `false`. |
| `enabledLocales` | **System**: aus `LocaleList.getDefault()` | Vorher wurde immer eine Zweitsprache ergänzt. Jetzt werden die unterstützten Sprachen der Android-Systemsprachliste in Reihenfolge übernommen (Fallback `["en"]`). |
| `hapticFeedback` | `true` (respektiert System & Hardware) | `RichHapticsPlayer` ruft `View.performHapticFeedback(...)` **ohne** `FLAG_IGNORE_GLOBAL_SETTING` auf und prüft `vibrator.hasVibrator()`. Ist System-Tastenhaptik aus oder kein Vibrator vorhanden, bleibt Tapwing still. |
| `splitKeyboardMode` & `keyboardHeight` | `AUTO` / `NORMAL` (`100 %`) | `KeyboardGridMetrics` adaptiert Höhe im Querformat (`<= 46 %` Bildschirmhöhe) sowie Split automatisch nach Bildschirmbreite/Foldable-Postur (`FoldPosture.BOOK` / `UNFOLDED_VERTICAL`). |

---

## 2. Vollständige Referenz aller `TapwingPrefs`-Felder

Kategorien: **Lokal an** (nützlich, lokal, Gate bestanden), **System/Gerät** (automatisch nach OS/Display), **Opt-in** (Cloud, Kontext, Download, Experimentell), **Status** (interner Zustand).

### Sprache & Layout

| Feld | Default | Kategorie | Begründung / Messwert |
| --- | --- | --- | --- |
| `activeLocale` | `defaultActiveLocale()` (erste unterstützte Systemsprache, Fallback `"en"`) | System/Gerät | Sofort richtige Tastatursprache beim ersten Tippen. |
| `enabledLocales` | `defaultEnabledLocales()` (aus `LocaleList.getDefault()`) | System/Gerät | Bildet tatsächliche Gerätesprachen ab. |
| `appUiLocale` | `"system"` | System/Gerät | Folgt der Android-App-/Systemsprache. |
| `multilingualPredictions` | `true` | Lokal an | Hilft bei zweisprachiger Eingabe ohne Netzwerk. |
| `showNumberRow` | `true` | Lokal an | Vermeidet ständigen Wechsel in `?123` bei Zahlen/PINs. |
| `showGermanUmlautKeys` | `false` | Opt-in | Größere Trefferbreite auf 400 dp (+9 % pro Taste). |
| `showSpacebarLanguageLabel` | `enabledLocales.size > 1` | System/Gerät | Ruhige Leertaste bei 1 Sprache, Orientierung ab 2 Sprachen. |
| `enterKeyAlwaysNewline` | `false` | Opt-in | Standard-IME-Aktionen (`Senden`, `Suchen`, `Los`) bleiben nutzbar. |
| `roundedExpressiveKeys` | `true` | Lokal an | Material-3-Expressive-Optik bei identischer Slot-Hitbox. |
| `classicRectKeys` | `false` | Opt-in | Klassische Rechtecktasten als bewusste Alternative. |
| `showKeyBorders` | `false` | Opt-in | Ruhigeres Pixel-/Material-3-Erscheinungsbild. |
| `showKeyPopupPreview` | `true` | Lokal an | Sofortige visuelle Tipp-Rückmeldung. |
| `keyboardHeight` | `KeyboardHeightMode.NORMAL` (48 dp) | System/Gerät | Ausgewogen für Phone; Querformat automatisch begrenzt. |
| `keyboardScalePercent` | `100` (75–135 %) | Lokal an | Neutrale Basis-Skalierung. |
| `keyboardBottomLiftDp` | `0` (0–48 dp) | Opt-in | Nur bei Bedarf für Gestenleisten-Komfort. |
| `showBottomNavBar` | `true` | Lokal an | Verhindert Kollisionen mit System-Gestenbereich. |
| `longPressDelayMs` | `280` (150–500 ms) | Lokal an | Schnell genug für Umlaute, über typischer Rollover-Dauer. |
| `oneHandedMode` | `OneHandedMode.OFF` | Opt-in | Normale zweihändige Breite als Basis. |
| `splitKeyboardMode` | `SplitKeyboardMode.AUTO` | System/Gerät | Split automatisch auf Tablets / aufgeklappten Foldables. |
| `floatingKeyboardEnabled` | `false` | Opt-in | Spezialmodus für große Displays. |
| `floatingKeyboardWidthPercent` | `80` | Opt-in | Greift erst bei aktiviertem Floating-Modus. |
| `floatingKeyboardOffsetXDp` | `0` | Status | Position des Floating-Fensters. |
| `floatingKeyboardOffsetYDp` | `0` | Status | Position des Floating-Fensters. |
| `hapticFeedback` | `true` | System/Gerät | Nutzt System-Haptik, respektiert globale Abschaltung. |
| `hapticIntensityPercent` | `100` | Lokal an | Volle System-Haptik-Skalierung (10–100 %). |
| `hapticUseRichComposition` | `false` | Opt-in | Klassische `performHapticFeedback`-Basis ist OEM-kompatibler. |
| `soundOnKeypress` | `false` | Opt-in | Tastentöne standardmäßig aus (alltagstauglich & sparsam). |

### Erscheinungsbild & Onboarding

| Feld | Default | Kategorie | Begründung / Messwert |
| --- | --- | --- | --- |
| `themeMode` | `DYNAMIC` (API 31+) / `SLATE` (API 29–30) | System/Gerät | Folgt Material You ab Android 12; Bestandsnutzer behalten `SLATE`. |
| `darkMode` | `DarkModePreference.SYSTEM` | System/Gerät | Folgt Hell/Dunkel-Modus des Geräts; Bestandsnutzer behalten `DARK`. |
| `appleModeEnabled` | `false` | Opt-in | Alternatives Glass-Preset. |
| `customBackgroundImagePath` | `""` | Opt-in | Kein eigenes Hintergrundbild ab Werk. |
| `customBackgroundDimPercent` | `55` | Opt-in | Gute Lesbarkeit falls Bild gewählt wird. |
| `initialOnboardingCompleted` | `false` | Status | Steuert 3-Schritt-Onboarding beim Erststart. |
| `highContrastKeys` | `false` | Opt-in | Barrierefreiheits-Kontrastpreset. |
| `largeKeyLabels` | `false` | Opt-in | Vergrößerte Beschriftung bei Bedarf. |

### Tippen, Wischen, Lernen & Autofill

| Feld | Default | Kategorie | Begründung / Messwert |
| --- | --- | --- | --- |
| `autoCorrect` | `true` | Lokal an | T1.1–T1.4: DE WER 7,48 % (−54,7 %), EN 5,54 % (−60,1 %). |
| `autoCorrectStrength` | `NORMAL` | Lokal an | DE FC 0,10 %, EN FC 0,19 % (< 0,5 %-Gate). |
| `autoCapitalize` | `true` | Lokal an | Satzanfang automatisch groß. |
| `blockOffensiveWords` | `true` | Lokal an | Filtert beleidigende Vorschläge lokal. |
| `spellGrammarChips` | `true` | Lokal an | Lokale Grammatik- und Rechtschreib-Chips. |
| `proactiveUndo` | `true` | Lokal an | Macht Autokorrekturen mit 1 Tap rückgängig. |
| `smartBackspaceUndo` | `true` | Lokal an | Backspace direkt nach Autokorrektur stellt Original wieder her. |
| `glideTypingEnabled` | `true` | Lokal an | EN FUTO 75,7 % Top-1 / 84,7 % Top-3, DE FUTO 77,0 % Top-1 / 85,3 % Top-3 (SKNN v1 tuned + DTW). |
| `multiWordSwipeEnabled` | `false` | Opt-in | T2.4 experimentell, bewusst Opt-in. |
| `swipeTraceRecordingEnabled` | `false` | Opt-in | Lokale, anonyme Spuren-Aufzeichnung (max. 500 Traces, gesperrt in Privat-/Inkognito-/Passwortfeldern, nur manueller Export). |
| `doubleSpacePeriod` | `true` | Lokal an | Standard-Schnellpunkt per Doppelleertaste. |
| `learningEnabled` | `true` | Lokal an | Lernt lokal; deaktiviert in privaten/Inkognito-Feldern. |
| `perAppLearningEnabled` | `true` | Lokal an | Lokaler App-Kontext (nie in Passwort-/Inkognito-Feldern). |
| `perAppLanguageMemoryEnabled` | `true` | Lokal an | Merkt lokale Tastatursprache je App. |
| `perAppLocaleMap` | `emptyMap()` | Status | Gespeicherte App-Sprachzuordnung. |
| `inlineAutofillEnabled` | `true` | Lokal an | Android-Autofill/Passkey-Chips direkt in der Leiste. |
| `smartFillEnabled` | `true` | Lokal an | Lokale Smart-Fill-Vorschläge aus gespeichertem Profil. |
| `smartProfileAutoLearn` | `false` | Opt-in | Datenschutz: automatisches Lernen persönlicher Daten nur per Opt-in. |
| `profileAutoLearnNoticeSeen` | `false` | Status | Einmaliger Hinweisstatus. |
| `personalProfile` | `PersonalProfile()` | Opt-in | Leer ab Werk; nur lokal im CE-Speicher. |
| `incognitoMode` | `false` | Opt-in | Temporärer Inkognito-Modus bei Bedarf. |
| `snippetUserName` | `""` | Opt-in | Gespiegelt aus `personalProfile.fullName`. |
| `snippetUserEmail` | `""` | Opt-in | Gespiegelt aus `personalProfile.primaryEmail`. |
| `inlineMathEnabled` | `true` | Lokal an | Lokaler Rechner (`24*7=`) ohne Berechtigung. |
| `naturalShortcutsEnabled` | `true` | Lokal an | Lokale Alltagskürzel (z. B. Datum/Zeit). |
| `swipeBackspaceDeleteWord` | `true` | Lokal an | Schnelles wortweises Löschen per Wisch auf Backspace. |
| `quickBarActions` | `SETTINGS, WRITING_TOOLS, TRANSLATE, CLIPBOARD` | Lokal an | Kompakte 4-Icon-Werkzeugleiste. |

### Diktat & KI

| Feld | Default | Kategorie | Begründung / Messwert |
| --- | --- | --- | --- |
| `voiceMode` | `NATURAL_CLEANUP` | Lokal an | Bereinigtes Diktat mit Satzzeichen & Füllwort-Filter. |
| `voiceProcessingMode` | `AUTOMATIC` | Lokal an | Wählt lokal zuerst, Cloud nur mit expliziter Zustimmung & Key. |
| `voiceTwoPassPipelineEnabled` | `true` | Status | Kanonische Two-Pass-Pipeline (Legacy-Flag). |
| `voiceEngine` | `AUTO_LOCAL_FIRST` | Lokal an | Lokale Modelle haben stets Vorrang. |
| `voiceEngineTier` | `AUTO` | System/Gerät | Empfiehlt Modell passend zu Sprache & RAM. |
| `selectedWhisperModelId` | `"sherpa-fastconformer-de-pc-int8"` | System/Gerät | Empfohlenes lokales Modell; Download nur per Tap. |
| `selectedAudioLlmModelId` | `"gemma-4-e2b-it-litertlm"` | Opt-in | Großes lokales Audio-LLM; Download nur per Tap. |
| `voiceCleanupPrompt` | `""` | Opt-in | Standard-Prompt lokal gepflegt. |
| `voiceCleanupUseSystemLanguage` | `true` | System/Gerät | Passt Bereinigung an aktive Sprache an. |
| `voiceRemoveFillers` | `true` | Lokal an | Entfernt „ähm“/„uhm“ lokal. |
| `voiceAutoPunctuate` | `true` | Lokal an | Automatische Zeichensetzung. |
| `voiceAutoBulletLists` | `true` | Lokal an | Erkennt gesprochene Listen lokal. |
| `voiceMultilingualCodeSwitching` | `true` | Lokal an | Schützt DE+EN-Mischdiktat. |
| `voiceStrictLanguageLock` | `false` | Opt-in | Sperrt Diktat nur auf Wunsch auf eine Sprache. |
| `voiceCloudSendContext` | `false` | Opt-in | Datenschutz: kein Kontextversand ohne Opt-in. |
| `voiceCloudSendVocabulary` | `false` | Opt-in | Datenschutz: kein Vokabularversand ohne Opt-in. |
| `voiceAllowSystemSpeechFallback` | `false` | Opt-in | Datenschutz: kein stiller System-Speech-Fallback (A01). |
| `backupSettingsOnly` | `false` | Opt-in | Standard: Settings + Wörterbuch im Auto-Backup (ohne Keys/Clipboard/Modelle). |
| `voiceMinimizeButton` | `true` | Lokal an | Erleichtert Minimieren während langer Aufnahmen. |
| `voiceRotationGraceMs` | `1500L` | Lokal an | Erhält Aufnahme sauber über Rotation hinweg. |
| `voiceAiPolish` | `true` | Lokal an | Nutzt lokale Bereinigung/LLM; Cloud nur mit Consent. |
| `voiceSilenceAutoStop` | `SilenceAutoStop.OFF` | Opt-in | Vermeidet vorzeitiges Abbrechen bei Denkpausen. |
| `voiceOnboardingSeen` | `false` | Status | Einmaliger Hinweisstatus. |
| `sttPipelineMode` | `TURBO_FREE_CASCADE` | Lokal an | Lokal-zuerst-Kaskade. |
| `dialectProfile` | `DialectProfile.STANDARD` | Opt-in | Dialektmodus nur bei expliziter Wahl. |
| `bavarianTypingEnabled` | `false` | Opt-in | Regionales Vokabular optional. |
| `aiWritingToolsEnabled` | `true` | Lokal an | Lokale Schreibhilfe-Regeln funktionieren offline. |
| `selectedLlmModelId` | `"llm-lfm2.5-1.2b-q4km"` | Opt-in | Empfehlung für lokales LLM; Download nur per Tap. |
| `aiProvider` | `AiProviderType.LOCAL_RULES` | Lokal an | Keine Cloud ab Werk. |
| `aiModel` | `"gemini-3.8-flash"` | Opt-in | Nur aktiv nach Wahl eines Cloud-Providers + Key + Consent. |
| `aiCustomEndpoint` | `""` | Opt-in | BYOK-Endpoint optional. |
| `aiFallbackProvider` | `LOCAL_RULES` | Lokal an | Fällt lokal zurück. |
| `aiFallbackModel` | `""` | Opt-in | Leer ab Werk. |
| `dictationProvider` | `GROQ_API` | Opt-in (fail-closed) | Durch `CloudProviderPolicy.consentOrNull(...)` + API-Key hart gesperrt (s. o.). |
| `dictationModel` | `"whisper-large-v3-turbo"` | Opt-in | Nur aktiv nach Consent + Key. |
| `dictationFallbackProvider` | `LOCAL_RULES` | Lokal an | Fällt lokal zurück. |
| `dictationFallbackModel` | `""` | Opt-in | Leer ab Werk. |
| `cleanupProvider` | `LOCAL_RULES` | Lokal an | Keine Cloud ab Werk. |
| `cleanupModel` | `""` | Opt-in | Leer ab Werk. |
| `cleanupFallbackProvider` | `LOCAL_RULES` | Lokal an | Fällt lokal zurück. |
| `cleanupFallbackModel` | `""` | Opt-in | Leer ab Werk. |
| `consentedCloudProviders` | `emptySet()` | Opt-in | Null Cloud-Freigaben ab Werk. |
| `aiOnboardingSeen` | `false` | Status | Einmaliger Hinweisstatus. |

### Zwischenablage, Emoji & Barrierefreiheit

| Feld | Default | Kategorie | Begründung / Messwert |
| --- | --- | --- | --- |
| `clipboardEnabled` | `true` | Lokal an | Verschlüsselt lokal; Sensibles/OTPs maskiert/geblockt. |
| `clipboardRetention` | `DAYS_7` | Lokal an | Ausgewogene Aufbewahrung mit sichtbarem Ablauf-Label. |
| `clipboardMaxItems` | `100` (20–200) | Lokal an | Begrenzt Speicherbedarf zuverlässig. |
| `screenshotSuggestionChip` | `true` | Lokal an | Schneller Einfüge-Chip nach Screenshot. |
| `clipboardSensitiveMaskedChip` | `true` | Lokal an | Datenschutz: Passwörter/Codes werden maskiert. |
| `clipboardAutoClearSystemSensitive` | `false` | Opt-in | Löscht System-Clipboard nicht ungefragt. |
| `emojiScale` | `26` (20–34) | Lokal an | Ausgewogene Emoji-Zellengröße. |
| `candidateEmojiSuggestions` | `true` | Lokal an | Offline-Emoji-Vorschläge beim Tippen. |
| `highContrastKeys` | `false` | Opt-in | Barrierefreiheits-Preset bei Sehbedarf. |
| `largeKeyLabels` | `false` | Opt-in | Vergrößerte Tastenbeschriftung bei Bedarf. |
