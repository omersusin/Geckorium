<p align="center">
  <img src="docs/design/readme-banner.png" width="100%" alt="Geckorium banner: Move browser data locally">
</p>

# Geckorium

Geckorium moves browser data between installed Android browsers directly on the
device. It reads a source browser profile and merges or converts selected data
into another installed browser, creating a verified backup of the target before
anything is written.

It works between Gecko-based browsers (Firefox and its forks) and
Chromium-based browsers (Chrome and its forks), and can read cookies from a few
WebView apps. Direct transfer requires root (`su`) or Shizuku started as root
(UID 0), because Android keeps browser profiles private. Browser data stays on
your devices: it only leaves the phone when you send it yourself to another
device in the same network or save it as an encrypted file.

- [Screenshots](#screenshots)
- [Features](#features)
- [Requirements](#requirements)
- [Download and install](#download-and-install)
- [Supported browsers and transfer matrix](#supported-browsers-and-transfer-matrix)
- [How a transfer works](#how-a-transfer-works)
- [Privacy and permissions](#privacy-and-permissions)
- [In-app updater (standard GitHub builds)](#in-app-updater-standard-github-builds)
- [Migrating from Trestle](#migrating-from-trestle)
- [Build from source](#build-from-source)
- [Design and icons](#design-and-icons)
- [Project status](#project-status)
- [Documentation](#documentation)
- [Contributing and support](#contributing-and-support)
- [Credits and license](#credits-and-license)

## Screenshots

![Geckorium Next overview](docs/design/preview/overview.png)

| Home | Transfer | Run |
| --- | --- | --- |
| <img src="docs/design/preview/home.png" width="240" alt="Home screen"> | <img src="docs/design/preview/transfer.png" width="240" alt="Transfer screen"> | <img src="docs/design/preview/transfer2.png" width="240" alt="Transfer run screen"> |

| History | Settings |
| --- | --- |
| <img src="docs/design/preview/history.png" width="240" alt="History screen"> | <img src="docs/design/preview/settings.png" width="240" alt="Settings screen"> |

These are emulator previews from the 2026-12-25 kit, not final on-device
acceptance evidence. More detail is in
[docs/design/next-design-guide.md](docs/design/next-design-guide.md).

## Features

- **Four-tab shell.** Home, Transfer, History and Settings, with a bottom bar
  on phones and a navigation rail at `w600dp` and wider. Settings includes
  backups, Trestle import, diagnostics, support links and (standard build only)
  updates.
- **Transfer categories.** History, bookmarks, open tabs, cookies (and
  same-engine website storage), passwords, addresses and form entries,
  extensions, browser settings (same engine) and Firefox Account (same-engine
  Gecko). The [matrix](#supported-browsers-and-transfer-matrix) lists every
  pair-specific limit.
- **Preflight checks.** Before Start, Geckorium checks privileged access, both
  profiles, free space, category counts and the extension plan, and explains
  why any category is unavailable. Passwords are off by default and need a
  per-pair confirmation plus device lock when one is set.
- **Backups and recovery.** A verified target profile backup is written before
  a transfer. Private working copies and atomic, verified swaps keep target
  files whole, a journal tracks progress, failure or Stop restores the backup
  when possible, and an interrupted transfer offers recovery on next launch.
  **Settings -> Backups** restores, deletes or prunes backups and can check
  every file's SHA-256.
- **Passwords with care.** Passwords stay in memory for at most 30 minutes and
  are never logged. When a Chromium target keeps passwords in Google Password
  Manager or its local store cannot be written, Geckorium uses a user-selected
  CSV file bridge. The same flow imports Chrome, Firefox or password manager
  CSV exports and offers to delete the file afterwards.
- **Extensions without an online lookup.** Inventory, pairing and store links
  come from the bundled `extension_ids.tsv` and local browser profiles.
  Same-engine transfers copy programs, data and registration; Gecko-to-Chromium
  can bridge stored settings for known extension pairs and opens store links;
  Chromium-to-Gecko opens store links only.
- **Browser detection.** Known packages plus dynamic detection for unlisted
  web-link apps using native libraries in base, split and shared-library APKs,
  package and label hints, and profile evidence during a transfer. Apps can
  also be added by package name. WebView apps are read-only sources and are
  never targets.
- **Appearance and accessibility.** The in-code kit provides 24 morphing
  Material shapes, a mineral palette, six mineral accent colours plus Android
  12+ wallpaper colours, light/dark/system themes, a pure-black dark overlay,
  haptic levels, reduce motion, slide to start and keep screen on. English and
  Turkish are built in.
- **Diagnostics and cleanup.** Diagnostics copy only an allowlisted technical
  summary. Clearing logs and temporary files keeps backups and never touches
  legacy Trestle data.

## Requirements

- Android 8.0 or newer (minSdk 26); the app compiles and targets API 36
  (Android 16).
- Root through `su` or Shizuku started with root (UID 0) for direct migration.
  Shizuku started through ADB runs as UID 2000; Geckorium detects and explains
  this and keeps migration disabled because UID 2000 cannot read app-private
  browser profiles.
- Both browsers installed and opened at least once so their profiles exist, plus
  enough free storage for the target backup and working copies. The Transfer
  screen estimates backup size and free space and blocks a transfer when space
  is clearly insufficient.
- On Android 13 and newer, the first transfer asks for notification permission
  so progress can appear in a foreground-service notification. Declining does
  not block the transfer. The pending request is saved for up to 15 minutes if
  Android recreates the app during the dialog.
- Direct migration without root is not implemented. Geckorium does not use fake
  ADB, `adb backup` or `run-as`; see [docs/no-root.md](docs/no-root.md) for
  non-root alternatives.

## Download and install

Signed standard-flavor builds are published on
[GitHub Releases](https://github.com/omersusin/Geckorium/releases). Assets
contain `Geckorium-v<versionCode>-universal.apk` and `SHA256SUMS.txt`; GitHub
also records an asset SHA-256 digest. Nightly is a rolling pre-release, Stable
is a non-prerelease release, and both report `versionName` 3.0.0. The standard
flavor includes the
[optional in-app updater](#in-app-updater-standard-github-builds). The `fdroid`
flavor is built from source without updater functionality or install permissions.

Use a build signed with the same key to update an existing install. Android
keeps app data during an in-place update and rejects a signature mismatch; do
not resolve a mismatch by uninstalling, because that deletes app data.

### First transfer

1. Open Geckorium and allow root or Shizuku root access when the access sheet
   appears. Without it, direct transfer stays disabled.
2. On **Home** or **Transfer**, choose a different **From** (source) and **To**
   (target) browser.
3. On **Transfer**, review categories, preflight checks and limits. Choose what
   to move, pick extensions individually if needed, and explicitly allow
   passwords for this pair if wanted.
4. Start the transfer (tap or slide, depending on the setting). Keep both
   browsers closed while it runs; the app asks them to stop and shows progress
   and a technical log.
5. Review the result, open the target browser and verify the imported data. If
   needed, use **Restore the backup** on the result screen or **History** /
   **Settings -> Backups**.

## Supported browsers and transfer matrix

The catalog covers these packages. For other apps that handle `https`/`http`
links, Geckorium inspects native libraries in base, split and shared-library
APKs (`libxul.so`, `libmozglue.so`, `libchrome.so`, `libmonochrome*.so`,
`libchromium_android_linker.so`) and checks package and label hints; during a
transfer it also uses profile evidence. A WebView-only marker such as
`libwebviewchromium.so` does not turn a WebView app into a Chromium browser.
Unlisted browsers can also be added by package name from the picker.

- **Gecko (Firefox family):** Firefox, Firefox Beta, Firefox Nightly, Firefox
  Preview, Firefox Focus, Klar, Fennec F-Droid, WebLibre, Tor Browser, Tor
  Browser Alpha, Mull, Iceraven, Sideraven, Waterfox, IceCat, Clint Gecko,
  NicoFox and NicoFox Debug.
- **Chromium family:** Chrome, Chrome Beta, Chrome Dev, Chrome Canary, Bare
  Browser, Brave, Brave Beta, Brave Nightly, Kiwi Browser, Vivaldi, Vivaldi
  Snapshot, Microsoft Edge, Opera, Samsung Internet, Yandex Browser, Mi Browser,
  UC Browser, Quark, Helium, Cromite and Bromite.
- **Read-only WebView sources:** DuckDuckGo (cookies), Maglev (history,
  bookmarks, tabs, cookies) and 1DM+ (history, tabs, cookies; no bookmarks).
  Other WebView apps can be added manually as read-only cookie sources. WebView
  apps are never targets.

Source and target must be different apps. Behavior is implemented in
`core/capability/`, `core/engine/`, `core/extensions/` and `core/source/`:

| Category | Same engine | Cross-engine (Gecko to Chromium or Chromium to Gecko) | Read-only WebView source |
| --- | --- | --- | --- |
| History and bookmarks | Merge; existing target entries stay | Convert and merge | Maglev: history and bookmarks; 1DM+: history only |
| Open tabs | Add; the target's own tabs stay | Add; the target's own tabs stay | Maglev and 1DM+ |
| Cookies | Merge with target-newer protection; includes Cromite partition keys | Convert; partitioned cookies stay in their engine and are reported as skipped | Cookies from Maglev, 1DM+, DuckDuckGo and manually added WebView apps |
| Website storage (localStorage and IndexedDB) | Merge `http`/`https` website origins | Not transferred | Not available |
| Passwords | Merge; consent and device lock required; user-selected CSV bridge when the browser uses Google Password Manager or its local store cannot be written | Convert; the same CSV bridge applies for Google Password Manager and Chrome-family targets | Not available |
| Addresses and form entries | Merge | Convert and merge | Not available |
| Extensions | Copy program, data, settings and registration when the target runs extensions | Gecko to Chromium: bridge stored settings for known paired extensions and provide store links for programs; Chromium to Gecko: store links only; unavailable if the target has no extension UI | Not available |
| Browser settings | Merge supported preferences, permissions, shortcuts and search engines | Not available | Not available |
| Firefox Account | Gecko only: copy signed-in state, including sealed Nightly data via Android Keystore | Not available | Not available |

Notes:

- Website storage moves inside the Cookies step and is limited to ordinary
  `http` and `https` website origins; extension and internal origins are
  excluded. It is never converted across engines.
- Password CSV files are chosen by the user. Loaded passwords stay in memory for
  up to 30 minutes and the app offers to delete the exported file. Passwords and
  cookies are never logged.
- Extension pairs come from the bundled `extension_ids.tsv` and local browser
  profiles only; no extension name is sent to an online search or store API.
  Store links open in the browser you tap them in. Browsers without extension
  UI, such as Firefox Focus and Klar, report extensions unavailable.
- When open tabs must be launched one by one in the target, tab groups, pinned
  state and per-tab back/forward history are not preserved.
- Some pairs still need on-device validation; see [Project status](#project-status).

## How a transfer works

1. **Check.** Geckorium verifies package names, privileged access and both
   profiles. It estimates the target backup size without cache, checks free
   space (twice the estimated data plus 64 MB headroom when the device reports
   sizes), and reads source counts and extension decisions.
2. **Close and back up.** It asks the source and target browsers to stop, then
   copies the target profile to `/data/local/tmp/geckorium/backup_<timestamp>`
   with a manifest and `COMPLETE` marker. Verification checks schema, backup
   ID, package ownership, safe paths, symlinks, file and byte counts and
   optional SHA-256 hashes. Legacy `TRESTLE_BACKUP_V2` manifests are accepted.
3. **Move.** It merges or converts one category at a time into private copies
   under the app cache. Finished files are staged beside the target, checked
   for size and checksum, given the browser's owner, mode and SELinux label,
   then swapped into place by rename. Failed writes leave the target's old
   files in place.
4. **Record and recover.** A journal stores backup, target-changed and end
   markers. A category error is recorded while other categories continue; a
   fatal error, app shutdown or Stop restores the backup when possible. After
   an app kill mid-transfer, the next launch offers recovery from the verified
   backup.
5. **Review.** Results keep per-category counts and notes; History keeps a
   searchable record, technical log and restore action. Backups remain under
   `/data/local/tmp/geckorium/backup_*` until deleted or pruned. Clear logs and
   temporary files removes only Geckorium logs, scripts and temporary files,
   never backups or the legacy workspace.

## Privacy and permissions

Browser data is processed on the device and is not uploaded to a Geckorium
service. There are no accounts, analytics, ads, crash-reporting or telemetry
SDKs. Migration and extension inventory make no network requests; store and
support links open in the browser or app you choose. "Send" and "Receive" open a
direct encrypted connection to a device that you choose in the same network, see
[docs/link-protocol.md](docs/link-protocol.md).

- **All builds:** `INTERNET` and `CHANGE_WIFI_MULTICAST_STATE`, used only while
  a "Send" or "Receive" screen is open; `WAKE_LOCK`, `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` and
  `POST_PROMOTED_NOTIFICATIONS`; Shizuku's provider is declared for privileged
  shell access. Transfers run in a foreground service with a wake lock.
- **Standard GitHub build only:** `REQUEST_INSTALL_PACKAGES` and
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, used only by the updater. Its network
  destinations are GitHub's API and release download hosts over HTTPS; no
  GitHub token, analytics or download proxy is used. The `fdroid` flavor has
  none of these permissions and only a no-op updater facade.
- **Package visibility and backup:** Geckorium declares known browser packages
  and web-link (`http`/`https`) intents and does not request
  `QUERY_ALL_PACKAGES`. `allowBackup="false"` keeps app-private data out of
  Android cloud backup.
- **Storage:** app-private SQLite (`geckorium.db`), preferences and cache; root
  workspace under `/data/local/tmp/geckorium` (scripts, redacted log, journal
  and `backup_*` folders). Legacy `/data/local/tmp/browser_relay` backups are
  read-only inputs for adoption and preserved by cleanup.
- **Diagnostics and sharing:** allowlisted fields only (app version and code,
  Android release and API, access mode, last transfer status and route, catalog
  browser identities and category names). Never raw logs, URLs, cookies,
  tokens, emails or personal paths. Copy, share, log copy and issue-form prefill
  happen only from explicit taps.

See [PRIVACY.md](PRIVACY.md) for the full statement and
[docs/no-root.md](docs/no-root.md) for non-root alternatives.

## In-app updater (standard GitHub builds)

The standard flavor adds an optional updater in **Settings -> App updates**.
The `fdroid` flavor compiles it out, leaving only a no-op controller facade for
shared screen code.

- **Channels.** Stable reads the latest official non-prerelease GitHub Release;
  Nightly reads the rolling `nightly` pre-release. Both share the package and
  signing key with a monotonic `versionCode`, so a newer build supersedes an
  older one. Android refuses downgrades; the UI explains that returning from
  Nightly to an older Stable needs a newer Stable build or a backup and
  reinstall.
- **Checks.** Manual checks use GitHub API metadata with ETag caching and no
  token. Optional automatic checks are off by default; when enabled,
  `JobScheduler` runs about every 12 hours with a 12-hour cache TTL.
- **Download and verify.** HTTPS only, allowlisted GitHub hosts
  (`api.github.com`, `github.com`, `release-assets.githubusercontent.com`,
  `objects.githubusercontent.com`), at most five redirects and a 200 MB limit.
  Before install Geckorium verifies SHA-256 against both `SHA256SUMS.txt` and
  GitHub's asset digest, checks exact package name, matching asset and APK
  `versionCode` strictly newer than installed, and checks the same signer or a
  forward rotation lineage traced to the installed signer. Failed files are
  discarded.
- **Install.** Uses Android's `PackageInstaller` through the "Allow app
  installs" flow with pending session recovery, sanitized release notes, and
  explicit errors for rate limits, offline, invalid metadata, checksum or
  signature mismatches and blocked downgrades.

See [docs/updater.md](docs/updater.md) for versioning, signing, release rules
and tests. [Build from source](#build-from-source) explains CI publishing.

## Migrating from Trestle

Geckorium uses the package `com.omersusin.geckorium`. Old Trestle
(`com.browserrelay.app`) can stay installed beside it and is never uninstalled
automatically. Geckorium does not modify or delete old Trestle data.

With root or Shizuku root, open **Settings -> Import from Trestle**:

- It copies the old database snapshot (with `-wal` and `-journal` when
  present) into app-private temporary storage, checks the snapshot read-only,
  and imports missing settings, new history rows, legacy preferences and
  locale.
- It adopts verified old backups from `/data/local/tmp/browser_relay/backup_*`
  into `/data/local/tmp/geckorium` by copying and verifying them first, leaving
  the legacy directory untouched. Unsafe or incomplete backups are skipped and
  counted.
- Import is transactional and idempotent with stored markers. **Retry import**
  is available after failure, and failure leaves old Trestle data untouched.
  Verify the imported state and run a small browser transfer before deciding to
  remove the old app manually.

## Build from source

Requirements: JDK 17, Android SDK with platform 36 (compileSdk and targetSdk
36), and the included Gradle wrapper 8.6, whose distribution is SHA-256
verified in `gradle/wrapper/gradle-wrapper.properties`.

Run the same checks as CI from the repository root:

```sh
./gradlew testStandardDebugUnitTest testFdroidDebugUnitTest --no-daemon
for f in app/src/main/assets/scripts/*.sh app/src/main/assets/scripts/lib/*.sh scripts/release_meta.sh scripts/publish_release.sh; do
  [ -f "$f" ] || continue
  sh -n "$f"
done
for f in app/src/test/shell/*_test.sh; do
  sh "$f"
done
python3 scripts/verify_support_hub.py
./gradlew assembleStandardDebug assembleStandardRelease assembleFdroidRelease --no-daemon --parallel --build-cache
```

APKs land under `app/build/outputs/apk/standard/{debug,release}/` and
`app/build/outputs/apk/fdroid/release/`; the standard release R8 mapping is
`app/build/outputs/mapping/standardRelease/mapping.txt`.

For a reproducible F-Droid build:

```sh
./gradlew assembleFdroidRelease -PfdroidVersionCode=<n> --no-daemon
```

`FDROID_VERSION_CODE` is accepted too; without either, F-Droid builds use
`26000000`.

### Flavors, versioning and signing

- `standard`: package `com.omersusin.geckorium`, includes the optional updater
  and its permissions. On trusted CI refs (`push` to `main`, `schedule`,
  `workflow_dispatch` on `main`, or a `v*` tag push), `versionCode` is
  `26000000 + GITHUB_RUN_NUMBER`. Local, pull request and fork builds use
  `26000000`. Debug builds use application ID `com.omersusin.geckorium.debug`
  and a `-debug` versionName suffix.
- `fdroid`: same package, without updater functionality or install permissions. `versionCode` is `26000000` unless
  `-PfdroidVersionCode=<n>` or `FDROID_VERSION_CODE` is given; it never reads
  `UPDATER_BUILD_NUMBER` or the CI run number.
- Local release signing uses `app/keystore.jks` with
  `RELEASE_STORE_PASSWORD` (Gradle property or environment) and
  `RELEASE_KEY_ALIAS` (default `browsermover`); without them a local release
  build is unsigned. Trusted CI refs require repository secrets
  `RELEASE_KEYSTORE_B64` and `RELEASE_STORE_PASSWORD`, decode the keystore into
  `app/keystore.jks` and export alias `browsermover`. Pull requests and
  untrusted refs get a fresh ephemeral key that cannot update an existing
  install and are never published. Never commit a keystore or password.

### Releases from GitHub Actions

CI runs standard and F-Droid unit tests, shell syntax, shell tests, the Support
Hub check and builds the three APKs. Publishing runs only for the trusted
repository `omersusin/Geckorium` with stable signing:

| Trigger | Channel |
| --- | --- |
| Push to `main` or scheduled run | Nightly |
| `workflow_dispatch` with `channel=stable` | Stable |
| Push of a `v*` tag | Stable |
| `workflow_dispatch` with default or `channel=nightly` | Nightly |
| Pull request | None (ephemeral-signed test build only) |

Stable publishes a non-prerelease release tagged `stable-<versionCode>` and
marks it latest; Nightly replaces the single pre-release tagged `nightly`. Both
include `Geckorium-v<versionCode>-universal.apk` and `SHA256SUMS.txt`; the
workflow also retains `mapping.txt` as a build artifact. Normal pushes to `main`
publish Nightly only and do not delete Stable releases. See
[docs/updater.md](docs/updater.md) and [CONTRIBUTING.md](CONTRIBUTING.md).

## Design and icons

The interface follows the Mineral palette in
[docs/design/design-system.md](docs/design/design-system.md): cool mineral
surfaces, system Roboto and Roboto Condensed typography, and a four-tab shell
with a bottom bar on phones and a navigation rail at `w600dp` and wider. The
in-code kit supplies 24 morphing Material shapes, six mineral accent colours
plus Android 12+ wallpaper colours, light/dark/system themes, a pure-black dark
overlay, haptic levels, reduce motion, slide to start and keep screen on. See
[docs/design/next-design-guide.md](docs/design/next-design-guide.md).

Four adaptive launcher icon concepts are selectable in Settings; the Original
Geckorium monogram is the default. The choice is stored in SQLite, reconciled
on startup, and keeps exactly one launcher alias enabled.

![Four approved Geckorium icon concepts](docs/design/icon-concepts.png)

## Project status

CI runs unit tests, shell tests, the Support Hub check and APK builds. Open
on-device checks are tracked in [docs/gap-list.md](docs/gap-list.md) and
[docs/task-cards.md](docs/task-cards.md): permission-dialog process death, real
Cromite startup cookies, opaque browser detection, live Stop/rollback, the full
Chromium/WebView/CSV/Firefox Account/Nightly Keystore matrix, Turkish, 200%
font, tablet and TalkBack layouts, Shizuku performance, legacy backup
preservation and restore, and the signed updater flow. Emulator previews are
not device acceptance evidence.

## Documentation

- [docs/features.md](docs/features.md): implemented feature list.
- [docs/audit-report.md](docs/audit-report.md): implementation audit and CI evidence.
- [docs/gap-list.md](docs/gap-list.md): remaining device and runtime gaps.
- [docs/task-cards.md](docs/task-cards.md): device validation cards.
- [docs/design/next-design-guide.md](docs/design/next-design-guide.md): shell and design kit guide.
- [docs/design/design-system.md](docs/design/design-system.md): Mineral visual foundation.
- [docs/updater.md](docs/updater.md): updater channels, signing and releases.
- [docs/no-root.md](docs/no-root.md): non-root alternatives.
- [PRIVACY.md](PRIVACY.md): permissions, storage, network and deletion.
- [CONTRIBUTING.md](CONTRIBUTING.md): layout, checks and adapter guidelines.

## Contributing and support

Geckorium is maintained by Ömer Süsin (@omersusin). Contributions are welcome
under GPL-3.0-or-later; read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a
pull request. Use [GitHub Issues](https://github.com/omersusin/Geckorium/issues)
with the repository issue forms for bugs, feature requests and browser support
requests. Redact browser data, URLs, cookies, tokens, passwords and personal
paths. The project Telegram group is
[GeckoriumChat](https://t.me/GeckoriumChat) and the channel is
[Geckorium](https://t.me/Geckorium).

Geckorium has no ads, paid tier or locked features; support is optional.
Options are on the
[Support Hub](https://omersusin.github.io/support/?from=geckorium), including
[GitHub Sponsors](https://github.com/sponsors/omersusin) and
[Buy Me a Coffee](https://buymeacoffee.com/omersusin). After at least three
successful transfers and two app launches, the app may show a quiet support
sheet; "Not now" snoozes it for 30 days and "Don't show again" disables it
permanently. These choices persist across app updates.

## Credits and license

Geckorium is licensed under the GNU General Public License v3.0 or later
(GPL-3.0-or-later). See [LICENSE](LICENSE) and [NOTICE](NOTICE).
Copyright (C) Ömer Süsin, 2026.

Libraries and tools:

- AndroidX Core KTX 1.13.1, AppCompat 1.7.0, RecyclerView 1.3.2, CardView 1.0.0,
  Lifecycle 2.8.2 and Material Components for Android 1.13.0, including
  Material shapes (Apache-2.0).
- Kotlin 1.9.22, kotlinx-coroutines-android 1.8.1, Shizuku API and Provider
  13.1.5 (Apache-2.0).
- org.iq80 LevelDB 0.9 and Snappy 0.4 (Apache-2.0).
- Test-only JUnit 4.13.2 (EPL-1.0) and org.json 20240303 (JSON License).
- Android Gradle Plugin 8.4.0, Gradle 8.6, Java 17.

The static Support Hub under `docs/support-hub/` is MIT-licensed, copyright
Ömer Süsin, 2026. Its vendored `qrcode-generator` by Kazuhiko Arase is MIT
licensed, with license in `docs/support-hub/assets/LICENSE-qr.txt` and the
pinned source commit recorded in
[docs/support-hub/README.md](docs/support-hub/README.md).
