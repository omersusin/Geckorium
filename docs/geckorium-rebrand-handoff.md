# Geckorium rebrand and fresh UI/UX handoff

Status: locked by the owner on 2026-12-23. This file is the durable
continuation source after context compaction. Read this first in a fresh
session. Do not rely on the previous conversation for design direction or
scope decisions.

**Current fresh-session entry point (2026-12-24 archival pass):** read
`docs/handoff.md` (self-contained full state, exact paths, evidence, research,
19-item Todo and entry instructions) and `docs/implementation-plan.md`.
Creating `omersusin/support` and enabling Pages is authorized for the fresh
agent session, not yet executed; `omersusin/support` and its Pages URL still
return 404 until then.

Post-approval status (2026-12-24): the owner approved the Mineral design
system and Original Geckorium monogram default; R3 and R4 code contracts
landed with green CI (`ed0dc76`, `04db2dd`); the R5 Support Hub site is staged
under `docs/support-hub/` awaiting owner creation of `omersusin/support` and
Pages; R6 code is green on `e61e896` with community and privacy docs added;
the R7 non-root guide is `docs/no-root.md`. Final R8 device acceptance remains
pending device unlock. See `docs/implementation-plan.md` for the current
ledger.

Repository root in this workspace: `/data/data/com.termux/files/home/trestle`
Owner GitHub account: `omersusin`
Source repository currently: `omersusin/trestle` (to be renamed to
`omersusin/Geckorium`)
Current working branch at handoff: `feat/route-slip`
Current commit at handoff: `559b866`
Phase 5 CI run: `51423493979` (green on `559b866`)
Device constraint: authorized Android device has existing Trestle 2.6.0
(`com.browserrelay.app`) installed. Never uninstall it automatically.

## 1. Locked owner decisions (do not reopen)

1. **Repository strategy and branches**
   - Rename existing `omersusin/trestle` to `omersusin/Geckorium` to preserve
     redirects, secrets, issues and PR history.
   - Switch the default branch to `main` only after verifying zero commit or
     work loss.
   - Before dropping or consolidating anything, audit every non-cancelled
     branch in the repository, local and remote. Exclude only branches
     explicitly marked cancelled by the owner.
   - If any branch is unmerged, left behind or ambiguous, stop and list it for
     owner confirmation before dropping anything.
   - Base the rebrand on the verified consolidated state, including Phase 5
     from `feat/route-slip`.

2. **Order**
   - Complete the package, brand, string, protocol and CI rebrand before
     starting the Phase 6 four-tab UI.
   - Establish a new Geckorium design system before implementing the UI or
     final app icons.

3. **Licenses and copyright**
   - Geckorium: `GPL-3.0-or-later`.
   - `omersusin/support` static site: `MIT`.
   - Exact copyright string: `Ömer Süsin, 2026` (not "Süsün").
   - No `LICENSE` file exists yet. Add the chosen license before making license
     claims in README or elsewhere.

4. **Version identity**
   - New major generation: versionName `3.0.0`, versionCode `26`.

5. **Legacy backup scope**
   - Root-based Trestle-to-Geckorium import must adopt old
     `/data/local/tmp/browser_relay/backup_*` backups in addition to private
     app history, settings and preferences.
   - Keep old Trestle backup manifests restorable in Geckorium.
   - New backups/journals should use Geckorium identifiers where appropriate,
     while readers accept legacy Trestle identifiers safely.

6. **Fresh UI/UX, motion, palette, icons: critical correction**
   - Reject the legacy warm paper / ink / burnt-orange / sage palette and the
     entire legacy visual language. Do not carry old colors, typography,
     layout, icon styling, surface treatment or motion assumptions into
     Geckorium.
   - Actually load and apply the relevant design skills in the fresh session:
     - `m3-expressive`: read its references before using any Material 3 values
       (tokens, color, typography, shape, motion, layout, components). Do not
       invent M3 numbers; label non-M3 design choices separately.
     - `frontend-design`: use for Support Hub, README and brand visual quality;
       avoid generic AI-generated design defaults.
     - `skill-radar`: run its new-design research workflow before coding. Use
       generic domain terms only, never project names, old archives, legacy UI
       or private data. Actually open one Dribbble/Behance visual work, one
       shipped product flow and one technical source; record real URLs and
       observations; run `design.py plan` and `design.py check` before coding.
   - `adaptive` skill is Compose/Navigation 3-only; the approved stack remains
     XML Views + Fragments + Material 3. Do not apply Compose APIs or migrate
     stacks without explicit approval. Motion is specified through
     `m3-expressive` references and Android-compatible XML/View resources.
   - Define the new Geckorium design system first: palette, typography,
     spacing, surfaces, shape, motion language (spatial vs effects springs,
     durations, reduced-motion behavior), accessibility and component states.
   - Design all four selectable icon concepts under the new system: adaptive
     foreground/background, monochrome Android 13+ layer, 108dp canvas, 66dp
     safe zone, no gradients/glow/AI-slop. Structural starting points may
     revisit bridge geometry, gecko + tab fusion, dual-tone engine accent and
     an original Geckorium monogram, but every color and shape must be
     re-authored for the new system.
   - Present the design system and all four updated icon concepts for owner
     visual approval before locking a default icon or implementing Phase 6 UI.
   - Icon switching uses stable `<activity-alias>` components with exactly one
     enabled at a time, persisted choice, startup reconciliation, recovery
     reset behavior and documented launcher cache behavior across Pixel/AOSP,
     One UI, MIUI/HyperOS and Lawnchair.

7. **Post-transfer support prompt**
   - Show only after 3 successful transfers.
   - Require `app_launch_count >= 2` on a later launch; never show on first
     launch.
   - Never show for `Partial`, `Failure`, cancellation, or during
     migration/restore.
   - Snooze 30 days after dismissal or action.
   - Permanent "Don't show again".
   - Major/minor version updates must never reset snooze or "Don't show again".
   - Use Material 3 `ModalBottomSheet`, not a centered dialog. Keep personal
     social links out of the prompt; prompt actions are project support,
     GitHub star, contribute code, report bug/request feature, join Telegram
     and share Geckorium.

8. **Support Hub (`omersusin/support`)**
   - Owner will create `omersusin/support` and enable GitHub Pages; target
     `https://omersusin.github.io/support` (project pages from `main`).
   - Static HTML/CSS/vanilla JS, single source of truth `config.json`.
   - `?from=geckorium` or `?project=geckorium` contextual header with general
     fallback.
   - Vendored `qrcode-generator` (MIT) for client-side QR; zero external QR
     APIs and zero external requests. Static CSP, zero analytics, zero ads.
   - Auto light/dark via `prefers-color-scheme` plus optional toggle; English
     and Turkish detection plus manual switch.
   - Include GitHub Sponsors and Buy Me a Coffee; no Kreosus, PayPal, Ko-fi or
     personal IBAN.
   - Exact owner-verified public crypto addresses:
     - BTC: `bc1qnfn0x78v0nmsfxq2hz7zyy4v84khmsa525cjx0`
     - LTC: `ltc1q60wn39racmkuagfe6lmn0gsx3hat859lvlvzxp`
     - ETH/EVM: `0xa4A6fa25ad919dD597c8660BAD4C67bCd92a8f92`
     - XMR: `4AWxrLJRLEzfj4xMw9LLm8ZpgRmR7NfxHEsppP15gbrKaJeqXL9cqKmhExGQBTRonLizpTFW9NgneKTD7ERNBxLePzQGX5v`
     - TRX: `TTLUecNEirNsfqA2Ry2V9QBx75kvLYzUzH`
     - SOL: `2e6viUEL58J2q4MewDwhqASYWZeFDcjeDD55PWZXDh9L`
   - Include per-network badges and wrong-chain warnings; EVM card lists the
     supported EVM networks from the approved brief. Keep a pre-publish
     copy-paste sanity check in the workflow, but do not alter locked
     addresses.
   - No third-party tracking; GitHub Pages receives normal web request data
     under GitHub's privacy statement.

9. **Community and developer socials**
   - Public in Settings, Support Hub and README:
     - Instagram: `https://www.instagram.com/omersusin/` (`@omersusin`)
     - X/Twitter: `https://x.com/Omersusin` (`@Omersusin`)
     - Personal Telegram: `https://t.me/OM3RSUSIN` (`@OM3RSUSIN`)
   - Project channels:
     - Telegram Channel: `https://t.me/Geckorium`
     - Telegram Group: `https://t.me/GeckoriumChat`
   - Include routing note: bugs and logs go to GitHub Issues or the project
     Telegram group, not personal DMs.

10. **Diagnostics**
    - Approved: copy-only sanitized allowlist technical summary, with no raw
      logs, history, URLs, cookies, tokens, emails, personal paths or sensitive
      data.
    - Also open a prefilled GitHub Issue Form with only short non-sensitive
      query parameters.
    - Never auto-attach logs or embed logs in a URL.

11. **Non-root fallback**
    - Approved: informational no-root and desktop-bridge guide only.
    - Explicitly reject implementing fake or non-working ADB, `adb backup`, or
      `run-as` direct migration features.
    - Direct migration remains root or Shizuku started as root (UID 0).
      Shizuku ADB UID 2000 stays blocked and honestly explained.

12. **Final acceptance**
    - Install Geckorium alongside existing Trestle.
    - Never uninstall old Trestle automatically.
    - Owner performs manual Trestle uninstall only after verifying imported
      state and browser migration.
    - Final acceptance requires CI green, signed stable APK installed on the
      authorized device and exercised for Trestle import, browser migration,
      backup/rollback, icon switch, support links, prompt and sanitized
      diagnostics.

## 2. Non-negotiable global constraints

- Preserve package update path for future Geckorium builds by keeping stable
  signing material and alias (`RELEASE_KEYSTORE_B64`, `RELEASE_STORE_PASSWORD`,
  alias `browsermover`) unless owner explicitly approves rotation. New package
  starts a new app identity; old Trestle stays installed.
- Preserve user-owned files: `.gitignore` (modified), `.gitattributes`,
  `.graphifyignore`, `.shots/`, `code-map/`, `graphify-out/`.
- No secrets, URLs, cookies, tokens, personal DB values or raw personal data in
  logs, chat, commits or history rows. Only redacted private logs and safe
  history rows.
- No `QUERY_ALL_PACKAGES`; keep declared package queries and `allowBackup=false`.
- No automatic shared-storage log/report exports. User-approved redacted
  sharing only.
- Termux has no local Android SDK/kotlinc/Gradle build toolchain. Verify Kotlin,
  unit tests, shell tests and APK builds via GitHub Actions (roughly 3-6 min per
  run). Install exact uploaded stable APK alongside old Trestle on authorized
  device and exercise it, then return to Termux.
- No force-push or branch deletion without the branch audit and explicit owner
  approval for ambiguous branches.
- No design inspiration from old projects, old HTML prototypes, design history,
  previous UI screens or theme files. Technical inspection of target code is
  allowed only for wiring and contracts. Do not reuse the legacy palette.

## 3. Audit evidence summary (from 2026-12-23 pre-plan audit)

### Brand footprint

- Exhaustive grep found 271 lines in tracked/current source, resources, scripts,
  tests, workflow and docs containing `Trestle`, `TRESTLE`, `trestle`,
  `BrowserRelay` or `com.browserrelay`.
- 209 occurrences of `com.browserrelay.app`.
- 43 main Kotlin/Java files, 24 JVM tests, 6 shell tests, 11 layouts and 51
  drawables exist.
- Build identity: `app/build.gradle.kts:7` namespace and `:11` applicationId are
  `com.browserrelay.app`; `settings.gradle.kts:17` root project is
  `BrowserRelay`.
- Verify current target repo state after repo actions: at audit
  `omersusin/Geckorium` and `omersusin/support` returned 404;
  `omersusin/trestle` exists, default branch `fix/cross-engine-migration`, no
  detected license, Pages disabled. Re-verify before relying on this.

### Critical files to touch in rebrand

- Gradle/manifest/resources: `app/build.gradle.kts`, `settings.gradle.kts`,
  `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`,
  `app/src/main/res/values/strings.xml`,
  `app/src/main/res/values-tr/strings.xml`,
  `app/src/main/res/values/themes.xml` and affected layouts/styles.
- Source tree move: `app/src/main/java/com/browserrelay/app/**` to
  `app/src/main/java/com/omersusin/geckorium/**`; AIDL from
  `app/src/main/aidl/com/browserrelay/app/IShellService.aidl` to new package;
  test tree likewise.
- Runtime strings and contracts:
  - `DataMover.kt:23-27`: `/data/local/tmp/browser_relay`, scripts, log,
    journal, merge manifest.
  - `CrossEngineMigrator.kt:33-36`: work dir, scripts, log, journal.
  - `JsonPatcher.kt:14`, `.trestle-*` temporary paths and backup copies.
  - `BackupManifest.kt:19` `TRESTLE_BACKUP_V2`; `TransferJournal.kt:20`
    `TRESTLE_JOURNAL_V1`; `CrossEngineMigrator.kt` report markers and legacy
    backup script strings.
  - `common.sh`: journal/backup IDs, `TRESTLE_ALLOWED_TARGET_ROOT`, `.trestle-*`
    suffixes, work paths and protocol comments.
  - `gecko_migrate.sh` and `chromium_migrate.sh`: default migrator package, class
    bridge, comments and `.trestle-*` suffixes.
  - `GeckoMerge.kt:352,438,452`: imported folder title "Trestle import".
  - `AppDatabase.kt:37`: `trestle.db`; `LegacyPrefsMigrator.kt:15`:
    `browser_relay_ui` (keep as legacy input for Trestle import).
  - `MigrationService.kt:74,89,91`: log tag, channel ID, action; notification
    strings.
  - `MigrationViewModel.kt:229`: wake lock tag.
  - `MainActivity.kt:2470-2477`: log clipboard label "Trestle log".
  - `CrossEngineMigrator.kt` and `DataMover.kt` Log tags `BrowserRelay`.
  - `README.md` old Browser Relay name, old repo URLs, outdated claims.
  - `.github/workflows/build.yml`: old repo secret instructions, key DN
    `CN=BrowserDataMover`, artifact name `BrowserDataMover-APKs-*`.
- Current app icon: only
  `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, using
  `@color/md_primary` background and
  `app/src/main/res/drawable/ic_launcher_foreground.xml` white vector; no
  monochrome layer, no round icon, no aliases. `drawable/ic_trestle.xml` old
  mark. Existing palette in `values/colors.xml` and `values-night/colors.xml` is
  explicitly rejected for new Geckorium design.
- Existing UI stack: XML Views/Fragments + Material 3, `ViewFlipper` five
  screens in `activity_main.xml`; no four-tab shell yet. Phase 6 UI and motion
  need fresh design pass.

### Privacy and permissions audit for `PRIVACY.md`

- Manifest permissions (`AndroidManifest.xml:4-8`): `INTERNET`, `WAKE_LOCK`,
  `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`.
- Manifest `allowBackup="false"` at line 72; no FileProvider; `MainActivity`
  exported at line 81; migration service specialUse at lines 92-99; Shizuku
  provider exported with `INTERACT_ACROSS_USERS_FULL` at lines 113-119;
  provider authority uses `${applicationId}.shizuku`.
- Network in source is only `ExtensionBridge.kt`: DuckDuckGo HTML search
  (`https://html.duckduckgo.com/html/?...` line 64), Chrome Web Store detail
  (`https://chromewebstore.google.com/detail/...` lines 81,109), store search
  line 100, Google CRX update service line 152, `HttpURLConnection` lines
  437-439. No analytics, ads, crash reporting, billing or telemetry found.
- No non-root direct migration. Shizuku ADB UID 2000 cannot read app-private
  directories (`ShizukuShell.kt:19-20,82-94`, `RootHelper.kt:32-35,71,84-99`).
- Legacy Trestle app data path for import: `/data/data/com.browserrelay.app` or
  `/data/user/0/com.browserrelay.app`; old DB `databases/trestle.db`, legacy
  prefs `shared_prefs/browser_relay_ui.xml`, plus AppCompat locale pref file to
  inspect on device. Old `/data/local/tmp/browser_relay/backup_*` backups must
  also be adopted read-only/verified.
- Current dependencies (for README credits/licenses):
  - AndroidX Core KTX 1.13.1, AppCompat 1.7.0, Material 1.13.0,
    RecyclerView 1.3.2, CardView 1.0.0.
  - Lifecycle Runtime/ViewModel KTX 2.8.2, Kotlin Coroutines Android 1.8.1.
  - Shizuku API/Provider 13.1.5.
  - org.iq80 LevelDB 0.9, Snappy 0.4.
  - Test-only JUnit 4.13.2, org.json 20240303.
  - AGP 8.4.0, Kotlin 1.9.22, Gradle wrapper 8.6, Java 17, compile/target SDK
    36, minSdk 26.
- No LICENSE, PRIVACY.md, CONTRIBUTING.md, `.github/ISSUE_TEMPLATE`,
  `.github/FUNDING.yml` yet. `generate_zip.py` is an empty tracked file; owner
  decision needed before removing or implementing.

### Verified external references from research

- Android adaptive/monochrome icons:
  https://developer.android.com/develop/ui/views/launch/icon_design_adaptive
- Android activity-alias manifest rules:
  https://developer.android.com/guide/topics/manifest/activity-alias-element
- Launcher cached alias failure example:
  https://github.com/krishnanunnir/vulcan-launcher/issues/200
- Launcher icon drawer update issue:
  https://github.com/LawnchairLauncher/lawnchair/pull/7736
- Alias shortcut breakage example:
  https://github.com/SysAdminDoc/AppManagerNG/issues/129
- Android 12 adb backup restriction:
  https://developer.android.com/about/versions/12/behavior-changes-12
- Application allowBackup reference:
  https://developer.android.com/guide/topics/manifest/application-element
- Shizuku setup: https://shizuku.rikka.app/guide/setup/
- Shizuku repository and ADB limits: https://github.com/RikkaApps/Shizuku
- GitHub Issue Forms schema:
  https://docs.github.com/en/communities/using-templates-to-encourage-useful-issues-and-pull-requests/syntax-for-githubs-form-schema
- GitHub FUNDING.yml docs:
  https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/displaying-a-sponsor-button-in-your-repository
- GitHub Pages docs:
  https://docs.github.com/en/pages/getting-started-with-github-pages/what-is-github-pages
- Vendored QR library (MIT):
  https://github.com/kazuhikoarase/qrcode-generator
- README references inspected:
  - https://github.com/JunkFood02/Seal/blob/main/README.md
  - https://github.com/ImranR98/Obtainium/blob/main/README.md
  - https://github.com/localsend/localsend/blob/main/README.md
  - https://github.com/AntennaPod/AntennaPod/blob/develop/README.md
- Browser export/import references:
  - https://support.mozilla.org/en-US/kb/export-firefox-bookmarks-to-backup-or-transfer
  - https://support.mozilla.org/en-US/kb/export-login-data-firefox
  - https://support.google.com/chrome/answer/96816?hl=en
  - https://support.google.com/chrome/answer/13068232
  - https://support.google.com/chrome/thread/27304190/export-bookmarks-google-chrome-android?hl=en
- Access limits recorded at audit: target GitHub repos did not exist yet; old
  Android adb backup deprecation URL returned 404 (Android 12 page used);
  NewPipe raw README path failed; `run-as` behavior stated as standard platform
  behavior without a separate fetched page.

## 4. Fresh-session first steps

1. Update the project ledger if not already done:
   - Mark Phase 5 complete in `docs/implementation-plan.md` with CI run
     `51423493979` green on `559b866`.
   - Keep reference to this handoff file.
2. Branch/repository preflight:
   - Fetch all local and remote branches without deleting or force-pushing.
   - Audit every non-cancelled branch for unmerged commits/work. Exclude only
     branches explicitly marked cancelled by the owner.
   - If anything is ambiguous or unmerged, stop and list it for owner
     confirmation before dropping or consolidating anything.
   - Consolidate verified work including Phase 5, rename `omersusin/trestle` to
     `omersusin/Geckorium`, then switch default branch to `main` only after zero
     loss is verified.
   - Owner creates `omersusin/support` and enables GitHub Pages for it.
3. Rebrand foundation before any Phase 6 UI:
   - Move package tree, update namespace/applicationId/imports/AIDL/tests.
   - Update app label, strings EN/TR, themes references, manifest, ProGuard,
     scripts, protocol identifiers with legacy read compatibility, logging
     strings, CI/release workflow, version `3.0.0` / code `26`.
   - Add GPL-3.0-or-later Geckorium license and MIT support license.
   - Preserve old Trestle app and backups; add read-only migration support.
4. Fresh design work:
   - In a clean design pass invoke `m3-expressive`, `frontend-design` and
     `skill-radar`; do not inspect old UI/palette for inspiration.
   - Run Skill Radar discovery/research and `design.py` planning/check.
   - Create a new design system and four re-authored icon concepts; present
     both for owner visual approval before choosing default icon or building
     Phase 6 UI.
5. Then implement in dependency order:
   - Package/brand foundation + tests + CI green.
   - Fresh design system approval, then four-tab shell and motion.
   - Trestle read-only root import (private DB/settings/prefs/locale + old
     backups adoption) and legacy backup restore compatibility.
   - Icon alias picker with safety/reconciliation.
   - Support Hub repo/site and in-app Support & Contribute/developer links.
   - Post-transfer ModalBottomSheet prompt and state persistence.
   - Community files (`ISSUE_TEMPLATE`, `FUNDING.yml`, `CONTRIBUTING.md`,
     `PRIVACY.md`, `LICENSE`), sanitized diagnostics, README overhaul.
   - No-root/desktop-bridge informational guide only.
   - Final CI, APK build, install alongside Trestle, device matrix, no
     automatic Trestle uninstall.

## 5. Detailed work packages

### A. Rebrand and migration implementation constraints

- New app label `Geckorium`; package/namespace `com.omersusin.geckorium`.
- Old package `com.browserrelay.app` stays installed and untouched.
- New app DB name `geckorium.db`; keep legacy prefs name
  `browser_relay_ui` only as historical migration input.
- New canonical work dir `/data/local/tmp/geckorium`; keep old
  `/data/local/tmp/browser_relay` readable for backup adoption/legacy restore.
- New protocol IDs (`GECKORIUM_BACKUP_V2`, `GECKORIUM_JOURNAL_V1`) plus read
  compatibility for `TRESTLE_BACKUP_V2` and `TRESTLE_JOURNAL_V1` where safe.
- Use `SqliteSnapshot` / Android SQLite for old DB copies; copy DB + `-wal` +
  `-journal` but never `-shm` into private temp, verify before reading, never
  write old Trestle files.
- Root import state machine: Checking/OldAppMissing/RootRequired/Ready/Importing/
  Success/Failed/Retry/Skipped; transaction and idempotency marker; never delete
  old data. Import settings/history/prefs and old backup dirs with manifest
  verification/adoption; preserve old manifests restorable.
- Existing tests and shell fixtures need updates for package names, paths,
  protocol compatibility and legacy fixtures.
- Keep signing compatibility: stable key material/alias `browsermover` unless
  owner explicitly rotates. Update CI repo references, key DN, artifact name,
  but do not break update signing.

### B. New design system, motion and four icons

- Current UI/theme/palette is rejected visually; only use target files to
  understand technical wiring and screen contracts.
- Load `m3-expressive` references (`references/tokens.md`,
  `references/component-tokens.md`, `references/motion.md`,
  `references/shape.md`, `references/color.md`, `references/layout.md`,
  `references/platforms.md` and relevant component references) before
  specifying exact M3 numbers.
- Load `frontend-design` and `skill-radar`; execute new-design discovery with
  generic terms, actually inspect one visual source, one shipped flow and one
  technical source, record links and observations, run design.py plan/check.
- `adaptive` is Compose/Navigation 3-only and not directly applicable to the
  XML Views stack; do not add Compose without owner approval. Use Android XML
  Views/Material Views-compatible adaptive layout resources and window insets
  carefully.
- Four icon concepts must include adaptive foreground/background/monochrome
  layers at 108dp with 66dp safe zone. Structural families to revisit under the
  new system: bridge/transition geometry, minimal gecko + tab fusion, dual-tone
  engine accent, original Geckorium monogram. No old palette, no gradients,
  glow, busy cartoon logos or generic AI slop.
- Present palette, typography, spacing, surfaces, shape, motion and icon
  concepts to owner before locking default icon. Icon picker uses four stable
  activity aliases, exactly one enabled, persistent state, reconciliation on
  startup/update and reset recovery.

### C. Support Hub and in-app support

- Create/deploy `omersusin/support` as static pages from `main` at
  `https://omersusin.github.io/support`.
- Files: `index.html`, `config.json`, `assets/app.js`, `assets/styles.css`,
  `assets/qr.js` (vendored MIT qrcode-generator), `assets/LICENSE-qr.txt`,
  `LICENSE`, `README.md`, `.nojekyll`.
- `config.json` single source for projects, developer socials, payment links
  and crypto entries. Parse `?from=geckorium` / `?project=geckorium`, fallback
  to general support view.
- Crypto cards: exact addresses locked above, per-network badges, wrong-chain
  warning, tap-to-copy with confirmation, local canvas QR, no external image
  or network APIs. GitHub Sponsors and Buy Me a Coffee cards. No forbidden
  channels.
- Developer Connect row separated from project community links; routing note
  bugs/logs to GitHub Issues or Telegram group, not personal DMs.
- `Settings` must include Support & Contribute and Developer rows with external
  browser fallback; all links use verified URLs.
- Prompt: ModalBottomSheet; 3 successful transfers; `app_launch_count >= 2`;
  never first launch/failed/partial/cancel/restore/active transfer; 30-day
  snooze; permanent don't-show; major/minor updates never reset cooldown or
  don't-show; test state machine with JVM tests and device.
- Approved prompt copy direction: human solo developer story, no corporate
  speak, no guilt, no pressure. Keep personal socials out of prompt.

### D. Privacy, diagnostics, community and README

- `PRIVACY.md` outline: local-first; no analytics/ads/crash reporting; list
  permissions and exact network use only in optional extension bridge; root
  read/write of browser profiles and Trestle import; `allowBackup=false`;
  temporary/backup locations root-private; clipboard/share user-approved;
  extension bridge external services; Support Hub GitHub Pages IP logging
  statement; deletion and contact/issues.
- `LICENSE`: GPL-3.0-or-later for Geckorium; MIT for support site; copyright
  `Ömer Süsin, 2026`. Add license files before README claims.
- GitHub community: `.github/ISSUE_TEMPLATE/bug_report.yml`,
  `feature_request.yml`, `browser_support.yml`, `config.yml`; `FUNDING.yml`
  with `github: omersusin`, `buy_me_a_coffee: omersusin`, custom Support Hub;
  `CONTRIBUTING.md` with verified repo structure, real Gradle/shell commands,
  PR/privacy rules and browser adapter guide.
- Diagnostic helper: allowlist-only technical summary + preview + copy +
  prefilled issue form with short non-sensitive params; no raw logs/history/
  URLs/cookies/tokens/emails/paths; tests with sensitive fixtures.
- README overhaul after UI exists and screenshots are real:
  - required sections: hero/banner and pitch, Trestle transition, origin story,
    supported browsers and migration matrix, requirements/modes, screenshots,
    installation/Trestle migration, limitations/safety/privacy link, build from
    source, contributing/community, support/developer socials, credits/
    references/sources, contributors, license.
  - Removes emoji headings, badge walls, marketing slogans, old name, outdated
    sqlite3/root claims and old repo URLs.
  - Peer references actually inspected: Seal, Obtainium, LocalSend,
    AntennaPod; no fabricated contributors/roadmaps.

### E. Non-root and ADB verdict (locked approach)

- Android 11-16 private app data is protected by UID/DAC. Normal non-root app
  cannot read/write browser profile.
- Wireless debugging/local ADB and Shizuku ADB run as UID 2000 and do not grant
  root; Shizuku root UID 0 and `su` are the only direct backends.
- Android 12+ excludes app data from `adb backup` for targetSdk 31+; our
  manifest also sets `allowBackup=false`.
- `run-as` only applies to debuggable apps; release browsers and Geckorium
  release are not debuggable.
- Browser export/import help exists but is platform/version dependent; Chrome
  Android thread confirms no in-app bookmark export menu; desktop bridges and
  CSV/HTML workflows are honest fallbacks. Never ingest or log passwords CSV.
- Implement informational no-root/desktop-bridge guide and manual extension
  store-link checklist only. Do not implement fake ADB, adb backup or run-as
  migration features.

## 6. Plan mode verification and handoff status

- No repository files were edited during Plan mode for this rebrand plan.
- `docs/implementation-plan.md` is updated in the same handoff change that adds
  this file: Phase 5 marked complete with run `51423493979` green on `559b866`.
- External access limits: target GitHub repositories did not exist at initial
  audit; owner will rename/create and enable Pages. Re-verify repository state
  before using URLs in docs/README.
- This handoff must be read before any future session implementation. Legacy
  palette and old UI direction are rejected; fresh design skills and Skill
  Radar workflow are mandatory.

## 7. Full design, UX, copy and community details

### 7.1 Skills and local tooling verified

- Local skills directory:
  `/data/data/com.termux/files/home/.config/opencode/skills`.
- Skills loaded and relevant in the fresh design pass:
  - `m3-expressive`: Material 3 Expressive references for tokens, color,
    typography, shape, layout, motion, components, accessibility. Read the
    referenced files before stating exact values. Mark non-M3 decisions
    explicitly.
  - `frontend-design`: distinctive Support Hub and README visual direction,
    avoiding generic AI-generated design defaults.
  - `skill-radar`: new-design research workflow; generic domain search only,
    no old projects/prototypes/design history; inspect real visual source,
    shipped flow and technical source; use `design.py plan` and `check` before
    coding.
  - `android-permissions-security`, `android-intent-security`,
    `mobile-security-skill`, `verification-before-completion`,
    `testing-setup` for implementation and verification phases.
  - `r8-analyzer` optionally for ProGuard/R8 cleanup during package rename.
- `adaptive` is Compose/Navigation 3-only and not directly applicable to the
  approved XML Views + Fragments + Material 3 stack; do not migrate to Compose
  without explicit owner approval.
- Tools available locally: `python3`, Pillow `13.0.0`, `cairosvg 2.9.1`,
  `rsvg-convert 2.63.3`, `aapt2 2.20-android-16.0.0_r4`, `java`.
  No local `kotlinc`, Gradle Android SDK, ImageMagick, Inkscape, Python
  `qrcode` or `segno`. Use SVG/vector authoring plus `rsvg-convert`/Pillow
  renders; build and tests via GitHub Actions.
- Existing local user-owned files to preserve: `.gitignore` (modified),
  `.gitattributes`, `.graphifyignore`, `.shots/`, `code-map/`, `graphify-out/`.

### 7.2 Design-system and icon implementation details

- Design-system work must happen in a clean visual pass without opening old
  screens/themes for inspiration. Technical files may be inspected only to
  preserve manifest, navigation, storage and test contracts.
- Define before UI code: color roles and contrast pairs, typography scale and
  weights, spacing rhythm, radius/shape hierarchy, surface/elevation model,
  component states, icon style and motion language (spatial versus effects
  springs, duration/speed, reduced-motion behavior, hero-moment budget).
- Four icon concepts to re-author under the new system:
  1. Bridge / transition geometry: balanced abstract transfer between two
     sides.
  2. Minimal gecko + tab fusion: restrained geometric gecko tail with browser
     tab edge.
  3. Dual-tone engine accent: subtle nod to Gecko and Chromium worlds, no loud
     gradients or busy cartoon logo.
  4. Original Geckorium concept: strongest creative direction from the fresh
     design research, recommended as initial default candidate only after
     owner visual approval.
- Icon technical requirements: adaptive foreground/background and monochrome
  vector layers, 108dp x 108dp, 66dp safe zone, no masks/shadows/gradients on
  layers, readable at 48dp, light/dark/themed icon QA, no reused legacy
  palette.
- Alias switcher technical plan: MainActivity should not expose a separate
  launcher filter when using aliases; stable alias names
  `.IconAliasBridge`, `.IconAliasGeckoTab`, `.IconAliasDualTone`,
  `.IconAliasMonogram` targeting `.MainActivity`; exactly one enabled;
  persist `launcher_icon_id` and reconciliation state in SQLite meta; enable
  target before disabling old; startup reconciliation; recovery "reset default
  icon"; do not kill the process during active transfers; document launcher
  cache delay/reselect behavior on Pixel/AOSP, One UI, MIUI/HyperOS,
  Lawnchair; test app update/reboot and shortcut behavior.

### 7.3 Post-transfer prompt exact state and copy

- Persist in SQLite `meta` table (`AppDatabase` already has `meta`):
  - `install_first_seen_at`
  - `app_launch_count`
  - `successful_transfer_count`
  - `support_prompt_last_shown_at`
  - `support_prompt_last_shown_version`
  - `support_prompt_snoozed_until`
  - `support_prompt_dont_show`
- Eligibility: `app_launch_count >= 2`; `successful_transfer_count >= 3`;
  current result is `MigrationResult.Success`; not migrating/restoring; not
  first launch; cooldown elapsed; `dont_show` false. Partial, failed, cancelled
  and restore outcomes never increment success count or show prompt.
- On dismiss/Not now/action tap: record last shown timestamp, snooze 30 days;
  "Don't show again" sets permanent flag. Major/minor version changes never
  reset snooze or permanent flag. A new version only may be eligible again
  after normal cooldown if not permanently dismissed.
- UI verdict: Material 3 `ModalBottomSheet`, compact calm hierarchy, result
  visible behind sheet, no confetti/pressure/countdown, no personal social
  links. Primary actions: Support Geckorium, Star on GitHub, Share; secondary
  expandable: Contribute code, Report bug, Request feature, Join Telegram.
- Approved English draft directions:
  - "Geckorium is built by one developer, mostly on a phone in spare hours.
    Three transfers are done. If it made moving your browser data a little
    easier, you can help keep it going: support development, star the repo, or
    share it with someone switching browsers."
  - "There is no company behind Geckorium, just a solo developer and a lot of
    Termux sessions. If today's transfer was useful, here are a few
    low-pressure ways to help: support the project, contribute code, or share
    it with another Android user."
  - "This is a free, local-first project maintained by one person. If
    Geckorium was useful today, you can support development or pass it on to
    someone else."
- Approved Turkish draft directions:
  - "Geckorium'u tek başıma, çoğunlukla telefonumda ve boş zamanlarımda
    geliştiriyorum. Üç aktarım tamamlandı. Tarayıcı verini taşımayı
    kolaylaştırdıysa gelişmesine destek olabilir, depoya yıldız verebilir ya da
    başka bir Android kullanıcısıyla paylaşabilirsin."
  - "Geckorium'un arkasında bir şirket yok; sadece bir geliştirici ve epeyce
    Termux oturumu var. Bugünkü aktarım işine yaradıysa projeyi desteklemek,
    kod katkısı yapmak veya bir arkadaşına önermek için birkaç yol var."
  - "Ücretsiz ve cihazda kalan bir proje; tek kişi tarafından sürdürülüyor.
    Geckorium bugün işine yaradıysa geliştirmeye destek olabilir veya bir
    başkasına iletebilirsin."
- Prompt button strings EN/TR: Support Geckorium / Geckorium'u Destekle, Star on
  GitHub / GitHub'da Yıldızla, Contribute code / Kod Katkısı, Report a bug /
  Hata Bildir, Request a feature / Özellik İste, Join Telegram / Telegram'a
  Katıl, Share Geckorium / Geckorium'u Paylaş, Not now / Şimdi Değil, Don't
  show again / Bir Daha Gösterme.

### 7.4 Support Hub detailed behavior and config

- Project context query: accept `?from=geckorium` or `?project=geckorium`;
  show "Supporting Geckorium" header and project community links; unknown or
  absent param falls back to general "Support my open-source work" view. Never
  treat `from` as redirect target.
- `config.json` contains site metadata, language strings, developer profile
  and socials, projects map, payment links and six crypto objects with id,
  symbol, network, address type, exact address, warning copy EN/TR and
  supported EVM networks list.
- Static site files: `index.html`, `config.json`, `assets/app.js`,
  `assets/styles.css`, `assets/qr.js` (vendored MIT `qrcode-generator` with
  license notice), `LICENSE` (MIT), `README.md`, `.nojekyll`.
- Security: static CSP meta with self-only script/style/config and no remote
  connections; no analytics/ads/forms/third-party fonts; relative paths.
- Interaction: copy uses Clipboard API with fallback and `aria-live`
  confirmation; QR generated locally from exact address only; all external
  links `target=_blank rel=noopener noreferrer`; error state if config fails;
  language/theme toggles local only.
- Pre-publish check: owner already verified all six addresses; retain a final
  copy-paste smoke check and never modify addresses without owner approval.
- SupportHub links must handle no browser on Android by copying URL/showing
  message; no forced external dependency in app.

### 7.5 Issue Forms, community docs, privacy and README specifics

- `.github/ISSUE_TEMPLATE/bug_report.yml` fields: app_version, Android
  version/ROM, install_mode (Root su, Shizuku root UID 0, Shizuku ADB UID 2000,
  No privileged access), source browser/engine, target browser/engine,
  reproduction_steps, expected, actual, optional redacted_log, privacy
  acknowledgement checkbox. Markdown intro warns to remove tokens/cookies/
  URLs/personal data.
- `feature_request.yml`: problem, proposed solution, alternatives, context.
- `browser_support.yml`: browser name, package name, engine variant,
  profile/data clues (relative paths only), available categories, notes,
  privacy checkbox.
- `config.yml`: blank issues disabled; contact links for Telegram Channel,
  Telegram Group and Support Hub (add Discussions only after verifying enabled).
- `FUNDING.yml`: exact approved `github: omersusin`, `buy_me_a_coffee:
  omersusin`, `custom: ['https://omersusin.github.io/support']`; no forbidden
  channels.
- `CONTRIBUTING.md`: actual repo layout, JDK 17, Gradle wrapper 8.6, exact
  commands (`./gradlew testDebugUnitTest --no-daemon`, shell `sh -n` loop,
  shell test loop, `assembleDebug assembleRelease --no-daemon --parallel
  --build-cache`), PR no-secrets/privacy rules, adding browser adapter steps
  across BrowserCatalog, manifest queries, EngineDetector, capability matrix,
  WebViewSourceAdapter/resolve, tests and docs.
- `PRIVACY.md`: local-only, no analytics/ads/crash/telemetry; manifest
  permissions and exact optional extension bridge network destinations;
  root/Shizuku-root profile access and Trestle import; allowBackup=false;
  root-private logs/backups and redacted sharing; Support Hub GitHub Pages IP
  logging per GitHub privacy statement; payment/Support links are third-party
  external pages; deletion and contact routes.
- Diagnostic helper: allowlist-only technical summary preview; copy action;
  open GitHub bug report form with only short non-sensitive prefilled params;
  never auto-attach or URL-embed logs; test against fixtures with URLs, query
  tokens, emails, cookies, account names and paths.
- README required sections and content: clean banner/icon/pitch + Trestle
  transition; human solo origin story; code-verified browser matrix from
  `BrowserCatalog.kt`, `ExtensionMigrator` and capability model; requirements/
  root-Shizuku limitation; screenshot plan (Home/Transfer, Review categories +
  extension selection, Progress, Result success/partial, History, Settings/
  icon picker/Support, Support Hub mobile/desktop); installation/migration
  from Trestle; limitations/privacy; build from source with signing secret
  notes; contributing/community; Support the Developer and Connect with public
  socials; Credits/References with real libraries/sources/license versions;
  Contributors link/instructions without fabricated names; License link.
- README removes old emoji headings, badge walls, slogans, outdated sqlite3 and
  root-only claims, old repo links and old name. Peer patterns borrowed from
  inspected Seal, Obtainium, LocalSend and AntennaPod READMEs only for clean
  structure; no invented claims or contributors.

### 7.6 Counter-proposals accepted into the plan

- Do rebrand package foundation before Phase 6 UI to avoid twice-rebuilding UI.
- Make alias switching resilient with persistence, startup reconciliation,
  stable names and reset recovery rather than fire-and-forget.
- Keep prompt actions hierarchical (primary support/star/share, secondary
  expanded community/code/bug actions), no personal socials in prompt.
- Use allowlist diagnostics with preview rather than regex-only redaction.
- Version new protocol identifiers while reading legacy Trestle schemas.
- Keep non-root fallback informational only; never fake ADB/adb backup/run-as.

## 8. Phased implementation roadmap and acceptance

Each phase requires read-only local checks where available, CI green and no
secrets in logs/commits. Do not start Phase 6+ until the new design system and
icon concepts are approved.

- **R0 Preflight:** verify branch audit/consolidation rules; create support
  repo and enable Pages (owner); rename repository (owner/approved); update
  ledger; verify old Trestle backup/protocol sources. Do not delete branches
  unless audit proves no loss or owner confirms ambiguous branches.
- **R1 Rebrand foundation:** package move to `com.omersusin.geckorium`,
  applicationId/namespace, app label strings EN/TR, theme/layout references,
  manifest, ProGuard, AIDL, scripts/protocol compatibility, log/notification
  strings, CI/workflow/signing metadata, DB name `geckorium.db`, work dir
  `/data/local/tmp/geckorium`, version `3.0.0`/`26`, licenses/copyright.
  Acceptance: no unintended old-brand references outside explicit legacy
  compatibility; CI unit/shell/build green; new APK installs alongside old
  Trestle; old Trestle intact.
- **R2 Fresh design system + icons:** invoke skills and Skill Radar research;
  define new palette/type/space/surface/shape/motion/accessibility; re-author
  four adaptive icons with monochrome; present design system + all four
  concepts for owner visual approval. Do not lock default icon before
  approval. Acceptance: owner approval, safe-zone/render checks, no old
  palette.
- **R3 Icon picker:** stable activity aliases, persisted selection, startup
  reconciliation, recovery reset, launcher/OEM/update/reboot tests.
- **R4 Legacy Trestle read-only import:** private DB/settings/history/prefs and
  old `/data/local/tmp/browser_relay/backup_*` adoption; snapshot/verify old
  DB; transaction/idempotency; no root/old missing/failure/retry states; old
  data checksums unchanged; legacy manifests restorable.
- **R5 Support Hub:** standalone `omersusin/support` static site/config/QR/i18n/
  theme/CSP/address verification; owner creates repo/Pages; `?from=geckorium`
  and direct fallback work; no external requests.
- **R6 In-app support/prompt/community/privacy:** Settings Support & Contribute
  + Developer rows; ModalBottomSheet prompt state machine and copy; issue
  forms/FUNDING/CONTRIBUTING/PRIVACY/LICENSE; sanitized diagnostics helper;
  README with real screenshots after UI. Acceptance: tests, link checks,
  privacy audit, no sensitive data in diagnostics.
- **R7 Non-root informational guide:** no-root/desktop-bridge/export-import
  guide and honest limitations; no fake direct migration; no-root blocked UI.
- **R8 Final acceptance:** CI green; install exact signed stable APK alongside
  old Trestle; device exercise migration/backup/rollback/import/icons/prompt/
  links/privacy; record redacted evidence; old Trestle never auto-uninstalled.

## 9. Original plan documents retained

Existing implementation plan phases and historical ledger remain in
`docs/implementation-plan.md`. Phase 5 was marked complete with run
`51423493979` green on `559b866`. Phases 6-8 remain pending and are to be
re-ordered behind rebrand foundation + fresh design system approval as stated
above. This handoff is the authoritative expansion of prior plan choices and
the 2026-12-23 owner corrections.
