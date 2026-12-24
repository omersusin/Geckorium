# In-app updater and release process

Status: implemented as U1-U5 (2026-12-24). The standard (GitHub) flavor

includes the updater; the `fdroid` flavor compiles it out completely.

## Release channels and CI publishing (U1)

- **Stable:** official non-prerelease GitHub Releases. The app queries
  `GET https://api.github.com/repos/omersusin/Geckorium/releases/latest`.
  Stable publishes only via an explicit `workflow_dispatch` with
  `channel=stable` or a pushed `v*` git tag. Each publish creates a unique
  non-prerelease tag `stable-<versionCode>` and marks it latest.
- **Nightly:** one rolling pre-release tag `nightly`, queried with
  `GET https://api.github.com/repos/omersusin/Geckorium/releases/tags/nightly`.
  Every `push` to `main`, scheduled run, or explicit
  `workflow_dispatch` with `channel=nightly` deletes and recreates that
  pre-release. Plain pushes to `main` (including docs/CI commits) never cut a
  Stable release.
- Both release types contain the raw signed APK
  `Geckorium-v<versionCode>-universal.apk` and `SHA256SUMS.txt`
  (`<sha256>  <asset-name>`). GitHub also exposes the asset `digest` field
  (`sha256:...`) which the app verifies. No `nightly.link`, third-party
  download proxy or embedded GitHub token is used.
- **Trusted refs only:** signing with `RELEASE_KEYSTORE_B64` /
  `RELEASE_STORE_PASSWORD` and publishing run only for
  `omersusin/Geckorium` on `push` to `main`, `schedule`, `workflow_dispatch`
  on `main`, or a `v*` tag push (Stable only). Pull requests and forks always
  get an ephemeral signing key and never publish. A trusted build fails if the
  stable signing secrets are missing.
- **Trigger/channel matrix:** `push` to `main` -> Nightly; `schedule` ->
  Nightly; `workflow_dispatch` -> `channel=nightly` or `channel=stable`
  (default `nightly`); `push` tag `v*` -> Stable. `scripts/publish_release.sh`
  rejects any other event/ref/channel combination.
- **Immutable releases:** verified 2026-12-24 through
  `GET /repos/omersusin/Geckorium/immutable-releases` with an owner token that
  `enabled` is `false`. Rolling Nightly replacement requires immutable releases
  to stay disabled. `scripts/publish_release.sh` queries the setting before
  publishing and fails closed if it is `true`; the workflow `GITHUB_TOKEN`
  usually cannot read repository administration settings (403/404), so that
  specific inaccessible response is logged and the owner-verified disabled
  state is used, while an immutable-enabled repo makes the rolling release
  replacement fail safely.
- Actions use the SP3 verified tags: `actions/checkout@v7.0.1`,
  `actions/setup-java@v6.3.0`, `gradle/actions/setup-gradle@v6.5.0`,
  `actions/upload-artifact@v7.0.2` and `actions/download-artifact@v8.0.2`.
  The publish job has job-scoped `contents: write`; the rest stay read-only.
- Release artifacts upload the release `mapping.txt`
  (`app/build/outputs/mapping/standardRelease/mapping.txt`) for every build.

### VersionCode scheme

- Unified standard base: `26_000_000` (greater than the legacy baseline 26).
- On trusted refs the workflow exports `UPDATER_BUILD_NUMBER=$GITHUB_RUN_NUMBER`;
  the `standard` flavor sets `versionCode = 26000000 + run number`. Stable and
  Nightly builds from the same run share that monotonic versionCode. Pull
  requests, local builds and forks use `26000000`.
- The `fdroid` flavor never reads `UPDATER_BUILD_NUMBER` or
  `GITHUB_RUN_NUMBER`. It uses `26000000` or an explicit reproducible
  `-PfdroidVersionCode=<n>` / `FDROID_VERSION_CODE=<n>`. F-Droid recipes can
  pass a monotonic value when packaging a release; identical inputs produce
  the same versionCode.
- All channels share package `com.omersusin.geckorium` and the stable signing
  key; there is no `.nightly` suffix.

### Pre-3.0.0 cleanup note (not deleted yet)

Before publicly announcing `3.0.0`, review and remove the two accidental
Stable releases cut while push-main still published both channels:
`stable-26000223` and `stable-26000224` (including their tags via
`gh release delete ... --cleanup-tag`), because they were nightly/doc builds
rather than the intended 3.0.0 Stable announcement. Also decide whether the
older Trestle `2.x` release history should remain for legacy users. Do not
delete any of these until the owner approves the cleanup.

## Flavor and security isolation (U2)

- Standard-only manifest (`app/src/standard/AndroidManifest.xml`) adds only
  `REQUEST_INSTALL_PACKAGES` and
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, the non-exported
  `.updater.InstallResultReceiver`, and the non-exported
  `.updater.UpdaterJobService` (`BIND_JOB_SERVICE`).
- `fdroid` (`app/src/fdroid/`) contains an empty manifest, no updater
  resources/layouts/strings, and only a no-op `UpdaterController` facade. It
  has no updater network code, installer, receiver, service or permissions.
- Installer sessions use `PackageInstaller.SessionParams(MODE_FULL_INSTALL)`
  with package name, size, `INSTALL_REASON_USER`, API 33+
  `PACKAGE_SOURCE_DOWNLOADED_FILE`, and API 31+
  `setRequireUserAction(USER_ACTION_NOT_REQUIRED)`, while always handling the
  `STATUS_PENDING_USER_ACTION` fallback.
- The callback is an explicit package/component `PendingIntent` with
  `FLAG_MUTABLE` on API 31+ and `FLAG_UPDATE_CURRENT`; the receiver is not
  exported and ignores callbacks whose session id does not match the persisted
  pending session.
- `Intent.EXTRA_INTENT` from `STATUS_PENDING_USER_ACTION` is filtered through
  `androidx.core.content.IntentSanitizer` (only the reported action, the
  matching session id extra, package passthrough and a component; flags are
  stripped and `FLAG_ACTIVITY_NEW_TASK` is added before launch). If no
  sanitized installer intent exists, or launch fails, the pending update is
  marked failed instead of crashing.
- Unknown-sources permission is checked with `canRequestPackageInstalls()`;
  the UI routes to `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for the
  package with a details-settings fallback.
- Android 16+/API 36.1 developer-verification failure extra
  `android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON` is detected
  and mapped to a dedicated honest error message (owner still needs to
  register package + signing key in Android Developer Console).

## Updater core and verification (U3)

- **Network/cache:** unauthenticated GitHub API requests use
  `Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2022-11-28`
  and a `Geckorium/<versionName>` user agent. Cached ETag + body + timestamp is
  stored per channel in app-private SharedPreferences. Manual checks send
  `If-None-Match` and accept 304; background checks use a fresh cache (12h TTL)
  without network. 403/429 responses are shown as rate-limited with
  `Retry-After` (seconds or HTTP date) or `X-RateLimit-Reset` when present;
  404 is an honest "no release" state. No analytics or tokens.
- **Opt-in background checks:** default off. When enabled in the updater
  sheet, a `JobScheduler` job with `NETWORK_TYPE_ANY` runs at most every 12
  hours and silently refreshes the cache; results appear on the next manual
  check/open. No notification or wake-up beyond JobScheduler is used.
- **Release validation:** stable requires a non-prerelease, non-draft release
  with a tag; nightly requires `prerelease=true` and tag `nightly`. Asset
  download/checksum URLs must be HTTPS on `github.com` under
  `/omersusin/Geckorium/releases/download/<tag>/...` with exact expected file
  names. All APK assets in a release must share one versionCode. Each APK
  asset must carry a `sha256:` digest and a `SHA256SUMS.txt` listing.
- **ABI selection:** recognizes `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`
  and `universal`; follows `Build.SUPPORTED_ABIS` order (arm64 first) and
  falls back to `universal`. The current CI artifact is universal.
- **Download/verify pipeline:** streams APK to app cache with real byte
  progress (indeterminate only when total is unknown), rejects over 200 MB,
  computes SHA-256, verifies `SHA256SUMS.txt` entry and GitHub API digest, then
  parses the APK with `PackageManager.getPackageArchiveInfo` and requires:
  exact package name, `versionCode` equal to asset metadata and strictly newer
  than installed, and signing certificate match including rotation history.
  Rotation is accepted only when the candidate signing history proves lineage
  to the currently installed signer; old rotated-out keys and unrelated keys
  are rejected. Failed/tampered files are deleted before any install.
- **Pending state:** pending versionCode/channel/session/apk path/SHA-256 are
  persisted before commit. On reopen, the app reconciles: installed, restart
  required, active session, ready-to-install recovery or interrupted/failed.
  Android downgrade blocks (for example returning to an older Stable after a
  Nightly) are explained honestly in the channel picker and result UI.

## UI and motion (U4)

- Entry row lives in Settings (standard flavor only). The updater bottom
  sheet uses the approved Mineral tokens from `docs/design/design-system.md`:
  surface containers, 16dp cards, 28dp sheet, pill buttons, 48dp targets,
  Roboto/Roboto Condensed typography, icon + text status (never color alone).
- Channel picker has Stable/Nightly radio rows with confirmation dialog
  including the cross-channel downgrade caveat when switching to Nightly or
  back to Stable. Automatic checks have a default-off switch with a clear
  12-hour description.
- States: idle, checking, up-to-date, installed build newer, no release, no
  compatible ABI, update available with sanitized release notes, downloading
  with determinate/indeterminate real progress and bytes, verifying,
  ready-to-install, allow app installs, installing, restart required, updated,
  rate limited with time, offline, HTTP error, invalid release metadata,
  checksum/signature/package/version/APK errors, download/checksum/storage/
  too-large errors, installer failure variants (aborted, blocked, conflict,
  storage, incompatible, invalid, timeout, developer verification), interrupted.
- No decorative looping/bounce/confetti; status text is a polite live region
  but progress bytes are not; existing reduced-motion handling for sheets and
  system animator scale applies; no custom spring/overshoot is added.

## Tests and verification (U5)

Local shell/JVM checks (CI runs both unit test variants, shell syntax/tests and
the Support Hub check):

```sh
./gradlew testStandardDebugUnitTest testFdroidDebugUnitTest --no-daemon
for f in app/src/main/assets/scripts/*.sh app/src/main/assets/scripts/lib/*.sh scripts/release_meta.sh scripts/publish_release.sh; do
  [ -f "$f" ] || continue
  sh -n "$f"
done
for f in app/src/test/shell/*_test.sh; do sh "$f"; done
python3 scripts/verify_support_hub.py
./gradlew assembleStandardDebug assembleStandardRelease assembleFdroidRelease --no-daemon --parallel --build-cache
```

- JVM tests in `app/src/testStandard/java/.../updater/` cover release parsing,
  asset URL/digest validation, ABI selection, versionCode policy, sanitized
  notes, ETag/TTL cache/304/background behavior, 403/429 retry parsing,
  offline/404/invalid JSON, SHA-256 + checksum verification, signer/rotation
  policy, APK verification and pending-update recovery.
- `app/src/test/java/.../UpdaterFlavorIsolationTest.kt` checks manifest and
  source/resource isolation, Gradle versioning and trusted-ref workflow rules.
- `app/src/test/shell/updater_release_test.sh` checks versionCode/tag/asset
  naming, `SHA256SUMS.txt` generation, trigger/channel rules (push main and
  schedule = Nightly only; workflow_dispatch channel=stable or v-tag push =
  Stable only), untrusted-ref rejection and workflow hooks.
- CI verification 2026-12-24: run `51611038483` on `80a78d6` is green
  (`test`, `build`, `publish` jobs); Stable release `stable-26000223`
  (non-prerelease, latest) and rolling pre-release `nightly` are published
  with matching checksum/digest assets; downloaded APK badging confirms
  `com.omersusin.geckorium`, versionName `3.0.0`, versionCode `26000223`, and
  F-Droid artifact build shows `26000000` with no install permissions or
  updater components. Device acceptance of an actual published signed upgrade
  and channel switch remains manual follow-up.
