# Geckorium design system and icon concepts (approved)

> **Since 2026-12-29 the look is described in [`next-design-guide.md`](next-design-guide.md).**
> The owner rejected the Material Expressive look. Sections 3 to 7 of this file (Mineral
> palette, type, shapes, springs, components) are history. Still valid: section 8
> (accessibility) and section 9 (the approved launcher icons).

Status: approved by the owner on 2026-12-24 (R2 gate passed). Default icon
concept selected: Original Geckorium monogram. R3 and R4 code contracts have
landed with green CI (see `docs/implementation-plan.md`); Phase 6 four-tab UI
has not started and final device exercises remain in R8. Visual concept sheet:
`docs/design/icon-concepts.png`. Icon layer sources:
`docs/design/icons/icon-<concept>-{background,foreground,monochrome}.svg`.
Research plan and source ledger: `docs/design/research-plan.json`.

## 1. Design intent

Geckorium is a local-first browser transfer utility. The user is usually on a
phone, switching browsers once in a while, holding sensitive history, tabs and
sessions. The first job is to confirm the two browsers and what will move. The
critical failure is starting an unsafe or ambiguous transfer.

Direction: **Mineral Transfer Desk**. A calm, instrument-like utility with cool
mineral surfaces, clear tonal grouping, one decisive primary action and a short
reversible state story. It should feel precise and trustworthy rather than
cloud-marketing, cute, nostalgic or decorative.

**My design decision (not in M3):** reject the old warm paper, ink, burnt
orange and sage language completely, including serif hero headlines, monospace
eyebrow labels, ticket/perforation motifs and decorative gradients. Also reject
generic blue-and-white SaaS, glassmorphism, near-black plus a single acid
green, card-soup layouts, fake metrics, confetti and full-width slide
transitions.

## 2. Research and skill application

Skill Radar discovery was run with generic domain words only. The resulting
brief passed `design.py check` as `ready` with three distinct directions:

- `manifest-desk` (chosen): route header first, grouped manifest, docked primary
  action, result/recovery in the same flow.
- `category-wizard` (rejected): starts with category grid and hides the route
  across several full-screen steps.
- `browser-tray` (rejected): browser card grid plus nested filter sheet and FAB
  increases gestures and error cost on a phone.

Opened sources and what changed:

- Behance, Flashsend UI/UX study case:
  `https://www.behance.net/gallery/223211241/Flashsend-File-Transfer-Service-UIUX-Study-Case`
  - Downloaded and inspected the published frames. Kept the selected-files
    summary before commit and the bottom-anchored primary action; rejected the
    generic blue-white SaaS palette and dense desktop grid.
- Dribbble, TransferPro by Taqwah:
  `https://dribbble.com/shots/27784363-TransferPro-File-Transfer-Cloud-Storage-Mobile-App-by-Taqwah`
  - Dribbble returned a bot challenge; the same shot frames were verified via
    `https://me.muz.li/taqwah/transferpro-file-transfer-cloud-storage-mobile-app-ui-design-2`.
  - Kept immediate transfer state, progress and recent runs; rejected mountain
    glassmorphism, rainbow arc, glow and orange-green gradient CTA.
- Google Android Help, Quick Share flow:
  `https://support.google.com/android/answer/9286773?hl=en`
  - Kept explicit target choice, acceptance, background progress with cancel or
    return, and time-bounded modes; removed any cloud/account implication.
- Android adaptive icon documentation:
  `https://developer.android.com/develop/ui/views/launch/icon_design_adaptive`
  - Confirmed 108dp layers, 66dp centered safe zone, 48dp minimum mark, no
    masks/shadows, outer 18dp reserved, separate monochrome layer for API 33+
    user theming.

Installed and applied skills (owner approved installation; pinned sources and
audit notes live in each installed skill's `SOURCE.md` under
`~/.config/opencode/skills/`):

| Skill | Source / pin | Applied to this proposal |
|---|---|---|
| `m3-expressive` | installed | Exact tokens for color roles, type scale, emphasized swaps, corner scale, spacing, elevation, states, springs and transitions; marked non-M3 choices below. |
| `frontend-design` | installed | Distinct mineral palette, type-led hierarchy, copy discipline and anti-generic review. |
| `skill-radar` | installed | Discovery, source inspection, three-direction plan and `design.py check`. |
| `ui-ux-pro-max` | nextlevelbuilder/ui-ux-pro-max-skill `96cb393` | Read design-system output and pro-rules; applied 48dp/8dp touch rules, multi-step progress, recovery, dark parity and focus. Rejected its generic Inter, `#2563EB` and `#D97706` flat-design default and Google Fonts links because Geckorium is offline and uses system fonts. |
| `ui-ux-motion` | CataragaMihai/ui-ux-agent `ea4321e` | Frequency gate, product-surface dial 1-2, interruptible sheets, spring vs effect split, reduced-motion variants. |
| `design-motion-principles` | kylezantos/design-motion-principles `4a9ca87` | Mobile weighting (Jakub primary, Emil secondary), mandatory reduced-motion/accessibility checklist, AI-slop motion audit criteria. |
| `ui-ux`, `animate`, `emil-design-eng`, `apple-design`, `make-interfaces-feel-better` | CataragaMihai/ui-ux-agent `ea4321e` | Supporting rules read for press feedback, sheet/drag interruption, elevation and touch polish. |

The official `ui-ux-pro-max` package contains local Python search scripts and
CSV/JSON catalogs. Skill Radar's automatic installer correctly refused
code-bearing/multi-file packages; after owner approval the pinned copies were
manually installed, runtime scripts were inspected (local CSV search only, no
network, subprocess or credential access) and `scripts/tests` was excluded.

## 3. Color system

**From M3:** use color roles in their intended pairs, never raw hex in
components; containers are fills only; text/icons use paired `on *` roles;
contrast minimums are 3:1 large text/graphics and 4.5:1 small text; error roles
stay accessible in both themes; 32% scrim; state layers 0.08 hover, 0.10
focus, 0.10 pressed, 0.16 dragged; disabled labels/icons 0.38 opacity and
disabled containers 0.10-0.12.

**My design decision (not in M3):** the Mineral palette below. It is a static
light/dark scheme, verified separately in both themes. Teal carries primary
actions, iris carries selection/navigation, lime is a small attention accent
and never a large text background.

### Light roles

| Role | Hex | Role | Hex |
|---|---|---|---|
| primary | `#006A62` | primary container | `#9BF2E7` |
| on primary | `#FFFFFF` | on primary container | `#00201D` |
| secondary | `#565E8A` | secondary container | `#DDE1FF` |
| on secondary | `#FFFFFF` | on secondary container | `#131A43` |
| tertiary | `#596800` | tertiary container | `#DDEB7A` |
| on tertiary | `#FFFFFF` | on tertiary container | `#1A1D00` |
| error | `#BA1A1A` | error container | `#FFDAD6` |
| on error | `#FFFFFF` | on error container | `#410002` |
| surface | `#F6FAF8` | on surface | `#141C1A` |
| surface variant | `#D9E5E1` | on surface variant | `#3D4946` |
| surface container lowest | `#FFFFFF` | surface container low | `#EFF5F2` |
| surface container | `#E9F0ED` | surface container high | `#E3EAE7` |
| surface container highest | `#DDE4E1` | outline | `#6D7975` |
| outline variant | `#BDC9C4` | inverse surface | `#293230` |
| inverse on surface | `#EBF2EF` | inverse primary | `#7ED9CE` |

### Dark roles

| Role | Hex | Role | Hex |
|---|---|---|---|
| primary | `#7ED9CE` | primary container | `#005049` |
| on primary | `#003731` | on primary container | `#9BF2E7` |
| secondary | `#BFC4F0` | secondary container | `#3F4670` |
| on secondary | `#282E58` | on secondary container | `#DDE1FF` |
| tertiary | `#C1CE66` | tertiary container | `#444F00` |
| on tertiary | `#2D3500` | on tertiary container | `#DDEB7A` |
| error | `#FFB4AB` | error container | `#93000A` |
| on error | `#690005` | on error container | `#FFDAD6` |
| surface | `#0E1513` | on surface | `#DDE5E1` |
| surface variant | `#3D4946` | on surface variant | `#BDC9C4` |
| surface container lowest | `#090F0E` | surface container low | `#161D1B` |
| surface container | `#1A211F` | surface container high | `#242C2A` |
| surface container highest | `#2F3735` | outline | `#87938F` |
| outline variant | `#3D4946` | inverse surface | `#DDE5E1` |
| inverse on surface | `#293230` | inverse primary | `#006A62` |

Measured contrast pairs (WCAG):

| Pair | Light | Dark |
|---|---:|---:|
| on surface / surface | 16.48 | 14.42 |
| on surface variant / surface | 8.91 | 10.85 |
| on primary / primary | 6.49 | 7.99 |
| on primary container / primary container | 13.27 | 7.24 |
| on secondary / secondary | 6.24 | 7.63 |
| on secondary container / secondary container | 12.96 | 7.02 |
| on tertiary / tertiary | 6.17 | 7.58 |
| on tertiary container / tertiary container | 13.31 | 6.87 |
| on error / error | 6.46 | 7.72 |
| on error container / error container | 13.26 | 7.24 |
| primary / surface | 6.16 | 11.19 |
| outline / surface | 4.30 | 5.81 |

Surface mapping: body `surface`; navigation bar/rail and top bar `surface
container`; grouped cards and modal bottom sheet `surface container low`;
selected/expanded containers `surface container`; dialogs `surface container
high`; filled text fields `surface container highest`; inverse snackbar
`inverse surface` / `inverse on surface` / `inverse primary`. Containers are
tone-based, never elevation-derived; do not reintroduce surface tint or
gradients.

Status mapping (always paired with icon and text, never color alone): success
uses `primary container` / `on primary container` with a check icon; partial
or caution uses `tertiary container` / `on tertiary container` with a warning
icon; error/rollback-incomplete uses `error container` / `on error container`
with an error icon; neutral information uses `surface container high` /
`on surface`.

## 4. Typography

**From M3:** baseline and emphasized type sets share size and line height;
only weight and tracking change. Use baseline normally and emphasize only
selection, primary actions, key state changes and rare hero headlines. Text
contrast is 4.5:1 small and 3:1 large.

**My design decision (not in M3):** use Android system families only so the
app stays offline and small, with no bundled or network fonts. Brand slot:
`sans-serif-condensed` (Roboto Condensed) for display/headline/title large.
Plain slot: `sans-serif` (Roboto) for title medium/small, body and labels.
Tabular figures (`tnum`) for counts, sizes and timers.

| Token | Baseline | Emphasized | Family | Use |
|---|---|---|---|---|
| Display small | 36/44sp, 0 tracking, Regular | Medium | Brand | Rare success/result hero only |
| Headline medium | 28/36sp, 0 tracking, Regular | Medium | Brand | Screen title |
| Headline small | 24/32sp, 0 tracking, Regular | Medium | Brand | Dialog/sheet title |
| Title large | 22/28sp, 0 tracking, Regular | Medium | Brand | Major section |
| Title medium | 16/24sp, 0.2sp tracking, Medium | Bold, 0.15sp | Plain | Card title, selected row |
| Body large | 16/24sp, 0.5sp tracking, Regular | Medium, 0.15sp | Plain | Primary body, review rows |
| Body medium | 14/20sp, 0.2sp tracking, Regular | Medium, 0.25sp | Plain | Secondary copy, metadata |
| Body small | 12/16sp, 0.4sp tracking, Regular | Medium | Plain | Dense supporting copy |
| Label large | 14/20sp, 0.1sp tracking, Medium | Bold | Plain | Button labels |
| Label medium | 12/16sp, 0.5sp tracking, Medium | Bold | Plain | Navigation labels, chips |
| Label small | 11/16sp, 0.5sp tracking, Medium | Bold | Plain | Badges and compact status; never long body |

Emphasized usage: primary CTA button label, selected navigation/list row,
success result headline (display small), selected filter chip, and warning
badge. Do not emphasize every heading or body block. Use sentence case; avoid
all-caps eyebrows and wide tracking. Keep body line length 40-60 characters
(under 80 maximum), allow natural wrapping, and never fix text container
heights that clip at large font scale.

## 5. Spacing, shape, elevation and layout

### Spacing

**From M3:** 8dp base unit with nested 2/4/6/10dp units; 4dp padding
increments; List component tokens supply 16dp leading/trailing space, 12dp
item-between space and 10dp top/bottom item space; breakpoint margins are 16dp
compact and 24dp medium+; pane spacer 24dp.

Product tokens: `space-0 0`, `space-2 2dp`, `space-4 4dp`, `space-6 6dp`,
`space-8 8dp`, `space-10 10dp`, `space-12 12dp`, `space-16 16dp`,
`space-24 24dp`, `space-32 32dp`, `space-40 40dp`, `space-48 48dp`,
`space-56 56dp`, `space-64 64dp`, `space-72 72dp`.

**My design decision (not in M3):** standard card padding 16dp, stack gap 12dp,
section gap 24dp, compact bottom-bar content inset includes navigation-bar and
IME insets, and readable single-column content is capped at 640dp and centered.
Expandable Home sections keep body text below 80 characters per line.

### Shape

**From M3:** 10-step corner scale `0 / 4 / 8 / 12 / 16 / 20 / 28 / 32 / 48dp /
full`; nested corner rule `inner radius = outer radius - padding`; sheets and
dialogs use 28dp corners; buttons default full; chips default 8dp; filled
cards default 12dp in component tokens.

**My design decision (not in M3):** product mapping below. It deliberately
uses full-shape primary buttons and 16dp group cards instead of the rejected
legacy 16dp buttons and 20dp cards.

| Step | Value | Product use |
|---|---|---|
| none | 0dp | Dividers, full-bleed regions |
| xs | 4dp | Small inline blocks |
| sm | 8dp | Chips, inner nested elements |
| md | 12dp | Inputs, small controls |
| lg | 16dp | Group cards, list groupings |
| xl | 20dp | Large inset containers |
| 2xl | 28dp | Sheets (top), dialogs, result hero |
| 3xl | 32dp | Large expressive containers |
| 4xl | 48dp | Rare expressive media |
| full | pill/circle | Primary buttons, icon buttons, nav indicators |

Nesting examples: 16dp card with 8dp padding uses 8dp inner child radius;
28dp sheet with 16dp padding uses 12dp inner radius. Never reuse a parent
radius on its child. No cut-corner containers around text-heavy content.

### Elevation and surfaces

**From M3:** six levels: level 0 `0dp`, level 1 `1dp`, level 2 `3dp`, level 3
`6dp`, level 4 `8dp`, level 5 `12dp`. Tonal surface roles are the default
separation; shadows only when tonal separation is insufficient; scrim is 32%.
Resting component levels: filled/outlined cards, buttons, lists and navigation
rail level 0; modal bottom sheet level 1; navigation bar level 2; dialog and
FAB level 3.

Use tonal grouping in this order: `surface` body, `surface container low`
grouped cards and bottom sheet, `surface container` navigation/top bars and
selected groups, `surface container high` dialogs, `surface container highest`
filled inputs. Avoid nested cards deeper than two levels; use dividers or
spacing inside cards instead.

### Layout and adaptive behavior

**From M3:** breakpoints compact `<600dp`, medium `600-839dp`, expanded
`840-1199dp`, large `1200-1599dp`, extra-large `>=1600dp`. Compact uses
navigation bar; medium and expanded use navigation rail. Compact body margin
16dp; medium+ margin 24dp; pane spacer 24dp. Navigation bar container 64dp
height, 24dp icons; collapsed rail 80dp width, optional expanded rail
220-360dp width; 48x48dp minimum targets.

Product layout:

- Four top-level destinations: Home, Transfer, History, Settings. Compact:
  64dp bottom navigation bar with visible labels and active indicator. Medium
  and expanded: collapsed 80dp rail with visible labels. Large/extra-large may
  expand the rail to 240-320dp; never hide labels entirely.
- Compact and medium: single pane unless Settings/History benefits from a
  low-density two-pane at medium; Transfer always stays single-focus.
- Expanded and larger: two-pane History (list + selected run detail) and
  Settings (section list + detail); Home and Transfer keep a single focus
  column capped at 640dp. Extra-large may use a third pane only if kept to
  navigation + list + detail, never more than three.
- Active destination: filled icon, pill indicator in `secondary container` /
  `on secondary container`, emphasized label; unselected outline icon and
  baseline label. Selection is never conveyed by color alone.
- All screens apply window insets to bars and docked actions; backgrounds may
  extend edge-to-edge, interactive content never sits under status bar,
  gesture bar, display cutout or IME.

## 6. Motion language

**From M3:** choose one scheme at product level. Geckorium uses the Expressive
scheme, with Standard values documented for fallback. Spatial properties
(position, size, rotation, shape) use spatial springs; effects (color, opacity)
use effects springs with damping 1.0 and never overshoot. Most motion uses the
default speed; small components use fast; full-screen transitions use slow.
The published spring token values in `tokens.md` are:

| Scheme / style | Default | Fast | Slow |
|---|---|---|---|
| Expressive spatial | damping 0.8 / stiffness 380 | 0.6 / 800 | 0.8 / 200 |
| Expressive effects | 1.0 / 1600 | 1.0 / 3800 | 1.0 / 800 |
| Standard spatial | 0.9 / 700 | 0.9 / 1400 | 0.9 / 300 |
| Standard effects | 1.0 / 1600 | 1.0 / 3800 | 1.0 / 800 |

Fallback web/XML curves from `tokens.md` (use only when a spring API is not
available; never hand-author new durations): expressive fast spatial
`350ms cubic-bezier(0.42,1.67,0.21,0.90)`, default spatial
`500ms cubic-bezier(0.38,1.21,0.22,1.00)`, slow spatial
`650ms cubic-bezier(0.39,1.29,0.35,0.98)`; expressive fast effects `150ms
cubic-bezier(0.31,0.94,0.34,1.00)`, default effects `200ms
cubic-bezier(0.34,0.80,0.34,1.00)`, slow effects `300ms
cubic-bezier(0.34,0.88,0.34,1.00)`.

M3 transitions still use the legacy easing/duration system: use platform
forward/back defaults for hierarchical screens, fade-through for top-level
destinations, and enter longer than exit (`Emphasized decelerate` 400ms enter
vs `Emphasized accelerate` 200ms exit; `Standard` 300ms begin/end). The legacy
easing set is `emphasized (0.2,0,0,1)`, `emphasized decelerate (0.05,0.7,0.1,1)`,
`emphasized accelerate (0.3,0,0.8,0.15)`, `standard (0.2,0,0,1)`, `standard
decelerate (0,0,0,1)`, `standard accelerate (0.3,0,1,1)`.

Product motion spec (frequencies decide whether motion exists at all):

| Interaction | Frequency / purpose | Motion |
|---|---|---|
| Bottom-tab switch | Daily, 100+ taps, state | No content slide; instant content swap; active indicator uses fast spatial spring; icon fill/label swap uses fast effects spring. |
| Primary/secondary button press | Frequent, feedback | Ripple/state layer appears on press; state layer opacity pressed 0.10; no geometry bounce. Effects spring for color if animated; input never waits. |
| Modal bottom sheet (support prompt/recovery) | Occasional, modal state | Default spatial spring for translate, default effects for 32% scrim; 28dp top corners, level 1 elevation, 32x4dp drag handle, 1:1 drag with velocity handoff, dismissible at any point. |
| Result completion seal | Rare, one hero moment | One spatial default spring landing of check/seal; default effects for color; no confetti, no loop. This is the only per-transfer hero moment. |
| Progress / running transfer | Occasional, comprehension | Real phase progress tied to script events; determinate linear progress updates immediately; indeterminate Material progress only when total is unknown; no fake timers. |
| Error / partial reveal | Occasional, comprehension | Short effects crossfade into error/partial status with icon + text; no shake or flashing; recovery action is primary. |
| History list load | Daily, state | No stagger; content appears with immediate layout or short effects fade under 150ms; focus stays stable. |
| Top-level destination change | Frequent, orientation | Fade-through only (no lateral slide); reduced-motion uses instant swap. |

Only two expressive moments may exist in the whole product: result completion
seal and (optionally) one first-run Home empty-state settle. Everything else is
feedback or comprehension, not decoration.

**My design decision (not in M3):** Android Views implementation uses
`SpringAnimation`/`SpringForce` tokens where available and the sanctioned
duration/curve fallback otherwise; the implementation must not add a library
without CI proof. Drag dismissal follows the gestures rule (1:1 tracking,
velocity handoff, interruptible). Haptics: light tick on tab/selection and
warning, confirmation tick on completion only when system touch feedback is
enabled; no continuous haptics, no vibration on typing/progress. For reduced
motion (system animator duration scale 0 or animators disabled): disable
spatial overshoot, shape morph, parallax, looping/shimmer and hero springs;
snap sheets/dialogs and screen changes without travel; retain at most 120ms
opacity/color state crossfades when needed for comprehension; keep
determinate progress updates, focus and all actions usable. Never block input
during a transition.

## 7. Components and state contracts

**From M3 component tokens:** navigation bar 64dp height, icons 24dp; collapsed
nav rail 80dp wide; filled/tonal/outlined buttons use full shape and label
large; FilledCard uses 12dp container shape at level 0, OutlinedCard has 1dp
outline at level 0; List one/two/three-line heights 56/72/88dp with 16dp
leading/trailing and 12dp between-item space; Divider 1dp; modal bottom sheet
28dp top corners, 32x4dp docked handle and level 1 elevation; dialog 28dp
corners and level 3 elevation; drag handle/base state layer opacities above.

**My design decision (not in M3):** product-level sizing and composition:

- Group cards use 16dp corners and 16dp padding; cards inside use 8dp inner
  radius with 8dp padding. One card per concept, not nested card stacks.
- Primary action: one filled primary button per decision region, minimum 48dp
  height, full pill shape, label large emphasized, optional 18-20dp leading
  icon. Secondary action: tonal or outlined button using same minimum target.
  Destructive confirmation uses error container or error text with explicit
  action label, never icon-only.
- Icon buttons: 48dp target, 24dp icon, full circular indicator when selected.
- Segmented/category controls: chips or segmented buttons minimum 48dp target
  height where they commit a choice; visible label; selected state uses
  secondary container and emphasized label.
- Inputs: outlined field outlines use `outline` at 3:1 or more; labels always
  visible; errors appear below the field with icon and text, persist until
  fixed or dismissed, and focus moves to the first error; no placeholder-only
  labels.
- Bottom sheet: `ModalBottomSheet` for the post-transfer support prompt and
  recovery choices; 28dp top corners, `surface container low`, level 1
  elevation, 32% scrim, 32x4dp handle, 24dp side padding and safe bottom inset;
  result remains visible behind the sheet; no confetti or forced countdown.
- Lists: 1/2/3-line heights from M3 tokens; 16dp horizontal padding; 12dp
  between-item space; selected row uses secondary container and a filled
  leading icon/check; trailing chevrons are 24dp and disclose navigation.
  Overflowing labels wrap or open a full-value affordance; never truncate the
  only status or recovery action.
- Dialogs: reserve for blocking decisions; 28dp corners, level 3 elevation,
  headline small title, body medium message, actions at bottom with primary
  and text buttons. Prefer bottom sheets for prompt/recovery on compact.

State matrix (all screens must define and design these):

| Screen | Required states |
|---|---|
| Home / route | access checking, root ready, Shizuku root ready, permission missing/ADB blocked, no browsers, populated route, validation error |
| Transfer review | idle, categories selected, extension list available/empty/loading/error, start preflight, starting |
| Progress | active determinate/indeterminate, cancelling, backgrounded notification, cancel failed, completed |
| Result / recovery | Success, Partial with warning list, Failure, Cancelled, rollback restored, rollback incomplete with backup path, retry/restart |
| History | empty, populated list, selected detail two-pane, loading, corrupt/unknown legacy row preserved |
| Settings | sections, theme/language selection, backup controls, support/contribute links, diagnostics preview/copy, icon picker (later R3) |

Every state has: title, one-sentence cause, recovery action when possible, icon
plus text status, and copy in EN/TR. No dead buttons or placeholder metrics.

## 8. Accessibility and iconography rules

- Touch targets at least 48x48dp on Android, with at least 8dp separation;
  expand hit slop beyond visual bounds when the icon is smaller.
- Text contrast 4.5:1 small, 3:1 large; non-text controls/boundaries 3:1. Focus
  indicator: 2dp `outline` or `primary` ring with 3dp offset, visible in both
  themes and never obscured by sticky bars or keyboard. Label this product
  focus detail as a design decision beyond M3 token values.
- Dynamic text up to 200% must reflow without clipping; no fixed-height text
  containers. Test smallest phone (320-360dp width), landscape and 768dp.
- Decorative icons beside visible text are hidden from the accessibility tree;
  meaningful standalone icons have content descriptions; state changes are
  reported through native accessibility/live status, not color alone.
- All four tabs keep visible text labels and expose selected state. Back
  behavior is sequential and predictable; predictive back remains enabled.
- Icon grid: vector symbols on 24dp grid with 20dp live area and 2dp padding;
  consistent 2dp stroke, rounded joins per Material Symbols style; selected
  navigation uses filled variant, unselected outlined; never mix icon families
  or use emoji. Accent glyphs retain at least 48dp target.
- Motion respects reduced motion and system haptics as above. No flashing more
  than 3 times per second and no looping background oscillation.

## 9. Four adaptive icon concepts (approved 2026-12-24)

All four use flat vector shapes only, are authored on a 108x108dp canvas and
keep the core mark inside the centered 66x66dp safe zone (coordinates 21..87).
Every concept has separate background, foreground and single-color monochrome
layers. No gradients, glow, baked shadows, masks or text. Previews include
squircle/circle masks, 48dp sizes and light/dark monochrome themed icon
surfaces at `docs/design/icon-concepts.png`; individual previews are in
`docs/design/icons/previews/`.

1. **Bridge / transition geometry** - Canopy Teal background, off-white piers,
   lime arch. Two browser piers joined by one balanced transfer bridge.
   Alias: `.IconAliasBridge`.
2. **Minimal gecko + tab fusion** - Deep Iris background, off-white rounded
   tab frame, lime gecko tail/body, head and toe pads. The frame opens at the
   right as the gecko climbs out. Alias: `.IconAliasGeckoTab`.
3. **Dual-tone engine accent** - Dark Canopy background, teal rounded tab and
   iris circle overlap with a dark gap, lime diamond shared core. Subtle nod to
   Gecko and Chromium worlds without gradients or cartoon logos. Alias:
   `.IconAliasDualTone`.
4. **Original Geckorium monogram** - Lichen Lime background, dark forest
   rounded-square G loop with tab-straight top and curling gecko-tail crossbar.
   Alias: `.IconAliasMonogram`.

Approved default on 2026-12-24: concept 4 (Original Geckorium monogram).
It is the default icon; the other three remain selectable in the icon picker.
The approved design system and icon selection are recorded in
`docs/implementation-plan.md`.

Implementation status: the four approved concepts are implemented as Android
adaptive XML vectors in `res/drawable` and `<adaptive-icon>` resources with
monochrome layers and stable activity aliases `.IconAliasBridge`,
`.IconAliasGeckoTab`, `.IconAliasDualTone` and `.IconAliasMonogram` under R3
(commit `ed0dc76`). Exactly one alias stays enabled, the choice is persisted,
startup reconciliation and recovery reset are implemented, and final device
launch-matrix checks remain in R8.

## 10. Approval checklist (approved 2026-12-24)

- [x] Approve Mineral palette and light/dark tonal surface mapping
- [x] Approve typography (system Roboto/Roboto Condensed, no network fonts)
- [x] Approve spacing, shape, elevation and motion language
- [x] Approve four icon concepts and choose preferred default (selected:
      Original Geckorium monogram)
- [x] Confirm Legacy palette/UI is not carried forward (already locked)
- [x] Confirm R3 icon picker and Phase 6 UI may start after approval
