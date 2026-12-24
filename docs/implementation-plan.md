# Trestle implementation plan and progress ledger

Status: approved by the user on 2026-12-23. Historical phases are recorded
below; the Geckorium rebrand ledger (R0-R8) continues on `main` in
`omersusin/Geckorium`. Updated 2026-12-24.

**Fresh-session entry point:** read `docs/handoff.md` (self-contained full
state, exact paths, evidence, research notes, Todo list and copy-paste entry
instructions). Archival pass on 2026-12-24 intentionally did not run sponsor
file changes, support-repository creation, updater implementation or P1 scan.
Follow-up session 2026-12-24 completed Support Hub deployment/live HTTP 200,
verified GitHub Sponsors/BMC and updated `.github/FUNDING.yml` (`f959d74`),
delivered proposal-only `docs/p1-proposal-report.md`, completed approved Wave
1 (`b7c65fe`..`4b138d4`) and implemented U1-U5 in-app updater (`3cb8d22`,
`60315af`, `0baa84f`, `80a78d6`) with green CI run `51611038483`; see
`docs/updater.md`. Phase 6 UI remains pending.

This document is the durable copy of the approved plan. If conversation
context is lost, resume from the first phase without a `complete` marker and
trust `git log` over recollection.

## Global constraints

- Keep stable signing (`RELEASE_KEYSTORE_B64` / `RELEASE_STORE_PASSWORD`,
  alias `browsermover`) and the in-place Geckorium update path. The rebrand
  ledger R0-R8 supersedes original package/palette bullets: package
  `com.omersusin.geckorium`, version `3.0.0` / `26`, GPL-3.0-or-later and the
  approved Mineral design system. Never uninstall old Trestle
  (`com.browserrelay.app`) automatically; it remains untouched unless the owner
  removes it manually.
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
      No branch was dropped. Creating `omersusin/support` and enabling Pages
      was originally an owner action; on 2026-12-24 the owner authorized the
      fresh agent session to perform it (not executed as of archival pass).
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
      path-audit notes are in each installed `SOURCE.md`. Owner approved the
      Mineral palette, typography, spacing, shape, surfaces, motion language
      and all four icon concepts on 2026-12-24, and selected Original
      Geckorium monogram as the locked default. R3 implemented the adaptive
      icons and picker; Phase 6 four-tab UI has not started.
- [x] R3 Icon picker: commit `ed0dc76` (CI run `51452503775` green) adds
      adaptive XML layers and monochrome icons for all four approved concepts,
      stable `.IconAliasBridge`, `.IconAliasGeckoTab`, `.IconAliasDualTone` and
      `.IconAliasMonogram` targeting `.MainActivity`, the Settings picker row,
      SQLite `launcher_icon_id` / `launcher_icon_reconciled` persistence,
      target-before-disable switching, startup reconciliation, invalid-id to
      monogram fallback and recovery reset in `LauncherIconManager` /
      `LauncherIconPlanner`, with manifest and planner JVM tests. Device check
      confirmed the monogram default alias/meta and startup reconciliation
      repair; picker click-through and themed launcher matrix remain pending
      device unlock and final R8 acceptance.
- [x] R4 Legacy Trestle read-only root import and backup adoption: commits
      `19d6ed0`, `92e6932` and `04db2dd` (CI run `51465691456` green, including
      the Android XML parser compatibility fix) implement read-only
      snapshot/verify of old `com.browserrelay.app` database, settings, history,
      prefs and locale, verified legacy backup adoption from
      `/data/local/tmp/browser_relay`, transaction/idempotency markers, Settings
      import/skip/retry UI, adoption shell helper and JVM/shell tests. Device
      import exercise and old-data hash recheck remain pending R8 because the
      authorized device is asleep in pocket mode.
- [x] R5 Support Hub: static site files authored under `docs/support-hub/`
      (`index.html`, `config.json`, `assets/app.js`, `assets/styles.css`,
      `assets/qr.js` vendored MIT qrcode-generator at `83b7e8fe3fdd`,
      `assets/LICENSE-qr.txt`, `LICENSE`, `README.md`, `.nojekyll`) with the six
      locked crypto addresses, EN/TR and light/dark behavior, static CSP, local
      canvas QR and zero external fetches. Local checks passed: Bun syntax and
      DOM-mock behavior tests (context routing, toggles, copy, QR, error state,
      addresses, links, no external fetch) and `scripts/verify_support_hub.py`.
      Follow-up deployment 2026-12-24: public `omersusin/support` created and
      verified files pushed to `main` root, Pages enabled from `main` root
      (`build_type legacy`, HTTPS enforced), build `built` for `cb37f2f`,
      live site and assets return HTTP 200; vendored `qr.js` sha256 matches
      pinned upstream. Evaluations for support repo funding file and optional
      `SPONSORS.md` are in `docs/p1-proposal-report.md`, awaiting owner
      decision.
- [ ] R6 In-app support/prompt/community/privacy/diagnostics/README: code in
      `7615aab` plus fix `e61e896` (CI run `51468723841` green) adds Settings
      Support & Contribute and Developer rows with external-link clipboard
      fallback, post-transfer `BottomSheetDialog` prompt hook (3 successful
      transfers, launch count >= 2, 30-day snooze, permanent dismissal,
      version-independent state) with policy tests, allowlist-only diagnostics
      preview/copy and prefilled GitHub issue form URL with sensitive-fixture
      tests, and centralized verified support URLs. Added issue forms,
      `FUNDING.yml`, `CONTRIBUTING.md`, `PRIVACY.md`, `docs/no-root.md` and the
      README overhaul; real README screenshots and device exercise of the
      prompt, links and diagnostics remain pending R8. Phase 6 UI palette/layout
      application is still separate.
- [x] R7 Non-root informational guide: `docs/no-root.md` documents protected
      app-private data, Shizuku ADB UID 2000 limits, `adb backup`/`run-as`
      restrictions, browser sync/desktop bridge/manual extension workflows and
      honest no-root app behavior. No fake ADB or rootless direct migration is
      implemented.
- [ ] R8 Final acceptance: progress on 2026-12-24: final docs CI run
      `51476107154` green on `e64aa77` (includes Support Hub pre-publish check,
      unit tests, shell syntax/tests and stable APK build). The exact stable
      artifact `Geckorium-APKs-stable` (release signature, package
      `com.omersusin.geckorium`, version `3.0.0` / `26`) was installed over the
      existing Geckorium install alongside untouched Trestle 2.6.0; old Trestle
      database and prefs SHA-256 hashes remained unchanged (`c8c1b8e...` and
      `3325d2a...`). Remaining before marking complete: the authorized device
      is asleep/locked in pocket mode, so UI exercise (icon picker
      click-through, Trestle import trigger, support prompt, links,
      diagnostics), real README screenshots, and Support Hub deployment
      (authorized fresh-session task) are still pending.

## Approved In-App Updater and Post-Rebrand Execution Plan

Owner approved Option A with guardrails on 2026-12-24. Execute in this order.
This section is the durable source of truth for the next session.

### Audit fixes first (before updater UI/code)

- [x] A1 Apply approved Mineral design tokens/theme to actual app resources:
      remove legacy warm-paper/orange colors and serif headings from
      `colors.xml`, `values-night/colors.xml`, `themes.xml`; keep all roles,
      system fonts, shape and surface mappings from `docs/design/design-system.md`.
      Done in `45c11d2` (CI run `51583389356` green): light/dark Mineral roles,
      sans-serif-condensed display/headline/title, sans-serif body/label,
      pill buttons, 16dp cards, 28dp dialogs/sheets, solid hero surfaces.
- [x] A2 Move MainActivity DB/SQLite work off the main thread onto
      `Dispatchers.IO`: `SupportPromptStore.recordLaunch`,
      `recordSuccessfulTransfer`, `read`, `recordShown`, `recordDontShowAgain`,
      `recordSnooze`; `historyRepository.recent(10)` for diagnostics;
      history list read and history insert; prompt sheet bug-report build.
      Done in `45c11d2`.
- [x] A3 Tighten diagnostics allowlist: browser name/package/engine must come
      only from `BrowserCatalog` entries. Drop custom/unknown package names and
      free-text labels; unknown packages render `UNKNOWN / <safe engine>`.
      Done in `45c11d2`: `BrowserCatalogEntry`/`catalogEntry`, catalog-authoritative
      label+engine, diagnostics tests for unknown/forged/sensitive fixtures.
- [x] A4 Count `app_launch_count` on cold launches or foreground returns after
      a meaningful background gap (30 minutes), not quick app switches while
      migrating between browsers. Pure policy + tests.
      Done in `45c11d2`: `ForegroundLaunchPolicy`/state, MainActivity
      onStart/onStop integration, boundary/quick-switch/clock-rollback tests.

### In-App Updater (Option A locked)

- [x] U1 CI publishing:
      - Stable: non-prerelease GitHub Releases on `omersusin/Geckorium`;
        app checks `/releases/latest`.
      - Nightly/Beta: single rolling pre-release (`nightly` tag) with raw
        signed APKs + `SHA256SUMS.txt`; app also verifies GitHub API asset
        `digest` (sha256).
      - No `nightly.link`, no embedded GitHub token, no third-party download
        proxy. Browser fallback to release/actions page remains retained.
      - Both Stable and Nightly use the same monotonic `versionCode` scheme
        (for example base 26000000 + CI run number, documented and isolated
        from `fdroid` reproducible builds). Same package
        `com.omersusin.geckorium`, same stable keystore, same signing secrets.
      - Signing/publishing workflow runs only on trusted refs: push to `main`,
        schedule, manual `workflow_dispatch`; never `pull_request`/forks.
      - Verify check/tag target: repository immutable releases conflict with
        rolling asset replacement; choose unique pre-release tags or keep
        immutable releases disabled, and document the chosen state.
      - Implemented in `.github/workflows/build.yml`, `scripts/release_meta.sh`,
        `scripts/publish_release.sh` and `docs/updater.md`. Live check
        2026-12-24: immutable releases `enabled=false`; script fails closed if
        enabled. Stable uses unique `stable-<versionCode>` tags, Nightly uses
        rolling pre-release tag `nightly`; both assets are raw universal APK +
        `SHA256SUMS.txt` with GitHub digest. Trusted-ref guard enforced in
        workflow and publish script (verified by shell test).
- [x] U2 Manifest/flavors/security:
      - Add `REQUEST_INSTALL_PACKAGES` and
        `UPDATE_PACKAGES_WITHOUT_USER_ACTION` only as needed; check
        `canRequestPackageInstalls()` and direct users to
        `ACTION_MANAGE_UNKNOWN_APP_SOURCES` when needed.
      - Add flavor/build-config isolation so `fdroid` builds compile out
        updater UI/network/receiver entirely and reproducible versioning does
        not depend on `GITHUB_RUN_NUMBER`.
      - PackageInstaller session with `MODE_FULL_INSTALL`, `setSize`,
        `setInstallReason(USER)`, `setPackageSource(DOWNLOADED_FILE)`;
        `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` on API 31+ with full
        `STATUS_PENDING_USER_ACTION` fallback.
      - Explicit package/component mutable callback PendingIntent
        (`FLAG_MUTABLE` on API 31+), non-exported receiver, sanitize
        `EXTRA_INTENT` before launching installer UI; validate session id.
      - Persist pending update versionCode/channel; recover if process dies
        during self-update; detect downgrade and explain returning to Stable
        requires a newer Stable build or backup/reinstall.
      - Implemented with `distribution` dimension (`standard`/`fdroid`),
        standard-only manifest/resources/updater classes and no-op fdroid
        facade; `IntentSanitizer`; non-exported receiver/service; pending
        recovery policy; unknown-sources and developer-verification states.
- [x] U3 Updater core:
      - GitHub API channels, ETag + body + timestamp cache, 12-24h opt-in
        background minimum, manual check, honest 403/429 Retry-After/reset
        state; no token/analytics.
      - SHA-256 checksum (API digest + SHA256SUMS) then package name,
        `versionCode` strictly newer, signing certificate match incl. rotation
        history; reject tampered/mismatched APK.
      - ABI-aware asset selection (`Build.SUPPORTED_ABIS`, arm64 preferred,
        universal fallback); current app is universal with no `lib/` entries.
      - UI states: checking, up-to-date, update available + release notes,
        downloading with real progress, verifying, ready/user-action, installing,
        restart required, offline/rate-limited/checksum/signature/installer
        errors; no fake progress or broken buttons.
      - Implemented in standard flavor updater core, engine, prefs/cache,
        transport/downloader, installer/receiver and opt-in 12h JobScheduler.
- [x] U4 Updater UI/motion: strictly Mineral roles/typography/shapes, real
      progress only, reduced motion, 48dp targets, live-region status, no
      legacy Trestle visuals, no decorative looping/bounce/confetti.
      Implemented in standard-only `sheet_updater.xml`/`row_updater_settings.xml`,
      EN/TR strings and `UpdaterController.kt` with channel confirmation and
      downgrade caveat.
- [x] U5 Tests: pure JVM tests for metadata/cache/rate states/version/ABI/
      signer matching/install decision, shell tests for CI publish/versionCode,
      device acceptance for actual signed upgrade and channel switch.
      Implemented JVM tests under `app/src/testStandard` plus
      `UpdaterFlavorIsolationTest` and shell `updater_release_test.sh`;
      CI verification tracked in update below. Device acceptance of an actual
      published signed upgrade remains manual follow-up.

### Sponsor files and full-app proposal scan

- [x] S1 `.github/FUNDING.yml`: verified 2026-12-24 that GitHub Sponsors is
      live (`hasSponsorsListing=true`, sponsor page HTTP 200), Buy Me a Coffee
      page HTTP 200, and Support Hub live HTTP 200. Updated `custom` to
      `https://omersusin.github.io/support/` in commit `f959d74` and pushed to
      `main`; kept verified `github: omersusin` and
      `buy_me_a_coffee: omersusin`. Evaluated support repo funding file and
      optional `SPONSORS.md` in `docs/p1-proposal-report.md`; no donor table
      added, owner decision pending.
- [x] P1 Full-app research-backed proposal scan delivered proposal-only at
      `docs/p1-proposal-report.md`: architecture, migration engine, root/
      Shizuku, backup/restore, errors, tests, CI/CD, docs, localization,
      accessibility, security and UI/UX; Android 16/17 and research links;
      five prioritized groups with what/why/evidence/value/effort/risk/timing;
      Sideraven (`app.sideraven.browser`) verified as Gecko catalog candidate.
      Nothing implemented; waiting for owner decisions.

### Authorized next-session Support Hub deployment (completed 2026-12-24)

Status 2026-12-24 follow-up: completed. Public `omersusin/support` created,
verified `docs/support-hub/` files pushed, Pages enabled from `main` root,
live site and assets HTTP 200; support repo funding evaluation and optional
`SPONSORS.md` recommendation delivered in `docs/p1-proposal-report.md`.
Owner authorization recorded 2026-12-24 for the fresh session (historical
instructions retained below):

- Create `omersusin/support` as a **public** GitHub repository using
  authenticated `gh`/API, separate from `omersusin/Geckorium`.
- Double-check finished R5 files at absolute local path
  `/data/data/com.termux/files/home/trestle/docs/support-hub/` (MIT license,
  exact copyright `Ömer Süsin, 2026`, static CSP, zero analytics, vendored MIT
  `qrcode-generator` pinned `83b7e8fe3fddd3b0368dbafd6ce56995bd25e3c8`,
  EN/TR defaults, exact addresses/public links), then push to that repo's
  `main` root.
- Enable GitHub Pages from `main` branch root; allow a minute or two and
  verify `https://omersusin.github.io/support/` returns HTTP 200 before
  referencing it as live in `.github/FUNDING.yml` or app links.
- Evaluate whether `omersusin/support` needs its own `.github/FUNDING.yml`.
- If current GitHub token lacks repository creation or Pages permission/scope
  (403/scope error), stop immediately and report the exact gap; do not work
  around it and do not modify `omersusin/Geckorium` settings.
- Exact historical failure/status: `omersusin/support` 404 and Pages URL
  404 at archival pass; follow-up 2026-12-24 completed deployment (public
  repo, `main` root Pages, live HTTP 200; see `docs/handoff.md` section 0.1).

### Current audit notes / context hygiene

- Audit fixes A1-A4 are complete in `45c11d2` (CI run `51583389356` green,
      build artifact installed over existing Geckorium; old Trestle hashes
      `c8c1b8e...` / `3325d2a...` unchanged). Plan continuation commit
      `c7ee88e` CI `51584540144` green. Follow-up 2026-12-24 completed
      Support Hub deployment, verified Sponsors/BMC and updated FUNDING in
      `f959d74`, delivered P1 report; updater code/CI publishing not started.
- Archival pass created `docs/handoff.md` and updated this plan; follow-up
      session added `docs/p1-proposal-report.md`, updated handoff/plan status
      and did not implement any P1 proposal or U1-U5 code.
- Order now: owner reviews P1 proposals and decides on support funding file
      / `SPONSORS.md`, then U1-U5 updater implementation, tests, CI publishing
      and device validation, then remaining device/R5/R8 acceptance.
- R8 remains open: retest real Gecko transfer with latest APK, verify Trestle
      backup re-import adopts safe legacy backups, rollback, support prompt,
      support links, real README screenshots. Support Hub deployment and live
      verification are complete.
- Owner-only blockers still: Android Developer Console registration for
      `com.omersusin.geckorium` + signing certificate SHA-256; confirm
      `SPONSORS.md` / support repo funding file decisions; physical/owner
      interactive R8 device checks and screenshot acceptance.

### Exact 19-item Todo snapshot (2026-12-24 follow-up, 16 done / 3 pending)

- [x] Completed R1-R3 rebrand foundation, approved Mineral design docs/icons, and device-verified icon picker
- [x] Completed R4/R6/R7 code, diagnostics, backup symlink/timestamp fixes, docs and non-root guide
- [x] Completed R5 Support Hub static files, local DOM checks, pre-publish check and live deployment HTTP 200
- [x] Completed In-App Updater research and locked owner approval for Option A with guardrails
- [x] Audit fix A1: Applied Mineral palette/typography/shape/theme tokens; removed legacy colors/serif (commit 45c11d2, CI green; remaining serif/motif cleanup proposed in P1 report)
- [x] Audit fix A2: Moved SupportPromptStore, diagnostics/history SQLite work off main thread to Dispatchers.IO
- [x] Audit fix A3: Restricted diagnostics browser name/package/engine to BrowserCatalog entries only
- [x] Audit fix A4: Count app_launch_count on cold launches or foreground returns after 30+ minute background gap
- [x] Verified .github/FUNDING.yml in f959d74; support repo funding and optional opt-in SPONSORS.md evaluations delivered in P1 report (owner decision pending)
- [x] U1 CI publishing: Stable GitHub Releases plus Nightly/Beta rolling pre-release with raw APK, SHA256SUMS, digest, trusted-ref signing and immutable-release check (`80a78d6` series; CI `51611038483` green; `stable-26000223` + `nightly` published)
- [x] U2 Manifest/flavors/security: REQUEST_INSTALL_PACKAGES + UPDATE_PACKAGES_WITHOUT_USER_ACTION, fdroid isolation, PackageInstaller session and pending-user-action flow (verified in CI APK artifacts)
- [x] U3 Updater core: channels, ETag/TTL cache, rate limits, versionCode policy, ABI selection, SHA-256 and signing cert rotation verification (JVM tests in `testStandardDebugUnitTest`)
- [x] U4 Updater UI and motion strictly within Mineral design system with honest progress/error/channel/downgrade states (standard-only sheet + EN/TR strings)
- [x] U5 Updater tests and CI verification; device acceptance for actual signed upgrade/channel switch remains manual follow-up (JVM + shell tests green in CI `51611038483`)
- [x] P1 full-app research-backed proposal report delivered at docs/p1-proposal-report.md (awaiting owner decisions; nothing implemented)
- [ ] Owner action: register com.omersusin.geckorium and signing key fingerprint with Android Developer Console open-source registry
- [ ] Device validation: retest Gecko transfer, verify safe legacy backup re-import, rollback, prompt, enriched diagnostics and links
- [x] R5 deployment: public omersusin/support pushed to main root, Pages enabled, live site/assets HTTP 200; support FUNDING evaluated in P1 report
- [ ] R8 final acceptance: real README screenshots, final CI and device matrix with old Trestle untouched

### Research inputs, skills and rejected approaches (full details in docs/handoff.md)

- Android docs: PackageInstaller/SessionParams, `REQUEST_INSTALL_PACKAGES`,
  normal-level `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `canRequestPackageInstalls`,
  `FLAG_MUTABLE` callback, pending user action fallback, Android 16 behavior
  changes, Android Developer Verification timeline/registration.
- GitHub docs: 60/hr unauthenticated REST limit per IP, ETag conditional
  semantics, release asset `digest` sha256 field, Actions artifact auth and
  90-day default retention, immutable releases conflict; `nightly.link`
  rejected due third-party GitHub App/global rate limit/logs/zip/no digest.
- FOSS references: Seal (`UpdateUtil.kt`, `AppUpdater.kt`, `UpdateDialog.kt`,
  `app/build.gradle.kts`: release channel, ABI asset match, unknown-sources
  flow, preview suffix, fdroid disable; reviewed path lacked checksum/ETag),
  Obtainium (`stock_installer.dart`, `signing_cert_utils.dart`, `github.dart`,
  `http_service.dart`: install permissions, silent conditions, cert rotation,
  rate limits/ETag/fallback), Mihon (`PackageInstallerInstaller.kt`,
  `AppUpdateChecker.kt`, `app/build.gradle.kts`: non-exported receiver,
  explicit mutable PendingIntent, IntentSanitizer, session fsync/commit,
  separate preview repo/.debug suffix, updater flag).
- Skills invoked/consulted: `skill-radar`, `m3-expressive`,
  `frontend-design`, `ui-ux-motion`, `design-motion-principles`,
  `ui-ux-pro-max`, `android-permissions-security`, `android-intent-security`,
  `mobile-security-skill`, `testing-setup`, `verification-before-completion`.
  `r8-analyzer`/`android-cli` remain for code/build phase.
- Rejected approaches: legacy warm paper/ink/orange/sage palette and serif;
  `nightly.link`/third-party proxies/embedded tokens; separate `.nightly`
  suffix; auto-attaching/URL-embedding logs; fake ADB/adb backup/run-as or
  rootless direct migration; auto-uninstalling old Trestle; AI-generic cliché
  UI/animations; implementing any P1 proposal without approval; placeholder
  donor tables or guilt-pressure support copy.
- Exact approved Mineral light/dark palette, typography, shape and motion
  tokens and icon concepts are recorded in `docs/handoff.md` sections 6-8 and
  `docs/design/design-system.md`; legacy colors/serif were removed in
  `45c11d2`.
- Notable open nuance for P1: `app.sideraven.browser` not in BrowserCatalog ->
  diagnostics shows `UNKNOWN / GECKO`; `readSetting`/`writeSetting` SQLite
  calls still on main thread; prompt eligibility evaluated only on successful
  result, not bare later launch; empty tracked `generate_zip.py`; Phase 6
  four-tab shell/design rollout still pending.

### Owner decisions on P1 proposals (2026-12-24)

Verbatim status summary recorded with full detail in
`docs/p1-proposal-report.md`:

- **Accepted Wave 1 (before U1-U5):** SP1, SP2, QW2, QW1, QW4, QW3, QW5,
  QW6, R2, R4, R1, R3, R5, SP3. SP3 must verify live GitHub Action
  versions/tags before editing and is required before U1 CI publishing; SP5
  `mapping.txt` upload is included in SP3.
- **Accepted Phase 6 (not during Wave 1 or U1-U5):** NF1, NF2, NF3, UI1,
  UI2, UI3, UI4.
- **Deferred:** R6 (later reliability PR), SP4 (Android 17/API 37 and
  toolchain upgrade after Wave 1/updater/Phase 6 with live re-verification),
  SP5 remainder (R8 analyzer and keep-rule narrowing after SP4 and final R8
  device validation), SP6 (post-U1 targeted security PR with device
  verification of all four launcher aliases).
- **Execution order:** Batch 1 SP1 + SP2 + QW2 + QW4; Batch 2 R2 + R4 + R1 +
  R3 + R5; Batch 3 QW1 + QW3 + QW6 + SP3 + QW5. Small grouped commits; no
  `git add -A`; pre-existing local files untouched; old Trestle untouched.
  Stop and update `docs/handoff.md` if context exceeds about 72-75% after a
  clean pushed commit, before U1-U5 or Phase 6.

### Wave 1 implementation status (2026-12-24)

- [x] Batch 1: SP1 + SP2 + QW2 + QW4 (`8977058`, `a96e483`; CI
      `51595831277` green). SafeLog/redaction/cache cleanup/clear logs UI,
      sanitized extension names, password copy alignment, Sideraven entry.
- [x] Batch 2: R2 + R4 + R1 + R3 + R5 (`06e2b19`; CI `51599558191` green).
      SafeDbSwap, full cross-engine backup verification, free-space preflight,
      journal recovery sheet/archive, idempotent transactional prompt
      counters and Bundle state, explicit DB migration framework.
- [x] Batch 3: QW1 + QW3 + QW6 + SP3 + QW5 (`e452094`, `f7a2768`; CI
      `51602800258` green). Mineral cleanup, notification permission flow,
      off-main settings/startup, verified Gradle wrapper and CI workflow,
      docs/dead resource cleanup.
- [ ] Device validation of Wave 1 behavior and remaining Wave 1 follow-ups.
      QW2 evaluation recommends explicit opt-in (`includePasswords=false`
      default) when NF1 adds toggles. Phase 6 UI has not started.

### U1-U5 updater implementation status (2026-12-24)

- [x] U1 CI publishing: `.github/workflows/build.yml`, `scripts/release_meta.sh`,
      `scripts/publish_release.sh`, `docs/updater.md`. Trusted refs only;
      immutable releases verified `enabled=false` with owner token and workflow
      token fallback logs when setting is unreadable (script rejects explicit
      `true`). Stable `stable-26000223` and rolling `nightly` published with
      raw universal APK, `SHA256SUMS.txt` and GitHub asset digests; downloaded
      checksum matches computed SHA-256 and APK badging confirms
      `versionCode 26000223` / `versionName 3.0.0`.
- [x] U2 Manifest/flavors/security: `distribution` dimension
      (`standard`/`fdroid`), standard-only permissions/receiver/service/UI/
      network/installer; fdroid artifact confirms no install permissions or
      updater components and fixed `versionCode 26000000`;
      `UpdaterInstaller` uses full session params, explicit mutable callback
      PendingIntent, non-exported `InstallResultReceiver` with session id
      validation and `IntentSanitizer`; unknown-sources and developer
      verification failure states.
- [x] U3 Updater core: ETag/TTL cache, opt-in 12h JobScheduler background
      check, verified 403/429 Retry-After/reset parsing, unified versionCode,
      ABI selection with universal fallback, SHA-256 API digest + sums checks,
      APK package/version/signing certificate rotation verification, pending
      update persistence/recovery.
- [x] U4 Updater UI/motion: standard-only `row_updater_settings.xml` +
      `sheet_updater.xml` in Mineral roles/typography/shapes, channel picker
      confirmation with downgrade caveat, real determinate/indeterminate
      progress, live-region status, 48dp targets, no decorative animation,
      EN/TR parity (110 strings).
- [x] U5 Tests/CI: JVM tests (`UpdaterCoreTest`, `UpdaterClientTest`,
      `UpdaterSecurityTest`, `UpdaterFlavorIsolationTest`) and shell
      `updater_release_test.sh`; CI run `51611038483` on `80a78d6` green for
      `test`, `build` and `publish`. Device acceptance of a published signed
      upgrade/channel switch remains manual follow-up; old Trestle untouched.

### Release trigger correction (2026-12-24)

- Owner correction: every `push` to `main` was still cutting a Stable release
  (`stable-26000224` from docs commit `0d41458`). Workflow and
  `scripts/publish_release.sh` now enforce: `push` main and `schedule` publish
  Nightly only; Stable publishes only via explicit
  `workflow_dispatch(channel=stable)` or a pushed `v*` tag. Same monotonic
  `26000000 + GITHUB_RUN_NUMBER` and `stable-<versionCode>` naming retained.
  `updater_release_test.sh` now covers the full trigger/channel matrix and
  ensures push main never creates a Stable release.
- Cleanup pending owner approval before announcing `3.0.0`: review/delete the
  accidental `stable-26000223` and `stable-26000224` releases/tags (nightly
  and docs-test builds) and decide whether legacy Trestle `2.x` release history
  stays. Not deleted yet per owner instruction.
