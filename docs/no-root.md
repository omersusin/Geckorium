# Using Geckorium without root

Geckorium does not implement rootless direct migration. This page explains why
and lists honest alternatives that work within Android's normal app sandbox.

## Why direct transfer needs root

Android protects each app's private data directory (`/data/user/0/<package>` or
equivalent) with its own UID and file permissions. On modern Android releases,
a normal app cannot read or write another app's browser profile, and scoped
storage does not change that boundary.

- Shizuku started through ADB or wireless debugging runs as UID 2000. It can
  manage some app and package operations, but UID 2000 still cannot read
  `/data/user/0/<package>` profile files. Geckorium detects this mode and keeps
  direct migration disabled.
- Shizuku started with root runs as UID 0 and works like `su`.
- `adb backup` is not a workaround: Android 12 and newer exclude app data from
  `adb backup` for apps targeting Android 12 or later, and Geckorium also sets
  `allowBackup="false"`.
- `run-as` only works for debuggable apps. Release builds of Android browsers
  and Geckorium are not debuggable.
- Wireless debugging, local ADB or an on-device terminal without root does not
  grant access to other apps' private data.

Geckorium therefore shows an access-required state when root or Shizuku root is
unavailable and never pretends that a direct migration succeeded.

## Honest alternatives without root

These options depend on the browser, its version and whether you use the same
account on another device. Check the browser's current export/import
documentation before relying on a workflow.

### Browser sync and built-in import

- Firefox-family browsers can sync bookmarks, history, tabs and logins through
  a Mozilla account on supported builds. Some forks or hardened builds disable
  or limit sync; check the fork's documentation.
- Chromium-family browsers can sync bookmarks, history and other data through a
  Google account or a browser-specific sync service when that build supports
  it. Some de-Googled builds have no sync backend.
- Some browsers offer an in-app import from another installed browser or from
  a file. Availability varies widely on Android and is not guaranteed.

### Desktop browser bridge

A desktop browser can be a useful bridge when both mobile browsers support
sync or file import/export with that desktop:

1. Choose one category at a time, starting with bookmarks or history.
2. On desktop Firefox, use the Library or Bookmarks manager to export
   bookmarks to HTML and back up places data where supported. Avoid exporting
   passwords to CSV unless you need Geckorium's explicit Chrome-family password
   file bridge, keep that file private and delete it after use.
3. On desktop Chrome or Chromium, use Bookmark Manager to export and import
   bookmarks HTML. Check current Google Chrome help for profile export and
   import limits; history and cookies do not have a general mobile export
   button.
4. Move the exported file through your own local connection or storage, then
   import it in the other browser on the device where that browser supports
   file import. Delete temporary export files when finished.
5. Cookies and logged-in sessions generally cannot be transferred through
   bookmark files. Sign in again in the target browser instead.

### Manual extension checklist

If you use extensions, compare the source and target extension lists yourself:

- Record the extension names and versions manually, without copying cookies,
  tokens or extension storage files.
- Search the target browser's supported add-on catalog:
  - Firefox add-ons: `https://addons.mozilla.org/android/`
  - Chrome Web Store: `https://chromewebstore.google.com/`
- Install matching extensions in the target browser from its own store or
  extension manager, then sign in to the extension again.
- Android Chromium browsers may not load desktop extensions at all. Check the
  browser's own extension support before assuming a store match can install.
- Geckorium's cross-engine extension bridge requires root because it reads the
  source extension inventory and private data. Without root, this checklist is
  the honest fallback.

## What Geckorium still does without root

Without root, Geckorium can still show installed browsers, explain engine and
access limitations, open its Help and Support links, preview and copy a
sanitized diagnostic summary, and show the root or Shizuku root setup needed
for direct transfer. It will not read or write browser profiles until root or
Shizuku root is available.

## Related documentation

- Support and community links: `https://omersusin.github.io/support/?from=geckorium`
- Issues: `https://github.com/omersusin/Geckorium/issues`
- Privacy: `PRIVACY.md`
- Contributing: `CONTRIBUTING.md`
