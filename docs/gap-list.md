# Geckorium remaining gaps

Updated: 2026-12-25 on `geckorium-next` (preview, not merged to `main`).
Only evidence-backed gaps are listed; see [`audit-report.md`](audit-report.md)
for what changed and [`task-cards.md`](task-cards.md) for executable checks.

## Code follow-ups completed in this pass

- Cromite cookie partition key for new/cleared profiles.
- Shared-library / Monochrome / Chromium-linker detection plus DuckDuckGo
  WebView classification.
- Website-data copy restricted to `http`/`https` website origins.
- Pending transfer persistence across notification-permission process death.
- Internet permission isolated to the standard updater flavor.
- Rollback shell test made independent of a root-owned `chown` in CI.

## Open device and runtime gaps

| ID | Gap | Why open | Acceptance evidence needed |
| --- | --- | --- | --- |
| R-01 | Permission grant/deny/cancel and process death | JVM/shell tests cannot simulate Android permission dialog killing the process | On API 33+ device: grant kills/recreates process, pending request resumes once; deny continues without notification; no duplicate start; prompt shown once |
| R-02 | Cromite cookie fix on device | Unit tests cover key policy and existing heuristics, not real Cromite 153 startup deletion | Transfer to a new/cleared Cromite profile, open Cromite, confirm cookies survive; also verify Chrome/Bare unaffected and partitioned cookies skipped cross-engine |
| R-03 | Dynamic detection of unknown browsers | Marker tests are pure; no real unknown shared-library APK in CI | Install an opaque Chromium/Gecko fork, check picker classification and target/profile selection; test WebView-only app remains source-only |
| R-04 | Stop mid-transfer and rollback | Shell rollback tests pass, but no real in-flight cancellation on device | Start large transfer, press Stop at write tab restore/finalize; target restored from verified backup, no half files, history row shows cancelled/restored |
| R-05 | Chromium→Chromium, WebView→target, CSV passwords | Engine code exists; real-device matrix incomplete | Device runs for Chromium target/source, Maglev/1DM+/generic WebView cookie source, CSV import/export to Chrome-family target |
| R-06 | Firefox Account and Nightly sealed password key | No real account/Keystore path test | Signed-in Gecko same-engine account transfer and Nightly sealed-key unlock on device |
| R-07 | Turkish, large text, tablet, TalkBack, reduced motion | Resources exist; visual/accessibility acceptance not done on device | Locale switch EN/TR across screens; 200% font; 320dp and `w600dp` rail; TalkBack traversal/focus; reduced-motion toggle and system animation scale 0 |
| R-08 | Shizuku and long transfer progress | Root helper still spawns one `su` per call; Shizuku 600 s limit and no live progress | Device run with Shizuku root, large profile > backup/transfer threshold; measure duration and progress feedback |
| R-09 | Trestle legacy backup safety and restore | Code reads legacy backups read-only, but final device proof pending | Verify old `/data/local/tmp/browser_relay` backups unchanged after import/cleanup/rollback; restore a verified legacy backup on device |
| R-10 | Signed release update | PR CI uses ephemeral signing; device update path needs real signed APK | Install signed Nightly upgrade, switch channel, verify checksum/redirect path and rollback-safe failure |

## Deferred/unchanged scope

- Merge to `main` was explicitly approved by the owner on 2026-12-25 after
  backing up `main` to Download; CI publishes Nightly only. Device checks above
  remain open post-merge validation work.
- Do not cut a Stable release or delete existing `stable-26000223` /
  `stable-26000224` artifacts without explicit owner action.
- Older R6/SP4/SP5/SP6 toolchain and hardening items remain deferred as recorded
  in the prior audit notebook.
