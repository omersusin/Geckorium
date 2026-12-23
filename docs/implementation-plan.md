# Trestle implementation plan and progress ledger

Status: approved by the user on 2026-12-23. Execute phases in order.
Branch: `feat/route-slip` (PR #5, repository `omersusin/trestle`).

This document is the durable copy of the approved plan. If conversation
context is lost, resume from the first phase without a `complete` marker and
trust `git log` over recollection.

## Global constraints

- Keep package id `com.browserrelay.app`, stable signing
  (`RELEASE_KEYSTORE_B64` / `RELEASE_STORE_PASSWORD`) and the in-place app
  update path. Never uninstall the app or weaken the permission guard around
  `/sdcard/Download/BrowserRelay`.
- No secrets, URLs, cookies, personal data, tokens or raw personal database
  values in logs, chat, commits or history rows.
- Root/Shizuku access remains required for app-private profile reads. Shizuku
  with the ADB backend (UID 2000) must stay blocked and explained.
- No `QUERY_ALL_PACKAGES`; keep declared package queries and `allowBackup=false`.
- Preserve user-owned files: `.gitignore` (modified), `.gitattributes`,
  `.graphifyignore`, `.shots/`, `code-map/`, `graphify-out/`.
- Verification: GitHub Actions runs unit tests, shell syntax/tests and APK
  builds because the device has no local Android SDK/Gradle/kotlinc. Final
  acceptance also requires installing the stable APK over the existing install
  and exercising it on the authorized device.

## Architecture decisions (approved)

- UI: XML Views + Fragments + Material 3 (no Compose rewrite).
- Persistence: app-private SQLite via `SQLiteOpenHelper` for settings, history
  and journal recovery; no new third-party dependency unless CI proves it.
- Engine model: `EngineKind` / extended capability model. Gecko and Chromium
  are targets; WebView apps (Maglev, 1DM+) are read-only sources through
  explicit adapters. Manual generic WebView source is opt-in and limited.
- Selective transfer: per-category options plus per-extension include/exclude
  with explicit eligibility reasons. Same-engine copy only where verified;
  cross-engine surfaces store links and only verified bridges.
- Script protocol: `EV<TAB>seq<TAB>phase<TAB>code<TAB>itemType<TAB>itemId<TAB>status<TAB>bytes`
  events on stdout, human log on stderr/private file, deterministic exit codes:
  0 complete, 10 partial, 20 validation failed before target change, 21 failed
  and rolled back, 22 failed and rollback incomplete, 30 cancelled and rolled
  back, 31 cancelled and rollback incomplete.
- SQLite snapshots: copy DB + `-wal` + `-journal` (not `-shm`) to private temp,
  open with Android SQLite, checkpoint, `quick_check` (or `integrity_check`
  in full mode), install one consistent file atomically; never depend on a
  device `sqlite3` binary.
- Backup v2: schema id, backup id, timestamp, target package/engine/profile,
  file count, bytes, optional per-file hashes and COMPLETE marker. Rollback
  takes a verified pre-rollback safety backup, validates manifest paths
  against the allowed target root and rejects traversal/symlinks.
- Transaction journal: append-only `journal.tsv` per transfer; state is
  persisted so an interrupted run can be detected and recovered on next open.
- Settings: every setting has a typed key, default, range, consumer and
  migration rule. No dead toggles. `SettingsConsumerTest` enforces consumers.
- History: persistent SQLite rows with timestamps, route/mode, selected
  categories and extension decisions, status, error codes and safe logs.
  Legacy `recent_history` string is migrated once without dropping unknowns.

## UI specification summary

- Four top-level tabs: Home, Transfer, History, Settings.
- Compact width: bottom navigation bar; medium/expanded: navigation rail.
- Material 3 DayNight theme with theme roles, system sans typography, 4/8dp
  spacing rhythm, minimum 48dp touch targets, visible text labels, status text
  plus icon (never color alone), localized strings only.
- Ban: gradients, glow, nested cards, marketing slogans, redundant subtitles,
  emoji, mixed icon sets, decorative ticket/perforation/rocket motifs, fake
  metrics and placeholder widgets.
- Each screen specifies loading, empty, populated, running, partial failure,
  hard error and permission-missing states.

## Phase ledger

Mark `complete` only after the phase's acceptance checks were actually run.

- [x] Phase 0: CI gate (`build` needs `test`), baseline green, design gate. (run 51268674194 green)
- [x] Phase 1: Engine capabilities + WebView source adapters (Maglev, 1DM+,
      manual generic WebView) and catalog/route integration.
      (run 51273938219 green on 06bb270)
- [x] Phase 2: Settings + History SQLite repositories and legacy migration.
      (run 51278408108 green on 1e41268)
- [x] Phase 3: Script protocol, SQLite snapshot, backup v2, rollback guards.
      (run 51417642954 green on a40e9fb)
- [x] Phase 4: Selective category transfer and WebView conversion wiring.
      (run 51420714116 green on 0342c06)
- [x] Phase 5: Selective extension pipeline (same/cross engine).
      (run 51423493979 green on 559b866)
- [ ] Phase 6: Four-tab shell, Home, History, Settings UI.
- [ ] Phase 7: Transfer flow, extension selection, preflight, recovery UI.
- [ ] Phase 8: Cleanup, performance, CI and device verification matrix.

## Geckorium rebrand and fresh UI/UX handoff

The owner locked the full Geckorium rebrand, package rename,
`com.omersusin.geckorium`, version `3.0.0`/`26`, GPL-3.0-or-later and MIT
support-site licenses, copyright `Ömer Süsin, 2026`, icon/design system reset,
Support Hub, community/privacy docs, diagnostics, non-root policy and Trestle
data/backup adoption on 2026-12-23. Phases 6-8 above remain pending and must be
executed after the rebrand foundation and after the fresh Geckorium design
system is approved. Read `docs/geckorium-rebrand-handoff.md` first in a new
session; it is the durable source for all locked decisions, audit evidence,
new design requirements and implementation order. The legacy warm paper/ink/
burnt-orange/sage palette and visual language are rejected.

## Geckorium execution ledger

- [x] R0 Preflight: branch audit on 2026-12-23 found all local/remote
      non-cancelled branches contained in `feat/route-slip` except
      `feat/compact-ui`, which has one unmerged commit `1ee1239` (closed PR #4,
      legacy compact transfer desk UI). Owner confirmed on 2026-12-23 to keep
      `feat/compact-ui` untouched as historical branch. Fast-forwarded `main`
      from `71ecbd6` to consolidated `feat/route-slip` state `87e745e`, renamed
      `omersusin/trestle` to `omersusin/Geckorium`, switched default branch to
      `main`, verified all eight branches retained, and confirmed stable
      signing secrets `RELEASE_KEYSTORE_B64` / `RELEASE_STORE_PASSWORD` remain.
      No branch was dropped. Owner still needs to create `omersusin/support`
      and enable GitHub Pages.
- [x] R1 Rebrand foundation: commit `e5a7419` (CI run `51433027639` green)
      moves the app to `com.omersusin.geckorium`, label/root project Geckorium,
      version `3.0.0` / code `26`, `geckorium.db`, work dir
      `/data/local/tmp/geckorium`, new `GECKORIUM_*` protocol identifiers with
      read compatibility for `TRESTLE_BACKUP_V2`, `TRESTLE_JOURNAL_V1`, legacy
      backup paths and legacy import-folder title, plus GPL-3.0-or-later
      `LICENSE` (`Ömer Süsin, 2026`). Verified by shell tests, XML parse and
      local checks. Stable artifact `Geckorium-APKs-stable` (package
      `com.omersusin.geckorium`, versionName `3.0.0`, versionCode `26`) was
      installed alongside existing Trestle 2.6.0 on the authorized device; old
      Trestle package and database hash remained unchanged. `LICENSE` is the
      GNU GPLv3 text and `NOTICE` carries the exact copyright/o-later notice.
      README overhaul remains pending in R6. Repo rename/default branch switch
      completed under R0.
- [x] R2 Fresh design system + four icon concepts: fresh Mineral Transfer
      Desk proposal written in `docs/design/design-system.md` with
      `docs/design/design-system-board.png`, `docs/design/icon-concepts.png`,
      four SVG layer sets and previews under `docs/design/icons/`, plus
      `docs/design/research-plan.json` (`design.py check` returned `ready`).
      Skills installed through Skill Radar discovery after owner approval:
      official `ui-ux-pro-max` (`96cb393`), `ui-ux`, `ui-ux-motion`, `animate`,
      `emil-design-eng`, `apple-design`, `make-interfaces-feel-better`
      (`ea4321e`) and `design-motion-principles` (`4a9ca87`); provenance and
      path-audit notes are in each installed `SOURCE.md`. No default icon is
      locked and Phase 6 UI has not started. Awaiting owner visual approval of
      the palette, typography, spacing, shape, surfaces, motion language and
      preferred icon concept (recommended initial candidate: Original
      Geckorium monogram).
- [ ] R3 Icon picker.
- [ ] R4 Legacy Trestle read-only root import and backup adoption.
- [ ] R5 Support Hub.
- [ ] R6 In-app support/prompt/community/privacy/diagnostics/README.
- [ ] R7 Non-root informational guide.
- [ ] R8 Final acceptance.
