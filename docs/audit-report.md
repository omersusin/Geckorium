# Audit report: what was wrong and what to learn from it

Date: 2026-12-29. Covers the work from 2026-12-24 to 2026-12-29. Numbers like F44 are
findings. What is still open is in [`gap-list.md`](gap-list.md).

Read the "Lesson" column. It is the point of this file: the same kinds of mistakes come
back, and each one passed code review once.

## 1. Data that got lost

| ID | What happened | Lesson |
|---|---|---|
| F42 | Bookmarks were read through a capped command output. The cut JSON did not parse, the code used an empty tree, and the target lost its own bookmarks | "Could not read" is never the same as "is empty". Return null or throw |
| F44 | The search for existing bookmarks looked at `root.children`, but Chromium has `roots.*`. Every run doubled everything | Test with a real file of the browser, not with one you wrote from memory |
| F45 | Imported visits missed the flag `CHAIN_END`. They were in the database and invisible in Chrome | "The row is in the table" is no proof. Open the browser |
| F49 | Root folders were matched by number. On Android the numbers are different, so the first folder of the person disappeared | Match by a stable name (guid), never by row id |
| F51 | Firefox changed the cookie time from seconds to milliseconds. All cookies were expired on arrival | Read `user_version` and convert |
| F64 | Values were written into columns that old versions do not have. Every row failed | Read the schema first, write only what exists |
| F66 | New Chromium builds encrypt cookies. The old code counted them as "skipped" | A high "skipped" number is an error, not a detail |
| F76 | Firefox to Firefox copied all settings files, also the password key. The target then deleted its own logins | Copy named parts. Never "everything except" |
| F77 | Kotlin chose the biggest profile, the script the last used one | One decision, one place |
| F88 | Cromite deletes cookies with an empty partition key at start | Test the second start of the target too |

## 2. Security and privacy

| ID | What happened | Lesson |
|---|---|---|
| F63 | Commands for root were written with `writeBytes`, which drops half of each character. The letter ħ became a quote sign, so a crafted extension name could run a command as root | Always UTF-8 bytes. Test: `RootCommandEncodingTest` |
| F41 | Lists of open tabs and extension data stayed in the work folder for ever | Every temporary file has an owner that deletes it |
| F55 | Names of extensions were sent to a search engine | Everything the app needs to know is inside the app |
| F58 | Package names were replaced without a word boundary, `firefox` inside `firefox_beta` | No global text replacement in settings files |
| F70 | The program that removes private text from the log crashed, and the raw line stayed | When cleaning fails, write nothing |

## 3. Android itself

| ID | What happened | Lesson |
|---|---|---|
| F68 | Android 8 has no `awk` | Use Kotlin for parsing |
| F69 | Shell numbers have 32 bits. A backup above 2 GB failed its own check | No sums in shell |
| F81 | `restorecon` skips some paths, and the browser cannot write its own file | Check with SELinux on |
| F65 | A font in the theme beats every text style | Fonts belong in text styles |
| BUG-01 | Android can end the app while it asks for a permission, and the transfer never started | Save the wish before you ask |

## 4. Found while building the computer version

| ID | What happened | Lesson |
|---|---|---|
| F82 | The first plan was new parsers for the computer. Instead the Android ones moved to `core/`, and both systems share 45 files and their tests | Share the hard part, not the screens |
| F83 | Firefox 162 on a computer moves `logins.json` into `logins.db` at the second start | Test again after the browser restarted once |
| F84 | A Firefox that never saved a password has no key. We cannot make one that it accepts | Tell the person: save any password once |
| F85 | Chromium on a computer signs session files and extension settings | Do not forge. Open tabs with the command line, give store links |
| F86 | The window waited for the offer before it showed the six digits, so both people waited for each other | Test with two real devices, not with one test that plays both |
| F87 | "Undo" worked without a question and the history still said "Complete" | Every action that changes data needs: question, state, record |
| F89 | The Linux package named libraries of the build computer and its script needed a desktop | Install the package on a clean system |
| F90 | The command `receive` noticed only after the transfer that the target browser was open | Check everything that can fail before the person waits |
| F91 | The question "Stop the transfer?" stayed open after the end and then stopped nothing | An open question must close when its reason is gone |
| F92 | `pc/gradlew` was stored without the right to run. On Windows and in our own scripts nobody noticed, on GitHub the first command would have failed | Check with a fresh clone on Linux and with exactly the commands of the workflow |
| F93 | A package made with the Java of the distribution missed the image libraries that Temurin brings | Pack with Temurin. `package-linux.sh` says so |

## 5. The log

The owner was right: after the redesign the log had only step names. Now `Diary` writes an
event with numbers for each file, schema, read, merge and write. A transfer of all kinds
gives 600 to 1 400 lines without one private word. How to read it: [`log-codes.md`](log-codes.md).

## 6. What was run, and where

| Check | Where | Result |
|---|---|---|
| Unit tests of core, standard and F-Droid | Linux (WSL) | 238 + 208 passed |
| Shell tests | Linux | 103 checks passed |
| Tests of the computer version | Windows, Linux | core 106, engine 9, desktop 1 passed. 1 skipped: it needs lab profiles and was run by hand on Windows |
| Fresh clone, the Linux commands of `pc.yml` one by one | Ubuntu 24.04 without a screen | tests, packages and the command line start |
| All kinds, Firefox to Firefox Beta | Android 14 emulator, release build with R8 | complete, 11 to 12 s |
| Chrome and Firefox to Cromite | emulator | complete, the test server saw the cookies |
| Stop while writing, Restore | emulator | 20 of 20 checked files as before |
| File from the phone, opened on a computer, right and wrong password | emulator, Windows | as expected |
| Phone to the window over the network, then Undo | emulator, Linux | counts equal, then as before |
| `deb`: install, start, remove | Ubuntu 24.04 (WSL) | clean |
| Command line without Java on the computer | Windows, Linux | starts |

Eight unit tests need `/bin/sh` and fail on Windows. That is known, and they pass on Linux.

**Not run:** macOS, real phones, `rpm`, the workflow `PC`. See `gap-list.md`.

## 7. Decisions, so nobody has to ask again

- **Kotlin and not Flutter or Rust for the computer.** The readers and writers of browser files are the
  risky part. They were already in Kotlin and proven. A second version in another
  language would mean two sets of the same bugs. The price: the program brings its own Java, so it
  is 70 to 80 MB big.
- **Android keeps XML Views.** The window uses Compose because Views do not exist there. Tokens, texts for
  categories, icons and the gecko drawing are shared.
- **A separate Gradle build in `pc/`.** So the computer can use a new Kotlin without the risky upgrade on Android.
- **Six digits and no pairing memory.** Moving a browser is rare. A list of trusted devices would be more to attack than to gain.
