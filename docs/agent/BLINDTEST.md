# Tapwing vs. Gboard — Human Blindtest Kit (`docs/agent/BLINDTEST.md`)

Stand: `2026-12-29` · Version: `v2.12.1+` · Zielgruppe: **>= 5 menschliche Tester** (DE/EN)

Dieses Dokument ist ein sofort ausführbares, reproduzierbares Blindtest-Kit zum fairen Vergleich von **Tapwing** und **Gboard** über Tippen, Autokorrektur, Komposita/Umlaute, zweisprachiges Tippen, Wischen (Swipe) und Offline-Diktat.

---

## 1. Versuchsaufbau & Verblindungsprotokoll

### 1.1 Voraussetzungen
- **Teilnehmerzahl:** Mindestens **5 Tester** (empfohlen: 6–10), alle mit täglicher DE- und EN-Smartphone-Nutzung.
- **Geräte-Setup (identisch für beide Tastaturen):**
  - Selbes Smartphone-Modell & Display-Skalierung pro Tester.
  - Beide Tastaturen auf **Deutsch + Englisch (QWERTZ)** konfiguriert, **Auto-Korrektur AN**, **Wischen AN**, **Offline-Spracherkennung heruntergeladen** (kein Cloud-Diktat im Standard-Durchlauf).
  - **Neutrales Theme:** Beide Tastaturen im schlichten hellen/dunklen Standard-Theme ohne auffällige Branding-Farben; bei Bedarf Tastatur-Wechsel durch Testleitung zwischen Block A und Block B, sodass Tester nur „Tastatur A" vs. „Tastatur B" notieren.
  - **Kein persönliches Wörterbuch vorab:** Beide Tastaturen starten mit frischem Nutzerprofil (oder geleertem Lern-Wörterbuch).

### 1.2 Randomisierte A/B-Reihenfolge (Counterbalancing)

Um Reihenfolge- und Ermüdungseffekte auszugleichen, wechselt die Zuordnung pro Tester:

| Tester-ID | Block 1 (`Keyboard A`) | Block 2 (`Keyboard B`) |
| --- | --- | --- |
| `T01`, `T03`, `T05`, `T07`, `T09` | **Tapwing** | **Gboard** |
| `T02`, `T04`, `T06`, `T08`, `T10` | **Gboard** | **Tapwing** |

*Hinweis:* Die Spalte `actual_keyboard` (`tapwing` oder `gboard`) wird erst in der Auswertungstabelle durch die Testleitung aufgelöst; Tester tragen im Protokoll nur `A` und `B` ein.

### 1.3 Ablauf je Tester (~20–25 Minuten)
1. **Warm-up (2 Min.):** 3 freie Übungssätze pro Tastatur, um Tastenabstand zu fühlen (nicht gewertet).
2. **Block 1 (`Keyboard A`):** Alle 40 Items in fester Reihenfolge (Tippen → Wischen → Diktat) in eine neutrale Notiz-App eingeben. **Regel:** Natürlich und zügig tippen; offensichtliche Fehlkorrekturen zählen (`false_corrections`), aber nicht manuell nachpolieren, bevor die Hypothese kopiert wurde.
3. **Pause (2 Min.):** Kurzer Reset; Testleitung schaltet auf `Keyboard B` um.
4. **Block 2 (`Keyboard B`):** Dieselben 40 Items unter identischen Bedingungen.
5. **Blind-Präferenz (1 Min.):** Tester bewertet pro Aufgabe (`typing`, `swipe`, `dictation`, `overall`) den Favoriten (`A`, `B` oder `tie`) + 1 Satz Begründung.

---

## 2. Balancierter Testkorpus (40 Items: 20 DE + 20 EN/Bilingual)

### 2.1 Tippen — Alltag & schnelle Tippfehler-Anfälligkeit (10 Items)

| ID | Lang | Aufgabe | Referenzsatz |
| --- | --- | --- | --- |
| `T01` | `de` | `typing` | `Wir treffen uns morgen um halb neun vor dem Bahnhof.` |
| `T02` | `de` | `typing` | `Kannst du mir bitte kurz den aktuellen Entwurf schicken?` |
| `T03` | `de` | `typing` | `Leider hat der Zug heute zwanzig Minuten Verspätung.` |
| `T04` | `de` | `typing` | `Ich melde mich später, sobald ich zu Hause bin.` |
| `T05` | `de` | `typing` | `Hast du schon gesehen, ob die Rechnung bezahlt wurde?` |
| `T06` | `en` | `typing` | `Please send me the updated schedule before five o'clock.` |
| `T07` | `en` | `typing` | `I will grab a quick coffee and join the meeting shortly.` |
| `T08` | `en` | `typing` | `The package arrived earlier than expected this morning.` |
| `T09` | `en` | `typing` | `Could you double check the numbers in the second column?` |
| `T10` | `en` | `typing` | `Let us postpone the call until Thursday afternoon.` |

### 2.2 Deutsch — Komposita, Großschreibung, Umlaute & ß (6 Items)

| ID | Lang | Aufgabe | Referenzsatz |
| --- | --- | --- | --- |
| `C01` | `de` | `typing` | `Die Krankenversicherungskarte liegt noch auf dem Küchentisch.` |
| `C02` | `de` | `typing` | `Auf dieser Straße gilt eine strenge Geschwindigkeitsbegrenzung.` |
| `C03` | `de` | `typing` | `Bitte prüfe die Öffnungszeiten und mögliche Änderungswünsche.` |
| `C04` | `de` | `typing` | `Die Datenschutzgrundverordnung schützt persönliche Daten zuverlässig.` |
| `C05` | `de` | `typing` | `Überraschenderweise war das Frühstück größer als gedacht.` |
| `C06` | `de` | `typing` | `Der Straßenbahnfahrplan ändert sich nächsten Montag früh.` |

### 2.3 Zweisprachiges Tippen DE/EN ohne manuellen Sprachwechsel (4 Items)

| ID | Lang | Aufgabe | Referenzsatz |
| --- | --- | --- | --- |
| `B01` | `bilingual` | `typing` | `Kannst du den Pull Request heute noch reviewen und mergen?` |
| `B02` | `bilingual` | `typing` | `Das neue Release läuft auf dem Smartphone deutlich smoother.` |
| `B03` | `bilingual` | `typing` | `Wir brauchen ein kurzes Sync Meeting für den Rollout Plan.` |
| `B04` | `bilingual` | `typing` | `Sorry für das Delay, ich schicke gleich das Update rüber.` |

### 2.4 Wischen / Glide Typing (10 Items — inkl. kurze Wörter, Doppelbuchstaben, Umlaute)

| ID | Lang | Aufgabe | Referenzsatz |
| --- | --- | --- | --- |
| `S01` | `de` | `swipe` | `ich möchte heute noch kurz einkaufen gehen` |
| `S02` | `de` | `swipe` | `das wetter ist heute wirklich schön sonnig` |
| `S03` | `de` | `swipe` | `bitte ruf mich später noch einmal an` |
| `S04` | `de` | `swipe` | `wir kommen alle zusammen in den sommerurlaub` |
| `S05` | `de` | `swipe` | `kannst du das paket bitte mitnehmen` |
| `S06` | `en` | `swipe` | `we should meet tomorrow morning at the office` |
| `S07` | `en` | `swipe` | `please check the little yellow book on the table` |
| `S08` | `en` | `swipe` | `running through the narrow street felt really good` |
| `S09` | `en` | `swipe` | `do not forget to bring your keys and wallet` |
| `S10` | `en` | `swipe` | `thank you very much for helping us out` |

### 2.5 Offline-Diktat (10 Items — 5 DE + 5 EN, natürliche Sprache, Zahlen, Satzzeichen)

| ID | Lang | Aufgabe | Referenzsatz |
| --- | --- | --- | --- |
| `D01` | `de` | `dictation` | `Guten Morgen, können wir den Termin auf vierzehn Uhr dreißig verschieben?` |
| `D02` | `de` | `dictation` | `Auf der Einkaufsliste stehen Milch, Brot, Äpfel und frischer Kaffee.` |
| `D03` | `de` | `dictation` | `Das Update Version zwei Punkt zwölf funktioniert komplett offline.` |
| `D04` | `de` | `dictation` | `Ich bin in ungefähr fünfzehn Minuten da, warte bitte kurz am Eingang.` |
| `D05` | `de` | `dictation` | `Vielen Dank für die schnelle Rückmeldung, das hilft mir sehr weiter.` |
| `D06` | `en` | `dictation` | `Good morning, can we move the meeting to two thirty this afternoon?` |
| `D07` | `en` | `dictation` | `Please buy milk, bread, apples, and fresh coffee on your way home.` |
| `D08` | `en` | `dictation` | `The offline dictation works reliably without sending audio to the cloud.` |
| `D09` | `en` | `dictation` | `I will arrive in about fifteen minutes, please wait near the main entrance.` |
| `D10` | `en` | `dictation` | `Thanks a lot for the quick reply, that saves us plenty of time.` |

---

## 3. Bewertungsbogen-Vorlage (CSV)

Pro Tester wird eine CSV-Datei unter z. B. `blindtest_results/T01.csv` ausgefüllt (UTF-8, Komma-separiert):

```csv
tester_id,keyboard_blind_id,actual_keyboard,task_type,lang,item_id,reference,hypothesis,false_corrections,swipe_hit_top1,preference_winner
T01,A,tapwing,typing,de,T01,"Wir treffen uns morgen um halb neun vor dem Bahnhof.","Wir treffen uns morgen um halb neun vor dem Bahnhof.",0,,tapwing
T01,B,gboard,typing,de,T01,"Wir treffen uns morgen um halb neun vor dem Bahnhof.","Wir treffen uns morgen um halb neun vor dem Bahnhof.",0,,tapwing
T01,A,tapwing,swipe,de,S01,"ich möchte heute noch kurz einkaufen gehen","ich möchte heute noch kurz einkaufen gehen",0,1,tapwing
T01,B,gboard,swipe,de,S01,"ich möchte heute noch kurz einkaufen gehen","ich möchte heute noch kurz einkaufen gehen",0,1,tapwing
T01,A,tapwing,dictation,de,D01,"Guten Morgen, können wir den Termin auf vierzehn Uhr dreißig verschieben?","Guten Morgen, können wir den Termin auf 14:30 verschieben?",0,,gboard
```

Spalten-Definition:
- `tester_id`: Anonyme Tester-ID (`T01` .. `T10`).
- `keyboard_blind_id`: `A` oder `B` (wie vom Tester gesehen).
- `actual_keyboard`: `tapwing` oder `gboard` (erst nach Blind-Erfassung aufgelöst).
- `task_type`: `typing`, `swipe`, oder `dictation`.
- `lang`: `de`, `en`, oder `bilingual`.
- `item_id`: Korpus-ID (`T01`..`D10`).
- `reference`: Exakter Referenzsatz aus Abschnitt 2.
- `hypothesis`: Exakter Ausgabetext der Tastatur (unbearbeitet).
- `false_corrections`: Anzahl falscher Autokorrekturen (korrekt getipptes Wort wurde verschlimmbessert).
- `swipe_hit_top1`: Nur bei `task_type=swipe` — Anteil bzw. `1`/`0` ob der Satz/das Zielwort ohne Nachbessern auf Top-1 traf (optional leer bei `typing`/`dictation`).
- `preference_winner`: `tapwing`, `gboard`, `tie` (oder leer bei Einzelzeilen, wenn nur pro Aufgabe/Tester bewertet wird).

---

## 4. Automatische Auswertung

Das Auswertungsskript [`scripts/score_blindtest.py`](../../scripts/score_blindtest.py) berechnet aus einer oder mehreren CSV-Dateien:
- **WER (Word Error Rate)** gesamt sowie nach `task_type` (`typing`, `swipe`, `dictation`) und `lang` (`de`, `en`, `bilingual`)
- **Fehlkorrekturrate** (`false_corrections / reference_words`)
- **Swipe Top-1-Trefferquote**
- **Präferenz-Statistik** (Siege Tapwing vs. Gboard vs. Unentschieden, inkl. Mindest-Stichprobenprüfung `>= 5` Tester)

Aufruf:
```bash
python3 scripts/score_blindtest.py blindtest_results/*.csv
# Optional als JSON für weitere Verarbeitung:
python3 scripts/score_blindtest.py --json blindtest_results/*.csv > blindtest_summary.json
```

*Grundsatz:* Keine „besser als Gboard"-Aussage ohne ausgeführten Blindtest mit mindestens 5 menschlichen Testern und beigelegter Auswertungsausgabe.
