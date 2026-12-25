<p align="center">
  <img src="docs/design/icons/previews/icon-monogram-96.png" width="96" height="96" alt="Geckorium launcher icon: Original Geckorium monogram">
</p>

# Geckorium

Move bookmarks, history, cookies, passwords, addresses, open tabs, supported
extensions, settings and supported account state between installed Android
browsers. Geckorium is local-first: browser data moves directly on the device,
with no cloud upload, account or tracking.

## What's new in Geckorium Next

- **Four-tab shell:** Home, Transfer, History and Settings, with a bottom bar on
  phones and a navigation rail on wider screens.
- **One transfer engine for every pair:** merged history, bookmarks, tabs,
  cookies, passwords, addresses, extensions, settings and supported account
  state, with a verified target backup and rollback.
- **Safer by construction:** private working copies, atomic swaps, journal
  recovery, root-command encoding, redacted logs, SELinux relabelling,
  64-bit backup accounting and legacy backup preservation.
- **In-code design kit:** 24 morphing Material shapes, mineral tones, selectable
  accents or wallpaper colours, pure-black theme, haptic levels and
  reduced-motion support.
- **New data paths:** password CSV bridge for Google Password Manager targets,
  same-engine browser settings and extension store lists built from bundled ID
  data without online extension searches.

See [docs/features.md](docs/features.md) for the full feature list,
[docs/audit-report.md](docs/audit-report.md) for the audit evidence and
[docs/gap-list.md](docs/gap-list.md) for remaining device checks.

## In-app updater

Standard GitHub builds include an optional in-app updater in **Settings ->
Updates** (compiled out entirely of the `fdroid` flavor). Stable builds come
from official GitHub Releases; Nightly is a single rolling pre-release.
Updates download raw APKs directly from GitHub over HTTPS and verify both the
published `SHA256SUMS.txt` entry and GitHub's asset SHA-256 digest before
checking package name, strictly newer `versionCode` and signing certificate
(including rotation history). Android installs through `PackageInstaller` with
explicit permission handling; downgrades are blocked by Android and explained
in the UI. Automatic checks are opt-in, default off, and run at most every 12
hours. No GitHub token, analytics or third-party download proxy is used; the
release page remains available as a browser fallback.

Builds use a unified monotonic versionCode (`26000000 + CI run number`) for
both Stable and Nightly so switching channels stays on the same package and
signing key. The `fdroid` flavor never reads the CI run number and keeps a
reproducible explicit versionCode. See [docs/updater.md](docs/updater.md) for
the full release process, versioning and security rules.

## From Trestle to Geckorium

Geckorium 3.0.0 is the next major generation of Trestle under the new package
`com.omersusin.geckorium`, baseline versionCode 26, licensed GPL-3.0-or-later.
Updater builds use the monotonic `26000000+` scheme documented in
[docs/updater.md](docs/updater.md). The old Trestle app (`com.browserrelay.app`,
2.6.0) can stay installed alongside it and is never uninstalled automatically.

Settings includes **Import from Trestle**. With root access it inspects old
Trestle private settings, history, preferences and locale read-only, adopts
verified old backups from `/data/local/tmp/browser_relay/backup_*`, and keeps
legacy backup manifests restorable. Old Trestle files are not modified or
deleted. Verify the imported state and a browser migration first, then
uninstall old Trestle manually only if you no longer need it.

## Origin

Geckorium is built by one developer, Ömer Süsin, mostly on a phone in spare
hours and a lot of Termux sessions. There is no company behind it. The app
stays free, local and honest about Android's privileged-access limits. Support
is optional and never required to use any feature.

## Supported browsers and migration matrix

The catalog in `BrowserCatalog.kt` covers these browser families. Unlisted
web-link browsers are also checked from their native APK markers
(`libxul.so`, `libmozglue.so`, `libchrome.so`, `libmonochrome*.so`, Chromium's
Android linker and `libwebviewchromium.so`), split/shared-library APKs,
display labels and profile evidence.

- **Gecko (Firefox family):** Firefox, Firefox Beta, Firefox Nightly, Firefox
  Preview, Firefox Focus, Klar, Fennec F-Droid, WebLibre, Tor Browser, Tor
  Browser Alpha, Mull, Iceraven, Sideraven, Waterfox, IceCat, Clint Gecko, NicoFox and
  NicoFox Debug.
- **Chromium family:** Chrome, Chrome Beta, Chrome Dev, Chrome Canary, Bare
  Browser, Brave, Brave Beta, Brave Nightly, Kiwi Browser, Vivaldi, Vivaldi
  Snapshot, Microsoft Edge, Opera, Samsung Internet, Yandex Browser, Mi
  Browser, UC Browser, Quark, Helium, Cromite and Bromite.
- **Read-only WebView sources:** DuckDuckGo's Android app uses the system
  WebView and is a read-only cookie source. Maglev and 1DM+ have explicit
  adapters; other WebView packages can be selected manually as read-only
  sources with the generic probe. WebView apps are never migration targets.

What moves is defined by the engine capability matrix in
`core/capability/EngineCapabilities.kt` and implemented by the single engine
under `core/engine`:

| Category | Gecko to Gecko | Chromium to Chromium | Gecko and Chromium | Read-only WebView source |
| --- | --- | --- | --- | --- |
| History and bookmarks | Supported merge | Supported merge | Supported conversion | History: Maglev and 1DM+; bookmarks: Maglev only |
| Open tabs | Supported merge | Supported merge | Supported conversion | Maglev and 1DM+ |
| Cookies and website storage | Supported merge | Supported merge, including Cromite partition keys | Supported conversion outside same engine; partitioned cookies stay in one engine | WebView cookies with an explicit or generic adapter |
| Passwords | Supported merge | Supported merge when the target keeps local passwords | Supported conversion; Chrome-family targets may require a CSV file | Unavailable |
| Addresses and form entries | Supported merge | Supported merge | Supported conversion | Unavailable |
| Extensions | Copy program, settings and registration | Copy when the target can run extensions | Gecko to Chromium bridges known settings and opens store links; Chromium to Gecko opens store links | Unavailable |
| Browser settings | Supported merge | Supported merge | Same engine only | Unavailable |
| Firefox Account | Supported copy for compatible Gecko builds; Nightly uses its Keystore path | Unavailable | Unavailable | Unavailable |

Notes:

- Gecko same-engine extension copy preserves files and data; sideloaded
  add-ons may still need approval in the target browser. Firefox Focus and
  Klar have no extension UI.
- Cross-engine history, bookmarks, tabs, cookies, passwords, addresses and
  settings use Kotlin data readers and Android SQLite/LevelDB libraries under
  `core/portable`; no external `sqlite3` binary is required.
- Chrome-family targets that keep passwords in Google Password Manager accept
  passwords through the user-selected CSV flow instead of hidden in-place
  writes.
- Extension inventory and links use the bundled `extension_ids.tsv` file plus
  browser profiles only. Extension names are not sent to a web search or store
  API; links open in the user's browser when tapped.
- Site-data copy is limited to ordinary `http`/`https` website origins and
  excludes extension/internal origins. Passwords and cookies are never logged.

## Requirements and access modes

- Android 8.0 or newer (minSdk 26), compiled and targeted at Android 16 / API
  36.
- Root through `su` or Shizuku started with root (UID 0) for direct migration.
  Shizuku started through ADB runs as UID 2000 and is detected and explained;
  it cannot read app-private browser data.
- Both browsers installed and opened at least once so their profiles exist.
- Free device storage for target backups and temporary snapshots.
- On Android 13 and newer, Geckorium asks for notification permission in context
  when you start your first transfer so the running transfer can show its
  progress notice. If you decline, transfers still run and the notice may only
  be visible from the system task manager.

There is no fake ADB, `adb backup` or `run-as` migration path. See
[docs/no-root.md](docs/no-root.md) for honest non-root, sync, desktop-bridge
and manual extension workflows.

## Screenshots

Preview screenshots from the 2026-12-25 emulator kit are in
`docs/design/preview/` and shown in
[docs/design/next-design-guide.md](docs/design/next-design-guide.md). They
document the new four-tab shell on the emulator and are not final device
acceptance evidence.

![Geckorium Next overview](docs/design/preview/overview.png)

| Home | Transfer | Run |
| --- | --- | --- |
| <img src="docs/design/preview/home.png" width="240" alt="Home screen"> | <img src="docs/design/preview/transfer.png" width="240" alt="Transfer screen"> | <img src="docs/design/preview/transfer2.png" width="240" alt="Transfer run screen"> |

| History | Settings |
| --- | --- |
| <img src="docs/design/preview/history.png" width="240" alt="History screen"> | <img src="docs/design/preview/settings.png" width="240" alt="Settings screen"> |

## Installation and migrating from Trestle

1. Install the signed Geckorium APK. If you already have Geckorium installed,
   keep the same signing key so the update installs over it and keeps app data.
   Standard GitHub builds also offer **Settings -> Updates** for signed Nightly
   and Stable updates.
2. Old Trestle (`com.browserrelay.app`) may remain installed. Geckorium does
   not uninstall it.
3. Open Geckorium, grant root or Shizuku root access, then open **Settings**.
4. Under the Trestle section, choose **Import from Trestle**. The importer
   copies the old database snapshot into private storage, verifies it, imports
   settings/history/preferences and adopts verified legacy backups. Skip or
   retry is available; failure leaves old Trestle untouched.
5. Confirm the imported state, run a test browser migration and verify the
   target browser opens with the expected data.
6. Uninstall old Trestle manually only after you are satisfied. Geckorium
   never removes it for you.

## Limitations and safety

- Direct migration reads and writes protected browser profiles and therefore
  requires root or Shizuku root. Without privileged access the app stays in an
  explained access-required state.
- A target profile backup is created before writing. Backup manifests and
  rollback guards reject traversal, symlinks and mismatched target packages.
  Restore from the result screen or Settings if a transfer goes wrong.
- `allowBackup="false"` keeps app-private data out of Android cloud backup. The
  app declares only specific browser packages and web-link queries; it does not
  request `QUERY_ALL_PACKAGES`.
- Migration and extension linking do not use the network. Only standard
  GitHub builds use `INTERNET` for the optional in-app updater when you check
  or enable automatic checks (GitHub Releases API and allowlisted HTTPS GitHub
  release asset redirects). There are no analytics, ads, crash reporting or
  telemetry SDKs.
- The `fdroid` flavor has no updater code, no `INTERNET` permission and no
  install-package permissions. Standard GitHub builds request
  `REQUEST_INSTALL_PACKAGES` and `UPDATE_PACKAGES_WITHOUT_USER_ACTION` only for
  verified self-updates.
- Root workspace files live under `/data/local/tmp/geckorium`; old Trestle
  workspace files under `/data/local/tmp/browser_relay` are read-only inputs
  for backup adoption.
- Diagnostics copy only an allowlisted technical summary and never attach raw
  logs, browser data, URLs, cookies, tokens, emails or personal paths.

Read [PRIVACY.md](PRIVACY.md) for permissions, storage, network destinations
and deletion details, and [docs/no-root.md](docs/no-root.md) for non-root
alternatives.

## Project documentation

- [docs/features.md](docs/features.md): current feature and transfer matrix.
- [docs/audit-report.md](docs/audit-report.md): implementation audit and CI
  evidence.
- [docs/gap-list.md](docs/gap-list.md): remaining device/runtime gaps.
- [docs/task-cards.md](docs/task-cards.md): device validation task cards.
- [docs/design/next-design-guide.md](docs/design/next-design-guide.md):
  four-tab shell and design-kit guide with preview gallery.
- [docs/design/design-system.md](docs/design/design-system.md): approved
  Mineral visual foundation.
- [docs/updater.md](docs/updater.md): updater channels, signing and releases.
- [docs/no-root.md](docs/no-root.md): non-root fallback workflows.

## Build from source

Requirements: JDK 17, Android SDK with compileSdk and targetSdk 36, and the
included Gradle wrapper 8.6 with distribution SHA-256 verification in
`gradle/wrapper/gradle-wrapper.properties`. No local Android SDK is required
in Termux if you use GitHub Actions.

```sh
./gradlew testStandardDebugUnitTest testFdroidDebugUnitTest --no-daemon
for f in app/src/main/assets/scripts/*.sh app/src/main/assets/scripts/lib/*.sh scripts/release_meta.sh scripts/publish_release.sh; do
  [ -f "$f" ] || continue
  sh -n "$f"
done
for f in app/src/test/shell/*_test.sh; do
  sh "$f"
done
./gradlew assembleStandardDebug assembleStandardRelease assembleFdroidRelease --no-daemon --parallel --build-cache
```

For a reproducible F-Droid build pass an explicit version code:
`./gradlew assembleFdroidRelease -PfdroidVersionCode=<n> --no-daemon`.
Release builds use the stable signing identity from the repository secrets
`RELEASE_KEYSTORE_B64` and `RELEASE_STORE_PASSWORD` with key alias
`browsermover`. Without those secrets, CI builds are signed with an ephemeral
key and cannot update an earlier install; pull requests never receive the
stable key. Never commit a keystore or password.

The GitHub Actions workflow runs unit tests, shell syntax/tests and builds the
standard debug/release and fdroid release APKs. Trusted pushes to `main` and
scheduled runs update the rolling Nightly pre-release only; Stable releases
publish only via an explicit `workflow_dispatch` with `channel=stable` or a
pushed `v*` tag. Both carry `SHA256SUMS.txt` and GitHub asset digests (see
[docs/updater.md](docs/updater.md)). See
[CONTRIBUTING.md](CONTRIBUTING.md) for repository layout, adapter guidelines
and privacy rules.

## Design and icons

Geckorium uses the Mineral visual language documented in
`docs/design/design-system.md`: cool mineral surfaces, system Roboto and Roboto
Condensed typography and 8dp spacing. The four-tab shell and in-code design kit
are documented in
[docs/design/next-design-guide.md](docs/design/next-design-guide.md), with 24
morphing shapes, six mineral tones, selectable accent colours, pure-black dark
theme, haptic levels and reduced-motion support. Four adaptive icon concepts
are selectable from Settings; the Original Geckorium monogram is the default.
Launcher alias switching persists the choice in SQLite, reconciles on startup
and keeps one enabled alias at a time. Launcher caches can delay the visible
icon update until refresh or reboot.

![Four approved Geckorium icon concepts](docs/design/icon-concepts.png)

## Contributing and community

- Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.
- Bugs, logs and feature requests belong in
  [GitHub Issues](https://github.com/omersusin/Geckorium/issues) or the project
  [Telegram group](https://t.me/GeckoriumChat), not personal messages. Redact
  sensitive data before posting anything.
- Release notes and updates are posted in the project
  [Telegram channel](https://t.me/Geckorium).
- Feature requests use the issue forms in `.github/ISSUE_TEMPLATE/`.
- Browser support requests should include relative profile clues only and no
  personal data.
- Contributions are accepted under GPL-3.0-or-later.

## Support the developer

Geckorium has no ads, paid tier or paid features. If you want to support its
maintenance, use one of these verified channels:

- [Support Hub](https://omersusin.github.io/support/?from=geckorium): general
  and project support options, including GitHub Sponsors and Buy Me a Coffee.
- [GitHub Sponsors](https://github.com/sponsors/omersusin)
- [Buy Me a Coffee](https://buymeacoffee.com/omersusin)

Public developer accounts:

- GitHub: [@omersusin](https://github.com/omersusin)
- Instagram: [@omersusin](https://www.instagram.com/omersusin/)
- X: [@Omersusin](https://x.com/Omersusin)
- Telegram: [@OM3RSUSIN](https://t.me/OM3RSUSIN)

Support is optional. The app prompts after three successful transfers with a
30-day snooze and a permanent "Don't show again" option; version updates do not
reset that choice.

## Credits and references

### Libraries and tools

- AndroidX Core KTX 1.13.1, AppCompat 1.7.0, RecyclerView 1.3.2, CardView 1.0.0
  and Lifecycle 2.8.2 (Apache-2.0).
- Material Components for Android 1.13.0, Material Symbols/Shapes
  (Apache-2.0).
- Kotlin 1.9.22 and kotlinx-coroutines-android 1.8.1 (Apache-2.0).
- Shizuku API and Provider 13.1.5 (Apache-2.0).
- org.iq80 LevelDB 0.9 and Snappy 0.4 (Apache-2.0).
- Test-only JUnit 4.13.2 (EPL-1.0) and org.json 20240303 (JSON License).
- Android Gradle Plugin 8.4.0, Gradle 8.6, Java 17.
- Support Hub vendored `qrcode-generator` by Kazuhiko Arase (MIT, pinned at
  commit `83b7e8fe3fddd3b0368dbafd6ce56995bd25e3c8`), with its license in
  `docs/support-hub/assets/LICENSE-qr.txt`.

### Documentation and technical references

- Android adaptive icons:
  https://developer.android.com/develop/ui/views/launch/icon_design_adaptive
- Android activity-alias:
  https://developer.android.com/guide/topics/manifest/activity-alias-element
- Android 12 backup behavior changes:
  https://developer.android.com/about/versions/12/behavior-changes-12
- Android application `allowBackup`:
  https://developer.android.com/guide/topics/manifest/application-element
- Shizuku setup and repository:
  https://shizuku.rikka.app/guide/setup/ and
  https://github.com/RikkaApps/Shizuku
- GitHub issue forms syntax:
  https://docs.github.com/en/communities/using-templates-to-encourage-useful-issues-and-pull-requests/syntax-for-issue-forms
- GitHub FUNDING.yml:
  https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/displaying-a-sponsor-button-in-your-repository
- GitHub Pages:
  https://docs.github.com/en/pages/getting-started-with-github-pages/what-is-github-pages
- qrcode-generator:
  https://github.com/kazuhikoarase/qrcode-generator
- Android Quick Share flow:
  https://support.google.com/android/answer/9286773?hl=en
- Browser export and import help:
  https://support.mozilla.org/en-US/kb/export-firefox-bookmarks-to-backup-or-transfer,
  https://support.google.com/chrome/answer/96816?hl=en and
  https://support.google.com/chrome/answer/13068232
- README structure references inspected:
  https://github.com/JunkFood02/Seal/blob/main/README.md,
  https://github.com/ImranR98/Obtainium/blob/main/README.md,
  https://github.com/localsend/localsend/blob/main/README.md and
  https://github.com/AntennaPod/AntennaPod/blob/develop/README.md

## Contributors

Geckorium is currently maintained by Ömer Süsin. Contributions are welcome;
the [GitHub contributors graph](https://github.com/omersusin/Geckorium/graphs/contributors)
lists everyone who has contributed. No contributor names are listed here that
have not contributed.

## License

Geckorium is licensed under the GNU General Public License v3.0 or later
(`GPL-3.0-or-later`). See [LICENSE](LICENSE) and [NOTICE](NOTICE).

Copyright (C) Ömer Süsin, 2026.

The Support Hub static site in `docs/support-hub/` is licensed under the MIT
License with copyright Ömer Süsin, 2026. The vendored QR library keeps its own
MIT license in `docs/support-hub/assets/LICENSE-qr.txt`.
