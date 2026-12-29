# Contributing to Geckorium

Geckorium is a local-first, GPL-3.0-or-later program for Android, Windows, macOS
and Linux, maintained by
Ömer Süsin. Contributions are welcome when they keep data on the device, keep
the existing package and signing identity, and stay honest about Android's
privileged-access limits.

Coding agents start with [AGENTS.md](AGENTS.md).

## Repository layout

- `core/`: shared Kotlin code without Android: browser file formats, encryption, the
  parcel, the device link, the detailed log and the transfer matrix. Both builds
  compile it, so it must work with Kotlin 1.9.22.
- `pc/`: the version for computers, a Gradle build of its own. `engine/` finds, reads and
  writes browsers, `cli/` is the command, `desktop/` is the window.

- `app/src/main/java/com/omersusin/geckorium/`: activity shell, `AppGraph`,
  fragment screen wiring and privileged access layer.
- `app/src/main/java/com/omersusin/geckorium/ui/`: four-tab UI, Home, Transfer,
  History, Settings, Run and picker screens plus the in-code design kit.
- `app/src/main/java/com/omersusin/geckorium/core/`: engine detection, profile
  map, backup manifests, Trestle import, support prompt policy and diagnostics.
- `app/src/main/java/com/omersusin/geckorium/core/engine/`: single transfer
  coordinator steps for places, cookies, passwords, addresses, tabs,
  extensions, settings and account data.
- `app/src/main/java/com/omersusin/geckorium/core/portable/`: moves browser files
  with root. The readers and writers themselves are in `core/`.
- `app/src/main/java/com/omersusin/geckorium/core/source/`: read-only WebView
  source adapters and the generic adapter contract.
- `app/src/main/java/com/omersusin/geckorium/core/storage/`: app-private SQLite
  settings, history, meta and legacy preference migration.
- `app/src/main/assets/scripts/`: root-side file copy, backup, rollback and
  Trestle import adoption scripts.
- `core/src/test/`, `pc/*/src/test/`, `app/src/test/java/`: JVM unit tests. `app/src/test/shell/`: shell tests
  using temporary fixtures.
- `app/src/main/res/`: layouts, adaptive `w600dp`/`w840dp` resources, strings
  (EN/TR), design-system resources and adaptive launcher icon layers.
- `docs/`: design system, next design guide, audit report, gap list, feature
  list, task cards, implementation ledger, non-root guide and Support Hub
  source in `docs/support-hub/`.
- `.github/`: build workflow, issue forms and funding metadata.

## Requirements

- JDK 17.
- Android SDK with compileSdk and targetSdk 36.
- For `pc/`: JDK 21 and its own wrapper, `pc/gradlew`. No Android SDK.
- Gradle wrapper 8.6 (use `./gradlew`, not a system Gradle).
- No third-party dependency should be added unless CI proves it and the change
  is justified for an offline, local-first app.

The project has no local Android SDK in the Termux workspace. CI runs tests
and builds on GitHub Actions; keep commits small enough to verify from CI when
you cannot run Gradle locally.

## Checks

Run these from the repository root before opening a pull request:

```sh
./gradlew :core:test testStandardDebugUnitTest testFdroidDebugUnitTest --no-daemon
for f in app/src/main/assets/scripts/*.sh app/src/main/assets/scripts/lib/*.sh scripts/release_meta.sh scripts/publish_release.sh; do
  [ -f "$f" ] || continue
  sh -n "$f"
done
for f in app/src/test/shell/*_test.sh; do
  sh "$f"
done
./gradlew assembleStandardDebug assembleStandardRelease assembleFdroidRelease --no-daemon --parallel --build-cache
```

For the computer version, from `pc/`:

```sh
./gradlew :core:test :engine:test :desktop:test
sh package-linux.sh
```

The workflow `PC` runs the same on Linux, Windows and macOS and keeps the packages as
artifacts. It publishes nothing.

If `aapt2` is available locally, resource compilation also catches Android XML
mistakes quickly:

```sh
aapt2 compile --dir app/src/main/res -o /tmp/geckorium-res.zip
```

CI uses the same unit test, shell syntax/test and APK build steps. Review the
workflow artifact and test output before claiming a build is green.

## Signing and releases

- The release signer is stable: `RELEASE_KEYSTORE_B64` and
  `RELEASE_STORE_PASSWORD` are repository secrets, with alias `browsermover`.
- Never commit a keystore, password, token or decoded secret.
- Without the secrets, CI creates an ephemeral key for test builds. Those APKs
  cannot update an earlier install.
- Standard builds on trusted refs (`push` main, `schedule`,
  `workflow_dispatch` on `main`, or `v*` tag push) use the stable key and
  publish GitHub Releases with `SHA256SUMS.txt` and asset digests. `push` main
  and `schedule` publish Nightly only; Stable publishes only on explicit
  `workflow_dispatch` with `channel=stable` or a `v*` tag push. Pull requests
  and forks are never signed with the stable key and never publish. The
  `fdroid` flavor compiles out updater code, permissions and UI and never reads
  `GITHUB_RUN_NUMBER`; see [docs/updater.md](docs/updater.md) for the
  versionCode scheme, trigger matrix and immutable-release requirement.
- The package id `com.omersusin.geckorium` and version identity stay compatible
  with existing Geckorium installs unless a release plan explicitly changes
  them.
- Old Trestle (`com.browserrelay.app`) must never be uninstalled automatically.
  Imported Trestle data is read-only on the source side.

## Privacy and safety rules

- Never log or commit raw browser databases, history text, URLs, cookies,
  tokens, passwords, account emails or personal paths.
- No analytics, ads, crash-reporting SDKs or telemetry.
- Direct migration stays root (`su`) or Shizuku root (UID 0). Shizuku ADB
  (UID 2000) must remain blocked and explained honestly.
- Do not implement fake ADB, `adb backup`, `run-as` or other rootless direct
  migration shortcuts.
- Diagnostics are allowlist-only and copy-only. Do not auto-attach logs or put
  user data in an issue URL.
- Preserve `allowBackup="false"`, the declared package queries and the absence
  of `QUERY_ALL_PACKAGES`.
- Update both `values/strings.xml` and `values-tr/strings.xml` for new UI copy.
- Keep tests deterministic and do not weaken or skip a test to make a change
  pass.

## Adding or updating a browser adapter

1. Add the package and label to `BrowserCatalog.KNOWN` and declare the package
   in `AndroidManifest.xml` `<queries>`. Do not add `QUERY_ALL_PACKAGES`.
2. Extend `EngineDetector.kt` only when package and label detection need a
   verifiable signal.
3. Update `core/capability/EngineCapabilities.kt` (in the `core/` module) with the engine role and
   per-category support and reasons. The UI, router and scripts consume this
   matrix, so keep it truthful.
4. For a read-only WebView source, add a `SourceAdapterId`, implement the
   contract in `core/source/WebViewSourceAdapter.kt`, register it in
   `WebViewSourceAdapters` and add adapter tests. WebView apps remain source
   only and are never targets.
5. Update the relevant Kotlin data step under `core/engine/` and its reader or
   writer in the `core/` module when profile layout or format handling
   changes, and add tests under `core/src/test/` or shell fixtures under
   `app/src/test/shell/` where the change touches root scripts.
6. Add or update JVM/shell tests, then update `README.md` and
   `.github/ISSUE_TEMPLATE/browser_support.yml` if the public matrix changes.

## Pull requests

- Keep a pull request focused on one problem or feature.
- Describe the behavior change, tests run, and any device or CI evidence.
- Mention privacy or permissions impact explicitly when touching manifest,
  root execution, network or diagnostics code.
- Contributions are accepted under GPL-3.0-or-later, matching the repository
  license.

## Where to ask

- Bugs and logs: GitHub Issues (`https://github.com/omersusin/Geckorium/issues`)
  or the project Telegram group (`https://t.me/GeckoriumChat`).
- Updates and release notes: Telegram channel (`https://t.me/Geckorium`).
- Support and developer links: Support Hub
  (`https://omersusin.github.io/support/?from=geckorium`) and the public socials
  listed in `README.md`.
- Do not send bug reports or sensitive logs to personal social accounts.
