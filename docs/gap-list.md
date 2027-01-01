# What is not done or not proven

Updated: 2026-12-29, branch `geckorium-cross`. Every row has a card in
[`task-cards.md`](task-cards.md) or a reason why it waits. "Proven" means that somebody
ran it and looked, not that a unit test passed.

## Closed since 2026-12-25

| Old ID | Now |
|---|---|
| R-02 Cromite cookies | Chrome and Firefox to a cleared Cromite on an emulator: Cromite sent the cookies to a test server |
| R-04 Stop and rollback | Stopped while writing: 20 checked files were identical to before. Restore from the result screen too |
| R-05 (part) Chromium pairs | Chrome to Cromite, Firefox to Cromite, Firefox to Firefox Beta with the release build (R8) |
| R-07 (part) Look | Turkish, font 200 %, narrow, landscape, tablet, dark: looked at. TalkBack and less motion: not |

## Android

| ID | Gap | Why open | Card |
|---|---|---|---|
| A-01 | No run on a real phone with this version | Only an emulator was here | D-01 |
| A-02 | Permission question and process death | Needs a real Android 13+ | D-01 |
| A-03 | Shizuku as root | Not on the emulator. `ShizukuShell` still has a limit of 600 s for one command and no live output | D-02 |
| A-04 | TalkBack order, less motion by hand | Not done | D-04 |
| A-05 | Firefox account, Nightly's key in the Keystore | Needs a test account and Nightly | D-05 |
| A-06 | CSV bridge on a phone | Parser and writer are tested, not the whole way with two browsers | D-05 |
| A-07 | Extension screen, update sheet | Built, looked at only in part | D-04 |
| A-08 | Old Trestle backups | Import code is tested with shell tests only | D-01 |
| A-09 | Permission for the local network when we target API 37 | We target 36 | D-03 |

## Computer

| ID | Gap | Why open | Card |
|---|---|---|---|
| P-01 | **macOS was never built and never started** | No Mac was here. The code is written after documents. The CI job `PC` builds it, but nobody ran the job yet | C-01 |
| P-02 | Real browsers that people use every day | Tests used portable and test browsers with made-up data | C-02 |
| P-03 | Snap, Flatpak and Store browsers | Paths come from documents | C-03 |
| P-04 | Chrome with app-bound keys (`v20`) | The message is tested with a made-up entry, not with a real profile | C-02 |
| P-05 | Firefox with a primary password | Code and unit test, no run with a real one | C-02 |
| P-06 | Addresses and the extension list with real data | Schemas from source code, no data in the test profiles | C-02 |
| P-07 | The `.rpm` was built but never installed | No Fedora or openSUSE here | C-04 |
| P-08 | Windows and macOS files are not signed | Needs certificates of the owner. Windows shows SmartScreen, macOS refuses at first | C-05 |
| P-09 | "Send" in the window | Receiving in the window was proven phone to computer. Sending was proven with the command line only | C-06 |
| P-10 | The workflow `pc.yml` never ran | It was written without a push | C-01 |

## Engine, known and accepted for now

| ID | What | Effect |
|---|---|---|
| E-01 | Each root command starts its own `su` | Slower on phones with a slow root manager. Card B-01 |
| E-02 | Titles and pinned state of some tabs are lost | Small |
| E-03 | Form entries and website storage are not in the parcel | They move only between two browsers on one phone. Card B-02 |
| E-04 | The preview can say 16 tabs and 15 move | It also counts pages that cannot move, like settings pages. Card B-03 |
| E-05 | `RootHelper.execMultiple` is unused | Remove it with the next change of this file |

## Waits for the owner

- Kotlin, AGP and API 37 upgrade of the Android build (SP4).
- Older open items R6, SP5 and SP6.
- Stable release. `stable-26000223` and `stable-26000224` stay.
