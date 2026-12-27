# Privacy Policy — Tapwing Keyboard (`com.tapwing.keyboard`)

**Effective Date / Stand:** `2026-12-26` (Version `2.11.1`, `versionCode = 31`)
**Hosted Privacy Policy URL:** `https://tapwing.pages.dev/privacy`
**Contact:** `mixxermannipropvp@gmail.com`

---

## English

### 1. Core Principle: On-Device First
Tapwing is designed so core keyboard functionality runs **100% locally on your device**:
- No advertisements, no behavioral analytics SDKs, no crash-reporting trackers, and no background keylogging uploads.
- Local typing, layout predictions, autocorrect, offline frequency dictionaries, photo OCR, and local rule-based writing assistance stay strictly on your device.

### 2. Storage Separation & Strong Encryption at Rest
To protect sensitive user data both when locked (`Direct Boot`) and at rest:
- **Device-Encrypted (DE) storage**: stores only non-sensitive keyboard configuration (active layout, height, theme preferences, feature toggles, consented provider IDs) so the keyboard can appear cleanly before first unlock.
- **Credential-Encrypted (CE) storage + Android Keystore AES-256-GCM**: all personal and behavioral user data is readable only after device unlock AND additionally encrypted on disk via `AndroidKeyStore` **AES-256-GCM** (using hardware **StrongBox** when supported, with automatic TEE fallback):
  - `PersonalProfileStorage`: personal profile fields (`name`, `birthDate`, `email`, `phone`, address, company, website)
  - `SecureKeyStorage`: optional user API keys (decrypted cache cleared from memory on `ACTION_SCREEN_OFF` and service destroy)
  - `ClipboardStore`: clipboard history & OCR clip metadata
  - `AdaptiveDictionaryStore`: learned vocabulary, bigrams/trigrams, snippets, and shortcuts
  - `TypingStatsStore`: local typing statistics
  - `CloudTransparencyLog`: local metadata-only log of outgoing cloud requests

### 3. Sensitive Editors, OTP Protection & Opt-In Learning
- **Sensitive field guard (`SensitiveEditorGuard`)**: Tapwing automatically pauses profile learning, clipboard persistence, and typing stats in password fields, credit card/CVV fields, OTP/TAN/PIN inputs, and any editor requesting `IME_FLAG_NO_PERSONALIZED_LEARNING`.
- **OTP clipboard filter**: Detected 4–8 digit verification/OTP codes copied to the system clipboard are surfaced only ephemerally or excluded from persistent clipboard history.
- **Clipboard marking limits**: Clips that the source app marks sensitive (`IS_SENSITIVE`) are never persisted. A plain-text password copied *without* the sensitive marking and without matching a known secret pattern (API key, card, IBAN, JWT) is indistinguishable from ordinary copied text and is handled like a normal clip until it expires — apps should use the sensitive clipboard flag for credentials.
- **Incognito mode**: Pauses all adaptive learning, typing stats, and clipboard recording.
- **Granular privacy toggles**: In **Settings -> Privacy**, you can independently enable/disable local word learning, per-app tone learning, and local clipboard saving.
- **Smart profile learning is Opt-In**: `smartProfileAutoLearn` defaults to **Off (`false`)** and requires explicit user confirmation before learning profile attributes locally. Previously learned entries can be inspected individually or cleared completely in **Settings -> Autofill & Profile**.

### 4. Permissions & Downloads
Tapwing declares only minimal permissions in `AndroidManifest.xml`:
- **`RECORD_AUDIO`**: Only requested when you activate voice dictation or run mic diagnostics.
- **`VIBRATE`**: Used locally for optional keypress haptics.
- **`INTERNET`**: Used strictly for user-initiated downloads (**SHA-256 and exact byte-size verified** on-device speech models / offline dictionaries) or explicitly consented optional cloud AI requests.
- **Zero Camera or Photo/Gallery Permissions**: Tapwing **does not** declare `CAMERA`, `READ_MEDIA_IMAGES`, or `READ_EXTERNAL_STORAGE`. Single-image OCR uses Android's System Photo Picker (`PickVisualMedia`).

### 5. Optional Cloud AI, Cloud Dictation & Transparency Log
- All cloud features (`CLOUD` dictation, `GEMINI_LIVE`, and cloud AI writing providers) are **disabled unless explicitly configured and consented** by you per provider (`consentedCloudProviders`).
- Before enabling or testing a cloud provider, Tapwing displays an in-app consent dialog linking to that provider's privacy policy. You can revoke any or all cloud consents anytime in **Settings -> Privacy**.
- Custom self-hosted endpoints disallow cleartext HTTP except strictly local loopback addresses (`localhost`, `127.0.0.1`, `::1`); remote endpoints require HTTPS and display an explicit confirmation warning before saving.
- **No implicit context or vocabulary leakage to cloud dictation**:
  - `voiceCloudSendContext` (cursor context before caret) defaults to **Off (`false`)**.
  - `voiceCloudSendVocabulary` (sending learned words/profile names as hints to cloud dictation or cloud cleanup) also defaults to **Off (`false`)** and is a separate explicit opt-in. Neither is ever sent in private/incognito/no-personalized-learning editors.
- **Local Transparency Log**: Tapwing keeps an encrypted 50-entry local log recording only timestamp, provider, and request type (never text, audio, or keys) whenever a cloud request runs. View or clear it anytime in **Settings -> Privacy**.
- On-device speech engines including optional Gemma 4 LiteRT-LM Audio-LLM models and ML Kit GenAI Prompt execute locally without uploading audio. Temporary capture WAV files are deleted immediately after transcription. If transcription fails, bounded audio bytes (max. 8 MB) may be held **in RAM only for at most 2 minutes** for one-tap Retry, then zeroed and discarded immediately on timeout, cancellation, screen-off, or editor switch (never retained on disk for retry).
- **Generic Android `SpeechRecognizer` fallback is Off by default** (`voiceAllowSystemSpeechFallback = false`). Without explicit opt-in in advanced dictation settings, Tapwing fails closed to an offline model notice rather than delegating to Android's default recognizer, which does not guarantee on-device processing. Even when opted in, this fallback is strictly disabled in Offline-only, private, incognito, and `IME_FLAG_NO_PERSONALIZED_LEARNING` fields, and displays a non-offline badge whenever active.

### 6. Android Auto Backup (Transparent & Settings-Only Option)
- Whether Android Auto Backup runs at all is controlled by your **Android OS and Google account backup settings**.
- By default, Android Auto Backup (cloud backup to the user's Google Drive and device-to-device transfer) includes your **settings** and your **Keystore-encrypted local files** (`AdaptiveDictionaryStore`, `TypingStatsStore`, `PersonalProfileStorage`).
- **Important Keystore portability limit:** Files encrypted with device-local `AndroidKeyStore` keys cannot reliably be decrypted after uninstall/reinstall or on a different device via OS Auto Backup alone. For portable migration, use the **passphrase-encrypted Full Backup** (and optional API-key escrow) below.
- **Automatic consent reset on restore:** Cloud provider consents (`consentedCloudProviders`), cloud cursor context (`voiceCloudSendContext`), cloud vocabulary (`voiceCloudSendVocabulary`), and non-local Android system speech fallback (`voiceAllowSystemSpeechFallback`) are **automatically reset** after a reinstall or device transfer and must be re-confirmed.
- In **Settings -> Privacy**, you can enable **Limit Android backup to settings only** (`TapwingBackupAgent`) so only keyboard preferences (`tapwing_preferences.preferences_pb`) are backed up, or jump directly to **Android Backup Settings** to disable Auto Backup completely.
- **Never backed up:** downloaded local AI models (too large for the 25 MB quota), clipboard history and screenshots, transparency log, caches, and temporary audio.
- **API keys** are protected by Android Keystore and deleted on uninstall. Only if you explicitly set a **backup passphrase (min. 12 characters)** in **Settings -> Privacy** are encrypted backup copies (`PBKDF2WithHmacSHA256` + `AES-256-GCM`) included in Auto Backup. Without a passphrase, no key copies are backed up.

### 7. Settings-Only JSON Export, Encrypted Full Backup & Full Data Wipe
- **Settings-only JSON export** (`SettingsBackupCodec`) strictly excludes API keys, cloud provider consents, non-local system speech fallback consent, personal profile PII, dictionary, snippets, clipboard history, and typed text.
- **Encrypted Full Backup export** (`FullBackupArchiveCodec`) **requires passphrase encryption by default** (`PBKDF2WithHmacSHA256` + `AES-256-GCM`) before writing via Android's Storage Access Framework (which may target a cloud provider). It includes settings, custom dictionary, snippets, and non-sensitive pinned text clips, and **excludes** API keys, cloud consents, unpinned clipboard history, and sensitive/OTP clips. Input sizes are strictly bounded before parsing, and restore pre-validates and rolls back on failure.
- In **Settings -> Privacy -> Delete all local data**, you can permanently wipe your profile, learned dictionary, clipboard history, typing stats, API keys, escrow backup copies, transparency log, and cloud consents in one step (or uninstall the app).
For privacy questions: `mixxermannipropvp@gmail.com`

---

## Deutsch

### 1. Grundprinzip: Verarbeitung lokal auf dem Gerät
Tapwing verarbeitet sämtliche Kernfunktionen **100 % lokal auf deinem Gerät**:
- Keine Werbung, keine Analyse-SDKs, keine Absturz-Tracker, kein Hintergrund-Upload von Eingaben.
- Tippen, Wortvorschläge, Autokorrektur, Offline-Wörterbücher, Foto-OCR sowie regelbasierte Schreibhilfe und lokale KI-Modelle arbeiten vollständig offline.

### 2. Strikte Speichertrennung & starke Verschlüsselung im Speicher
- **Device-Encrypted (DE) Speicher**: enthält ausschließlich unkritische Tastatur-Einstellungen (Sprachlayout, Höhe, Design, Schalter), damit die Tastatur nach einem Neustart sofort funktioniert.
- **Geschützter App-Speicher nach Entsperrung (Credential-Encrypted / CE) + `AndroidKeyStore` AES-256-GCM**: Sämtliche persönlichen und nutzungsbezogenen Daten sind erst nach Geräteentsperrung lesbar UND zusätzlich im App-Speicher mit **`AndroidKeyStore` AES-256-GCM** verschlüsselt (Hardware-**StrongBox**, sofern unterstützt, sonst TEE-Fallback):
  - `PersonalProfileStorage`: persönliche Profildaten (`Name`, `Geburtsdatum`, `E-Mail`, `Telefon`, Adresse, Firma, Website)
  - `SecureKeyStorage`: optionale eigene API-Schlüssel (Klartext-Cache im Arbeitsspeicher wird bei `ACTION_SCREEN_OFF` und Beenden gelöscht)
  - `ClipboardStore`: Zwischenablage-Verlauf und OCR-Metadaten
  - `AdaptiveDictionaryStore`: gelernte Wörter, Bigramme/Trigramme, Snippets und Kürzel
  - `TypingStatsStore`: lokale Tippstatistik
  - `CloudTransparencyLog`: lokales, reines Metadaten-Protokoll ausgehender Cloud-Anfragen

### 3. Sensible Felder, OTP-Schutz & Opt-in-Lernen
- **Sensible Eingabefelder (`SensitiveEditorGuard`)**: Passwort-, Kreditkarten-, OTP-/TAN-/PIN-Felder sowie Felder mit `IME_FLAG_NO_PERSONALIZED_LEARNING` deaktivieren automatisch Profilerkennung, Tippstatistik und Zwischenablage-Speicherung.
- **Grenzen der Clipboard-Kennzeichnung**: Als sensibel markierte Inhalte (`IS_SENSITIVE`) werden niemals gespeichert. Ein ohne diese Kennzeichnung kopiertes Klartext-Passwort, das keinem bekannten Geheimnis-Muster (API-Schlüssel, Karte, IBAN, JWT) entspricht, ist von normalem kopiertem Text nicht unterscheidbar und wird bis zum Ablauf wie ein normaler Clip behandelt — Apps sollten Zugangsdaten mit der Sensitive-Kennzeichnung kopieren.
- **Inkognito-Modus**: Pausiert Lernen, Statistik und Verlauf jederzeit manuell.
- **Einzelne Datenschutz-Schalter**: Unter **Einstellungen -> Datenschutz** lassen sich lokales Wortlernen, Pro-App-Tonfall-Lernen und Zwischenablage-Speicherung getrennt ein- und ausschalten.
- **Opt-in für Smart-Fill-Lernen**: Automatische Profilerkennung ist standardmäßig **ausgeschaltet** und erfordert eine ausdrückliche Bestätigung. Gelernte Werte lassen sich jederzeit einsehen und restlos löschen.

### 4. Berechtigungen & verifizierte Downloads
- **`RECORD_AUDIO`**: nur nach Aktivierung von Spracheingabe/Mikrofon.
- **`VIBRATE`**: optionales Tasten-Feedback.
- **`INTERNET`**: ausschließlich für vom Nutzer ausgelöste, per **SHA-256 und exakter Bytegröße verifizierte** Modell-/Wörterbuch-Downloads sowie explizit freigegebene Cloud-Anfragen.
- **`CAMERA`, `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE` sind nicht vorhanden.** Foto-OCR liest ausschließlich einzelne ausgewählte Bilder über die Android-Systemauswahl (`PickVisualMedia`).

### 5. Optionale Cloud-KI, Cloud-Diktat & Transparenz-Protokoll
- Cloud-Funktionen übertragen Text oder Audio **erst nach ausdrücklicher Opt-in-Zustimmung je Anbieter** und aktivem Abruf (inkl. sichtbarem Cloud-Badge in der Leiste).
- Unter **Einstellungen -> Datenschutz** kann jede Freigabe einzeln oder gesammelt sofort widerrufen werden.
- Klartext-HTTP ist ausschließlich für lokale Loopback-Adressen (`localhost`, `127.0.0.1`, `::1`) erlaubt; externe Endpunkte erfordern HTTPS und zeigen vor dem Speichern einen ausdrücklichen Warnhinweis.
- **Kein stilles Senden von Kontext oder gelernten Wörtern ans Cloud-Diktat**:
  - `voiceCloudSendContext` (Editor-Kontext vor dem Cursor) ist standardmäßig **ausgeschaltet (`false`)**.
  - `voiceCloudSendVocabulary` (Übertragung gelernter Wörter/Profilnamen an Cloud-Diktat oder Cloud-Glättung) ist ebenfalls standardmäßig **ausgeschaltet (`false`)** und ein eigenes Opt-in. In privaten oder Inkognito-Feldern werden weder Kontext noch Vokabeln übertragen.
- **Lokales Transparenz-Protokoll**: Tapwing führt lokal ein verschlüsseltes 50-Einträge-Protokoll mit ausschließlich Zeitstempel, Anbieter und Anfragetyp (niemals Text, Audio oder Schlüssel). Es lässt sich unter **Einstellungen -> Datenschutz** einsehen und leeren.
- Lokale Engines inklusive optionaler Gemma-4-Audio-LLMs (LiteRT-LM) und ML Kit GenAI Prompt arbeiten vollständig auf dem Gerät ohne Audio-Upload. Temporäre Aufnahme-WAV-Dateien werden unmittelbar nach der Verarbeitung gelöscht. Schlägt die Transkription fehl, wird Audio (max. 8 MB) ausschließlich **im Arbeitsspeicher (RAM) für höchstens 2 Minuten** für einmaliges „Wiederholen“ gehalten und bei Ablauf, Abbruch, `ACTION_SCREEN_OFF` oder Feldwechsel sofort genullt und verworfen (keine Retry-Datei auf dem Speicher).
- **Generischer Android-`SpeechRecognizer`-Fallback ist standardmäßig aus** (`voiceAllowSystemSpeechFallback = false`). Ohne separates Opt-in in den erweiterten Diktat-Einstellungen bricht Tapwing ohne lokales Modell mit einem Hinweis ab, statt still auf den Android-Systemdienst auszuweichen, der keine lokale Verarbeitung garantiert. Selbst bei Opt-in bleibt er in Nur-Lokal, privaten Feldern, Inkognito und bei `IME_FLAG_NO_PERSONALIZED_LEARNING` gesperrt und trägt ein sichtbares Nicht-Offline-Label.

### 6. Android Auto-Backup (Transparent & Nur-Einstellungen-Modus)
- Ob Android Auto-Backup überhaupt läuft, bestimmen deine **Android-System- und Google-Konto-Einstellungen**.
- Standardmäßig bezieht Android Auto-Backup deine **Einstellungen** sowie die **Keystore-verschlüsselten lokalen Dateien** (`AdaptiveDictionaryStore`, `TypingStatsStore`, `PersonalProfileStorage`) in Google Drive bzw. Gerät-zu-Gerät-Übertragung ein.
- **Wichtige Grenze der Keystore-Portierbarkeit:** Dateien, die mit gerätelokalen `AndroidKeyStore`-Schlüsseln verschlüsselt sind, lassen sich nach Deinstallation/Neuinstallation oder auf einem neuen Gerät allein über das OS-Auto-Backup nicht zuverlässig entschlüsseln. Für einen portierbaren Umzug nutze das **passphrasenverschlüsselte Voll-Backup** (und optionales Key-Escrow).
- **Automatisches Zurücksetzen von Einwilligungen:** Cloud-Freigaben (`consentedCloudProviders`), Cloud-Kontext (`voiceCloudSendContext`), Cloud-Vokabular (`voiceCloudSendVocabulary`) und der Android-System-Sprachfallback (`voiceAllowSystemSpeechFallback`) werden nach Neuinstallation oder Gerätewechsel **automatisch zurückgesetzt** und müssen neu bestätigt werden.
- Unter **Einstellungen -> Datenschutz** kannst du **Android-Backup auf Einstellungen beschränken** aktivieren (`TapwingBackupAgent`), sodass nur noch die Tastatur-Einstellungen gesichert werden, oder direkt die **Android-Backup-Einstellungen** öffnen.
- **Niemals im Backup:** heruntergeladene lokale KI-Modelle (über 25 MB), Zwischenablage-Verlauf, Screenshots, Transparenz-Protokoll, Caches und temporäre Audio-Dateien.
- **API-Schlüssel** liegen im `AndroidKeyStore` und werden bei Deinstallation gelöscht. Nur wenn du eine **Backup-Passphrase (mind. 12 Zeichen)** festlegst, werden verschlüsselte Sicherungskopien (`PBKDF2WithHmacSHA256` + `AES-256-GCM`) gesichert. Ohne Passphrase landen keine Schlüsselkopien im Backup.

### 7. JSON-Einstellungsexport & verschlüsseltes Voll-Backup
- **Nur-Einstellungen-JSON-Export** (`SettingsBackupCodec`) schließt API-Schlüssel, Cloud-Einwilligungen, System-Sprachfallback-Freigabe, persönliche Profildaten (PII), Wörterbuch, Snippets, Zwischenablage und getippte Texte strikt aus.
- **Verschlüsseltes Voll-Backup** (`FullBackupArchiveCodec`) **erfordert standardmäßig eine Passphrase** (`PBKDF2WithHmacSHA256` + `AES-256-GCM`) vor dem Speichern über den Android-Dateidialog (der auch einen Cloud-Speicher ansprechen kann). Enthalten sind Einstellungen, eigenes Wörterbuch, Snippets und unkritische angepinnte Text-Clips; **ausgeschlossen** sind API-Schlüssel, Cloud-Einwilligungen, nicht angepinnter Verlauf und sensible/OTP-Clips. Dateigrößen sind vor dem Parsen begrenzt; die Wiederherstellung prüft vorab und rollt bei Fehlern zurück.

### 8. Zentrale Komplettlöschung & Kontakt
Unter **Einstellungen -> Datenschutz -> Alle lokalen Daten löschen** lassen sich Profil, gelerntes Wörterbuch, Zwischenablage, Tippstatistik, API-Schlüssel, Backup-Kopien, Transparenz-Protokoll und Cloud-Freigaben zentral und unwiderruflich löschen (alternativ per Deinstallation).
Datenschutz-Kontakt: `mixxermannipropvp@gmail.com` • Online unter: `https://tapwing.pages.dev/privacy`
