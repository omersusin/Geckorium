# Geckorium privacy statement

Last updated: 2026-12-29

Geckorium is a local-first tool that moves browser data on Android, Windows, macOS
and Linux. It moves data directly between installed browsers on your device. It has no accounts, no
analytics, no advertising, no crash reporting and no telemetry SDKs. Browser
data is not uploaded to a Geckorium server or any cloud service.

## Permissions and why they exist

On Android, Geckorium declares only these permissions:

- `INTERNET` and `CHANGE_WIFI_MULTICAST_STATE`: used while a "Send" or
  "Receive" screen is open, for a direct connection to a device that you choose
  in the same network (see below). In standard GitHub builds `INTERNET` is also
  used when you check for app updates or enable the optional automatic updater.
  The `fdroid` flavor has no updater code and never contacts the internet.
  Migration, extension inventory and store links do not use this permission;
  store links are opened by the browser you tap them in.
- `WAKE_LOCK`, `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`:
  keep a long-running transfer or restore alive while you switch apps.
- `POST_NOTIFICATIONS`: requested in context when you start a transfer on
  Android 13+ so the foreground-service notification can show progress.
  Declining does not block migration; the notice may be hidden from the
  notification drawer.
- `REQUEST_INSTALL_PACKAGES` and `UPDATE_PACKAGES_WITHOUT_USER_ACTION`
  (standard GitHub builds only; absent from the `fdroid` flavor): used only
  when you choose to install a verified in-app update. Android still controls
  the install permission through "Allow app installs" and the system package
  installer; Geckorium never installs anything without a verified SHA-256
  checksum and matching signing certificate.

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

## On a computer

Geckorium runs with your own rights and reads only the profile folders of browsers.
It makes no connection to the internet. It keeps backups, a history without content and
the detailed logs in its own folder: `%LOCALAPPDATA%\Geckorium`,
`~/.local/share/geckorium` or `~/Library/Application Support/Geckorium`. Backups hold the
old browser files as the browser had them. "Delete" in the history removes one transfer with its backup. Deleting this
folder removes everything.

An exported `.geckorium` file is always encrypted with a password. A `.csv` file with
passwords is not: delete it after the import.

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
- `shared_prefs/geckorium_ui.xml`: startup UI cache and, while a transfer waits
  for the notification permission dialog, a short-lived description of that
  pending transfer (browser packages, selected categories and extension names;
  no passwords or cookies).
- App-private updater preferences/cache (standard GitHub builds only):
  `shared_prefs/updater_prefs.xml`, `shared_prefs/updater_cache.xml`: selected
  channel, opt-in automatic check setting, cached GitHub Release ETag/body/
  timestamp per channel, pending update versionCode/channel/session metadata
  and last install result. A downloaded update APK is stored temporarily in
  the app-private cache under `cache/updater/` and removed after successful
  install or recovery.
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

## Extension links and website data

Extension inventory and matching use the bundled `extension_ids.tsv` file and
the selected browsers' local profiles only. The app does not send extension
names or queries to a search engine, the Chrome Web Store or a CRX download
service. Store-page links are opened in the browser you choose when you tap
them; that browser contacts the store under its own privacy policy. Website
site-data copy is limited to `http` and `https` website origins and excludes
extension and internal browser origins.

## Sending to another device

Nothing is sent until you choose what to send, choose the device and confirm on
both devices that they show the same six-digit code.

- The connection goes directly from one device to the other. There is no server.
- The data is encrypted with a key that exists only for this one connection.
- While "Receive" is open, the device answers other Geckorium apps in the same
  network with its name, its system and a port. Otherwise it stays silent.
- What was read or received waits in memory for at most 30 minutes and is
  forgotten when you leave the screen.
- A saved `.geckorium` file is encrypted. Its password is shown once and not
  stored.

## Optional in-app updater network destinations (standard GitHub builds)

The `fdroid` flavor has no updater or updater permissions. When you check for
updates, enable the opt-in 12-hour automatic check, or download an update,
Geckorium contacts GitHub directly without any account, token or analytics:

- `https://api.github.com/repos/omersusin/Geckorium/releases/latest` (Stable)
  or `https://api.github.com/repos/omersusin/Geckorium/releases/tags/nightly`
  (Nightly) to read release metadata and asset digests, with ETag caching.
- `https://github.com/omersusin/Geckorium/releases/download/...` and GitHub's
  release asset redirect hosts (`*.githubusercontent.com`) to download
  `SHA256SUMS.txt` and the raw update APK over HTTPS.

GitHub receives standard request data such as IP address and user agent under
its own privacy statement. No cookies, browser data or device identifiers are
sent. The app stores the release metadata cache and pending update state only
on the device.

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
