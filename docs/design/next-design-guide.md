# Geckorium Next design guide and preview gallery

Status: 2026-12-25 preview. The approved visual foundation remains
[`design-system.md`](design-system.md); this guide records the four-tab shell
and design kit that implement it.

## Direction

**Mineral transfer desk:** calm cool-mineral surfaces, factual labels, one
decisive action per screen, short reversible states and a gecko route actor
that explains progress without decoration overload. Informational hierarchy is
carried by surface roles and spacing first; colour is a secondary cue paired
with icon/text.

## Navigation and adaptive layout

- Four top-level destinations: **Home**, **Transfer**, **History**, **Settings**.
- Phone: bottom navigation bar with labeled destinations.
- `w600dp` and wider: navigation rail (`layout-w600dp/activity_main.xml`);
  `layout-w600dp/fragment_run.xml` and `values-w600dp` / `values-w840dp`
  adjust content width and spacing.
- Run, picker, extension list and detail screens are overlays above the tab
  stack. Only the top overlay is exposed to accessibility and focus; back
  closes it and returns to the previous tab.
- Insets are applied at the shell and scrolling content; IME hides the phone
  bar instead of covering actions.

## Visual system in this branch

- **Color roles:** existing Mineral `md_*` light/dark roles stay intact.
  Additional tonal pairs in `colors.xml`: malachite, azurite, citrine,
  rhodonite, amethyst, aquamarine, plus neutral and danger.
- **Accent choices (`Feel.kt`):** six mineral accents or wallpaper colours on
  Android 12+ (`DynamicColors`), persisted in SQLite and cached for startup.
- **Theme:** light/dark/system, optional pure-black dark overlay.
- **Typography:** system Roboto and Roboto Condensed; title/body tokens follow
  the existing design system. Metadata is at least body-small, with 11sp
  limited to short badges/chips.
- **Shape vocabulary (`KitShape.kt`):** 24 Material shapes (circle, square,
  slanted, pill, cookie variants, clover, sunny, soft burst/boom, pentagon,
  gem, diamond, arch, puffy, ghostish, clam shell, flower, bun, heart).
  Shapes morph with spatial springs; they are a shared kit vocabulary, not
  per-screen decoration.
- **Motion (`Motion.kt`):** spatial springs (FAST/DEFAULT/SLOW), effect fades,
  entrance rise with stagger capped to six items, mask/back-gesture feedback;
  all helpers short-circuit to the end state when system animation scale is off
  or **Reduce motion** is enabled.
- **Haptics (`Haptics.kt`):** select/confirm/reject/threshold/arrive events,
  configurable level in Settings.
- **Components:** `RowView`, `GroupedList`, `ColumnLayout`, `ScreenHeader`,
  `ShapeIconView`, `BrowserIconView`, `RollingNumberView`, `SlideToStartView`,
  `TransferMapView`, `EdgeFade`, shared sheets.

## Screen intent

- **Home:** answer "from where to where, and what is the next useful step?"
  Route hero shows source/target and gecko position; access state and pending
  recovery are visible without searching menus.
- **Transfer:** answer "what will move, what is not possible, and why can I not
  start yet?" Category switches, counts, extension sub-list and preflight
  checks appear before Start. Password switch requires explicit pair consent.
- **Run:** show real progress and allow safe cancellation. The map shows
  category stations; the result view separates completed category counts from
  notes and provides log/restore actions.
- **History:** searchable list grouped by time/status, detail sheet with result
  counts, extension decisions, per-category tallies and restore action.
- **Settings:** calm grouped rows for appearance, behavior, language, icon,
  backups, Trestle import, diagnostics, support and (standard builds) updater.

## Preview gallery

These images are from the 2026-12-25 emulator preview kit, not final real-phone
acceptance evidence.

![Overview](preview/overview.png)

![Home](preview/home.png)

![Transfer](preview/transfer.png)

![Transfer details](preview/transfer2.png)

![History](preview/history.png)

![Settings](preview/settings.png)

## Acceptance notes

- Preserve the mineral palette, shape vocabulary and motion reductions unless
  explicitly redesigned.
- Check every screen at 320dp width, 200% font, landscape/tablet rail,
  TalkBack, reduced motion and both themes. Those device checks remain open in
  [`../task-cards.md`](../task-cards.md).
