# Geckorium feature list

Status: 2026-12-25, `geckorium-next` preview. This describes what the code in
this branch implements; device acceptance items are tracked in
[`gap-list.md`](gap-list.md) and [`task-cards.md`](task-cards.md).

## Interface

- Four top-level tabs: **Home**, **Transfer**, **History**, **Settings**.
- Bottom navigation bar on phones, navigation rail on `w600dp` and wider
  layouts; separate `w600dp` / `w840dp` resources for larger windows.
- Home route card: source and target browsers, a drawn gecko along the route,
  swap button, readiness state, access pill and last transfer shortcut.
- Transfer screen: one switch per category, password consent per pair,
  per-extension switches, preflight counts, backup/free-space check and
  "not possible for this pair" reasons.
- Run screen: live phase/progress, animated transfer map, cancellable Stop with
  rollback, result counts, category rows and technical log sheet.
- History: search, status filters, extension decisions, result details,
  open-tab list, log view and restore action.
- Settings: theme mode, language, six mineral accents or Android 12+ wallpaper
  colours, pure-black dark theme, haptic level, reduce motion, slide-to-start,
  backups page, launcher icon picker, diagnostics, Support Hub links, Trestle
  import and updater (standard flavor only).
- In-code design kit: 24 morphing Material shapes, eight tones (six mineral plus
  neutral and danger), spatial/effect motion springs, haptics, rows, grouped
  lists, edge fades, sheets, rolling numbers, transfer map and accessible
  headers.

## Transfer engine

- One Kotlin engine for every browser pair, with shell scripts limited to
  file copy, backup, stop and rollback operations.
- Categories:
  - History and bookmarks (merged; existing target rows stay).
  - Open tabs (added to target tabs; target's own tabs preserved; visit dates
    repaired where supported).
  - Cookies and website sessions (merged with target-newer protection; encrypted
    values converted where supported; partitioned cookies kept inside one
    engine).
  - Passwords (same and cross-engine conversion where the browser keeps local
    logins; CSV file bridge for Google Password Manager targets; 30-minute
    in-memory password expiry).
  - Addresses and form entries.
  - Extensions (same-engine program/settings/registration; Gecko to Chromium
    known settings bridge plus store links; Chromium to Gecko store links;
    target extension UI checked).
  - Browser settings (same engine only).
  - Firefox Account (same Gecko only; real account still needs device proof).
- Target-first safety: validates package, creates a verified target backup and
  journal, writes through private copies and atomic swaps, restores backup on
  failure/cancel where possible, keeps backups in
  `/data/local/tmp/geckorium/backup_*`, and never touches legacy
  `/data/local/tmp/browser_relay/backup_*`.
- Backup manifests (`GECKORIUM_BACKUP_V2`, with legacy Trestle V2 recognition)
  validate counts, 64-bit byte totals, SHA-256 payloads, path traversal,
  symlinks and package ownership.

## Browser support and detection

- Catalog: Gecko (Firefox family, Iceraven, Sideraven, Waterfox, Tor, Mull,
  Fennec, Focus/Klar, WebLibre, IceCat, Clint, NicoFox) and Chromium (Chrome
  family, Bare, Brave, Kiwi, Vivaldi, Edge, Opera, Samsung Internet, Yandex,
  Mi, UC, Quark, Helium, Cromite, Bromite).
- Dynamic detection: web-link package query, APK/split/shared-library marker
  scan for Gecko and Chromium libraries (`libxul`, `libmozglue`, `libchrome`,
  `libmonochrome*`, Chromium Android linker, `libwebviewchromium`), package
  label/name hints, and profile evidence fallback during transfers.
- DuckDuckGo Android is a read-only WebView source, not a Chromium profile.
- Read-only WebView sources: Maglev, 1DM+ explicit adapters; generic WebView
  probe supported for manual selection and cookie extraction.

## Localization and accessibility

- English and Turkish resource keys at parity; new core messages use localized
  string lookup.
- Content descriptions, live-region progress, accessibility headings and
  overlay focus isolation; reduced-motion setting respected by motion helpers.
- Dynamic-text / large-font and tablet layouts exist in resources; real-device
  200% and TalkBack acceptance still open.

## Privacy, storage and updates

- Local-first: no analytics, ads, crash reporting or telemetry SDKs.
- Migration and extension inventory perform no network requests.
- Standard GitHub builds only: HTTPS-only in-app updater with bounded redirects,
  strict GitHub host allowlist, checksum/digest/size verification and
  certificate checks; install permissions exist only in that flavor.
- F-Droid flavor contains no updater classes, UI or install permissions.
- `INTERNET` is in both flavors for "Send" and "Receive". A test checks that no
  other code opens a connection.
- Settings cleanup removes only Geckorium logs/temp files and preserves all
  backups and legacy Trestle data. Diagnostics include only allowlisted
  technical fields, never raw logs, browser data, URLs or cookies.
