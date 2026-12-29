# Geckorium: rules for coding agents

Read this file first. It is short on purpose. Every other document is linked
from here, and you only need the ones for your task.

Geckorium moves browser data (history, bookmarks, tabs, cookies, passwords,
addresses, extensions, settings) from one browser to another, on Android,
Windows, macOS and Linux, and between two devices in the same network.

## 1. Where things are

| Folder | What | Kotlin | Build |
|---|---|---|---|
| `core/` | Shared code without Android: file formats of browsers, encryption, parcel, device link, log. **One source for all systems** | must compile with 1.9.22 | both builds |
| `app/` | The Android app. XML Views and Fragments, no Compose | 1.9.22, Java 17 | root folder, Gradle 8.6 |
| `pc/engine/` | Finds browsers on a computer, reads and writes them, backup and undo | 2.5.0, Java 21 | `pc/`, Gradle 9 |
| `pc/cli/` | The command `geckorium` | same | `pc/` |
| `pc/desktop/` | The window for Windows, macOS and Linux. Compose Multiplatform | same | `pc/` |

`pc/` is a separate Gradle build. Run its commands from inside `pc/`. The root
build does not know it.

## 2. To change X, open Y

| I want to change | Open |
|---|---|
| Colours, corner sizes, durations, for all systems | `app/src/main/res/values/tokens.xml` and `values-night/tokens.xml` |
| How a browser file is read or written | `core/.../core/portable/<Name>Store.kt`, test in `core/src/test` |
| Which data can move between which engines | `core/.../core/capability/EngineCapabilities.kt` |
| The order of a transfer on Android | `app/.../core/engine/TransferEngine.kt`, one `*Step.kt` for each kind |
| The order of a transfer on a computer | `pc/engine/.../PcTransfer.kt` (`read`, then `write`) |
| Where browsers are on a computer | `pc/engine/.../Browsers.kt` |
| Keys for passwords and cookies on a computer | `pc/engine/.../Ciphers.kt` |
| Which apps count as browsers on Android | `app/.../core/BrowserCatalog.kt`, `EngineDetector.kt` |
| Root commands | `app/src/main/assets/scripts/`, `app/.../root/RootHelper.kt` |
| An Android screen | `app/.../ui/<screen>/<Screen>Fragment.kt` and `res/layout/fragment_<screen>.xml` |
| A shared Android view, motion, haptics | `app/.../ui/kit/` |
| A desktop screen | `pc/desktop/.../MoveScreen.kt` or `OtherScreens.kt`, shared parts in `Kit.kt`, colours in `Look.kt` |
| Android texts | `res/values/strings.xml` **and** `res/values-tr/strings.xml` |
| Computer texts | `pc/engine/src/main/resources/geckorium/pc_en.properties` **and** `pc_tr.properties` |
| The detailed log | `core/.../core/diary/Diary.kt` and `docs/log-codes.md` |
| Sending between devices | `core/.../core/link/`, `docs/link-protocol.md` |
| The `.geckorium` file | `core/.../core/parcel/`, `docs/parcel-format.md` |

`...` stands for `src/main/java/com/omersusin/geckorium` (app) or
`src/main/kotlin/com/omersusin/geckorium` (core, and pc with `/pc` at the end).

## 3. How to work

1. Take **one** card from `docs/task-cards.md`, or the one task the owner gave you.
2. Read only the files the card names. Do not read the whole repo.
3. Write a test that fails. Then change the code until it passes.
4. Run the checks of section 4. Without a local SDK (Termux), push a branch and
   read the result of GitHub Actions. Never say "it builds" before you saw it green.
5. Commit with explicit paths: `git add <file> <file>`. Never `git add -A` or `git add .`.
6. Report what you ran and what you did **not** run.

Stop and ask the owner when: a card's stop condition is met, a check fails
twice for a reason you do not understand, or the task needs something from section 5.

## 4. Checks

Android and core, from the root folder (JDK 17, Android SDK 36):

```sh
./gradlew :core:test testStandardDebugUnitTest testFdroidDebugUnitTest
for f in app/src/test/shell/*_test.sh; do sh "$f"; done
python3 scripts/verify_support_hub.py
./gradlew assembleStandardDebug assembleStandardRelease assembleFdroidRelease
```

Computer version, from `pc/` (JDK 21; no Android SDK needed):

```sh
./gradlew :core:test :engine:test :desktop:test
./gradlew :cli:installDist        # cli/build/install/geckorium/bin/geckorium
./gradlew :desktop:run            # opens the window
sh package-linux.sh               # deb, rpm, tar.gz in build/dist
```

`:desktop:test` writes pictures of all screens to `pc/desktop/build/screens/`.
Look at them after every change of the desktop design.

On a phone with a debug build you can start a transfer without tapping: see the comment in
`app/src/debug/java/com/omersusin/geckorium/debug/LabReceiver.kt`.

Never test on your real browser profile. Give the program another home folder:
`geckorium list --home /tmp/lab`. Same option for the window.

## 5. Never

- Never log, print or commit an address, a title, a cookie, a password, an
  account, a personal path, an extension name or an exception message. Counts,
  codes, schemas and sizes are fine. `Diary` blocks most of it. Do not go around it.
- Never read keys or tokens on the machine you run on (`~/.config/gh`, OpenCode
  auth files, `.env`, keystores).
- Never publish a Stable release, delete a release or tag, or merge to `main`
  without the owner's words for exactly this. A push to `main` publishes a Nightly.
- Never uninstall old Trestle (`com.browserrelay.app`), never delete backups in
  `/data/local/tmp/browser_relay` or `/data/local/tmp/geckorium`.
- Never change package id, version scheme, licence, copyright line, crypto
  addresses or the approved launcher icons.
- Never add `QUERY_ALL_PACKAGES`, analytics, ads or a new dependency.
- Never open a network connection outside `core/link/` and the updater. Two tests
  check this (`UpdaterFlavorIsolationTest`).
- Never fake a feature. Do not get around Chrome's app-bound encryption (`v20`)
  and do not forge the signatures in `Secure Preferences`. Say it honestly and
  offer the CSV file or the store link.
- Never bring back the rejected look: Material Expressive shapes, gradients,
  glow, glass, cards in cards, serif, emoji, confetti. See `docs/design/next-design-guide.md`.
- Never weaken a test to make it green.

## 6. Traps that cost us hours

- `core/` is compiled by **two** Kotlin versions. Use nothing newer than 1.9 there
  and no `android.*`.
- `Sql.driver` must be set before core opens a database: `JdbcSql` in tests and on
  a computer, `AndroidSql` in the app.
- LevelDB needs `--add-opens=java.base/java.nio=ALL-UNNAMED`. The Gradle files set it.
- Scripts on Android run in `mksh`: `|` inside `${v%%|*}` is an alternative and not a
  character, `$(( ))` and `[ -gt ]` have 32 bits, Android 8 has no `awk`, toybox
  `sed` crashes with many `-e` after a non-ASCII line.
- After `chown` always run `restorecon -DRF`. Else the browser can read its file but
  not write it.
- In a text style set `fontFamily` **and** `android:fontFamily`. Never set
  `android:fontFamily` in a theme: it beats every text style.
- Browsers change their databases. Never assume a column. Read the schema first, as
  the store classes do.
- Cromite deletes cookies that have an empty `top_frame_site_key`.
- Firefox for Android has `places.sqlite` in `files/`, not in the profile folder.
- Firefox 162 on a computer moved `logins.json` into `logins.db`. Both are handled.
- A browser that runs overwrites what we write. Always check first.

## 7. Documents

| Read | When |
|---|---|
| `docs/task-cards.md` | To choose the next task |
| `docs/gap-list.md` | To know what is not proven or not done |
| `docs/audit-report.md` | To learn from the mistakes that were found |
| `docs/features.md` | To know what the app can do |
| `docs/design/next-design-guide.md` | Before you touch any screen |
| `docs/log-codes.md` | When somebody sends a log |
| `docs/cli.md`, `docs/parcel-format.md`, `docs/link-protocol.md` | For these parts |
| `docs/research-request.md` | When the owner asks you to research |
| `CONTRIBUTING.md`, `docs/updater.md` | Signing, releases, adding a browser |

Older plans (`handoff.md`, `implementation-plan.md`, `p1-proposal-report.md`,
`geckorium-rebrand-handoff.md`) are history. When they disagree with this file or
with the code, they are wrong. Their privacy and release rules still hold.
