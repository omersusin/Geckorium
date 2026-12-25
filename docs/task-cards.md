# Geckorium next: agent task cards

For the next device/session pass. Work on `geckorium-next`; never run
`git add -A`, never include personal data in logs or commits, and do not touch
legacy `/data/local/tmp/browser_relay` or existing backups without owner
approval.

## CARD-01 — Permission dialog and process death

**Goal:** prove `BUG-01` on a real API 33+ device.

1. Clear app notification-permission preference (or fresh install) and start a
   small transfer. Choose **Allow**; observe whether Android kills/recreates the
   process during the permission grant.
2. Confirm the transfer starts exactly once after grant and reaches a result.
3. Repeat with **Deny/Continue without**, then with dialog cancel/back.
4. Repeat with rotation while the dialog is shown and with process kill in
   `adb shell am kill`.
5. Inspect `geckorium_ui.xml` only for key presence/number of lines, not
   personal values.

**Pass:** no half-start, no duplicate transfer, pending request resumes once
after grant (within 15 min), prompt not shown twice. **Report:** device API,
steps, result, log IDs/counts only.

## CARD-02 — Cromite cookie partition fix

**Goal:** prove new/cleared Cromite keeps imported cookies.

1. On a test Cromite install with no cookies, run a transfer from Firefox/
   Iceraven or Chrome with cookies selected. Open target Cromite once and wait
   for first-run/finish; inspect only cookie row count, not values.
2. Confirm cookie count does not drop to zero and a test site stays signed in.
3. Test a populated Cromite profile and a regular Chrome/Bare target (ensure
   unpartitioned cookies still work there).
4. Test same-engine Chromium→Chromium cookies and cross-engine partitioned
   cookie skip. Check result counts: added/updated/kept newer/expired/invalid/
   partitioned.

**Pass:** target cookie count and login state survive; no values printed.
**Files:** `core/portable/ChromiumCookieStore.kt`, `CookieMover.kt`.

## CARD-03 — Dynamic browser detection

**Goal:** exercise unknown browser paths.

1. Install/use an opaque Chromium fork whose engine is in a shared library
   (`libmonochrome*` or Chromium linker only) and a Gecko fork with
   `libxul.so`; confirm both appear in picker and get correct engine.
2. Verify DuckDuckGo Android is listed as read-only WebView source and can only
   supply cookies; never a target.
3. Pick a generic WebView app manually as source; confirm only cookies move and
   that a WebView-only package with linker marker stays out of target choices.
4. Check a side-by-side unrelated app does not appear from label false hosts.

**Pass:** picker entries and roles match engine behavior; no crash.
**Files:** `BrowserCatalog.kt`, `EngineDetector.kt`, `BrowserPlaces.kt`.

## CARD-04 — Stop, rollback and cleanup safety

**Goal:** prove cancellation and backup boundaries.

1. Start a larger transfer; press Stop during middle and final write phases.
   Confirm target opens with old state restored, journal cleared, history row
   CANCELLED/restored and no temp files left except verified backup.
2. Run Settings cleanup: confirm logs/temp removed while all `backup_*` in
   `/data/local/tmp/geckorium` and legacy `/data/local/tmp/browser_relay`
   remain unchanged (compare names/count, not contents in chat).
3. Restore a backup from History/Result and verify data and permissions.

**Pass:** target restored, backups/legacy untouched, no half-written files.
**Files:** `core/engine/TransferSession.kt`, `core/portable/SafeDbSwap.kt`,
`assets/scripts/{common,rollback,work}.sh`.

## CARD-05 — Pair matrix: Chromium, WebView, CSV, account

**Goal:** close real-device matrix gaps.

- Chromium→Chromium history/bookmarks/tabs/cookies/passwords/addresses.
- WebView source: Maglev history/tabs/bookmarks/cookies; 1DM+ history/tabs/
  cookies; generic WebView cookies only.
- Password CSV: export from a browser to app-selected file, import into Chrome
  family target; verify 30-min in-memory expiry and delete action.
- Gecko same-engine Firefox Account with a disposable test account only;
  Nightly Keystore unseal if available.

**Pass:** each category reports accurate counts and no source/target loss.
**Privacy:** use disposable accounts and synthetic test profiles; never paste
real passwords/cookies.

## CARD-06 — Accessibility, localization, adaptive UI

**Goal:** validate the four-tab shell and design kit.

- Switch EN/TR on every tab and open every sheet; confirm no truncation or
  raw English core messages.
- Set font 200%, width 320dp, landscape, `w600dp` rail and `w840dp`; verify no
  clipped buttons/rows and overlays keep action bars reachable.
- TalkBack: traverse home, transfer switches, run Stop/results, history detail,
  settings; only top overlay focusable.
- Toggle app reduce motion and system animation scale 0; motion helpers snap
  without animation and still update state.
- Check pure black, each accent, wallpaper colors available on Android 12+.

**Pass:** all screens usable; record screenshots/video only with owner data
removed. **Files:** `ui/kit/*`, `ui/shell/*`, `ui/*Fragment.kt`.

## CARD-07 — Shizuku/root performance

**Goal:** measure remaining performance limits honestly.

- Time a large transfer with root `su` and with Shizuku root; compare root
  call count/duration if instrumented without leaking paths/values.
- Check foreground notification progress during long category steps and
  process survival with screen off.
- Note exact limits if Shizuku 600 s timeout or per-file root calls remain.

**Pass:** no ANR/process loss; report times and any timeout failures.
**Files:** `root/RootHelper.kt`, `core/portable/RootFiles.kt`.

## CARD-08 — Signed release and PR merge protocol

1. Keep PR #6 draft until CARDS 01–06 results are recorded.
2. Run PR CI green before any push.
3. Merge to `main` only with explicit owner approval; remember push to `main`
   publishes Nightly only.
4. Do not cut Stable or delete `stable-26000223` / `stable-26000224`.
5. Verify uploaded signed APK version, install over prior signed app and
   checksum/updater flow; keep mapping/artifacts.
