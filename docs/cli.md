# The command line version

`geckorium` does the same as the window, for people who do not want to install an
app, and for scripts. It works on Windows, macOS and Linux and brings its own Java.
Source: `pc/cli/.../Main.kt`. It holds no browser logic: that is in `pc/engine`.

## Start

Unpack the archive anywhere and run `geckorium` (Linux: `geckorium/bin/geckorium`,
Windows: `geckorium\geckorium.exe`). Nothing is installed.

```sh
geckorium list                         # which browsers are here, with their ids
geckorium inspect firefox              # how much is inside
geckorium move brave firefox --dry-run # what would move, changes nothing
geckorium move brave firefox           # asks, makes a backup, moves
geckorium backups
geckorium restore <backup>             # everything as before
```

From a phone to this computer:

```sh
geckorium receive --to brave           # then open "Send" on the phone
```

Both sides show six digits. Answer `y` only when they are the same.
Or with a file: save it on the phone, copy it, then
`geckorium import data.geckorium --to brave`.

## Commands

| Command | Does |
|---|---|
| `list` | Browsers and profiles. The id is `brave`, the second profile is `brave:2` |
| `inspect <browser>` | Counts, and what cannot be read and why |
| `move <from> <to>` | Read, back up, merge |
| `export <browser> --to <file>` | Encrypted file. Without `GECKORIUM_FILE_PASSWORD` it makes a password and shows it once |
| `import <file> --to <browser>` | A `.geckorium` file, or a `.csv` file with passwords |
| `send <browser>` | To a device that shows "Receive" |
| `receive --to <browser>` or `receive --save <file>` | Wait for a device |
| `backups`, `restore <backup>` | Undo. The state before the undo becomes a backup too |

## Options

| Option | Meaning |
|---|---|
| `--only a,b` | history, bookmarks, tabs, cookies, passwords, addresses, extensions |
| `--dry-run` | Changes nothing |
| `--open-tabs` | Opens the tabs in the target. Chromium browsers can only get tabs this way |
| `--device address:port` | When the search finds nothing. The port can be left out (47772) |
| `--name text` | Name of this computer for the other device |
| `--yes`, `-y` | No question before writing. **Never** answers the question about the six digits |
| `--json` | One JSON value on the normal output. Everything for people goes to the error output |
| `--log file` | The detailed log, `.txt` or `.json`. See `log-codes.md` |
| `--verbose`, `-v` | The same log while it runs |
| `--home folder` | Another home folder. For tests, and for the disk of an old computer |
| `--lang en` or `tr` | Language |

Secrets come only from the environment, because other users of a computer can see
arguments: `GECKORIUM_FILE_PASSWORD`, `GECKORIUM_PRIMARY_PASSWORD` (Firefox, source),
`GECKORIUM_TARGET_PRIMARY_PASSWORD` (Firefox, target).

## Exit codes

| Code | Meaning |
|---|---|
| 0 | Everything done |
| 1 | Done, but a category failed or is incomplete |
| 2 | Wrong use of the command |
| 3 | Stopped. The target is as it was. With `--json`: `error` has the reason |
| 4 | A person said no |

Reasons for 3 are the names in `PcStopped.Reason`, `ParcelException.Reason` and
`LinkException.Reason`, for example `TARGET_RUNNING` or `WRONG_PASSWORD`.

## Where it keeps things

Backups, history and logs: Windows `%LOCALAPPDATA%\Geckorium`, Linux
`~/.local/share/geckorium`, macOS `~/Library/Application Support/Geckorium`. The
window uses the same folder, so it shows what the command did, with "Undo".

## What a computer does not let us do

- Newer Chrome on Windows ties its keys to the program itself (`v20`). Geckorium does
  not break this. It counts these entries and says: export a CSV, import the CSV.
- Extensions cannot be copied between browsers on a computer. You get store links.
- Browser settings and the Firefox account move only on Android.
