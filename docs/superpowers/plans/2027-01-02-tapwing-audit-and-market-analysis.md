# Tapwing v2.15.0 — Vollständiger Geräte-Audit, Marktanalyse & Zukunftsstrategie (2027–2029)

> **Hinweis zur Namensgebung:** Auf dem verbundenen Testgerät ist die Play-Store-Release-Version von **Tapwing** (`com.tapwing.keyboard`, `v2.15.0`, `versionCode = 37`) installiert (kein „TouchPal“ — vermutlich ein Diktat-Fehler in der Aufgabenstellung). Alle Tests, Messwerte und Quellcode-Referenzen beziehen sich auf diese exakt installierte App und den aktuellen Repository-Stand `bfd573f` (`main` / Tag `v2.15.0`).

**Datum:** 2027-01-02
**Zweck:** Kanonische Spezifikation & Entscheidungsbasis für den [Tapwing v3.0 Master-Implementierungsplan](2027-01-02-tapwing-v3-master-implementation-plan.md).
**Datenschutz-Hinweis:** Keine personenbezogenen Daten vom Testgerät (Name, Geburtsdatum, Profilfelder) sind in diesem Dokument enthalten.

---

## 1. Testaufbau & Live-Abdeckung auf dem physischen Gerät

| Parameter | Messwert |
|---|---|
| **Gerät** | HONOR `WKL-AN20` (MagicOS 11, Android 17 / API 37) |
| **Display** | `1320 × 2868` px · `560 dpi` (120 Hz) |
| **Verbindung** | Wireless ADB TLS (`adb-ANBX026A09000481-1zNSDo._adb-tls-connect._tcp`) |
| **App / Paket** | `com.tapwing.keyboard` (`installerPackageName = com.android.vending`) |
| **Version** | `v2.15.0` (`versionCode = 37`, `minSdk = 32`, `targetSdk = 37`, aktualisiert `2027-01-02 11:43`) |
| **Installierte IMEs** | `TapwingInputMethodService`, `TapwingVoiceInputMethodService` (Standard-IME: Tapwing) |
| **Berechtigungen** | `RECORD_AUDIO` erteilt (`USER_SET`), `INTERNET`, `VIBRATE`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` |

### Live getestete Bereiche (kompletter Durchlauf)
1. **Einstellungen (15 Screens):** Startseite (`Einstellungen`), `Sprachen`, `Bedienung & Tasten`, `Aussehen & Farben`, `Schreibhilfe & Korrektur`, `Wisch-Schreiben`, `Sprechen statt Tippen` (3 Scroll-Ebenen), `Eigene Wörter & Kürzel`, `Kopierte Texte`, `Emojis`, `Passwörter & Ausfüllen`, `Weitere Einstellungen`, `Text-Assistent (KI)`, `Datenschutz` (2 Scroll-Ebenen), `Tipp-Statistik`, `Über Tapwing`.
2. **Live-Tastatur & Eingabe:** Standard-QWERTZ mit Zahlenreihe, Live-Tippen (`"Hallo wie ghet"`), Vorschlagsleiste, `?123`-Symbole, `=\<`-Erweiterungssymbole.
3. **Alle Sub-Panels:** `EmojiPanel`, `ToolsGridPanel` (alle 3 Seiten), `ClipboardPanel`, `TranslatePanel`, `WritingAidPanel` (inkl. Live-Ausführung `Korrigieren`), `TextEditPanel` (`Cursor & Textbearbeitung`).
4. **Spracheingabe:** Tastatur-Mikrofon-Overlay (`00:02` Aufnahme + Stopp + Nach-Diktat-Chips), Standalone `TapwingVoiceRecognitionActivity` (`android.speech.action.RECOGNIZE_SPEECH`).
5. **Telemetrie & Logs:** `dumpsys meminfo` (Leerlauf & aktiv inkl. `:ai`-Prozess), `dumpsys gfxinfo`, `logcat` (Fehler/ANR/StrictMode-Check).

### Stabilitäts-Positivbefund
- **0 Crashes, 0 ANRs, 0 `FATAL EXCEPTION`s** im gesamten Testlauf.
- Einziger `logcat`-Fehler mit Paketbezug: harmloser MagicOS-11-Systemlog (`E/IHwWindowManager: check permission error, current package is com.tapwing.keyboard , it is not systemApp`).
- **Hervorragende Basis:** Sehr sauberes dunkles Material-3-Design, funktionierendes Inline-Autofill mit Bitwarden, schnelles Diktat mit lokalem Parakeet-Ultra-Modell, funktionierende Cloud-Schreibhilfe (`Groq`), saubere Isolation des nativen Modells im `:ai`-Prozess (`IsolatedAiService`).

---

## 2. Live-Geräte-Befunde (14 verifizierte Findings, P0–P2)

### P0 — Kritisch (muss vor v3.0 / Play-Store-Offensive behoben werden)

| ID | Bereich | Befund (Live-Nachweis) | Ursache im Code | Nutzer-Auswirkung |
|---|---|---|---|---|
| **P0-1** | Vorschlagsleiste | Bei Eingabe von `"Hallo wie ghet"` zeigt die Leiste `[geht \| **ghetto** \| ghettos]`: Rang #1 (`geht`) steht unbetont links, Rang #2 (`ghetto`) steht fett hervorgehoben in der Mitte. | `SuggestionEngine.suggestionsFor` liefert `[rank0, rank1, rank2]`. `SuggestionStripCells.kt:237-238` rendert linear links-nach-rechts, hebt aber `index == 1` als `isStrongCandidate` fett hervor. | Vertrauensverlust in Vorschläge & Autokorrektur; Widerspruch zum Branchenstandard (Gboard/SwiftKey: bester Treffer fett in der Mitte). |
| **P0-2** | RAM & Speicher | **Main-Prozess Leerlauf:** `160,4 MB PSS` (`238,4 MB RSS`, `115,3 MB Swap PSS`). **Main-Prozess aktiv:** **`257,1 MB PSS`** (`451,3 MB RSS`, davon **`114,8 MB Dalvik Heap`**, `49,7 MB Native Heap`, `49,4 MB Graphics`). **`:ai`-Prozess nach 1× Mikrofon (Parakeet Ultra):** **`791,5 MB PSS`** (`911,8 MB RSS`, `691,5 MB Native Heap`). **Gesamt aktiv: ~1,05 GB PSS.** | Wörterbücher & N-Gramme liegen als Java-Objekte (`HashMap`/`String`) im Dalvik-Heap (`OfflineDictionaryPackManager.kt`, `StaticNgramStore.kt`, `TrigramModel.kt`) statt speicherabbildbarer Binärdateien (`mmap`). Kein leichtgewichtiges Streaming-ASR-Tier. | Auf 4–6-GB-Alltagsgeräten drohen Low-Memory-Kills (`lmkd`) von Host-Apps oder der Tastatur selbst. |
| **P0-3** | Spracheingabe (STT) | **Keine Live-Zwischenwörter beim Sprechen:** Während der Aufnahme (`00:02`) erscheinen nur animierte Punkte + Timer + kryptisches `Ultra`-Badge. Dazu im Repo-Benchmark (`docs/dictation-benchmark.md`): Parakeet Ultra hat `2,49 %` DE- / `5,66 %` EN-FLEURS-WER, aber **`32,92 %` DE↔EN Mixed-WER**. | Beide Katalog-ASR-Modelle (`sherpa-parakeet-ultra-0.6b-int8`, `sherpa-fastconformer-de-pc-int8`) haben `supportsStreaming = false` (`LocalModelCatalog.kt`). `AppStyleProfile.kt` (`CASUAL_CHAT`, `FORMAL_EMAIL`, `NOTES_STRUCTURED`, `CODE_TECHNICAL`) ist **nur** an Cloud/Audio-LLM verdrahtet, nicht an das Offline-`NaturalVoiceCleaner.kt`. | Fühlt sich träger an als Gboard/Wispr Flow; DACH-Denglisch (Alltag!) liefert fast jedes dritte Wort fehlerhaft. |
| **P0-4** | Einsteiger-UX & Datenschutz-Vertrauen | Auf `Sprechen statt Tippen` ist **`Cloud API / Free-Tier` (`Groq (LPU)`)** aktiv angehakt, **direkt darunter** steht aber der statische Text *„Alles bleibt auf deinem Handy.“* Top-Level-Einstellungen zeigen Entwickler-Jargon (`Parakeet TDT 0.6B Ultra`, `On-Device-LLM`, `Audio-LLM`, `API-Key`, `Free-Tier`, `Groq (LPU)`, `639 MB alte Modelle`). | `values-de/strings.xml:742` (`voice_stt_local_footer`) wird unabhängig vom aktiven Modus/Provider gerendert. `SettingsDictationScreen.kt` zeigt technische Modellnamen und Experten-Karten auf oberster Ebene. | Nicht-technische Nutzer werden verunsichert oder missverstehen Cloud-Datenflüsse; Vertrauensbruch bei Datenschutz-Fans. |

### Reale Nutzungsstatistik auf dem Gerät (`16_statistik.png`) — starkes Produkt-Signal

| Metrik | Wert | Produkt-Interpretation |
|---|---|---|
| Getippte Wörter / Tempo | `1.152` Wörter (`37 WPM`, `6.909` Zeichen) | Reale Alltagsnutzung als Standard-Tastatur |
| Angenommene Vorschläge | `49` (`4,3 %` pro Wort) | Deutlich unter Potenzial (mitverursacht durch P0-1) |
| **Autokorrekturen** | **`0`** (**Autokorrektur auf „Aus“ gestellt!**) | Nutzer schalten Autokorrektur ab, sobald ihr Vertrauen einmal gestört ist — **„Never Turn It Off“-Vertrauen ist Prio #1!** |
| **Wisch-Wörter (Glide)** | **`7`** (`0,6 %` aller Wörter) | Zu geringe Akzeptanz / Entdeckbarkeit (~76 % Top-1 reicht noch nicht gegen Gboard-Gefühl) |
| Spracheingaben | **`33`** (`~1` je `35` Wörter!) | **Diktat ist eine Kern-Gewohnheit** — jede Verbesserung hier bringt den größten Alltagseffekt |
| Textbausteine eingefügt | **`0`** | Snippets/Kürzel sind zu versteckt; unsichtbare natürliche Helfer schlagen manuelle Kürzel |

### P1 — Hoch (sichtbare Bugs, 120-Hz-Ruckler, Layout-Fehler)

| ID | Bereich | Befund (Live-Nachweis) | Ursache im Code |
|---|---|---|---|
| **P1-5** | 120-Hz-Performance | `dumpsys gfxinfo` (14.032 Frames): `p50 = 5 ms`, **`p90 = 17 ms`**, **`p95 = 21 ms`**, `p99 = 32 ms`, **`6,04 %` Janky Frames** (`9,68 %` legacy). GPU: `p90 = 7 ms`, `p95 = 12 ms`. | Überschreitet `8,33 ms` (120 Hz) und `16,6 ms` (60 Hz). Compose-Measure-Spitzen beim Panel-Wechsel + nicht für Release neu erzeugtes Baseline-Profile (`app/src/main/baseline-prof.txt`). |
| **P1-6** | `Aussehen & Farben` | Segment-Button `Erscheinungsbild` schneidet Text ab: **`✓ Systemstandar`**. | `values-de/strings.xml:261` (`appearance_dark_system = "Systemstandard"`) ist zu lang für ein Drittel-Segment. |
| **P1-7** | Nach-Diktat-Leiste | Nach dem Stoppen der Aufnahme kollidiert der Chip `Kürzer` am rechten Rand mit dem runden Mikrofon-Button. | `SuggestionStripVoice.kt` ohne ausreichendes End-Padding / horizontalen Fade vor dem Mic-Button. |
| **P1-8** | `ToolsGridPanel` | Seite 1 dupliziert die 4 QuickBar-Icons direkt darüber. Seite 3 enthält nur 2 verwaiste Kacheln (`Sprache (DE)`, `Rückgängig`) mit ~70 % Leerraum. `Schwebend` hängt isoliert unter den Seiten-Punkten. Mikrofon-Icon ist inkonsistent (Sparkle-Pill vs. nacktes Mic). | `ToolsGridPanel.kt` trennt QuickBar-Inhalt und Tool-Grid nicht sauber und paginiert statisch auf 3 Seiten. |

### P2 — Mittel (Einsteiger-Freundlichkeit, Übersetzungen, Feinschliff)

| ID | Bereich | Befund & Fundstelle |
|---|---|---|
| **P2-9a** | `Sprachen` | Dropdown-Pill `App-Sprache (Menü)` abgeschnitten: `System (Deutsch (Ge...` (doppelte Klammer) → sollte `System (Deutsch)` heißen. |
| **P2-9b** | `Über Tapwing` | Englische Texte in deutscher UI (`SettingsAboutAndLicensesScreen.kt:112`: `"Free and open-source software (MIT)"`, Zeile 163: `"Releases & changelog"`). |
| **P2-9c** | `Kopierte Texte` | Fachbegriff `OCR` im Einsteiger-UI (`values-de/strings.xml:283` `clip_scan_photo`, Zeile 481 `summary_clipboard_on`) → verständlicher als `Texterkennung` / `Text aus Foto`. |
| **P2-9d** | `EmojiPanel` | Unverständlicher Tab `"Karten"` (`values-de/strings.xml:764` `emoji_tab_reactions_short`) + rechts abgeschnittenes Kategorie-Icon ohne Scroll-Fade. |
| **P2-9e** | `Text-Edit`-Panel | Unnatürliches `"Schnitt"` (`values-de/strings.xml:199` `edit_cut`) → `"Ausschneiden"` (oder kompakt `"Ausschn."`); doppelte Auswahl-Buttons (`"SEL"` in `InlinePanels.kt:371` + `"Auswählen"` in Zeile 336). |
| **P2-9f** | `TranslatePanel` | Zwei fast identische `文A`-Icons direkt nebeneinander (`Beim Tippen` vs. rechtes Icon). |
| **P2-9g** | `WritingAidPanel` | ~600 px leere dunkle Fläche vor dem Auslösen; kein `🔒 Lokal`/`☁️ Cloud`-Badge vorab; keine Diff-Hervorhebung; keine eigene/gesprochene Anweisung; abgeschnittene Pill rechts (`Loc...`). |
| **P2-9h** | `Text-Assistent (KI)` | Modell-Pill zeigt `openai/gpt-oss-120b` (`CloudAiClient.kt:530` `GROQ_FALLBACK_TEXT_MODEL`, vs. `20b` aus v2.14.0-Changelog) ohne Dropdown-Pfeil. |
| **P2-9i** | `Sprechen statt Tippen` | Verwaiste Fußnote `voice_dialect_text_only_note` (`values-de/strings.xml:750`) sichtbar ohne sichtbare Dialekt-Auswahl; doppelte Menü-Einträge für Schnellleiste (`Bedienung & Tasten` und `Weitere Einstellungen`). |
| **P2-9j** | `Eigene Wörter & Kürzel` | Häufige Standardwörter wie `und (92)` landen im Tab `Eigene (4839)`; technische Zähler (`Paare`, `3-Gramm`) prominent oben statt unter Details. |
| **P2-9k** | `KeyboardBottomNavBar` | Globus mittig + `⌄`-Ausblenden rechts (`TapwingKeyboardRootFloating.kt:386`). Auf MagicOS 11 / Gestenleiste auf Kollisionsfreiheit und sichere Erreichbarkeit in Sub-Panels prüfen. |

---

## 3. Marktanalyse 2026–2027 & Ausblick 2027–2029

### 3.1 Wettbewerber-Matrix (Android-Tastaturen & Voice-First-Apps)

| App | Stärken (Stand 2026/2027) | Schwächen / Nutzer-Beschwerden (Reddit & Reviews) | Tapwing-Angriffswinkel (wie wir sie schlagen) |
|---|---|---|---|
| **Gboard** (Google) | Gemini-Nano-Schreibhilfe, Custom Prompts, Rambler-Diktat, Emoji Kitchen, enorme Verbreitung, starkes Wischen | Unvorhersehbare Autokorrektur, inkonsistente Leertasten-Übernahme, nur 1D-Horizontal-Cursor, eingeschränktes Resizing, geschlossenes System / Telemetrie | **Transparente, verlässliche Autokorrektur + 2D-Trackpad + 100 % Lokal-First + Custom Voice Prompts ohne Google-Cloud-Zwang** |
| **Microsoft SwiftKey** | Copilot-Integration, ~150 MB Offline-AI-Voice, omnidirektionaler 2D-Trackpad-Cursor, starkes Multi-Language-Lernen, flexibles Resizing | Spürbare Ruckler/Lag bei schnellem Tippen, lernt Tippfehler/falsche Großschreibung hartnäckig, schwächere Sprach-Zeichensetzung, Microsoft-Cloud | **< 8 ms 120-Hz-Gefühl + Zero-Typo-Lern-Guard + besseres DE/EN-Diktat + 2D-Trackpad + MIT-Open-Source** |
| **Samsung Keyboard** | Galaxy AI (Chat-Übersetzung, Shorten, Writing Style, Refine Voice Input), gute Tablet/Foldable-Integration | Exklusiv an Samsung/One UI gebunden, Cloud-abhängig bei vielen AI-Funktionen | **Geräteübergreifend (Honor, Pixel, Xiaomi, Samsung, Foldables) + identischer Funktionsumfang offline** |
| **FUTO Keyboard / Voice** | 100 % offline (0 Internet-Permission), MIT-lizenziertes 1M-Swipe-Dataset, layout-agnostisches Neural-Swipe (< 2,5M Parameter, ExecuTorch), Theme-Editor | Kleinere Wörterbücher/Ökosystem, noch kein Alltags-Mainstream-Onboarding | **FUTO-Datenschutz-Vertrauen kombinieren mit Gboard-Einsteigerfreundlichkeit, riesigen mmap-Wörterbüchern & überlegenem Diktat** |
| **Wispr Flow** (Voice-Overlay) | Floating Bubble über jeder App, exzellentes Echtzeit-Aufräumen von Selbstkorrekturen & Füllwörtern, Dev-Syntax (`camelCase`, `snake_case`), 100+ Sprachen | Cloud-gebunden, Abo-Modell, separates Overlay neben der Tastatur | **Voll integriert in die Tastatur + Standalone Voice IME + 100 % offline + kostenlos/MIT + kein Zweit-App-Gefummel** |
| **Typeless** (Voice-Keyboard) | Automatischer App-spezifischer Schreibton (Outlook vs. WhatsApp), „Ask Anything“-Sprachbefehle auf markiertem Text, aggressives Gedanken-Strukturieren | Cloud-abhängig, Datenschutz-Bedenken | **Offline-App-Tonfall (`AppStyleProfile` direkt im `NaturalVoiceCleaner`) + lokales Voice-to-Edit mit Inline-Diff & 1-Tap-Undo** |
| **Superwhisper** | Benutzerdefinierte Modi (Message/Mail/Code), freie Modellwahl (Parakeet/Whisper/LLM), starker Datenschutz-Fokus | Eher Power-User-UI, kein vollwertiges Alltags-Tastatur-Gefühl | **Power-User-Tiefe nur unter „Erweitert“ — ab Werk 1-Klick-Magie für jeden normalen Nutzer** |

### 3.2 Technologie-Radar 2026–2029 (On-Device ASR, Swipe & Android 16/17)

1. **On-Device ASR (`sherpa-onnx` auf Android):**
   - **NVIDIA Parakeet TDT 0.6B (v3 / Ultra):** Extrem schnell (~60–117× Echtzeit auf Desktop, Sub-Sekunde auf Phone-CPU), nahezu keine Stille-Halluzinationen, sehr stark einsprachig DE/EN — aber schwach bei gemischtem Denglisch (`32,92 %` WER in Tapwing).
   - **Alibaba Qwen3-ASR (0.6B / 1.7B):** LLM-gestützter Decoder löst **Code-Switching (DACH-Denglisch)**, Fachbegriffe und Dialekt-Robustheit fundamental besser als reine Transducer. Die `0.6B`-INT8-Variante läuft in `sherpa-onnx` lokal auf Smartphones (6+ GB RAM).
   - **Moonshine v2 / Nemotron Speech Streaming (0.6B):** Entwickelt für echtes **Token-für-Token-Streaming ohne 30-Sekunden-Padding** mit `< 150 ms` First-Word-Latenz auf Smartphone-CPUs.
   - **Gewinn-Architektur für Tapwing:** **Two-Stage „Instant-Stream + Precision-Refine“** — sofortiges Live-Streaming während des Sprechens (`< 150 ms`), gefolgt von lautloser Satz-Verfeinerung beim Loslassen/Stoppen durch Parakeet Ultra oder Qwen3-ASR.

2. **Layout-agnostisches Neural Swipe:**
   - Der Markt bewegt sich zu kompakten, layout-agnostischen **TCN/Conformer-Encodern + Mini-ContextLM** (`< 2,5M` Parameter, MIT-Daten wie FUTO `swipe-5`).
   - Vorteil: **Ein einziges Modell** funktioniert gleichermaßen auf QWERTZ, QWERTY, Schweizer Layout, Split-Foldable und Umlaut-Layouts — Ziel: Top-1 `>= 86 %` bei `p95 <= 12 ms`.

3. **Android 16/17 Plattform-Grenzen (`AICore` vs. `LiteRT-LM`):**
   - **Wichtige Architektur-Erkenntnis:** System-`AICore` / Gemini Nano via ML Kit GenAI blockiert Aufrufe aus einem Hintergrund-`InputMethodService` mit `BACKGROUND_USE_BLOCKED` (weil die Host-App den Vordergrund-Fokus hält).
   - **Konsequenz:** **LiteRT-LM** im isolierten `:ai`-Prozess (plus optionale Play-AI-Packs / PODAI im `play`-Flavor) ist die einzige zukunftssichere lokale KI-Plattform für IMEs. `ML Kit GenAI` (`play`-Flavor) bleibt gezielt für echte Vordergrund-Surfaces (`SettingsActivity`, `TapwingVoiceRecognitionActivity`).
   - **NPU/GPU-Sicherheit:** Wegen beobachteter Treiber-Deadlocks (Honor `WKL-AN20`, LiteRT-LM `0.21.0`) darf NPU/GPU **nur** hinter einem 5-Sekunden-Watchdog mit Crash-Sentinel je `(Build.FINGERPRINT, litertlmVersion)` aktiviert werden.

4. **UX-Zukunft 2027–2029 (vom Tippen zur Intent-Orchestrierung):**
   - **Unsichtbare kontextuelle Helfer** statt überladener Werkzeugleisten (Datum, Uhrzeit, Zeitzone, IBAN, Tracking-freie Links, 2FA-Codes, Foto-Text).
   - **Vertrauen durch Transparenz:** Echte Diff-Hervorhebung vor dem Übernehmen von KI-Änderungen, klares `🔒 Lokal` vs. `☁️ Cloud`-Badge, 1-Tap-Undo nach jeder Änderung.
   - **Symbiose aus Sprache & Berührung:** Hold-to-Talk, Live-Wörter, dann sofort weiter-tippen oder markieren & per Sprache umformulieren (*„mach das höflicher und kürzer“*).

---

## 4. Anti-Bloat-Manifest & „Day-1 Perfect Setup“-Prinzip

Damit Tapwing **besser als Gboard & SwiftKey** wird, **ohne Feature-Overload**:

1. **Perfektes Setup ab Werk (für nicht-technische Nutzer):**
   - Installation → 30-Sekunden-Onboarding in 3 Schritten → **1-Tipp „Offline-Diktat aktivieren“** (ohne Modell-Namen-Jargon!).
   - Ab Werk aktiv: **Verlässliche Autokorrektur (`NORMAL`)**, **Dynamisches System-Farbschema (Material You / Hell-Dunkel nach System)**, **Haptik an**, **Smart-Backspace-Undo an**, **Zahlenreihe an**, **Lokale Verarbeitung (0 Cloud ab Werk)**.
   - Kein sichtbarer Entwickler-Jargon (`ONNX`, `TDT`, `LLM`, `OCR`, `3-Gramm`, `Free-Tier`, `API-Key`) auf Hauptbildschirmen — alles Experten-Tuning liegt ordentlich eingeklappt unter **„Erweitert“**.
2. **Unsichtbare Intelligenz statt Feature-Friedhof:**
   - Eine Funktion erscheint **nur**, wenn sie im aktuellen Kontext 5–10 Sekunden spart (z. B. Tracking-freier Link nach Kopieren, `14:30 EST → 20:30 MEZ`, `in 3 tagen → 05.01.2027`, E-Mail-Tonfall beim Diktat in Gmail). Sonst bleibt die Tastatur absolut ruhig.
3. **100 % ehrliche Privatsphäre:**
   - Standard ist `🔒 Lokal`. Sobald ein Nutzer bewusst Cloud aktiviert, wechseln Badge und Fußnote **sofort und wahrheitsgemäß** auf `☁️ Cloud (<Anbieter>)`.
4. **Geschwindigkeit schlägt jedes Gimmick:**
   - Tipp-Latenz & Frame-Zeit: `p90 <= 8,5 ms` (120 Hz).
   - Main-IME-RAM: **`< 95 MB PSS`** (statt `257 MB`!).
5. **Konsequente Symbiose aus Sprache + Tippen + Wischen:**
   - Jede Geste und jeder Sprachbefehl ist abbrechbar, rückgängig machbar und fühlt sich sofort vertraut an.

---

## 5. Ziel-Kennzahlen (v2.15.0 Ist → v3.0 Ziel-Gate)

| Kennzahl | Ist (`v2.15.0`, gemessen) | Ziel (`v3.0`, Release-Gate) |
|---|---|---|
| Main-Prozess PSS (aktiv) | `257,1 MB` (`114,8 MB` Dalvik) | **`< 95 MB`** (`< 35 MB` Dalvik) |
| `:ai`-Prozess PSS (Streaming / Standard) | `791,5 MB` (Parakeet Ultra) | `< 350 MB` Streaming / `< 790 MB` Precision |
| `gfxinfo` Frame-Zeit (120 Hz) | `p90 = 17 ms`, `p95 = 21 ms`, `6,04 %` Jank | **`p90 <= 8,5 ms`**, **`< 2 %` Jank** |
| First-Word-Latenz Diktat (lokal) | `~1–2 s` (erst nach Stopp) | **`< 150 ms` Live-Partials** |
| DE↔EN Mixed-WER (offline) | `32,92 %` (Parakeet Ultra) | **`< 10 %`** (Qwen3-ASR 0.6B) / **`< 18 %`** (Parakeet + Repair) |
| Autokorrektur WER / False Correction | DE `6,72 %` / EN `4,62 %` (FC `0,13/0,21 %`) | **DE `< 5,5 %` / EN `< 3,8 %`** (FC `< 0,15 %`) |
| Neural Swipe Top-1 (FUTO Held-Out) | DE `77,00 %` / EN `75,67 %` | **`>= 86 %`** (DE & EN, `p95 <= 12 ms`) |
| Suggestion Strip Slot #1 | Falsch (`geht` links, **`ghetto`** fett mitte) | **#1 immer fett in der Mitte** |
| Jargon / Clipping / Widersprüche UI | 11 dokumentierte Stellen | **`0`** |
| Crashes / ANRs / FOSS-Netzwerk-Hosts | `0` / `0` / `0` | **`0` / `0` / `0`** |
