# Geckorium audit report

Date: 2026-12-25. Branch: `geckorium-next`, based on `a7a5b91` plus the seven
kit commits and the follow-up fixes listed below. This is an interim preview,
not a release or merge approval.

## Scope and method

- Applied the `geckorium-kit` archive patches (seven commits) to a clean
  branch, preserving pre-existing local `.gitignore`/untracked files.
- Inspected changed shell, engine, storage, UI kit, manifest, test and privacy
  files statically.
- Ran all local shell tests in Termux; local Gradle/Android SDK/adb is not
  available in this environment, so unit/compile/build verification is left to
  GitHub Actions on the PR.
- No personal browser data, cookies, passwords or private logs were read or
  written during this audit.

## Kit application

The kit applied cleanly; its seven commits implement:

1. Four-tab fragment shell, new runtime graph, design kit and adaptive layouts.
2. Run-screen polish and stable message-id handling.
3. Backup foundation, safe log redaction and portable data modules.
4. Portable formats for places/bookmarks/cookies/passwords/tabs.
5. One Kotlin engine for every browser pair with backup/rollback scripts.
6. Nine categories, CSV password bridge, extension store list and SELinux
   labels.
7. One-root-call file helpers and unit tests for the new engine.

The kit's own preview README reports 306 standard / 276 F-Droid unit tests and
emulator transfers, but those are author-reported; independent CI on PR #6 is
the verification gate for this branch.

## Follow-up fixes in this pass

| Item | Change | Verification |
| --- | --- | --- |
| Cromite cookies | `ChromiumCookieStore` detects `org.cromite.*` targets and binds imported cookies to their own site partition key even on a new/cleared profile; existing-row heuristic kept; empty target no longer loses cookies on Cromite startup. | `ChromiumCookieStoreTest`, `CookieMergeTest`, CI |
| Browser detection | `EngineDetector` recognizes `libmonochrome*`, `libchromium_android_linker.so`, scans split and shared-library APKs/native library dir; WebView-only linker combo stays `UNKNOWN`. `BrowserCatalog` marks DuckDuckGo as read-only WebView and removes DuckDuckGo label hint from Chromium tokens. | `EngineDetectorTest`, `BrowserCatalogTest`, CI |
| Website data | `WebsiteData` admits only `http`/`https` origins and folders; `LevelDb.mergeLocalStorage` and `SiteDataStep` exclude extension/internal origins (e.g. `chrome-extension://`, `extension://`, `moz-extension`). | `SiteStorageTest`, CI |
| Permission process death | Pending transfer request serialized to app-private prefs with 15-minute expiry before notification prompt; restores once after grant and clears on success/deny/cancel; no duplicate start. | `TransferRequestCodecTest`, shell/static checks, CI + device gap R-01 |
| Privacy permission | Moved `INTERNET` from base manifest to `standard` flavor manifest; `fdroid` flavor and base have no internet permission. | `UpdaterFlavorIsolationTest`, CI |
| Shell test stability | Added non-root `chown` stub to in-process rollback test helpers so rollback success is not marked permission-failed on CI runners. | All local shell test scripts pass |

## Local verification evidence

- `sh app/src/test/shell/protocol_backup_test.sh` -> all tests passed.
- `sh app/src/test/shell/rollback_guard_test.sh` -> all tests passed.
- `sh app/src/test/shell/trestle_import_adopt_test.sh` -> all tests passed.
- `sh app/src/test/shell/updater_release_test.sh` -> all checks passed.
- Static checks: XML/shell syntax and diff whitespace checked during commits.
- PR #6 GitHub Actions run `51762438763` on implementation commit `8ac5470`:
  unit tests, shell syntax, shell tests, Support Hub check and build job all
  green (publish skipped for a pull request). The documentation commit directly
  follows this verified tree.

## Remaining verification gaps

Device-specific items remain open and are enumerated in
[`gap-list.md`](gap-list.md) and [`task-cards.md`](task-cards.md). In
particular: real permission process death, Cromite cookie survival after first
startup, opaque-browser detection, Stop/rollback under real write load,
Chromium/WebView/CSV paths, Firefox Account/Nightly Keystore, Turkish/200%
font/tablet/TalkBack/reduced motion, Shizuku performance and signed update
acceptance.

## Release handling

- Main branch backup was created before merge on 2026-12-25:
  `geckorium-main-backup-20261225-a7a5b91.bundle` and
  `geckorium-main-source-20261225-a7a5b91.zip` in Download.
- Merge to `main` was explicitly approved by the owner after the backup;
  existing `stable-26000223` / `stable-26000224` tags were not touched.
  Pushing `main` publishes Nightly only. Device cards remain valid post-merge
  validation items.
