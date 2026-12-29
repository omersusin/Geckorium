# Task cards

One card is one session. Take the first one that you can do, from top to bottom.
Read `AGENTS.md` first. A card is done when its "Done when" is true and you wrote
down what you ran.

Letters: **C** computer, **D** device in your hand, **B** code that you can write and
test anywhere, **U** look and feel.

Report like this, and nothing private in it:

```
Card: C-03   Commit: abc1234
Ran: ./gradlew :engine:test -> 61 passed
Saw: Flatpak Firefox found, 3 categories complete, log attached (counts only)
Not done: Snap
```

---

## C-01 Run the computer build on GitHub

**Why:** macOS was never built (P-01, P-10). This is the most important card.

1. Push the branch and open a draft pull request. The workflow **PC** starts by itself.
2. Read the three jobs. Fix only what fails. The first suspect on macOS: the bundle
   name in `pc/cli/build.gradle.kts`, icons in `pc/desktop/build.gradle.kts`.
3. Download `geckorium-macos-arm64` and give it to somebody with a Mac.
4. That person runs `geckorium list` and then the window with a **test** profile.

**Done when:** three green jobs, and a person saw the window on a Mac.
**Stop when:** macOS asks for signing before the program can start at all. That is C-05.

## C-02 Real browsers on a computer

**Why:** P-02, P-04, P-05, P-06.

1. Close the browsers. Copy the whole profile folder into a lab folder that has the same
   path below it as a home folder, for example `/tmp/lab/.config/google-chrome`.
2. `geckorium list --home /tmp/lab`, then `inspect` for each browser.
3. Move into an empty test browser in the lab: `move <a> <b> --home /tmp/lab --log log.txt`.
4. On Windows a copy cannot open passwords of another user account. Use the same account.
5. Compare counts with what the browser shows. Look at `unreadable` in the log.

**Done when:** a table with browser, version, system, and for each category
found / moved / unreadable is in this repo as `docs/tested-browsers.md`.
**Never:** run it on the only copy of a profile. Never commit a log without reading it.

## C-03 Snap, Flatpak and Store

**Files:** `pc/engine/.../Browsers.kt` (`places`, `KnownBrowser`), `Launcher.kt`, `BrowsersTest`.

1. Install Firefox as Snap and as Flatpak, one Chromium browser as Flatpak. Open each once.
2. `geckorium list`. Missing: write the real path into a test first, then fix `places()`.
3. Check that a running one is noticed (`RunningCheck`).
4. Check that `--open-tabs` opens the right one.

**Done when:** `list` shows them with "(Snap)" or "(Flatpak)", and one move into each works.

## C-04 Packages on more systems

1. Fedora: `sudo dnf install ./geckorium-1.0.0-x86_64.rpm`, start, remove. openSUSE the same.
2. If the scripts of the rpm fail without a desktop, do what `package-linux.sh` does for the deb.
3. Arch and others: unpack the `tar.gz`, start `bin/Geckorium`.
4. A Wayland session with 150 % scaling: is the text sharp, is the window title right?

**Done when:** each system has a line in `docs/tested-browsers.md`.

## C-05 Sign the Windows and macOS files (owner first)

Ask the owner whether they want to pay for certificates. Without them: write one short
section in the README about SmartScreen and Gatekeeper. **Do not** tell people to turn
protection off for the whole system.

## C-06 Send from the window

1. Computer A: window, choose a browser, "Send to a device". Computer B or the phone: "Receive".
2. Compare the digits on both, accept, wait.
3. Again: say "different" on one side. Nothing may arrive.
4. Again: turn Wi-Fi off in the middle. The receiver's browser must be unchanged.

**Done when:** all three behave, and the log of both sides has `LINK` lines without a name.

---

## D-01 The whole way on a real phone

**Why:** A-01, A-02, A-08.

1. Fresh install, no notification permission. Start a small transfer and allow it.
   It must start exactly once. Again with "don't allow".
2. Move between your two browsers. Open the target. Is everything there?
3. Stop in the middle. Is the target as it was?
4. Restore from History.
5. If you have old Trestle backups: count the folders in `/data/local/tmp/browser_relay`
   before and after an import. The number must be the same.

**Done when:** each step has a result, and the log says `status=COMPLETE` for step 2.

## D-02 Shizuku started as root

**Files:** `root/ShizukuShell.kt`, `root/ShellUserService.kt`, `root/RootHelper.kt`.

1. Move a browser with more than 1 GB. Write down the time, compare with `su`.
2. If one command needs more than 600 s: stream its output as `su` does, and count
   the time since the last line, not since the start.

**Done when:** the big profile moves, or the change has a test and the time is written down.

## D-03 Target API 37 (owner first)

`ACCESS_LOCAL_NETWORK` becomes a runtime permission. Ask for it when the person opens
"Send" or "Receive", not earlier. Explain it in one sentence. "Save as a file" must work
without it. Source: developer.android.com, local network permission.

## D-04 Accessibility by hand

1. TalkBack through Home, Transfer, a run, the result, Send, Receive, Settings.
   The six digits must be read as digits, and a ledger row as one sentence.
2. System setting "Remove animations": no movement, all states still correct.
3. Font 200 %, screen 320dp: no cut button.
4. Open the extension screen and the update sheet in both languages.

**Done when:** a list of problems, each fixed or with a card.

## D-05 Accounts, sealed keys, CSV

Use accounts made for this test. Firefox to Firefox with a signed-in account; Nightly to
Firefox with passwords; Chrome CSV export into another Chromium browser, then "Delete the file".

---

## B-01 One root session instead of many

**Why:** E-01. **Files:** `root/RootHelper.kt`, `RootCommandEncodingTest`.

Keep one `su` process open and send commands with a random end marker and the exit code.
Rules: UTF-8 bytes, a timeout kills the process and the next command starts a new one,
output has a limit, Shizuku stays as it is.
**Measure** the same transfer before and after, three times each. Not faster: do not merge.

## B-02 More kinds in the parcel

**Why:** E-03. Add form entries first. The order of the work is at the end of
`docs/parcel-format.md`. Test: `ParcelTest` with an old file that has no such entry.

## B-03 The preview counts only what can move

**Files:** `app/.../core/probe/ProfileCounts.kt`, `ProfileCountsTest`.
Use the same rule as the engine: `isMovableUrl`. Test with one settings page among the tabs.

## B-04 A new browser on a computer

**Files:** `Browsers.kt`. A browser that is not in the list is found anyway. Add a row to
`KnownBrowser` only for a nicer name or for its password key: the end of its folder, the
name in the macOS keychain without " Safe Storage", the Linux keyring attribute. Only facts
that you saw on a computer or in the source code of that browser. Add a test.

## B-05 Data formats that changed

When a log shows `READ items=0` or many `unreadable`: follow "How to find a problem" in
`docs/log-codes.md`. Make a tiny database with the new schema in a test. Then change the store class.

---

## U-01 Compare the design with others

**Input:** the answer to `docs/research-request.md`, part D. Choose at most three ideas that make
a screen **easier**, not only prettier. For each: a picture before, the change, a picture after,
and which rule of the design guide it follows.
**Stop when:** an idea breaks a rule of the guide. Ask the owner.

## U-02 First minutes

A new person opens the app without root. Do they understand in one screen what they can still
do (receive on a computer, CSV, what root is)? Try it with one real person. Write down where they stop.
