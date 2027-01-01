# Geckorium fresh-session handoff

> **History since 2026-12-29.** Start with [`AGENTS.md`](../AGENTS.md) in the root folder and
> [`task-cards.md`](task-cards.md). The privacy rules, rejected approaches and release rules below still hold.

Status: archival pass completed 2026-12-24 from context at 76%. No updater
code, sponsor file changes, support repository creation, or P1 scan were
performed in this pass. All decisions below are locked unless marked open.

## 0. Fresh-session entry instructions

Paste this into the new session:

> Read `docs/handoff.md` and `docs/implementation-plan.md` first. Continue from
> the 19-item Todo list in `docs/handoff.md` section 11. Do not reopen locked
> decisions or rejected approaches. Start with the authorized next-session
> `omersusin/support` task and sponsor-file verification, then proceed in the
> recorded order. Do not execute P1 proposals without owner approval.

Repository root on this device: `/data/data/com.termux/files/home/trestle`.
Repository: `https://github.com/omersusin/Geckorium`, default branch `main`.
Latest code commit before this archival documentation commit: `c7ee88e`
(CI run `51584540144` green). See `git log` for the archival commit hash.

### 0.1 Follow-up session progress (2026-12-24)

- Verified CI run `51586989611` for `50a89b5` is green (test and build jobs).
- Authorized Support Hub deployment completed: public `omersusin/support`
  created from the verified `docs/support-hub/` files (all 9 expected files;
  vendored `qr.js` sha256 `79ec86f8...` matches pinned upstream commit),
  pushed to `main`, GitHub Pages enabled from `main` root (`build_type:
  legacy`, `https_enforced: true`), Pages build `built` for commit
  `cb37f2f`, and `https://omersusin.github.io/support/` returns HTTP 200.
  Context URL (`?from=geckorium`), `config.json`, `LICENSE` and asset files
  also return HTTP 200. Local `python3 scripts/verify_support_hub.py` passed.
- GitHub Sponsors verified live (`hasSponsorsListing=true`, sponsor page HTTP
  200); Buy Me a Coffee page HTTP 200. `.github/FUNDING.yml` updated to the
  canonical trailing-slash Support Hub URL in commit `f959d74` and pushed to
  `main`; `buy_me_a_coffee: omersusin` remains active.
- P1 proposal-only scan delivered at `docs/p1-proposal-report.md` (5
  prioritized groups, evidence, research links, effort/risk/timing). No P1
  proposal was implemented; U1-U5 were implemented later on 2026-12-24 (see
  section 0.2 and `docs/updater.md`).
- Evaluations only (not applied): recommend a minimal
  `omersusin/support/.github/FUNDING.yml` with verified `github: omersusin`
  and `buy_me_a_coffee: omersusin`; recommend deferring `SPONSORS.md` until a
  real opt-in sponsor exists (or adding a short no-donor-table policy).
  Follow-up owner decisions: support repo `.github/FUNDING.yml` was approved
  and added with the two verified channels only (commit `13348cd` in
  `omersusin/support`); `SPONSORS.md` is deferred until a real opt-in
  supporter exists. All 25 P1 proposals were answered: Wave 1 accepted and
  implemented below; Phase 6 items (NF1-NF3, UI1-UI4) accepted for later;
  R6, SP4, SP5 remainder and SP6 deferred.

### 0.2 Wave 1 implementation (2026-12-24)

Owner accepted Wave 1 in three batches, all pushed to `main`; no U1-U5
updater code or Phase 6 UI was started; no device validation was run.

- Decisions recorded in `docs/p1-proposal-report.md` and
  `docs/implementation-plan.md` (commit `b7c65fe`).
- Batch 1 (SP1, SP2, QW2, QW4): `8977058` (harden privileged logging and
  align transfer copy) and `a96e483` (Sideraven catalog). Added `SafeLog`,
  `MigrationCacheCleaner`, redacted/control-stripped log writes and script
  export redaction, clear logs/temp Settings action preserving backups,
  extension-name sanitization, transactional/idempotent support counters;
  fixed password-transfer copy; added verified `app.sideraven.browser`.
  CI `51595831277` green.
- Batch 2 (R2, R4, R1, R3, R5): `06e2b19`. Added `SafeDbSwap` size/SHA-256
  staged/installed verification with `.geckorium-old` retained until post-swap
  verification, full cross-engine backup manifest verification,
  `StorageSpacePolicy` `/data` preflight, `RecoveryPolicy` plus Mineral
  recovery sheet wired to `DataMover.inspectJournal()` with Restore/Archive/
  Not now, journal archive after restore, transaction-safe support prompt
  counters with transfer-id idempotency and saved `lastFinishedShownAt`,
  explicit `AppDatabase` migration framework/tests. CI `51599558191` green.
- Batch 3 (QW1, QW3, QW6, SP3, QW5): `e452094` and `f7a2768`. Removed
  remaining serif headings and legacy rocket/perforation/hero drawables,
  aligned radii to 16dp/8dp, normalized migration icon fill, removed unused
  strings/drawables/color aliases and empty `generate_zip.py`; added
  contextual Android 13+ `POST_NOTIFICATIONS` rationale/request without
  blocking migration and aligned README/PRIVACY; moved startup migration,
  launcher reconcile, settings reads/writes and icon reads/selects off main
  with `SettingsCache`, `StartupPrefsCache`, cached pre-super theme/language;
  committed `gradlew`, `gradlew.bat`, `gradle-wrapper.jar` and distribution
  SHA-256; CI now validates wrapper, uses verified current action tags
  (`checkout v7.0.1`, `setup-java v6.3.0`, `gradle/actions v6.5.0`,
  `upload-artifact v7.0.2`), read-only permissions, timeout/concurrency,
  main-only push trigger, and uploads release `mapping.txt`.
  Batch 3 CI run `51602800258` on `f7a2768` is green (test and build;
  wrapper validation, mapping upload and all tests passed; only a Gradle 8.6
  out-of-date advisory was emitted, tracked under deferred SP4).
- QW2 evaluation for NF1: `includePasswords = true` still matches the
  current Gecko-to-Gecko capability matrix but contradicts the old copy; the
  2026-12-24 copy now states passwords copy only between supported Gecko
  browsers. Recommend making passwords explicit opt-in (`false` default) when
  NF1 adds per-category controls, rather than changing behavior silently
  without a toggle.
- Follow-up session 2026-12-24 (owner override: continue directly): U1-U5
  implemented in commits `3cb8d22` and `60315af`, publish fallback in
  `80a78d6` after CI run `51609493891` failed only on workflow-token
  immutable-releases read. Final CI run `51611038483` on `80a78d6` is green
  (`test`, `build`, `publish`). Published Stable `stable-26000223` and rolling
  pre-release `nightly` with raw APKs, `SHA256SUMS.txt` and GitHub digests;
  downloaded stable APK matches checksum/digest and badging confirms package
  `com.omersusin.geckorium`, versionCode `26000223`, versionName `3.0.0`;
  F-Droid artifact confirms fixed `26000000` and no install permissions or
  updater components. Device acceptance of published signed upgrade and
  channel switch remains manual follow-up; old Trestle untouched.
- Next step: verify release-trigger correction CI (push main must update
  Nightly only, no new Stable) and keep cleanup of `stable-26000223` /
  `stable-26000224` pending owner approval before announcing `3.0.0`; manual
  device acceptance of updater/release behavior and remaining Phase 6 items
  (NF1-NF3, UI1-UI4) and Wave 1 device validation remain pending.

## 1. Identity, repository and order

- App name: `Geckorium`; package, namespace and applicationId:
  `com.omersusin.geckorium`.
- Version identity: `versionName = "3.0.0"`, baseline `versionCode = 26`;
  compileSdk/targetSdk 36, minSdk 26. Standard updater builds use
  `26000000 + GitHub run number` (Stable and Nightly share it); `fdroid`
  flavor uses fixed `26000000` or `-PfdroidVersionCode`; see
  `docs/updater.md`.
- License: Geckorium is `GPL-3.0-or-later` (`LICENSE` is full GNU GPLv3 text;
  `NOTICE` has the copyright/o-later notice). Support Hub static site is MIT.
- Exact copyright string: `Ömer Süsin, 2026` (never `Ömer Süsün`).
- Old Trestle stays `com.browserrelay.app`, version `2.6.0` / versionCode 25;
  it is never uninstalled automatically.
- Repository migration: `omersusin/trestle` renamed to
  `omersusin/Geckorium`; default branch changed to `main` only after branch
  audit. All non-cancelled branches were verified contained in consolidated
  `feat/route-slip` state `87e745e`, except `feat/compact-ui` with one
  unmerged commit `1ee1239` (historical, owner asked to keep untouched). No
  branch was deleted. Branches retained: all eight historical branches.
- Order: rebrand/package foundation before Phase 6 UI; fresh design approval
  before R3/updater UI; R3/R4 contracts before Phase 6; now Option A updater
  approved, with audit fixes completed first. P1 is proposal-only.
- Phase 5 CI: run `51423493979` green on `559b866`.
- R1 rebrand foundation: commit `e5a7419`, CI `51433027639` green; follow-up
  records `a7b910f`, `87e745e`.
- Do not use legacy Trestle warm paper / ink / burnt-orange / sage palette or
  serif headings. They were removed from active resources by audit fix A1.

## 2. Build, signing, CI and device paths

- JDK 17, AGP 8.4.0, Kotlin 1.9.22, Gradle wrapper 8.6, no local Android
  SDK/Gradle/kotlinc. Build/test through GitHub Actions `.github/workflows/build.yml`.
- Stable release signing secrets (names only; never commit values):
  `RELEASE_KEYSTORE_B64`, `RELEASE_STORE_PASSWORD`; key alias `browsermover`.
  Without secrets, CI creates an ephemeral key that cannot update installs.
- Artifact name: `Geckorium-APKs-stable` (or `-ephemeral` on PRs); paths inside:
  `apk/standard/release/app-standard-release.apk`,
  `apk/standard/debug/app-standard-debug.apk`,
  `apk/fdroid/release/app-fdroid-release.apk`,
  `mapping/standardRelease/mapping.txt`.
- Gradle commands: `./gradlew testStandardDebugUnitTest testFdroidDebugUnitTest
  --no-daemon`, `./gradlew assembleStandardDebug assembleStandardRelease
  assembleFdroidRelease --no-daemon --parallel --build-cache`. CI also runs
  `sh -n` on `scripts/release_meta.sh` and `scripts/publish_release.sh` and all
  `app/src/test/shell/*_test.sh`.
- Shell checks: `sh -n` on `app/src/main/assets/scripts/*.sh` and
  `app/src/test/shell/*_test.sh` via `sh`. Support Hub check:
  `python3 scripts/verify_support_hub.py`.
- Resource check: `aapt2 compile --dir app/src/main/res -o <tmp>/res.zip`.
- Local tools on this device: `aapt2`, `java`, `keytool`, `unzip`,
  `termux-clipboard-set`, `termux-clipboard-get`, `bun` 1.4.5
  (`/data/data/com.termux/files/usr/bin/bun`), `sqlite3`
  (`/data/data/com.termux/files/usr/bin/sqlite3`). No local `node`, `yaml`
  Python module, or `adb` binary; device control is via Termux `su -c`
  (root UID 0 works). Do not commit secrets or raw personal data.
- Device is an authorized rooted Xiaomi HyperOS phone running Android 17 /
  API 37, awake and usable at last verification (earlier pocket mode blocker
  was resolved by owner). Install method used:
  `su -c "cp <apk> /data/local/tmp/geckorium-x.apk && chmod 600 ... && pm
  install -r /data/local/tmp/geckorium-x.apk; rm -f ..."`, launch with
  `su -c 'am start-activity -n com.omersusin.geckorium/.MainActivity'`.
- Device paths checked read-only when needed:
  old DB `/data/data/com.browserrelay.app/databases/trestle.db`,
  old prefs `/data/data/com.browserrelay.app/shared_prefs/browser_relay_ui.xml`
  (or `/data/user/0/...`), old work dir `/data/local/tmp/browser_relay`,
  new work dir `/data/local/tmp/geckorium`.
- Verified hashes before/after all installs/imports (full values compared
  on device; prefixes recorded in ledger): old DB `c8c1b8e25488...`, old prefs
  `3325d2a819fd...`; unchanged.
- Current installed Geckorium: `3.0.0` / `26` audit-fix build `45c11d2`
  installed over existing Geckorium; old Trestle 2.6.0 / 25 untouched.
- Private work files/artifacts are under ignored `app/build/`; safe to
  regenerate. Do not commit `.gitignore` modification or untracked user-owned
  `.gitattributes`, `.graphifyignore`, `.shots/`, `code-map/`, `graphify-out/`.
  There is no tracked `AGENTS.md`, `CLAUDE.md`, or project instruction index
  in the repository; use this file and `docs/implementation-plan.md`.

## 3. R5 Support Hub exact status and NEW authorized next-session task

- Finished static site files are at absolute local path
  `/data/data/com.termux/files/home/trestle/docs/support-hub/`, tracked in
  Geckorium at commit `ecd61e7`:
  - `index.html` (1080 bytes)
  - `config.json` (11489 bytes)
  - `assets/app.js` (20676 bytes)
  - `assets/styles.css` (13194 bytes)
  - `assets/qr.js` (56694 bytes, vendored `kazuhikoarase/qrcode-generator`
    pinned commit `83b7e8fe3fddd3b0368dbafd6ce56995bd25e3c8`, MIT)
  - `assets/LICENSE-qr.txt` (1071 bytes)
  - `LICENSE` (MIT, `Ömer Süsin, 2026`)
  - `README.md`, `.nojekyll`
- Verified locally: six addresses exactly match, no forbidden processors
  (Kreosus/PayPal/Ko-fi/IBAN), static CSP meta, no external asset references
  or external fetch, no analytics/ads, EN/TR and auto/light/dark toggles,
  context routing, local QR canvas, copy fallback, error state. Bun DOM-mock
  test script exists only locally at ignored
  `/data/data/com.termux/files/home/trestle/app/build/support-hub-test.mjs`;
  it passed. `scripts/verify_support_hub.py` passed. Redeploy check via
  `python3 scripts/verify_support_hub.py`.
- Historical archival status (superseded by section 0.1): at archival time
  `omersusin/support` returned 404 and `https://omersusin.github.io/support/`
  returned 404. Follow-up deployment on 2026-12-24 created the public repo,
  pushed the verified site, enabled Pages from `main` root and confirmed HTTP
  200 for the live site and assets.
- Historical `.github/FUNDING.yml` snapshot in archival notes was:
  `github: omersusin`, `buy_me_a_coffee: omersusin`,
  `custom: ["https://omersusin.github.io/support"]`. Follow-up verified
  Sponsors and BMC live and updated the custom URL to the live trailing-slash
  canonical URL in commit `f959d74`.
- **Original authorization recorded for the next session (executed in the
  follow-up session):**
  - Owner authorized the next session to create **public**
    `omersusin/support` using authenticated `gh`/API, separate from Geckorium.
  - Verify finished `docs/support-hub/` files (MIT, exact copyright, CSP,
    no analytics, vendored QR library, EN/TR, exact addresses/links) against
    this handoff, then push site files to that repository `main` root.
  - Enable GitHub Pages from `main` branch root; wait for build and verify
    `https://omersusin.github.io/support/` returns HTTP 200 before referencing
    it as live anywhere.
  - Evaluate whether `omersusin/support` needs its own `.github/FUNDING.yml`.
  - If the GitHub token lacks permission/scope to create repos or configure
    Pages (403/scope failure), stop immediately, report the exact permission
    gap, do not work around it, and do not modify `omersusin/Geckorium`
    settings.
  - This task was intentionally not run in the archival pass.

## 4. Verified channels, socials, copyright and crypto addresses

Character-for-character locked public data:
- GitHub account/repo: `https://github.com/omersusin`,
  `https://github.com/omersusin/Geckorium`,
  `https://github.com/omersusin/Geckorium/issues`,
  `https://github.com/omersusin/Geckorium/issues/new`.
- Support Hub (live): `https://omersusin.github.io/support/`;
  contextual link `https://omersusin.github.io/support/?from=geckorium`.
- Buy Me a Coffee: `https://buymeacoffee.com/omersusin` (`omersusin`).
- GitHub Sponsors: `https://github.com/sponsors/omersusin` (verified live
  2026-12-24; `hasSponsorsListing=true`, page HTTP 200).
- Personal socials: Telegram `https://t.me/OM3RSUSIN` (`@OM3RSUSIN`);
  Instagram `https://www.instagram.com/omersusin/` (`@omersusin`);
  X `https://x.com/Omersusin` (`@Omersusin`).
- Project communities: Telegram channel `https://t.me/Geckorium`; Telegram
  group `https://t.me/GeckoriumChat`.
- Routing note in app, Support Hub and README: bugs/logs belong in GitHub
  Issues or the project Telegram group, not personal DMs. Public developer
  socials are separated from project community links.
- No Kreosus, PayPal, Ko-fi or personal IBAN. No fake contributor names.
- Exact crypto addresses:
  - BTC: `bc1qnfn0x78v0nmsfxq2hz7zyy4v84khmsa525cjx0`
  - LTC: `ltc1q60wn39racmkuagfe6lmn0gsx3hat859lvlvzxp`
  - ETH (EVM): `0xa4A6fa25ad919dD597c8660BAD4C67bCd92a8f92`
  - XMR: `4AWxrLJRLEzfj4xMw9LLm8ZpgRmR7NfxHEsppP15gbrKaJeqXL9cqKmhExGQBTRonLizpTFW9NgneKTD7ERNBxLePzQGX5v`
  - TRX: `TTLUecNEirNsfqA2Ry2V9QBx75kvLYzUzH`
  - SOL: `2e6viUEL58J2q4MewDwhqASYWZeFDcjeDD55PWZXDh9L`
- Support Hub EVM card networks: Ethereum, Arbitrum, Optimism, Base, Polygon,
  BNB Smart Chain; per-network badges and wrong-chain warnings included.

## 5. Completed work and exact evidence

- **R2 design approval**: Mineral design system and four icon concepts
  committed `2438537` (CI `51439440993` green), approval recorded 2026-12-24
  in `docs/design/design-system.md` and `docs/implementation-plan.md`.
- **R3 icon picker**: commit `ed0dc76`, CI `51452503775` green. Implemented
  adaptive XML foreground/background/monochrome layers for all four approved
  concepts, stable aliases `.IconAliasBridge`, `.IconAliasGeckoTab`,
  `.IconAliasDualTone`, `.IconAliasMonogram` targeting `.MainActivity`,
  Settings picker row, `LauncherIconManager`/`LauncherIconPlanner` startup
  reconciliation, persistence `launcher_icon_id` and
  `launcher_icon_reconciled`, target-before-disable with `DONT_KILL_APP`,
  invalid id fallback to monogram and recovery reset. Device verified default
  monogram alias/meta and reconciliation repair; owner confirmed picker works
  on device. Launcher caches may delay icon refresh until relaunch/reboot.
- **R4 Trestle read-only import**: commits `19d6ed0`, `92e6932`, `04db2dd`
  (CI `51465691456` green), plus fixes `7166e11` (legacy backup sanitization
  and legacy history filtering), `bc62df7` (strip Firefox lock symlink before
  sealing target backups), `0fb0d46` (timestamp validation without Android
  shell 32-bit comparison). Old data read-only; importer code
  `core/TrestleImporter.kt`, `TrestleImportModels.kt`, asset script
  `trestle_import_adopt.sh`; JVM `TrestleImportPrefsTest.kt` and shell
  `trestle_import_adopt_test.sh`, `protocol_backup_test.sh` pass. Meta keys:
  `trestle_import_completed_at`, `trestle_import_last_history_id`,
  `trestle_import_legacy_prefs_done`, `trestle_import_settings_imported`,
  `trestle_import_history_imported`, `trestle_import_prefs_history_imported`,
  `trestle_import_backups_adopted`, `trestle_import_backups_skipped`,
  `trestle_import_skipped`.
  Device evidence: import earlier produced 5 history rows, 0 settings (old
  keys not in current SettingsSchema), old Trestle hashes unchanged; initial
  adoption 1 adopted / 16 skipped because legacy backups contain Firefox
  `lock` symlink and extra old scratch dirs. Shell fixtures now pass
  sanitized adoption; device re-import to confirm 15 complete legacy backups
  adopted (14 new + 1 existing) and 2 incomplete skipped is still pending.
  Old backup counts: 17 dirs = 15 complete legacy manifests without SCHEMA +
  2 incomplete.
- **R5 Support Hub**: static files commit `ecd61e7`, local checks and
  pre-publish script pass; follow-up session deployed `main` to
  `omersusin/support`, enabled Pages from root and verified HTTP 200 on
  2026-12-24 (see section 0.1).
- **R6 support/prompt/docs**: commits `7615aab` + fix `e61e896` (CI
  `51468723841` green), docs/community `e64aa77` (CI `51476107154` green),
  dialog list fix `33e6dd2` (CI `51566869445` green), diagnostics browser
  detail `0e956e6` (CI `51574727888` green), categories textarea `4b814b9`
  (CI `51576243940` green). Added Settings Support & Contribute and Developer
  rows with external-link clipboard fallback, prompt policy/store and bottom
  sheet, sanitized diagnostics preview/copy + prefilled bug form, issue
  templates, FUNDING.yml, CONTRIBUTING.md, PRIVACY.md, README overhaul.
  Support/Developer dialogs initially showed only title/message because
  setMessage + setItems conflicted; fixed by removing setMessage. Bug form
  fields now include app/Android version, access mode, catalog-resolved
  browser/package/engine (source/target), transfer result/route, selected
  categories (textarea), required reproduction/expected/actual and optional
  redacted log field; no logs embedded in URL. Device owner tested settings,
  mistake dialogs, diagnostics preview, issue form.
- **R7 no-root guide**: `docs/no-root.md` committed in `e64aa77`. Informational
  only; no fake ADB/adb backup/run-as migration.
- **Audit fixes A1-A4**: commit `45c11d2`, CI `51583389356` green; plan
  commit `c7ee88e`, CI `51584540144` green. Exact changes:
  - A1: Mineral palette/theme resources and drawables updated; no legacy
    `#C2410C`/warm-paper/serif remains; light/dark roles, Roboto Condensed
    headings, Roboto body/labels, pill buttons (999dp), 16dp cards, 28dp
    dialogs/bottom sheets, solid 32dp hero surfaces, 13sp normal-case section
    labels (no serif/mono allcaps eyebrows).
  - A2: `MainActivity` prompt state, launch/success counters, history read and
    history insert, diagnostics history query/package info and prompt bug
    report building moved to `Dispatchers.IO`; `showHistory` and diagnostics
    dialogs async. Note: settings `readSetting`/`writeSetting` calls still
    exist on main and are not part of A2; flag for P1 review.
  - A3: `DiagnosticSummary` resolves source/target browser only via
    `BrowserCatalog.catalogEntry`; free-text labels removed from
    `DiagnosticInfo`; unknown packages display `UNKNOWN / <safe engine>`; tests
    cover known/unknown/forged-engine/sensitive fixtures.
  - A4: `ForegroundLaunchPolicy`/`ForegroundLaunchState` added; launch count
    increments on cold foreground start or foreground return after at least
    30 minutes background, not quick app switches; tests cover cold start,
    quick return, exact boundary, clock rollback. `MainActivity.onStart/onStop`
    wire policy and `launchCountJob`; `scheduleSupportPrompt` joins launch job
    before reading counters.
- **R8 partial**: CI green on all above; exact stable audit-fix APK installed
  over Geckorium; old Trestle hashes unchanged. Not yet complete: retest real
  Gecko transfer with fixed build (`0fb0d46`/`45c11d2`), re-import legacy
  backups, test rollback, support prompt, links, real README screenshots,
  Support Hub deployment, final device matrix.

## 6. Approved Mineral design system tokens and implementation

Authoritative document: `docs/design/design-system.md` (approved 2026-12-24).
Approved concept board `docs/design/design-system-board.png`, icon concepts
`docs/design/icon-concepts.png`, SVG layers/previews under
`docs/design/icons/`, research `docs/design/research-plan.json`.

Color roles (all implemented in `values/colors.xml`,
`values-night/colors.xml`):

| Role | Light | Dark |
|---|---|---|
| primary / on primary | #006A62 / #FFFFFF | #7ED9CE / #003731 |
| primary container / on primary container | #9BF2E7 / #00201D | #005049 / #9BF2E7 |
| secondary / on secondary | #565E8A / #FFFFFF | #BFC4F0 / #282E58 |
| secondary container / on secondary container | #DDE1FF / #131A43 | #3F4670 / #DDE1FF |
| tertiary / on tertiary | #596800 / #FFFFFF | #C1CE66 / #2D3500 |
| tertiary container / on tertiary container | #DDEB7A / #1A1D00 | #444F00 / #DDEB7A |
| error / on error | #BA1A1A / #FFFFFF | #FFB4AB / #690005 |
| error container / on error container | #FFDAD6 / #410002 | #93000A / #FFDAD6 |
| surface / on surface | #F6FAF8 / #141C1A | #0E1513 / #DDE5E1 |
| surface variant / on surface variant | #D9E5E1 / #3D4946 | #3D4946 / #BDC9C4 |
| surface container lowest/low/container/high/highest | #FFFFFF / #EFF5F2 / #E9F0ED / #E3EAE7 / #DDE4E1 | #090F0E / #161D1B / #1A211F / #242C2A / #2F3735 |
| outline / outline variant | #6D7975 / #BDC9C4 | #87938F / #3D4946 |
| inverse surface / inverse on surface / inverse primary | #293230 / #EBF2EF / #7ED9CE | #DDE5E1 / #293230 / #006A62 |
| product success / warning / info | #006A62 / #596800 / #565E8A | #7ED9CE / #C1CE66 / #BFC4F0 |
| scrim | #000000 | #000000 |

Design rules: body `surface`; grouped cards/sheets `surface container low`;
selected/expanded `surface container`; dialogs `surface container high`; no
gradients, glass, glow, confetti, or legacy colors; text contrast 4.5:1 small,
3:1 large/graphics; status always icon + text, never color alone; 48dp minimum
touch targets; 8dp spacing base; shape scale 0/4/8/12/16/20/28/32/48dp/full;
cards 16dp, sheets/dialogs 28dp, buttons full pill 999dp, icon tiles 8dp
(legacy `bg_manifest_tile` remains 9dp if P1 review wants alignment).
Typography: system fonts only, no network fonts; brand slot
`sans-serif-condensed` (Roboto Condensed) for display 36/44sp, headline
28/36sp, headline small 24/32sp, title large 22/28sp; plain `sans-serif`
(Roboto) body large 16/24sp, body medium 14/20sp, body small 12/16sp, label
large 14/20sp, label medium 12/16sp, label small 11/16sp; section eyebrow
implemented 13sp sans-serif-medium normal case on surface variant. No serif.
Motion scheme Expressive: spatial springs damping 0.8/stiffness 380 default
(fast 0.6/800, slow 0.8/200); effects damping 1.0/stiffness 1600 default
(fast 1.0/3800, slow 1.0/800); Standard spatial 0.9/700 (fast 0.9/1400,
slow 0.9/300); Standard effects 1.0/1600 (fast 1.0/3800, slow 1.0/800).
Fallback web curves in approved doc are only for unavailable springs:
Expressive spatial fast 350ms cubic-bezier(0.42,1.67,0.21,0.90), default
500ms cubic-bezier(0.38,1.21,0.22,1.00), slow 650ms
cubic-bezier(0.39,1.29,0.35,0.98); Expressive effects fast 150ms
cubic-bezier(0.31,0.94,0.34,1.00), default 200ms
cubic-bezier(0.34,0.80,0.34,1.00), slow 300ms
cubic-bezier(0.34,0.88,0.34,1.00). Reduced-motion: no overshoot/parallax/
looping/hero springs; snap sheets/dialogs/screens; keep <=120ms opacity/color
state fade; keep determinate progress, focus and actions usable.
Icon defaults: Original Geckorium monogram (Lichen Lime #DDEB7A background,
dark forest G loop with gecko-tail crossbar) locked default; Bridge
(Canopy Teal #006A62), GeckoTab (Deep Iris #3F4670), DualTone (Dark Canopy
#0E1513) selectable. 108dp layers, 66dp safe zone (coords 21..87), monochrome
layer, no gradients/shadows.

## 7. Locked domain policies

### R4 Trestle import / backup adoption
- Read-only root import from `com.browserrelay.app` DB, prefs, locale and
  verified old `/data/local/tmp/browser_relay/backup_*` into Geckorium work
  dir `/data/local/tmp/geckorium`; never modify/delete old data; never
  auto-uninstall old Trestle.
- Old legacy manifests lack SCHEMA; adoption sanitizes safe payload prefixes
  (`target_files`, `target_shared_prefs`, `target_original_profile`,
  `target_local_state`), strips Firefox `lock` symlink and extra old scratch
  dirs, leaves old backup unchanged; incomplete/malformed/symlink dirs skipped.
- New backup manifests are schema `GECKORIUM_BACKUP_V2`; legacy
  `TRESTLE_BACKUP_V2`/`TRESTLE_JOURNAL_V1` read compatibility retained.
- Target backup verification must reject symlinks, path traversal and count/
  byte mismatches; target profile backup creation now removes ephemeral
  symlinks before sealing; creation timestamp validated as digit string
  (avoid Android shell 32-bit test bug); backup/rollback tests pass.

### R7 non-root fallback
- Informational guide only: `docs/no-root.md`. Direct migration requires root
  `su` UID 0 or Shizuku started with root UID 0. Shizuku ADB UID 2000 remains
  blocked with honest explanation. No fake ADB, `adb backup`, `run-as` direct
  migration features.

### R6 support prompt
- Files `core/SupportPromptPolicy.kt`, `SupportPromptStore.kt`,
  `res/layout/sheet_support_prompt.xml`; modal `BottomSheetDialog` theme
  `ThemeOverlay.Geckorium.BottomSheet`.
- Show only after 3 successful transfers, `app_launch_count >= 2`, current
  result is `MigrationResult.Success`, not migrating/restoring, snooze elapsed,
  not permanently dismissed; never first launch, never Partial/Failure/
  cancel/restore. 30-day snooze after dismissal/action; permanent "Don't show
  again"; version updates never reset snooze or permanent flag.
- Meta keys: `install_first_seen_at`, `app_launch_count`,
  `successful_transfer_count`, `support_prompt_last_shown_at`,
  `support_prompt_last_shown_version`, `support_prompt_snoozed_until`,
  `support_prompt_dont_show`.
- Prompt copy EN/TR approved human solo-developer tone; actions Support
  Geckorium, Star on GitHub, Share Geckorium, expandable Contribute code,
  Report a bug, Request a feature, Join Telegram (project group), Not now,
  Don't show again; personal socials excluded from prompt.
- Launch counting now cold foreground start or return after >=30 minutes
  background (`ForegroundLaunchPolicy`), quick switches not counted.
- Current known nuance for P1: prompt eligibility is only evaluated when a
  migration finishes with success, not on a bare later launch after 3 earlier
  successes; review whether product requirement wants prompt on a later
  launch without a new success.

### Diagnostics / support UI
- Settings has Support & Contribute row (items Support Hub, GitHub repo,
  Report a bug, Request a feature, Contribute code, Telegram Channel, Telegram
  Group, Diagnostic summary (sanitized)) and Developer row (GitHub, Instagram,
  X, Telegram) with clipboard fallback if no browser; routing note on row.
- Diagnostics allowlist: app version name/code, Android release/API, install
  mode enum, source/target package resolved only via `BrowserCatalog` (name +
  package + engine fixed by catalog), last non-LEGACY transfer status/route,
  selected categories allowlist. Free-text browser labels dropped; unknown
  package shows `UNKNOWN / safeEngine`; `app.sideraven.browser` currently
  unknown -> `UNKNOWN / GECKO` and is flagged for P1 review (should it be
  cataloged? never accept arbitrary labels). No raw logs, URLs, cookies,
  tokens, emails, history content or personal paths. Prefill params exact:
  `app_version`, `android_version`, `install_mode`, `source_browser`,
  `target_browser`, `transfer_result`, `transfer_categories`; URL uses
  `https://github.com/omersusin/Geckorium/issues/new?template=bug_report.yml`.
- Preview/copy summary and open prefilled GitHub Issue Form. `bug_report.yml`
  includes privacy warning + textarea fields; categories field is textarea;
  required reproduction/expected/actual fields remain user-filled; optional
  redacted log field is not auto-filled and never embed logs in URL.
- Legacy `LEGACY` history rows excluded from diagnostics.

## 8. Approved In-App Updater (Option A + guardrails)

Locked by owner 2026-12-24. Implemented as U1-U5 in commits `3cb8d22`,
`60315af`, `0baa84f`, `80a78d6`; see `docs/updater.md` for release process,
security rules and CI evidence (run `51611038483` green, releases
`stable-26000223` + `nightly` published).

- Channels: Stable = official non-prerelease GitHub Releases
  (`GET /repos/omersusin/Geckorium/releases/latest`, excludes drafts and
  prereleases). Nightly/Beta = single rolling GitHub Pre-release (`nightly`
  tag) with raw signed APK + `SHA256SUMS.txt` + GitHub release asset `digest`
  (`sha256:...`) verification. No `nightly.link`, no embedded tokens, no
  third-party download proxy. Retain browser fallback link to GitHub
  release/actions page if install/download unavailable.
- GitHub release asset digests exist since 2025-06-03; verify both digest field
  and checksum asset. CI uploads with `GITHUB_TOKEN` `contents: write`; signing
  with stable keystore only on trusted refs: push `main`, `schedule`, manual
  `workflow_dispatch`; never `pull_request` or untrusted forks. Check
  repository immutable-releases setting; immutable releases cannot replace
  rolling assets/tags, so either keep immutable releases disabled/document or
  use unique pre-release tags per build. Asset replacement race must fail safe
  on checksum/signature mismatch and retry, never install partial APK.
- Package identity: same `com.omersusin.geckorium`, same stable keystore and
  same unified monotonic `versionCode` scheme for **both** Stable and Nightly
  so users can switch cleanly and later Stable is > earlier Nightly (example
  base 26000000 + CI run number; exact base/implementation is still a design
  decision inside guardrails). Current stable baseline is `26`; do not leave
  future Stable at small integers like `27` after a Nightly. Handle Android
  downgrade block honestly in UI: returning to Stable may require waiting for
  a newer Stable build or backing up and reinstalling. Keep F-Droid /
  IzzyOnDroid reproducible builds working: `fdroid`/`foss` flavor must compile
  updater UI/network/receiver completely out and must not depend on
  `GITHUB_RUN_NUMBER`; document/verify versioning isolation.
- Runtime/security: permissions only `REQUEST_INSTALL_PACKAGES` and
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION` as needed; never embed tokens.
  `PackageInstaller.SessionParams(MODE_FULL_INSTALL)` with package name, size,
  install reason user, package source downloaded file; API 31+
  `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` but always handle
  `STATUS_PENDING_USER_ACTION` fallback; check `canRequestPackageInstalls()`
  and route to `ACTION_MANAGE_UNKNOWN_APP_SOURCES`. Callback PendingIntent must
  be mutable (`FLAG_MUTABLE`) with explicit package/component and non-exported
  receiver; validate session id and sanitize `EXTRA_INTENT` before launching
  system installer. Persist pending update `versionCode`/channel and recover
  if self-update kills process. Verify SHA-256 then package/versionCode
  strictly newer and signing certificate (including rotation history) before
  install. ABI selection from `Build.SUPPORTED_ABIS` (64-bit arm64 first,
  universal fallback); current APK is universal with no `lib/` entries.
- Cache/rate limits: unauthenticated GitHub REST is 60 requests/hour per IP;
  `ETag` + cached body + timestamp, TTL 12-24h minimum for opt-in background
  checks (default off/manual), no aggressive polling; 403/429 honest reset/
  Retry-After state; no analytics. Note GitHub 304 free-rate benefit applies
  to correctly authorized requests, so unauthenticated client must assume
  checks count toward the 60/hr limit.
- UI: channel picker, release notes sheet, download progress, checksum status,
  install/retry states, honest offline/rate-limit/up-to-date/already
  installed/pending user action/unknown-sources/downgrade/restart-required
  states; no fake/broken buttons; strictly Mineral tokens, no legacy visuals,
  reduced motion, no confetti/looping; updater is occasional frequency -> real
  feedback/state change only, determinate progress when bytes known.
- Android Developer Verification: current 2026 rollout selected regions/
  stores; global expansion planned 2027. Owner should register package
  `com.omersusin.geckorium` + signing certificate SHA-256 fingerprint in
  Android Developer Console open-source registry; handle API 36.1 developer
  verification failure extras (`EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON`)
  gracefully. ADB installs unaffected.
- Research references:
  - Android PackageInstaller and SessionParams docs:
    `https://developer.android.com/reference/android/content/pm/PackageInstaller`
    and `.../PackageInstaller.SessionParams`; permission
    `https://developer.android.com/reference/android/Manifest.permission#UPDATE_PACKAGES_WITHOUT_USER_ACTION`
    (protection normal; AOSP `core/res/AndroidManifest.xml` confirms);
    `PackageManager.canRequestPackageInstalls()`;
    `https://developer.android.com/about/versions/16/behavior-changes-16`;
    `https://developer.android.com/developer-verification`,
    `.../guides/open-source-app-registration`,
    `.../guides/faq`.
  - GitHub docs: REST rate limits
    `https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api`
    (60/hr unauth per IP), best practices
    `https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api`,
    Releases API `https://docs.github.com/en/rest/releases/releases`
    (asset `digest` field; latest excludes prereleases/drafts), digest
    changelog `https://github.blog/changelog/2025-06-03-releases-now-expose-digests-for-release-assets/`,
    immutable releases
    `https://docs.github.com/en/code-security/concepts/supply-chain-security/immutable-releases`,
    Actions artifacts API `https://docs.github.com/en/rest/actions/artifacts`
    (download requires auth, redirect expires after 1 minute), artifact
    retention/download
    `https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts`
    (default 90 days).
  - `nightly.link` repo `https://github.com/oprypin/nightly.link`: requires
    GitHub App install (Actions read-only + metadata), public use shares
    global API rate limit, server stores repo names/access logs up to 3
    months, downloads are zip artifacts with 90-day expiry and no checksum
    metadata; not chosen.
  - FOSS patterns: Seal `https://github.com/JunkFood02/Seal`
    (`UpdateUtil.kt`, `AppUpdater.kt`, `UpdateDialog.kt`, `UpdatePage.kt`,
    `app/build.gradle.kts`: release list/channel selection, ABI asset match,
    download progress, unknown-sources flow, `githubPreview` `.preview`
    suffix, `fdroid` flavor disables updater; reviewed updater path lacked
    checksum/ETag safeguards). Obtainium `https://github.com/ImranR98/Obtainium`
    (`stock_installer.dart`, `signing_cert_utils.dart`, `github.dart`,
    `http_service.dart`: both install permissions, silent install only when
    installer of record/API conditions, self-install still needs fallback,
    multi-signer/certificate-history matching, GitHub rate-limit/Retry-After
    and ETag/If-None-Match handling; its broad QUERY_ALL_PACKAGES is not
    adopted). Mihon `https://github.com/mihonapp/mihon`
    (`PackageInstallerInstaller.kt`, `AppUpdateChecker.kt`,
    `app/build.gradle.kts`: non-exported receiver, explicit package
    `FLAG_MUTABLE` PendingIntent, IntentSanitizer, session write/fsync/commit,
    pending user action, separate preview repo and `.debug` suffix, updater
    flavor gating).
- Skills/research ledger: invoked/consulted `skill-radar` (offline discovery
  found no new install; no old projects/archives opened), `m3-expressive`,
  `frontend-design`, `ui-ux-motion`, `design-motion-principles`,
  `ui-ux-pro-max` (progress/live-region/stable-layout guidance),
  `android-permissions-security`, `android-intent-security`,
  `mobile-security-skill` (supply-chain/integrity checklist),
  `testing-setup` (keep JUnit4 + shell tests, no unapproved Hilt/Robolectric),
  `verification-before-completion`. `r8-analyzer` and `android-cli` are still
  pending for the code/build stage; full mobile-security-skill adversarial
  panel has not been run in this research pass.

## 9. Audit debt, open questions and P1 scope

Known issues/decisions still open:
- Support Hub deployment completed in follow-up: `omersusin/support` is
  public, Pages is built from `main` root and the site returns HTTP 200.
  Support repo `.github/FUNDING.yml` evaluation is in the P1 report awaiting
  owner decision.
- GitHub Sponsors live/approved verified 2026-12-24; `.github/FUNDING.yml`
  updated and pushed in `f959d74` (custom URL now trailing slash). Optional
  `SPONSORS.md` evaluation recommends deferring until a real opt-in sponsor
  exists; owner decision pending.
- `app.sideraven.browser` is not in BrowserCatalog -> diagnostics currently
  `UNKNOWN / GECKO`; P1 report verified it as a Gecko fork and recommends
  adding it (plus IronFox candidate) without weakening the allowlist.
- P1 proposal-only report delivered at `docs/p1-proposal-report.md`; no
  proposals implemented. Items include remaining A1 serif/motif cleanup,
  password copy contradiction, main-thread SQLite, interrupted-journal
  recovery wiring, post-swap verification, log redaction/injection hardening,
  Gradle wrapper/CI hygiene, Phase 6 shell and Android 17/toolchain planning.
- `SPONSORS.md` optional: strict opt-in, never auto-list donors/emails/crypto
  senders, honest empty state, no guilt copy; recommended timing: wait for a
  real opt-in sponsor.
- P1 proposal-only scan must not implement anything; present prioritized
  groups: High-Impact Quick Wins; Reliability/Safety/Data-Loss Prevention;
  Meaningful New Features; UI/UX & Motion (Mineral only); Security/Privacy/
  Performance/Release Readiness. Report delivered with code/research evidence,
  value vs effort/risk and timing; wait for owner decisions.

## 10. Exact 19-item Todo state (11 done, 8 pending)

- [x] Completed R1-R3 rebrand foundation, approved Mineral design docs/icons, and device-verified icon picker
- [x] Completed R4/R6/R7 code, diagnostics, backup symlink/timestamp fixes, docs and non-root guide
- [x] Completed R5 Support Hub static files, local DOM checks and pre-publish check (deployment remains pending)
- [x] Completed In-App Updater research and locked owner approval for Option A with guardrails
- [x] Audit fix A1: Applied Mineral palette/typography/shape/theme tokens; removed legacy colors/serif (commit 45c11d2, CI green)
- [x] Audit fix A2: Moved SupportPromptStore, diagnostics/history SQLite work off main thread to Dispatchers.IO
- [x] Audit fix A3: Restricted diagnostics browser name/package/engine to BrowserCatalog entries only
- [x] Audit fix A4: Count app_launch_count on cold launches or foreground returns after 30+ minute background gap
- [x] Add verified .github/FUNDING.yml and evaluate optional opt-in SPONSORS.md and support repo funding file (verified/pushed in f959d74; evaluations in P1 report, owner decision pending)
- [ ] U1 CI publishing: Stable GitHub Releases plus Nightly/Beta rolling pre-release with raw APK, SHA256SUMS, digest, trusted-ref signing and immutable-release check
- [ ] U2 Manifest/flavors/security: REQUEST_INSTALL_PACKAGES + UPDATE_PACKAGES_WITHOUT_USER_ACTION, fdroid isolation, PackageInstaller session and pending-user-action flow
- [ ] U3 Updater core: channels, ETag/TTL cache, rate limits, versionCode policy, ABI selection, SHA-256 and signing cert rotation verification
- [ ] U4 Updater UI and motion strictly within Mineral design system with honest progress/error/channel/downgrade states
- [ ] U5 Updater tests and device acceptance for signed upgrade, channel switch, fallback and old Trestle untouched
- [x] P1 Full-app research-backed proposal scan delivered (docs/p1-proposal-report.md); no proposals implemented; awaiting owner decisions
- [ ] Owner action: register com.omersusin.geckorium and signing key fingerprint with Android Developer Console open-source registry
- [ ] Device validation: retest Gecko transfer, verify safe legacy backup re-import, rollback, prompt, enriched diagnostics and links
- [x] R5 deployment: public omersusin/support created, verified site pushed to main root, Pages enabled from main root, live site and assets HTTP 200; support FUNDING evaluation in P1 report
- [ ] R8 final acceptance: real README screenshots, final CI and device matrix with old Trestle untouched

### Next-session order and owner-only blockers

1. Support Hub deployment and FUNDING verification completed 2026-12-24
   (section 0.1); stop/report token gap was not needed (repo scope present).
2. Review P1 proposals in `docs/p1-proposal-report.md` and record owner
   decisions; do not implement anything unapproved.
3. U1-U5 updater implementation, tests, CI publishing and device validation
   (paused until P1 review decisions).
4. Remaining device/R8 acceptance and real screenshots.

Still owner-only:
- Android Developer Console verification/registration for package/signing key.
- Confirm GitHub Sponsors account is live/approved before `github:` funding
  entry is claimed active; decide on optional `SPONSORS.md`.
- Physical/owner interactive validation of R8 transfer retry, rollback and
  final acceptance/screenshots on device.
- `omersusin/support` creation and Pages enablement is authorized for the
  fresh agent session, not owner-only; archival session intentionally did not
  execute it.

## 11. Rejected approaches (do not re-propose)

- Legacy warm paper / ink / burnt-orange / sage palette, serif headings,
  ticket/perforation aesthetics, gradients/glow, decorative motion.
- `nightly.link` / third-party download proxy / embedded GitHub tokens in app.
- Separate `.nightly` applicationIdSuffix (side-by-side) rejected in favor of
  same package ID + same stable keystore + unified monotonic versionCode.
- Auto-attaching raw logs or embedding logs/data in URLs; raw history/URLs/
  cookies/tokens/emails/paths in diagnostics or logs.
- Fake ADB/`adb backup`/`run-as` direct migration; rootless direct migration
  claims.
- Auto-uninstalling old Trestle or auto-uninstalling apps with user data.
- Any P1 feature/proposal implemented without explicit owner approval.
- AI-generic cliché UI/animations, fake progress, broken buttons, confetti,
  looping shimmer, placeholder donor tables, guilt-pressure support copy.

## 12. Fresh-session verification checklist

- `git status --short` should show only preexisting user-owned `.gitignore`
  modification and untracked `.gitattributes`, `.graphifyignore`, `.shots/`,
  `code-map/`, `graphify-out/`; all project changes should be committed.
- Read `docs/handoff.md` and `docs/implementation-plan.md` before any edit.
- Verify CI latest main; recorded runs `51586989611` on `50a89b5` (green)
  and later funding/docs commits; check with
  `gh run list --repo omersusin/Geckorium --branch main --limit 3`.
- Support Hub deployment is live (section 0.1); P1 report is delivered at
  `docs/p1-proposal-report.md`. Do not action any P1 proposal or U1-U5 work
  without owner decisions and approval; old Trestle stays untouched.
- For device work, use `su -c` and install exact signed artifact; never
  uninstall or modify old Trestle; compare old DB/prefs hashes unchanged.
