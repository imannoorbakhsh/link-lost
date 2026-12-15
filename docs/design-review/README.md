# Design review, 2026-12-10

Goal: on every screen, *what is wrong* and *what to do next* must be obvious first.
I reviewed all 15 rendered states (`./gradlew :desktopApp:screenshots`) for hierarchy, spacing, alignment and wording.
The before/after pairs below are the screens where something changed. `before/` is the commit before this pass.

## Fixed

| # | Problem | Fix | See |
| --- | --- | --- | --- |
| 1 | **Decisions were buried.** In "link lost" the critical cards sat below telemetry and command buttons, at the bottom of the side panel, so the next action was off screen at 1440×900. | Side panel order is now Situation → Decisions → selected drone. Order = priority. | `03`, `11` |
| 2 | **Ragged Situation lines.** A long "Stale / estimated" value wrapped into a right-floating block, detached from its label. | The value takes the remaining width and wraps left-aligned; multi-line rows align to the top. | `03`, `06`, `11` |
| 3 | **Telemetry footnotes wrapped onto two lines** ("Stale · Last seen 00:35 ago") in the half-width columns. | Wording is now "Last seen mm:ss", matching the spec, so it fits on one line. Screen-reader map text keeps "ago". | `03`, `06` |
| 4 | **First visit had no orientation.** Nothing said what this is or where to start. | One-line banner, "A simulated drone console. See what happens when the link drops:", with one primary action (Run 50-second scenario) and one secondary action (Explore on my own). Added in the guided-scenario task, captured here. | `00` |

## Checked, left as is

- The top bar reads left to right: identity (Link Lost / SIMULATION) → mission clock → link, GNSS and latency state → actions. State badges use icon + word + line style + colour.
- Spacing is all on the 4/8 scale via tokens (`designRules` fails the build otherwise). No alignment drift found in roster rows or cards.
- Day and night pass the contrast tests for every pair in use (`ContrastTest`).

## Next (not done)

1. ~~One link-loss card per drone is noisy.~~ **Done** (grouped link-loss cards): one card per shared cause, with group actions and a row per drone.
2. The Commands keyboard hint wraps onto two lines at 300 dp. Shorten it, or show it once in the top bar.
3. Labels avoid each other and markers, but can still cover an uncertainty ring.

## State matrix review (2026-12-10, afternoon)

Six states × four variants: 24 renders in `docs/screenshots/states/` (`./gradlew :desktopApp:screenshots`).
States: video live, video stale, video lost, route review, route blocked, grouped link-loss card. Variants: day, night, glove (night), narrow (day).
I reviewed each state through a 2×2 contact sheet (written to `desktopApp/build/screenshot-sheets/`, not committed) and opened the problem renders at full size.

| Problem | Fix | Before / after |
| --- | --- | --- |
| **Stale video unreadable at night.** The frozen frame's terrain used the *decorative* `contour` token (near-invisible at night by design), then a 55 % dimming layer. | Terrain in the feed uses the readable `muted` tone (here it is content, not decoration); dimming lowered to 30 %. The dashed amber border and "STILL FRAME · mm:ss old" still mark it as stale. | `states-before/video-stale-sheet.png` → `states-after/video-stale-sheet.png` |
| **Glove grouped card filled the panel.** 4 drones × 3 full-width 56 dp buttons. | Per-drone actions wrap instead of stacking, and use short verbs (*Home / Hold / Resume*) because the row is already headed by the drone's name. Group actions stay full width. Every target is still ≥ 56 dp. | `states-before/grouped-cards-sheet.png` → `states-after/grouped-cards-sheet.png` |

Checked and fine in all four variants: live video, lost video (empty frame + "NO VIDEO · last frame mm:ss ago"), route review, route blocked
(red waypoint on the map, flagged in the list, Send disabled).

Seen, not fixed here (moved to the clutter pass): in narrow width the top bar clips "Run scenario" at the edge (it scrolls sideways).
