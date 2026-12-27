# Architekturentscheidungen (`docs/DECISIONS.md`)

Stand: `2026-12-27`

Verbindliche Prioritätenfolge bei Mehrdeutigkeiten (`TAPWING_AUDIT_2026-12-27.md` §0):

**Datenschutz > Stabilität > Tippqualität > Funktionsumfang**

---

## D0.1 — Branch-Status & Integration vor Phase 0 (T0.1)

- **Befund:** Auf `main` (`eb76121`) sind alle vier Audit-Wellen bereits per PR gemerged:
  - Wave A (`#498`, Commit `0bb09e7`)
  - Wave B (`#502`, Commit `ff920ec`)
  - Wave C/E (`#500`, Commit `545c854`)
  - Wave D/F (`#501`, Commit `eb76121`)
- **Entscheidung:** Kein erneuter Rebase oder Doppel-Merge der lokalen Wave-A/B/C/E/D/F-Stände. Der einzige offene Branch `origin/chore/release-v2.11.2-c32` (PR `#497`, Commit `2999b7e`) betrifft ein Release und wird gemäß Auftrag **nicht** gemerged, sondern in `docs/OWNER_TODO.md` dokumentiert.
- **Abwägung:** Verhindert doppelte Commits und hält Release-Verantwortung klar beim Eigentümer.

## D0.2 — Held-Out-Split für Qualitäts-Korpora (T0.2 / T1.4)

- **Kontext:** Die gebündelten DE/EN-Bigramm-Tabellen (`app/src/main/assets/ngrams/{de,en}.tsv.gz`) und künftige Trigramm-/Wörterbuch-Builds in T1.4 stammen aus Tatoeba-Satzexporten (`CC-BY-2.0-FR`).
- **Entscheidung:** Der Qualitäts-Harness (T0.2) zieht für DE und EN jeweils 2.000 deterministische Held-Out-Sätze über ein festes ID-Partitionierungsschema (`sentence_id % 10 == 9`, sortiert nach ID, gefiltert auf 4–14 alphabetische Wörter ohne `Tom`/`Mary`-Platzhalter). Die exakten Satz-IDs werden als `id\tsentence` in `app/src/test/resources/quality/tatoeba_{de,en}_2000.tsv.gz` gespeichert. Ab T1.4 müssen alle N-Gramm- und Wörterbuch-Builds diese Satz-IDs zwingend ausschließen.
- **Hinweis zur Baseline:** Da die bestehenden Bigramme auf `main` vor Einführung dieses Held-Out-Splits erzeugt wurden, kann die T0.2-Baseline noch Überschneidungen mit den Bigrammen enthalten; T1.4 baut die N-Gramme strikt ohne diese IDs neu auf und dokumentiert Vorher/Nachher transparent in `docs/QUALITY_RESULTS.md`.
- **Abwägung:** Reproduzierbare, lizenzsaubere Trennung zwischen Training und Evaluation ohne manuelles Kuratieren oder nachträgliches Anpassen von Testkorpora.

## D2.3 — Offene Wörterbuch-Importformate beim Umstieg (T2.3)

- **Gboard:** Unterstützt `.zip` und `# Gboard Dictionary version:1`-TSV (bestehend).
- **HeliBoard / OpenBoard / AOSP:** Unterstützt `word=...,f=...,locale=...,shortcut=...`-Exporte, `# HeliBoard`/`# OpenBoard`-Header sowie TSV/CSV/Klartext.
- **SwiftKey:** SwiftKey bietet kein offen dokumentiertes Rohformat für sein geschlossenes Cloud-Sprachmodell. Unterstützt werden ausschließlich offene JSON-Wortexporte (z. B. aus GDPR-/Microsoft-Datenexporten: Top-Level-Array, `user_words`, `dynamic_lm`, `entries`, `swiftkey_data`) sowie Klartext/CSV. Geschlossene Binärformate werden bewusst nicht reverse-engineered.
