# Owner Actions & External Blockers (`docs/agent/OWNER.md`)

Stand: `2026-12-29` · Querverweis auf bestehende Konsolidierungsliste: [`docs/OWNER_TODO.md`](../OWNER_TODO.md) (hier **nicht** dupliziert — dort stehen Hardware-QA A01–A19, Honor-Haptik-Abnahme, Play Console, CleverKeys-Rechtsprüfung sowie CodeQL/Dependency-Review).

Diese Datei führt ausschließlich **neue** Blocker und Owner-Entscheidungen aus dem autonomen Lauf (ab Phase 0).

---

## 1. Emulator & fehlende SDK-System-Images (neu in Phase 0)

- **Host-Emulator `SIGSEGV` auf `tapwing-local-36`:**
  - `emulator 37.2.12.0` (`build_id 16428233`, Kernel `7.3.11-300.fc45.x86_64`, `/home` auf `btrfs`) stürzt sowohl mit `-gpu swiftshader_indirect` (mit und ohne `-no-snapshot-load`) als auch mit `-gpu guest` sofort beim Start mit `SIGSEGV` (`Speicherzugriffsfehler`) ab.
  - Warnungen: `File System is not ext4, disable QuickbootFileBacked feature` und `WARNING: cannnot unmap ptr ... as it is in the protected range`.
  - **Auswirkung:** Kaltstart, Tastatur-Sichtbarkeitslatenz, `dumpsys gfxinfo`, `dumpsys meminfo`, Soak-Tests auf Emulator sowie Phase-6-Emulator-QA sind auf diesem Host blockiert, bis der Emulator repariert/aktualisiert oder ein physisches Testgerät angeschlossen wird.
  - **Optionen für Owner:** Emulator-Version prüfen/aktualisieren, AVD-Config (`hw.gpu.enabled`/RAM) anpassen oder `adb`-Testgerät verbinden.
- **Fehlende SDK-Images für Phase 6:**
  - Lokal ist nur `system-images/android-36/google_apis/x86_64` installiert.
  - Für Phase 6 geforderte **API 29** (und optional **API 37**) System-Images/AVDs fehlen und werden ohne Freigabe nicht installiert.

## 2. Secrets, Store-Rechte & Releases (aus `docs/OWNER_TODO.md`)

- **PR `#497` (`v2.11.2`, `versionCode 32`):** Bereits geschlossen (`2026-12-28`, nicht gemerged). Aktuelle Basis ist `v2.12.1` (`versionCode = 34`).
- **Play-Store-Rollout (Phase 6):** GitHub-Secrets / Play-Console-Rechte für `play-store-release.yml` (`dry_run`, danach ausschließlich Track `alpha`) sowie die offenen Store-Checks (Data Safety, IARC, Privacy-URL, 12-Tester-/14-Tage-Gate) liegen beim Owner — Details in [`docs/OWNER_TODO.md` §3](../OWNER_TODO.md).

## 3. Hardware, Blindtest & Rechtliches (Verweis)

- Physische Geräte-QA (mind. 2 OEMs, Honor Magic 9 Pro Max Haptik, A01–A19): siehe [`docs/OWNER_TODO.md` §2 & §5](../OWNER_TODO.md).
- Blindtest gegen Gboard (mind. 5 Testpersonen; Kit wird in Track F unter `docs/agent/BLINDTEST.md` vorbereitet): siehe [`docs/OWNER_TODO.md` §2](../OWNER_TODO.md).
- Rechtliche Klärung CleverKeys-Modell (GPL-3.0 vs. `LICENSE-EXCEPTION.md`): siehe [`docs/OWNER_TODO.md` §4](../OWNER_TODO.md).
- GitHub-CI (`CodeQL` Kotlin `2.5.0`, `Dependency Review` Graph-Einstellung): siehe [`docs/OWNER_TODO.md` §6](../OWNER_TODO.md).
