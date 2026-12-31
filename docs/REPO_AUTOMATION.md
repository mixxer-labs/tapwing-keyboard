# Repository-Automatisierung

Stand: 30. Dezember 2026.

## Läuft ohne Zutun

| Ablauf | Auslöser | Wirkung |
| --- | --- | --- |
| CI | jeder Push und jeder PR | Build, Tests, Lint, Lizenz- und Herkunftsprüfung; Pflicht-Checks auf `main` |
| Dependabot | wöchentlich | PRs für Gradle/npm und GitHub Actions, gruppiert nach Patch und Minor |
| Dependabot Auto-Merge | PR von Dependabot | Patch- und Minor-Updates werden bei grünen Checks automatisch gemergt |
| Agent Auto-Merge | PR des Repo-Inhabers mit Label `automerge` | Squash-Merge, sobald alle Pflicht-Checks grün sind |
| PR Labeler | jeder PR | setzt Bereichs-Labels anhand der geänderten Pfade |
| Deploy Verify | jeder Merge auf `main` | prüft, dass tapwing.pages.dev die Version aus `version.properties` ausliefert, und wird rot, wenn der Pages-Deploy hängt |
| Doku-Guard | jeder PR | `./scripts/check-docs-version.sh` schlägt fehl, wenn README, Website oder Play-Doku nicht zum Stand in `version.properties` passen |
| Label Sync | Änderung an `.github/labels.yml` | legt Labels automatisch an und hält sie aktuell |
| Stale | montags 03:00 | markiert Issues nach 60 Tagen und PRs nach 45 Tagen, schließt nach 21 bzw. 14 Tagen; `security`, `epic`, `pinned`, `good first issue`, `automerge` sind ausgenommen |
| Alpha-Release | Release-Commit auf `main` (`chore(release)...` oder `release:...`) | startet den Play-Upload in den Track `alpha` und erzeugt das GitHub-Release |
| Release Drafter | jeder Merge | pflegt den Entwurf der Release Notes |

## Braucht eine Freigabe

| Ablauf | Warum |
| --- | --- |
| Play **Produktion** | ausdrücklich manuell: Workflow „Play Store Release“ mit `track=production` starten |
| Fremde PRs | sie bekommen kein `automerge`; Review und Merge bleiben beim Inhaber |
| Branch-Protection ändern | Admin-Recht, einmalig über `scripts/setup-branch-protection.sh` |
| Repo-Übertragung in die Organisation | einmalige Aktion des Inhabers |

## Wie ein Agenten-PR durchläuft

1. Agent legt Branch an, committet, öffnet PR.
2. CI prüft Build, Tests, Lint und Lizenzen.
3. Agent setzt das Label `automerge`.
4. Sind alle Pflicht-Checks grün, merged GitHub den PR per Squash.
5. Ist der Commit ein Release-Commit, startet der Alpha-Upload automatisch.

## Einmalige Einrichtung

```bash
gh auth login
bash scripts/setup-branch-protection.sh <owner> <repo>
```

Das Skript setzt: Auto-Merge an, nur Squash, Branch-Löschung nach Merge,
Pflicht-PR, Pflicht-Checks, keine Force-Pushes, keine Branch-Löschung,
Konversationsauflösung, private Sicherheitsmeldungen.
