# Log codes

One transfer writes one detailed log. A user can share it, an agent can read it.
Source: `core/src/main/kotlin/com/omersusin/geckorium/core/diary/Diary.kt`.

One line looks like this:

```
   3.412 READ        category=COOKIES items=812 unreadable=3
```

First the seconds since the start, then the code, then `name=value` fields.
`?` means that the value could have been private, so it was not written.
`none` means that there was no value.
`report.json` has the same events under `events`, with the time in `ms`.

## Codes

| Code | Meaning | Where to look in the source |
|---|---|---|
| `SYSTEM` | App version and device | Nothing to fix. Compare it with the report of a device that works. |
| `BROWSER` | One browser of the transfer: role, engine, version and how the engine was found | ProfileProbe and EngineDetector (Android), BrowserFinder (PC) |
| `STEP` | A new part of the transfer starts | TransferEngine (Android), PcTransfer (PC) |
| `PULL` | A file was copied out of a browser | RootFiles.pull (Android), PcFiles.pull (PC) |
| `PULL_FAILED` | A file could not be copied. why: MISSING, EMPTY, DAMAGED or ACCESS | MISSING is normal for a browser that never used this feature. ACCESS: root or file rights. DAMAGED: the browser was still running. |
| `SCHEMA` | Tables and columns of a copied database | Compare the columns with the store class in core/portable. A renamed column is the usual reason for 0 rows. |
| `READ` | Items that were read from the source. unreadable: the value could not be decrypted | The store class of the category. All unreadable: wrong key, see ChromiumCipher or FirefoxKeys. |
| `MERGE` | What was written into the copy of the target, and what was left out and why | The merge function of the store class of the category |
| `PUSH` | The changed copy was put into the target and checked | RootFiles.push (Android), PcFiles.push (PC) |
| `PUSH_FAILED` | The changed copy could not be put into the target. The old file is still there. | SafeDbSwap (Android), PcFiles.push (PC). Check free space, rights and a running browser. |
| `BACKUP` | The backup of the target is ready | work.sh backup (Android), PcBackup (PC) |
| `RESTORE` | The backup was put back | rollback.sh (Android), PcBackup.restore (PC) |
| `SHELL` | A root command ended. Only slow or failed commands are listed | RootHelper and the script named in the line |
| `NOTE` | A sentence that the user saw. Only its id is logged | CoreMessages |
| `ERROR` | Something failed. at: the places in the code, newest first | Open the first file named in at |
| `LINK` | Connection to another device | core/link |
| `END` | The transfer is over | A status other than COMPLETE: search upwards for ERROR, PUSH_FAILED and unreadable |

## Fields that need a word

| Field | Meaning |
|---|---|
| `category=SITE_DATA` | Website storage (localStorage, IndexedDB). It belongs to the cookies step |
| `category=SEALED_VALUE` | A key that Android's Keystore holds for one browser. `opened=false`: Android refused |
| `part` | A piece of a category that is written on its own: `LOCAL_STORAGE`, `REGISTRATION`, `BRIDGE`, or a group of settings |
| `status=FAILED` in `STEP` or `SHELL` | This piece failed, the others went on |
| `at` | Places in the code, newest first |

## How to find a problem

1. Go to the last line. If `status` is `COMPLETE`, the engine saw no problem.
2. Search upwards for `ERROR`, `PUSH_FAILED` and `PULL_FAILED`.
3. `ERROR` has the field `at`. The first name in it is the place in the code: `Class.function(File.kt.LINE)`.
4. `READ items=0` although the browser has data: look at the `SCHEMA` lines of the same file. Compare the columns with the store class.
5. `READ unreadable=N`: the values were found, but the key is wrong or the format is new.
6. `MERGE added=0` with a high `invalid`, `older` or `partitioned`: the rules of the merge left the items out on purpose. Read the merge function.
7. Before you change code, write a test in `core/src/test` that fails because of this problem.

## Rules

- Never log an address, a site, a path, a title, an extension name, a user name or a value.
- Never log the message of an exception. It can hold one of these.
- A new code needs a row in this table. `DiaryTest` checks it.
