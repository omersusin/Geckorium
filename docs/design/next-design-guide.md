# Design guide: the ledger

Status: 2026-12-29. This is the look of Geckorium on Android, Windows, macOS and
Linux. It replaces the Material Expressive kit of 2026-12-25, which the owner
rejected. The visual parts of [`design-system.md`](design-system.md) (Mineral
palette, shapes, springs) are history; its icon and accessibility sections hold.

## 1. The idea

Moving a browser is like moving house: people want to see that everything arrived.
So every screen is built around one **ledger**: one row for each kind of data.

```
[icon]  Bookmarks      ------------------      1 204
```

The same rows are three things, one after the other:

| When | The row shows |
|---|---|
| Before | A choice. How many there are, on or off |
| During | Progress. The thin line fills with real numbers |
| After | Proof. How many arrived, and why some did not |

Rows never change their place or order between these states. That is the main reason
why the app feels calm. Do not build a separate progress screen.

**The one bright thing** is the gecko. It walks on the line between the two browsers,
and its place is the real progress. Everything else is quiet.

## 2. Rules

1. Colour comes from the browser icons, the gecko and one accent. Surfaces have no colour.
2. One filled button on a screen, nearly black (light) or nearly white (dark). Not the accent.
3. The accent means: chosen, moving, or a link. Nothing else.
4. Red and amber only with words next to them.
5. A card lies on the canvas. Never a card in a card. Inside a card, hairlines divide rows.
6. Line icons, one set, no plate behind them, colour of the text.
7. Sentence case. No full stop after a label or a button. No emoji, no exclamation mark.
8. A number is only on the screen when it is real.
9. Say what to do, not what went wrong: "Close Brave first", not "Profile is locked".
10. No gradients, glow, blur, glass, big shadows or shapes that morph.

## 3. Tokens

One source for all systems: `app/src/main/res/values/tokens.xml` and
`values-night/tokens.xml`. The computer build reads the same files (`Look.kt`).
Never write a colour or a radius into a layout or a composable.

| Token | Light | Dark | For |
|---|---|---|---|
| `gk_canvas` | #F4F5F5 | #0E1011 | Background |
| `gk_surface` | #FFFFFF | #17191A | Cards, sheets |
| `gk_sunken` | #ECEEEE | #232627 | Fields, quiet buttons, pressed rows |
| `gk_hairline` | #E1E4E4 | #2A2E2F | Lines, card borders |
| `gk_ink` | #15191A | #F0F2F2 | Main text, filled button |
| `gk_ink_2` | #535B5D | #A9B0B1 | Supporting text, icons |
| `gk_ink_3` | #656D6F | #8D9597 | Quiet text. Still at least 4.5 : 1 |
| `gk_accent` | #006A62 | #6AD0C3 | Rule 3 |
| `gk_accent_soft` | #DCEFEC | #15332F | Behind something chosen |
| `gk_danger`, `gk_warn` | #AE2A22, #7C5200 | #F28F87, #E2B65B | Rule 4 |

Corners: control 10, card 16, sheet 20. Spacing: only 4, 8, 12, 16, 20, 24, 32, 40.
Page edge 20 on a phone, 32 in the window. Touch target at least 48dp.

Android has a choice of accents in Settings, and the colours of the wallpaper. They
change only `gk_accent`, `gk_on_accent` and `gk_accent_soft`.

### Text

Instrument Sans (OFL, in the app), weights 400, 500, 600. Android styles are `Text.*`
in `kit_styles.xml`. The window has the same names in `Look.kt` (`Type`). Numbers in a
column use the font feature `tnum`. Do not add a size: choose the nearest style.

## 4. Motion

| Token | Time | For |
|---|---|---|
| `gk_press` | 110 ms | Something was touched |
| `gk_move` | 240 ms | Something changes its place |
| `gk_draw` | 620 ms | A number counts, a line fills |

One curve: `0.2, 0.8, 0.2, 1` (leaves fast, lands softly). Springs never swing past the end.

- Motion explains: where something came from, what arrived. If it explains nothing, remove it.
- Progress is never invented. When the engine cannot count, the line shows a moving
  piece and no percent.
- Animate position, scale and alpha. Never width, height or margins of a list.
- No loop at rest. `RouteView` stops its frame loop when the gecko stands still.
- Every animation goes through `Motion` (Android), which jumps to the end when the user
  or the system wants less motion.

## 5. Haptics (Android)

Screens say **what happened**: `Haptics.play(view, Event.CONFIRM)`. `Haptics.kt` decides
how it feels. Platform constants only: no `Vibrator`, no permission.

| Event | When |
|---|---|
| `SELECT`, `TOGGLE_ON`, `TOGGLE_OFF` | A choice changed |
| `THRESHOLD` | The slide to start passed the point |
| `CONFIRM`, `REJECT` | Accepted, refused |
| `ARRIVE` | One kind of data is complete |
| `STEP`, `landing()` | Gecko steps, and the end of a good transfer |

At most one event for one action. Nothing while scrolling.

## 6. Parts

| Part | Android | Window |
|---|---|---|
| Ledger row | `RowView` + `TrackView`, `Ledger.kt` | `MoveScreen.kt` |
| Route with gecko | `RouteView` (drawing: `core/art/GeckoRig.kt`) | `Route.kt` |
| Browser with its icon | `BrowserNodeView`, `BrowserIconView` | `Logos.kt` |
| Card with rows | `GroupLayout`, `GroupedList` | `Card`, `Line` |
| Button | `KitButton` (`Widget.Geckorium.*`) | `Action` (`Weight.FILLED` / `QUIET`) |
| Question | `ConfirmSheet`, `InputSheet` in `Sheets.kt` | `Menu`, `Remark` |
| Hint or problem | panel `kit_panel` | `Remark` |
| Six digits | `part_code.xml` | `CodeView` |
| Icon and name of a kind of data | `CategoryLook.kt` | `iconOf` |

Look here before you build something. A new part needs a reason in the commit message.

## 7. Every screen has these states

Empty, loading, ready, working, done, done with problems, stopped, no access. Write
down what each one shows before you start. "Nothing here" is never enough: say what the
person can do now.

## 8. How to change a screen (for an agent)

1. Read this file and the one Fragment or composable.
2. Write the sentence: "This screen helps to ...". Remove what does not help.
3. Use parts from section 6 and tokens from section 3.
4. Add both languages.
5. Check: light and dark, Turkish, font size 200 %, 320dp wide, landscape, TalkBack order,
   less motion. For the window: `./gradlew :desktop:test`, then look at
   `pc/desktop/build/screens/*.png`.
6. Swap test: put another app's name on the picture. If it still fits, the screen has no
   idea of its own.

## 9. Pictures

Made on an emulator and with `:desktop:test`, with data that was made up for tests.

![Android](preview/overview.png)

![The window](preview/desktop.png)
