# Geckorium P1 full-app proposal report

Status: proposal-only, prepared 2026-12-24 from commit `50a89b5` with the
verified funding-file update `f959d74`. No proposal in this report has been
implemented. Owner decisions are required before any implementation starts.
U1-U5 updater work remains paused until those decisions.

Baseline CI: run `51586989611` for `50a89b5` is green (test and build jobs).
The Support Hub is live at `https://omersusin.github.io/support/` (HTTP 200).

## Scope and method

The scan covered architecture, migration scripts and converters, root/Shizuku
boundaries, backup/restore, error handling, tests, CI/CD, documentation,
localization, accessibility, security/privacy/performance, and UI/motion
against the approved Mineral design system.

Invoked/consulted skills:

- `skill-radar`: ran `doctor` and an offline/search-only discovery pass. The
  local skill inventory already contains the relevant Android/security/UI
  skills; no new skill installation was requested or performed.
- `android-permissions-security` and `android-intent-security`: component,
  permission, PendingIntent and export checks.
- `anr-audit-and-fix`: main-thread SQLite and startup work review.
- `r8-analyzer`: build/ProGuard inspection only. The analyzer task could not
  run locally because this workspace has no Android SDK/Gradle; no numeric R8
  scores are claimed.

External research (official and primary sources):

- Android 16 behavior changes:
  https://developer.android.com/about/versions/16/behavior-changes-16
- Android 17 behavior changes and release status (released 2026-06-16):
  https://developer.android.com/about/versions/17/behavior-changes-17
  and https://developer.android.com/about/versions/17
- Google Play target API requirements (API 36 for new apps/updates from
  2026-08-31):
  https://support.google.com/googleplay/android-developer/answer/11926878
  and https://developer.android.com/google/play/requirements/target-sdk
- 16 KB page-size requirement (pure Java/Kotlin apps already supported; Play
  enforcement from 2027-02-01):
  https://developer.android.com/guide/practices/page-sizes
- Notification permission and foreground-service notices on Android 13+:
  https://developer.android.com/develop/ui/views/notifications/notification-permission
  and https://developer.android.com/about/versions/13/behavior-changes-13
- Sideraven fork and package identity:
  https://github.com/Dweep4269/sideraven (MPL-2.0, active 2026-12-20;
  README states package `app.sideraven.browser`, an Iceraven/Firefox fork)
  and https://byearc.com/browsers/sideraven/
- IronFox package identity:
  https://github.com/ironfox-oss/IronFox and https://ironfoxoss.org/releases
  (`org.ironfoxoss.ironfox`, Firefox/Mull-derived fork)
- Browser migration pain points: Firefox Android profile export/transfer
  limitations discussed at
  https://bugzilla.mozilla.org/show_bug.cgi?id=1937372,
  https://bugzilla.mozilla.org/show_bug.cgi?id=2073967,
  https://github.com/mozilla/platform-tilt/issues/7 and
  https://support.mozilla.org/en-US/questions/1367410
- Gradle Wrapper guidance:
  https://docs.gradle.org/current/userguide/gradle_wrapper.html and F-Droid
  reproducible-builds context: https://f-droid.org/en/docs/Reproducible_Builds/
- GitHub Actions current releases checked through the GitHub Releases API on
  2026-12-24: `actions/checkout` v7.0.1, `actions/setup-java` v6.3.0,
  `actions/upload-artifact` v7.0.2, `gradle/actions` v6.5.0.
- Toolchain metadata: Google Maven lists Android Gradle Plugin 9.5.3 stable
  and 9.6.0-rc01; Kotlin Android plugin 2.5.0 (2026-12-02).
  https://plugins.gradle.org/plugin/org.jetbrains.kotlin.android

## Prioritized proposal groups

### 1. High-Impact Quick Wins

#### QW1. Finish the A1 Mineral cleanup
- **What:** Remove the remaining hardcoded `serif` text views, replace the
  legacy rocket/perforation motifs, and align off-scale shape values to the
  approved Mineral scale.
- **Why:** A1 was recorded as complete, but six headings still use
  `android:fontFamily="serif"` (`screen_home.xml` lines 30 and 90,
  `screen_review.xml` lines 33 and 83, `screen_result.xml` line 50,
  `screen_extensions.xml` line 43), and `ic_rocket` is still used in
  `screen_review.xml` line 228 while `bg_perforation` is used in home, review
  and result layouts. The implementation plan bans ticket/perforation/rocket
  motifs, and the approved design system specifies Roboto Condensed headings
  with no serif. `bg_manifest_tile.xml` still uses a 9dp radius; other
  drawables use 14dp and layouts use 18dp/20dp values outside the current
  card token drift. `bg_hero_gradient.xml` is an unused flat shape with a
  legacy name, and legacy-named color aliases remain in `colors.xml`.
- **Value / effort / risk:** High visual and trust value, low effort, low
  risk. This completes the accepted design; it does not revisit or revert
  any design decision.
- **Timing:** Immediate small UI cleanup before Phase 6.

#### QW2. Correct the misleading password-transfer copy now
- **What:** Change the Review/Home copy that says passwords are not copied
  and make the "Always" category labels truthful. If per-category controls are
  not implemented yet, state exactly which categories are always included for
  the selected browser pair.
- **Why:** `move_site_data_desc` states "passwords are not copied" in both
  locales, and the Review screen marks Bookmarks/history and Website
  sessions/cookies as "Always" (`screen_review.xml` lines 423, 489). In
  reality `MigrationOptions.includePasswords` defaults to `true`
  (`MigrationOptions.kt` lines 18-22), `MainActivity` passes that default for
  every transfer, `gecko_migrate.sh` defaults `MIGRATE_PASSWORDS` to 1 and
  calls `gecko_copy_logins_if_safe` (lines 28 and 818-825), and the capability
  matrix marks Gecko-to-Gecko passwords as supported
  (`EngineCapabilities.kt` lines 182-188). The current UI therefore
  contradicts what the app does with sensitive data.
- **Value / effort / risk:** High trust/privacy value, very low effort, low
  risk. A copy-only fix does not change transfer behavior.
- **Timing:** Immediate, independent of larger category-control work (see
  NF1 for the full control proposal).

#### QW3. Request POST_NOTIFICATIONS at the right time and align the docs
- **What:** Add a contextual Android 13+ notification-permission request
  (with rationale and a "not now" path that does not block migration), and
  update README/PRIVACY wording to match the actual flow.
- **Why:** `AndroidManifest.xml` declares `POST_NOTIFICATIONS` (line 8), but
  no runtime request exists in `MainActivity` or elsewhere; the foreground
  service starts with a notification in `MigrationService.kt` lines 38-79.
  `README.md` lines 89-90 state that the permission is requested on Android
  13+. Android 13 behavior hides foreground-service notices from the
  notification drawer when the permission is denied, even though the service
  can still run. The current copy promises a user-visible status that may not
  appear.
- **Value / effort / risk:** Medium-high reliability/trust value, low effort,
  low risk. Migration must continue when permission is denied, with an honest
  in-app note.
- **Timing:** Next small fix.

#### QW4. Add Sideraven (`app.sideraven.browser`) to the verified catalog
- **What:** Add `app.sideraven.browser` with label `Sideraven` and engine
  `GECKO` to `BrowserCatalog.KNOWN`, declare the package in `<queries>`,
  update `BrowserCatalogTest`/`AndroidManifestCatalogTest` and the README
  browser matrix. Consider IronFox (`org.ironfoxoss.ironfox`) in the same
  small PR or immediately after.
- **Why:** Sideraven is an active Iceraven/Firefox fork whose README confirms
  the package id `app.sideraven.browser`; the listing at byearc reports
  GeckoView 159.0, minSdk 26 and targetSdk 37. `BrowserCatalog` has no entry,
  so diagnostics treats it as unknown (`DiagnosticSummary.kt` lines 98-104:
  `UNKNOWN / <engine>`) even though the device can migrate it, and the APK
  scanner has to guess its engine. IronFox is the active Mull-derived fork
  with package `org.ironfoxoss.ironfox`. Neither addition requires a broad
  package permission; use explicit `<queries>` declarations only.
- **Value / effort / risk:** High compatibility/diagnostics value, low effort,
  low risk. Keep the diagnostic allowlist intact by adding only verified
  catalog entries.
- **Timing:** Immediate, smallest browser-support PR.

#### QW5. Documentation truth pass and orphan cleanup
- **What:** Fix README/CONTRIBUTING claims that contradict the repository
  (included Gradle wrapper, notification permission request), remove or
  implement the empty tracked `generate_zip.py`, and remove unused legacy
  strings/drawable aliases.
- **Why:** The repository does not contain `gradlew`, `gradlew.bat` or
  `gradle-wrapper.jar`; only `gradle/wrapper/gradle-wrapper.properties` is
  tracked. CI regenerates the wrapper on every run (`build.yml` lines 29-32),
  while README lines 142-146 and CONTRIBUTING lines 33-35 say the wrapper is
  included. `generate_zip.py` is a zero-byte tracked file, and several
  strings (`move_passwords_sessions`, `always_included`) are not referenced.
- **Value / effort / risk:** Medium trust value, low effort, low risk. The
  wrapper itself is addressed in SP3; this item covers accurate docs and
  dead-file cleanup.
- **Timing:** Immediate docs cleanup, coordinated with QW3 and SP3.

#### QW6. Move remaining UI/startup SQLite access off the main thread
- **What:** Continue A2 by moving `readSetting`/`writeSetting`, Settings
  icon reads, `LauncherIconManager.reconcile` and `LegacyPrefsMigrator`
  startup work off the main thread, with a checked cache for the startup
  theme/language values that must be known before `super.onCreate`.
- **Why:** `MainActivity.onCreate` calls `LauncherIconManager.reconcile(this)`
  before `super.onCreate` (line 203), reads SQLite for
  `LegacyPrefsMigrator.themeForStartup` (line 209) and runs
  `LegacyPrefsMigrator.migrateIfNeeded` (lines 213-218) on the main thread.
  `readSetting`/`writeSetting` (lines 874-879) call SQLite directly and are
  used throughout UI callbacks, and `showSettings` calls
  `LauncherIconManager.currentIcon` (line 2263) on the main thread. A2
  explicitly left these reads/writes; they are startup jank/ANR risks on
  low-end devices and during first-run migration.
- **Value / effort / risk:** High responsiveness/ANR value, medium effort,
  medium risk because night mode must be resolved before `super.onCreate`.
  Land in small commits with main-thread assertions or tests.
- **Timing:** Before Phase 6 / next UI release.

### 2. Reliability, Safety and Data-Loss Prevention

#### R1. Wire interrupted-transfer detection and recovery into the app
- **What:** Call `DataMover.inspectJournal()` at startup/Home (and after a
  process death during migration) and present a recovery sheet with the
  verified rollback backup, target/source summary and explicit
  Restore/Archive actions. Do not silently mutate the target without clear
  state.
- **Why:** `TransferJournal` tracks interrupted/corrupt journals and
  `DataMover.inspectJournal()` exposes the safe `rollbackBackupPath`
  (`DataMover.kt` lines 403-428; `TransferJournal.kt` lines 45-50), and tests
  cover journal parsing and archive behavior. However a repository-wide
  reference check finds no production caller of `inspectJournal`; the
  recovery UI promised by the journal comment and Phase 7 is not connected.
  If the process dies during target writes, the user is not told a restore
  is available.
- **Value / effort / risk:** High data-loss-prevention value, medium effort,
  medium risk. Requires explicit user-facing copy in EN/TR and device process
  death tests.
- **Timing:** High priority; implement before or alongside U1-U5.

#### R2. Verify staged/installed databases before deleting the old copy
- **What:** In `DataMover.installMergedDb` and
  `CrossEngineMigrator.writeToTarget`, verify the staged file size/hash
  before the swap, keep the `.geckorium-old` copy until post-swap verification
  succeeds, and restore it on any mismatch. In `CrossEngineMigrator`, run the
  full backup manifest verification (file count, bytes, symlinks and hashes
  when enabled) before touching the target.
- **Why:** `DataMover.kt` lines 1033-1127 and `CrossEngineMigrator.kt` lines
  2155-2258 copy a database to `.geckorium-new`, check only that it is
  non-empty, swap it in, delete `.geckorium-old`, and only then compare the
  installed size to the local file. A short copy or post-swap mismatch leaves
  the target replaced without the old copy available for automatic recovery.
  Cross-engine `backupTarget` verification (`CrossEngineMigrator.kt` lines
  2038-2048) only checks manifest keys and that one payload file exists; it
  does not run the full backup verification logic already present in
  `common.sh`/`BackupManifest`.
- **Value / effort / risk:** High safety value, medium effort, medium risk.
  Use shared helper logic and tests for truncated copy, stat failure and
  post-swap verification failure.
- **Timing:** High priority before the next release.

#### R3. Make support-prompt counters idempotent and transactional
- **What:** Count a successful transfer at most once per finished transfer
  (persist/claim a transfer id or flag in the ViewModel and saved state), and
  perform `SupportPromptStore` read-modify-write inside one SQLite
  transaction.
- **Why:** `MainActivity` saves `lastFinishedShownAt` only in memory (not in
  `onSaveInstanceState`). After an Activity recreation while the retained
  `MigrationViewModel` still has `Finished`, `renderFinished` runs
  `scheduleSupportPrompt` again and calls `recordSuccessfulTransfer`
  (`MainActivity.kt` lines 1833-1849 and 2554-2565), inflating
  `successful_transfer_count`. `SupportPromptStore.mutate` reads all meta
  values before opening the transaction and rewrites every key
  (`SupportPromptStore.kt` lines 48-69), so a concurrent launch-count write
  can be lost.
- **Value / effort / risk:** Medium correctness/privacy-promise value, low
  effort, low risk. Add pure/JVM tests for recreation and concurrent writes.
- **Timing:** Next small reliability fix. Keep the locked prompt policy; this
  only fixes counting correctness. The earlier P1 note about prompt
  eligibility only being evaluated on a successful result still matches the
  locked policy, so no eligibility change is proposed without a separate
  owner decision.

#### R4. Add a cross-engine free-space preflight
- **What:** Before creating a cross-engine target backup, check free space on
  `/data` using a required-size estimate (including backup and temporary
  snapshots), fail before modifying the target, and show the same information
  in the UI.
- **Why:** Same-engine scripts call `check_disk` (`common.sh` lines 467-491;
  `gecko_migrate.sh` line 697; `chromium_migrate.sh` line 255), but
  `CrossEngineMigrator` starts `backupTarget` without a disk-space check
  (`CrossEngineMigrator.kt` lines 347-360). A full `/data` during a large
  profile backup can fail mid-backup and waste work.
- **Value / effort / risk:** Medium-high reliability value, low effort, low
  risk. Shell tests can cover low-space output.
- **Timing:** Quick follow-up to R2.

#### R5. Add an explicit AppDatabase migration path before new schema work
- **What:** Implement and test `onUpgrade` migrations before bumping
  `DATABASE_VERSION`; add a schema migration test and a backup/restore test
  for the app database format.
- **Why:** `AppDatabase.onUpgrade` is intentionally empty (`AppDatabase.kt`
  lines 31-34) and the database is at version 1. Upcoming U2/U3 work is
  expected to persist pending update state and other fields; changing the
  schema without an upgrade path would fail existing installs or lose state.
- **Value / effort / risk:** Medium release-readiness value, low effort now,
  high value if done before updater schema changes.
- **Timing:** Before U2/U3 schema changes (planning guardrail, not an updater
  implementation).

#### R6. Serialize Shizuku connection callbacks
- **What:** Replace the single `pendingConnect` callback slot in
  `ShizukuShell` with a queue or mutex, and make concurrent
  `connectAndWait()` callers all receive the result or fail promptly.
- **Why:** `ShizukuShell.kt` lines 32 and 139-156 store only one callback;
  if `checkRoot`, `requestAccess` and another operation connect concurrently,
  the later assignment overwrites the earlier waiter. Callers currently rely
  on outer timeouts (15 s for `checkRoot`, 600 s for commands), which can
  produce a false "not available" state or a long stall.
- **Value / effort / risk:** Low-medium reliability value, low effort, low
  risk. Add a unit-testable connection state helper without requiring Shizuku
  on the JVM.
- **Timing:** Later reliability cleanup.

### 3. Meaningful New Features

#### NF1. Expose per-category selection and explicit password consent
- **What:** Surface honest toggles for History, Bookmarks, Website sessions
  and cookies, Passwords, Open tabs, Extensions and (where supported)
  Firefox Account, using the existing capability matrix and
  `MigrationOptions`, with EN/TR strings and capability reasons. Give saved
  passwords an explicit opt-in decision rather than silently copying them.
- **Why:** The backend and UI capability model already support per-category
  options (`MigrationOptions.kt`; `EngineCapabilities.kt`), but `MainActivity`
  only sets account/tabs/extensions (`MainActivity.kt` lines 1654-1661) and
  marks four categories as "Always" on the Review screen. The copy
  contradiction in QW2 shows the cost of a rigid review screen. Mozilla
  Android export discussions and the local migration pain-point research
  confirm users care about selective local transfer and cookies/sessions.
- **Value / effort / risk:** High user-control/trust value, medium effort,
  medium risk. Needs careful capability/empty-state handling and tests for
  every pair; do not change default password behavior without owner approval.
- **Timing:** Recommended Phase 6 companion or focused post-P1 feature; QW2
  copy hotfix can land now.

#### NF2. Add a preflight readiness panel
- **What:** Before starting a transfer, show browser versions, detected
  profile status, route/category capability summary, access mode, backup
  size estimate and free-space check, with clear recovery next steps when a
  target profile has not been opened yet.
- **Why:** Current Home/Review shows access and route cards and extension/account
  previews, but profile readiness is discovered during migration when scripts
  fail with messages like `TARGET PROFILE NOT INITIALIZED`. `BrowserPaths`
  already has profile probes; `CrossEngineMigrator` has conversion checks.
  Android 16/17 adaptive layouts and the existing state matrix make this a
  natural Phase 6 component.
- **Value / effort / risk:** High trust/conversion value, medium effort, low
  risk. Reuses existing probes; needs EN/TR copy and loading/error states.
- **Timing:** Phase 6, after P1 decisions.

#### NF3. Verified fork catalog workflow and in-app browser-support handoff
- **What:** After Sideraven in QW4, add IronFox as a verified catalog entry,
  document the verification checklist for future forks, and expose a clear
  "Request browser support" action from the picker/empty state using the
  existing issue-form URL helper.
- **Why:** IronFox (`org.ironfoxoss.ironfox`) is the active Mull-derived
  Firefox fork listed by the project site and repository. `SupportLinks`
  already has `browserSupportUrl()` (`SupportLinks.kt` lines 27-29), but the
  picker does not offer a guided handoff when a browser is not cataloged.
  The current manifest/query/catalog tests make the update path safe and
  testable.
- **Value / effort / risk:** Medium compatibility/community value, low-medium
  effort, low risk. Avoid adding unverified package guesses.
- **Timing:** Sideraven now; IronFox/workflow after owner approval.

### 4. UI/UX and Motion (Mineral only)

#### UI1. Implement the approved Phase 6 four-tab adaptive shell
- **What:** Move from the single `ViewFlipper` with five screens
  (`activity_main.xml`) to Home, Transfer, History and Settings destinations
  with a bottom navigation bar on compact widths and a navigation rail on
  medium/expanded widths. Promote History from a dialog to a list/detail
  screen and keep Settings in the shell rather than only a bottom sheet.
  Add layout-sw600dp/window-size resources and preserve state across
  configuration/window changes.
- **Why:** Phase 6 is still unchecked in `docs/implementation-plan.md`.
  Android 16 and Android 17 require large-screen orientation/resizability
  adaptation (Android 17 removes the API 36 opt-out on sw600dp+), and the
  approved design system defines the four tabs, navigation bar/rail sizes
  and state matrix. The current shell has no adaptive navigation and hides
  History behind a top-bar action.
- **Value / effort / risk:** High product value, high effort, medium risk.
  Build on the approved Mineral tokens; do not import old visual language.
- **Timing:** After P1 decisions and U1-U5 pause is resolved; phase it so
  recovery/updater UI can reuse the same shell.

#### UI2. Replace hand-authored transitions with the approved motion tokens
- **What:** Replace lateral `ViewFlipper` screen slides with the approved
  top-level fade-through/instant swap, implement the published Expressive
  spring/fallback curves for result seal and state changes, and keep the
  reduced-motion path snapping without spatial travel.
- **Why:** `MainActivity.showScreen` uses `screen_enter`/`screen_exit`
  lateral animations; `animateResultEntrance` hand-authors a 520ms rotation
  and `OvershootInterpolator(1.25f)` (`MainActivity.kt` lines 374-431). The
  approved design system says top-level destination changes are fade-through
  only, result completion seal is the single spatial hero moment using the
  approved default spring, and fallback curves/durations must not be
  hand-authored. `animationsEnabled()` already detects animator scale, which
  is a good base.
- **Value / effort / risk:** Medium-high polish/accessibility value, medium
  effort, low-medium risk. Verify reduced-motion and interruption behavior.
- **Timing:** With Phase 6 UI work.

#### UI3. Accessibility and dynamic-text acceptance pass
- **What:** Move accessibility focus/announcements to each new screen and
  bottom-sheet heading, mark all screen and sheet titles as headings, keep
  live-region progress/status updates, and add explicit 200% font-scale,
  320dp width, landscape, tablet/foldable and TalkBack checks.
- **Why:** The layouts have good basics (EN/TR parity 320/320, no missing
  content descriptions in the scanned layouts, progress and browser-picker
  live regions, result-title announcement, no fixed-height text views found).
  However only the result title is announced (`MainActivity.kt` line 1973);
  `showScreen` swaps ViewFlipper children without focusing the new heading,
  and the extensions screen title lacks `accessibilityHeading`. The approved
  design system requires dynamic text up to 200% without clipping and focus
  visibility in both themes.
- **Value / effort / risk:** Medium-high accessibility value, low-medium
  effort, low risk. Test with real TalkBack and large font settings.
- **Timing:** Alongside Phase 6 or an accessibility-focused PR.

#### UI4. Localize user-facing warnings and result errors
- **What:** Replace raw English result warnings/errors shown in the UI with
  stable warning/error ids or localized strings in EN/TR; keep technical
  logs in English. Remove unused strings and update both `strings.xml`
  files.
- **Why:** EN/TR string parity is complete, but core warnings and result
  errors are hardcoded English (`DataMover.kt` buildResult strings,
  `CrossEngineMigrator` warnings including extension/account messages, and
  `MainActivity.localizedResultError` only maps three patterns, lines
  1598-1608). The Result screen displays those raw strings to Turkish users.
- **Value / effort / risk:** Medium localization/trust value, medium effort,
  low risk. Start with result-affecting warnings and errors; technical log
  lines can remain English.
- **Timing:** After QW2, alongside Phase 6.

### 5. Security, Privacy, Performance and Release Readiness

#### SP1. Fix root shell injection risk in `CrossEngineMigrator.appendLog`
- **What:** Replace the dynamic heredoc (`cat >> ... <<'CE_LOG'`) with a
  shell-quoted `printf`/temp-file write, strip CR/LF and control characters,
  and sanitize/limit extension names before logging. Add a regression test
  with a newline plus `CE_LOG` in an extension name.
- **Why:** `CrossEngineMigrator.appendLog` (`CrossEngineMigrator.kt` lines
  2297-2302) embeds `$safe` inside a quoted heredoc and only removes `\r`.
  Warnings passed to `appendLog` include raw extension names read from
  browser manifests (`ExtensionMigrator.kt` lines 177-214 and 240-243;
  `CrossEngineMigrator.kt` lines 1441-1452) and error text. A manifest name
  containing a newline followed by `CE_LOG` can terminate the heredoc and
  make the remaining lines execute in the root shell.
- **Value / effort / risk:** High security value (root command execution
  boundary), low effort, low risk. Audit all other heredocs; the backup
  manifest heredoc uses validated fields, while this call is dynamic.
- **Timing:** Immediate, before any next release.

#### SP2. Enforce log redaction and clean sensitive temporary artifacts
- **What:** Actually invoke `redact_log` in script export/log paths and apply
  `Privacy.redact` plus control-character stripping before Kotlin writes to
  `migration.log` or UI logs. Add tests for URL/token/email/path/control
  fixtures. Clean stale app-cache migration files on startup/cancel and offer
  a confirmed Settings action to clear logs/reports/temporary workspace while
  preserving backups.
- **Why:** `common.sh` defines `redact_log` at lines 34-39 but never calls it;
  `log_info`/`log_warn`/`log_error` append raw text. Kotlin `appendLog` and
  `DataMover.logMergeLine` also write raw messages. This contradicts
  `PRIVACY.md` lines 52-54 ("redacted transfer logs"). Cross-engine
  `extension_data_<stamp>.tar.gz` contains raw extension storage and is kept
  in `/data/local/tmp/geckorium`; app cache names such as `cross_engine/`,
  `gecko_merge_*`, `chromium_path_*`, `ext_*` and `trestle_import/` can
  survive a process death.
- **Value / effort / risk:** High privacy value, low-medium effort, low risk
  if redaction is applied consistently and tested. Keep backup retention
  explicit and never auto-delete backups.
- **Timing:** Next release, with SP1.

#### SP3. Commit the Gradle wrapper and modernize CI workflow hygiene
- **What:** Commit `gradlew`, `gradlew.bat` and `gradle-wrapper.jar` with
  distribution SHA-256 verification; stop regenerating the wrapper in CI and
  set `validate-wrappers: true`. Upgrade actions to current releases
  (`actions/checkout@v7`, `actions/setup-java@v6`, `actions/upload-artifact@v7`,
  `gradle/actions@v6` as verified on 2026-12-24), pin by SHA where practical,
  set read-only default `permissions`, add `timeout-minutes` and concurrency,
  remove stale branch triggers, and upload release `mapping.txt`.
- **Why:** The repository has no wrapper scripts/jar; CI creates them with a
  system Gradle on every run (`build.yml` lines 29-32) with wrapper validation
  disabled, while README/CONTRIBUTING claim a checked-in wrapper. CI run
  `51586989611` emitted Node.js 20 and setup-java v4 deprecation annotations.
  The workflow has no top-level permission restriction/timeouts, and uploads
  only APKs. Committed wrapper + pinned actions improve reproducibility and
  supply-chain review, and are needed for F-Droid/build-from-source parity.
- **Value / effort / risk:** High release-readiness value, medium effort, low
  risk if wrapper generation is verified. Does not implement U1 release
  publishing; that remains paused for owner decisions.
- **Timing:** Before U1 CI publishing; can start after P1 approval.

#### SP4. Plan the Android 17 and toolchain upgrade
- **What:** Plan a staged upgrade from AGP 8.4.0/Gradle 8.6/Kotlin 1.9.22 and
  compile/targetSdk 36 to a current supported toolchain, and evaluate
  compile/targetSdk 37 (Android 17). Include a dedicated CI/device matrix
  pass for large-screen resizability, predictive back, notification
  permission, 16 KB page-size guard, network/ECH behavior and F-Droid flavor
  isolation.
- **Why:** Google Play requires API 36 for new apps/updates from 2026-08-31,
  which the app meets today; Android 17/API 37 released on 2026-06-16 and
  removes the API 36 large-screen orientation/resizability opt-out. Current
  build files are on AGP 8.4.0, Kotlin 1.9.22 and Gradle 8.6; Google Maven
  lists AGP 9.5.3 stable and 9.6.0-rc01, and Kotlin 2.5.0 is current
  (2026-12-02). AGP 9 changes include built-in Kotlin, so this should be a
  dedicated migration rather than a mixed feature change. The app is pure
  Java/Kotlin with no `lib/` entries per the current handoff and therefore
  already satisfies the 16 KB page-size guidance; add a CI assertion that
  fails if a future dependency ships native `.so` files without alignment.
- **Value / effort / risk:** High long-term release-readiness value, high
  effort, medium-high risk. Avoid combining with U1 publishing or Phase 6
  UI work; keep a rollback branch and CI evidence per step.
- **Timing:** Planned maintenance after P1 decisions/U1, with target 37
  only after API 37 behavior and device validation are green.

#### SP5. Validate and trim R8/ProGuard rules with a mapping artifact
- **What:** Run the R8 configuration analyzer after the toolchain is
  available, trim broad keep rules only where tests/device runs prove safe,
  preserve reflection keeps for `FxaKeystoreBridge`, `ShellUserService`,
  `IShellService` and Shizuku, upload `mapping.txt` with release artifacts,
  and complete the still-open R8 device validation.
- **Why:** Release builds enable minify/shrink (`app/build.gradle.kts` lines
  53-60), but `proguard-rules.pro` keeps entire packages such as
  `org.json.**`, `model.**`, `databinding.**` and `org.iq80.**`, plus the
  needed reflection keeps. The workflow currently uploads only APKs, not
  `mapping.txt`. The R8 analyzer could not run in this environment (no
  Android SDK/Gradle), so this report makes rule-level observations only and
  claims no scores.
- **Value / effort / risk:** Medium size/maintainability value, medium effort,
  medium risk; never remove reflection-related keeps without device evidence.
- **Timing:** After toolchain/CI work and before claiming final R8 release
  validation.

#### SP6. Harden privileged helper boundary and exported activity surface
- **What:** In `FxaKeystoreBridge.dropToUid`, clear supplementary groups
  (`Os.setgroups`) and fail closed where possible instead of silently
  ignoring a failed `setgid`; verify `MainActivity` can be
  `android:exported="false"` while the four launcher aliases still work on
  device (it has no intent filters of its own and reads no external extras).
- **Why:** `FxaKeystoreBridge` lines 206-223 call `Os.setuid` after a
  best-effort `setgid` and never clear supplementary groups inherited from
  root, broadening filesystem access inside the source-UID helper.
  `AndroidManifest.xml` line 81 exports `MainActivity` even though no intent
  filter targets it directly; the aliases are the external launcher entry
  points. Both changes need device verification for FxA transfer and launcher
  alias behavior.
- **Value / effort / risk:** Medium security-hardening value, low effort, low
  risk with device regression checks.
- **Timing:** After U1 or as a focused security PR; do not bundle with
  unrelated UI changes.

## Explicit Sideraven answer

Yes, `app.sideraven.browser` belongs in `BrowserCatalog` as a verified Gecko
entry. Add it to `KNOWN` with label `Sideraven` and `EngineKind.GECKO`, add
`<package android:name="app.sideraven.browser" />` to the manifest `<queries>`,
extend `AndroidManifestCatalogTest`/`BrowserCatalogTest`, and add the browser
to README. The current diagnostic path intentionally only trusts catalog
entries (`DiagnosticSummary.browserDisplay`), so this also changes diagnostics
from `UNKNOWN / GECKO` to `Sideraven (app.sideraven.browser) / GECKO` without
weakening the allowlist. IronFox (`org.ironfoxoss.ironfox`) is a second
verified candidate for the same small PR.

## Guardrails and decisions waiting for the owner

- Do not implement any proposal above until approved. This report is
  proposal-only; U1-U5 and CI publishing remain paused.
- Support Hub deployment and funding checks completed this session: public
  `omersusin/support` exists, Pages is built from `main` root and the live
  URL returns HTTP 200; GitHub Sponsors is live (`hasSponsorsListing=true`),
  and `.github/FUNDING.yml` keeps verified `github:`, `buy_me_a_coffee:` and
  `custom: ["https://omersusin.github.io/support/"]`.
- Recommendation for `omersusin/support/.github/FUNDING.yml`: yes, add a
  minimal verified file with `github: omersusin` and
  `buy_me_a_coffee: omersusin`; the custom link is unnecessary on the Support
  Hub repository itself. Not added pending owner decision.
- Recommendation for `SPONSORS.md`: defer adding it until there is an actual
  opt-in sponsor, or add only a short policy section without a donor table.
  If added later, list only explicit opt-in names/handles, never emails,
  crypto senders, amounts or auto-generated donor data; include an honest
  empty state and no guilt copy.
- Still open owner/device items: Android Developer Console open-source
  registration with package and signing certificate SHA-256; confirm GitHub
  Sponsors and final funding file; real README screenshots under
  `docs/screenshots/`; final R8/device matrix; old Trestle remains untouched.

## Owner decisions (2026-12-24)

All 25 proposals were reviewed. Exact decisions:

### Accepted, Wave 1 (before U1-U5)

- **SP1: kabul (highest priority)** - fix root shell injection in
  `CrossEngineMigrator.appendLog` with shell-quoted printf/temp file, CR/LF/
  control-char stripping, extension-name sanitization, and tests.
- **SP2: kabul (pair with SP1)** - wire `redact_log` and `Privacy.redact`
  into actual log writes, strip control chars, clear stale migration files in
  app cache, and add a "clear logs/temp" option that preserves backups.
- **QW2: kabul (immediate)** - fix misleading password-transfer copy to match
  real behavior; evaluate whether `includePasswords` should default to `false`
  (explicit opt-in) before locking NF1.
- **QW1: kabul (immediate)** - remove 6 remaining serif headings, replace
  `ic_rocket` and `bg_perforation`, clean 9/14/18/20dp radius deviations and
  unused legacy drawable/color names.
- **QW4: kabul (immediate)** - add verified `app.sideraven.browser` as `GECKO`
  in `BrowserCatalog.KNOWN`, manifest `<queries>`, and tests; keep IronFox
  (`org.ironfoxoss.ironfox`) for NF3 after verification.
- **QW3: kabul** - add contextual `POST_NOTIFICATIONS` request/rationale on
  Android 13+ without blocking transfer if denied, and align docs.
- **QW5: kabul (coordinate with QW3 and SP3)** - fix README/CONTRIBUTING
  mismatches, remove/define empty `generate_zip.py`, clean unused strings/
  drawables; do not remove the Gradle wrapper claim if SP3 commits the wrapper.
- **QW6: kabul** - move remaining UI/startup SQLite work (`readSetting`/
  `writeSetting`, icon read, `LauncherIconManager.reconcile`,
  `LegacyPrefsMigrator`) off the main thread onto `Dispatchers.IO`, keeping
  pre-`super.onCreate` theme/language cache minimal and consistent.
- **R2: kabul (high priority)** - verify staged size/hash before swap, keep
  `.geckorium-old` until post-swap verification passes with rollback on
  failure, and run full manifest verification on cross-engine backups.
- **R4: kabul (right after R2)** - add `/data` free-space preflight in
  `CrossEngineMigrator`.
- **R1: kabul** - wire `DataMover.inspectJournal()` on launch with a
  Mineral-styled Restore/Archive recovery sheet when an interrupted journal
  backup actually exists.
- **R3: kabul** - make `SupportPromptStore` transfer counting idempotent and
  transactional, and save `lastFinishedShownAt` in Bundle.
- **R5: kabul (mandatory before U2/U3 schema changes)** - add explicit
  `AppDatabase.onUpgrade` migrations and schema tests before bumping
  `DATABASE_VERSION`.
- **SP3: kabul (before U1 CI publishing)** - commit Gradle wrapper
  (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar` plus checksum), validate it
  in CI, add read-only permissions, timeout/concurrency, drop stale branch
  triggers, and upload `mapping.txt` from release builds. Guardrail: verify
  the real latest GitHub Action versions/tags before editing.

### Accepted, Phase 6 (not during Wave 1 or U1-U5)

- **NF1: kabul (Phase 6)** - per-category selection toggles with explicit
  saved-password consent.
- **NF2: kabul (Phase 6)** - preflight readiness panel reusing existing probes.
- **NF3: kabul (Phase 6 / post-verification)** - verify and add IronFox,
  document fork-verification checklist, and wire
  `SupportLinks.browserSupportUrl()` ("Request browser support") in the picker.
- **UI1: kabul (Phase 6)** - approved four-tab adaptive shell (Home, Transfer,
  History, Settings) with Mineral tokens.
- **UI2: kabul (Phase 6)** - replace 520ms rotation / `OvershootInterpolator`
  and horizontal slides with approved Mineral motion tokens and
  reduced-motion snap.
- **UI3: kabul (Phase 6)** - accessibility/heading focus announcements, 200%
  font, 320dp, landscape, tablet, and TalkBack acceptance pass.
- **UI4: kabul (Phase 6, after QW2)** - localize user-facing warnings and
  result errors into EN/TR strings while keeping technical logs English.

### Deferred (future maintenance/hardening rounds)

- **R6: ertele** - Shizuku `pendingConnect` queue/mutex (later reliability PR).
- **SP4: ertele** - Android 17 / API 37 / AGP 9.x / Kotlin 2.5 toolchain
  upgrade; do not mix with Wave 1, updater or Phase 6; re-verify live stable
  versions and Play requirements when starting.
- **SP5: ertele (partial split)** - upload `mapping.txt` now as part of SP3;
  defer R8 analyzer and narrowing keep rules until after SP4 and final R8
  device validation.
- **SP6: ertele (targeted post-U1 security PR)** - `Os.setgroups`/fail-closed
  `setgid` in `FxaKeystoreBridge.dropToUid` and `MainActivity`
  `exported=false`, device-verifying all four custom launcher icon aliases.

### Execution order and context guardrail

1. Records these decisions in `docs/p1-proposal-report.md` and
   `docs/implementation-plan.md`.
2. Wave 1 small grouped commits:
   - Batch 1: SP1 + SP2 + QW2 + QW4.
   - Batch 2: R2 + R4 + R1 + R3 + R5.
   - Batch 3: QW1 + QW3 + QW6 + SP3 + QW5.
3. Keep pre-existing local user files untouched (no `git add -A`) and never
   touch/uninstall old Trestle on device. Watch context; if above 72-75% after
   a clean pushed commit, stop, update `docs/handoff.md`, and move to a fresh
   session before U1-U5 or Phase 6.
4. Do not implement Phase 6 items (NF1-NF3, UI1-UI4) during Wave 1 or U1-U5.
