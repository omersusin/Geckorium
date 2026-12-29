# What Geckorium can do

Status: 2026-12-29, branch `geckorium-cross`. This says what the code does. What nobody
has proven yet is in [`gap-list.md`](gap-list.md).

## Kinds of data

| Kind | Android | Computer | File and network |
|---|---|---|---|
| History, with every visit | yes | yes | yes |
| Bookmarks, with folders | yes | yes | yes |
| Open tabs | yes | Firefox: written. Chromium: Geckorium opens them | yes |
| Cookies | yes | yes, not `v20` | yes |
| Website storage | same engine | no | no |
| Passwords | yes, or CSV | yes, not `v20`, or CSV | yes |
| Addresses | yes | yes | yes |
| Form entries | yes | no | no |
| Extensions | same engine: program and data. Else store links and known settings | store links | list, for store links |
| Browser settings | same engine | no | no |
| Firefox account | Firefox family | no | no |

Everything is **merged**: what the target had stays. The newer password and the website
that was used last win.

## Android

- Four tabs: Home, Transfer, History, Settings. A rail on wide screens, two columns on tablets.
- Home: two browsers, the gecko between them, access state, the last transfer.
- Transfer: one row for each kind with its real count, extensions one by one, checks before the
  start (access, space, profiles), reasons for what cannot move, consent for passwords.
- Run: the same rows with real progress. Stop puts everything back.
- Result: what arrived, what did not and why, store list, open tabs, detailed log, Restore.
- Send to a device, receive from a device, save and open an encrypted file.
- Backups: check, restore, delete. Import from Trestle.
- Look: light, dark, system, pure black, accent, wallpaper colours. Haptics in three levels, less
  motion, slide to start, keep the screen on. Four launcher icons.
- Updates inside the app (standard version only).

## Computer window

- Transfer: choose two browsers, or a file as the source, or a device or a file as the target.
- Receive, with the six digits and the address for typing.
- History with numbers, log, "Undo" and delete.
- Settings: theme, language, folder.
- Says when a browser is open, when a keyring is locked, when Firefox asks for its primary password.

## Command line

`list`, `inspect`, `move`, `export`, `import`, `send`, `receive`, `backups`, `restore`, with
`--dry-run` and `--json`. See [`cli.md`](cli.md).

## Finding browsers

- Android: a list of known packages, then any app that opens websites and carries the library
  of Gecko or Chromium. WebView apps can only be read. A package name can be typed in.
- Computer: by the files in a folder, not by names. A browser that nobody listed is found too.

## Safety

- Backup of the target before the first change. On a computer only the files that change.
- Work happens in copies. A finished file replaces the old one in one step and is checked.
- A browser that runs is never read or written.
- Stop, error and an ended app: the old state comes back, or the next start offers it.
- Files are AES-256-GCM with PBKDF2 (600 000 rounds). The network uses a fresh key each time
  and six digits that two people compare.
- No account, server, analytics or crash reports.

## Log

One line for every file, schema, read, merge, write and root command, with counts and times, as
text and as JSON. Checked by a test to hold no address, name or value. See [`log-codes.md`](log-codes.md).

## Languages

English and Turkish, all texts, checked by tests on both systems.
