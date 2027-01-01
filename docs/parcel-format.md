# The parcel and the `.geckorium` file

A parcel is the data of one browser in a form that no browser owns. A file, the
device link and a transfer on a computer all use it. The reader never knows where it
came from. Source: `core/.../core/parcel/`. Tests: `ParcelTest`.

```
browser  ->  Parcel  ->  browser
               |
               +-- SealedFile   (.geckorium file)
               +-- DeviceLink   (network, docs/link-protocol.md)
```

`Parcel` has one field for each kind of data. `null`: not chosen or not readable.
Empty list: the browser has none. Keep this difference.

## Inside: a ZIP

`ParcelCodec` writes a ZIP. `manifest.json` is always the first entry.

| Entry | One line is |
|---|---|
| `manifest.json` | `format` = `geckorium-parcel`, `version` = 1, `browser`, `engine`, `system`, `created` (ms), `counts` |
| `history.jsonl` | `url`, `title`, `count`, `visits`: list of `[ms, kind, raw]` |
| `bookmarks.json` | One object: root name to a list. A folder has `children`, a bookmark has `url`. Both have `title`, `added` (ms) |
| `cookies.jsonl` | `host`, `name`, `value`, `path`, `expires` (**seconds**, 0 = session), `secure`, `httpOnly`, `sameSite`, `created` (ms), `used` (ms), `scheme`, `partition` |
| `passwords.jsonl` | `origin`, `username`, `password`, `formAction`, `httpRealm`, `pageUrl`, `usernameField`, `passwordField`, `timesUsed`, `created`, `used`, `changed` |
| `addresses.jsonl` | `name`, `company`, `street`, `district`, `city`, `region`, `postalCode`, `country`, `phone`, `email`, `timesUsed`, `used` |
| `tabs.jsonl` | `url`, `title`, `used` |
| `extensions.jsonl` | `id`, `name`, `version`, `enabled` |

Times are milliseconds since 1970 if nothing else is said. Entries for a kind that is
`null` are missing. Not inside: website storage, form entries, settings, Firefox account.

The ZIP has passwords as plain text. **Never write it to a disk or a socket directly.**
Use `SealedFile` or `DeviceLink`.

Limits of the reader: 1 GiB unpacked, 64 folders deep. More gives `TOO_BIG`, or cuts
the depth.

## Outside: `SealedFile`

There is no version without encryption.

| Bytes | Field |
|---|---|
| 9 | `GECKORIUM` |
| 1 | version, 1 |
| 4 | rounds of PBKDF2-HMAC-SHA256, now 600 000, big endian |
| 16 | salt |
| 7 | random start of every nonce |
| rest | blocks |

Key: 256 bits from the password. Each block holds 65 536 bytes of the ZIP and a tag of
16 bytes, AES-256-GCM. The last block is shorter or equal. The nonce of a block is the
7 random bytes, the number of the block (4 bytes) and `1` for the last block or `0`.
The whole header is the additional data of every block. So a cut, repeated or moved
block is noticed, and so is a changed header.

A wrong password fails at the first block (`WRONG_PASSWORD`). A later failure is `DAMAGED`.
After the ZIP ends, `SealedStream.drain` reads to the end: only the last block proves
that nothing was cut off. Do not remove this call.

## Rules for changes

1. A new field is optional. The reader gives it a default. No new version.
2. A new kind of data is a new ZIP entry. Old readers skip entries they do not know.
3. Raise `ParcelCodec.VERSION` only when an old reader would do harm with the data.
4. Add the field to `ParcelTest` with a value that is not the default.
5. Update this table.

How to add a kind, in order: a field in `Parcel` (also in `counts` and `only`), one
write and one read function in `ParcelCodec`, reading in `PcTransfer.read` and
`ParcelExport` (Android), writing in `PcTransfer.write` and in the step of
`TransferEngine` that takes a `ParcelReader`.
