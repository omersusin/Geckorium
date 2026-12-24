# Geckorium privacy statement

Last updated: 2026-12-24

Geckorium is a local-first Android browser data transfer tool. It moves data
directly between installed browsers on your device. It has no accounts, no
analytics, no advertising, no crash reporting and no telemetry SDKs. Browser
data is not uploaded to a Geckorium server or any cloud service.

## Permissions and why they exist

Geckorium declares only these Android permissions:

- `INTERNET`: used only by the optional extension bridge to look up a matching
  Chrome Web Store extension, read store pages and download a CRX for the
  user to install. Migration data never uses this permission.
- `WAKE_LOCK`, `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`:
  keep a long-running transfer or restore alive while you switch apps.
- `POST_NOTIFICATIONS`: requested in context when you start a transfer on
  Android 13+ so the foreground-service notification can show progress.
  Declining does not block migration; the notice may be hidden from the
  notification drawer.

The app sets `android:allowBackup="false"` so Android cloud backup does not
copy app-private settings, history or databases.

## Privileged access

Android protects app-private browser profiles with UID and file permissions.
Direct migration therefore requires root (`su`) or Shizuku started with root
(UID 0). Shizuku started through ADB runs as UID 2000; Geckorium detects that
mode and keeps direct migration disabled. There is no fake ADB, `adb backup` or
`run-as` migration path.

With root access, Geckorium reads and writes the selected source and target
browser profiles for the categories you choose. It creates a target profile
backup before writing and can restore that backup. Browser profiles and the
transfer workspace can contain sensitive data; they stay on the device.

## Trestle import

The optional "Import from Trestle" action uses root access to read the old
Trestle app's private database, shared preferences and locale, plus verified
backup folders under `/data/local/tmp/browser_relay`. The old Trestle app and
its files are not modified or deleted. Imported records are written to
Geckorium's own app-private database and compatible backup locations so old
backups remain restorable. The old app is never uninstalled automatically.

## Local storage and retention

- `geckorium.db`: app-private SQLite database with settings, transfer history
  and small meta markers such as the selected launcher icon and support prompt
  state.
- App-private cache: temporary copies used during conversion and snapshots.
- `/data/local/tmp/geckorium`: root-private workspace containing scripts,
  redacted transfer logs, a journal, pending merge files, extension reports
  and target profile backups. Access requires root.
- Logs and reports are kept for troubleshooting and rollback. Settings provides
  explicit controls to clear logs and temporary files while preserving
  backups, and to delete or prune Geckorium backups. To remove the whole root
  workspace, delete `/data/local/tmp/geckorium` with root after you no longer
  need backups. Uninstalling Geckorium removes its app-private database and
  cache; it does not remove old Trestle data or browser profiles you migrated.

Geckorium does not export logs to shared storage automatically. Copy log,
share report and clipboard actions run only when you tap them, and whatever
you copy or share leaves Geckorium's control at that point.

## Optional extension bridge network destinations

When you choose the optional extension bridge, the app may contact:

- `https://html.duckduckgo.com/html/` to search the Chrome Web Store for an
  extension name.
- `https://chromewebstore.google.com/detail/` and
  `https://chromewebstore.google.com/search/` to read or open store pages.
- `https://clients2.google.com/service/update2/crx` to download a signed CRX
  that you then install yourself after confirmation.

These third-party services receive standard web request data such as your IP
address, user agent and request parameters under their own privacy policies.
Extension names and store queries are sent only when you use this feature.
Geckorium does not send cookies, browser history or account credentials.

## Clipboard, sharing and diagnostics

Clipboard copy and Android share actions are user-triggered. The diagnostic
helper shows a preview of allowlisted technical fields only: app version,
Android release and API level, privileged access mode and, if present, last
transfer engine/route/status. It never includes browser data, raw logs, URLs,
cookies, tokens, emails, account names or personal paths. The GitHub issue form
link contains only short non-sensitive prefill parameters, never logs.

## Community and support links

- GitHub Issues and GitHub repository pages are hosted by GitHub.
- Telegram channel and group are hosted by Telegram.
- The Support Hub at `https://omersusin.github.io/support/` is a static GitHub
  Pages site. It has no analytics, ads, cookies or third-party requests. GitHub
  Pages receives standard web request data under GitHub's privacy statement.
- Payment links such as GitHub Sponsors and Buy Me a Coffee, and public social
  profiles, open third-party sites under their own privacy policies. Geckorium
  does not process payments or receive your payment details.

## Deletion and contact

Clear Geckorium's app storage or uninstall the app to delete its app-private
database and cache. Use root to remove `/data/local/tmp/geckorium` if you also
want to delete transfer logs and backups. Browser profiles are managed by the
browsers themselves; use the browser's own settings or the Geckorium restore
action before uninstalling a browser.

For privacy questions or bug reports, use GitHub Issues
(`https://github.com/omersusin/Geckorium/issues`) or the project Telegram group
(`https://t.me/GeckoriumChat`). Do not include passwords, cookies, tokens,
private URLs or raw personal data in any report.
