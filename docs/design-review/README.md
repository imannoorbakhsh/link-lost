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

## Clutter pass (2026-12-10, afternoon)

For each screen: the operator's main question, then what didn't help answer it. Before/after: `clutter-before/` → `clutter-after/`
(01 normal night, 03 link lost night, 10 glove day, 11 narrow link lost).

| Screen | Main question | Removed or demoted |
| --- | --- | --- |
| Normal supervision | "Is everything OK?" | Empty "Stale: none" and "Lost: none" lines are hidden; "Current" reads "all 4 drones". Map labels drop the redundant "· Verified". |
| Link lost / GNSS jammed | "What do I do now?" | "Kestrel ±111 m, Heron ±111 m, …" becomes "all 4 drones ±111 m". The four identical "Stale · Last seen" footnotes become one line. Map labels shorten to "1 Kestrel · ±110 m". The grouped card is compact, so the next card and the selected drone are back above the fold. |
| Top bar (all) | "What's the link/GNSS state?" | "Run scenario" (a demo tool) moved into the Chaos drawer, which also stops narrow width clipping it. |
| Commands (desktop) | "What can I do with this drone?" | The 2-line keyboard paragraph is gone; the roster header says "Keys 1–4 · Space holds", and the confirm box already shows Shift+Enter / Esc. |

Not changed: roster badges (four identical "Verified" badges still say something per drone), decision-card detail text, the video panel.

## 2026-12-12: colours, surfaces, telemetry

Renders: `./gradlew :desktopApp:screenshots`, eight states × day / night / glove / narrow. Contact sheets per step:
`step0-baseline/` (before any change), `step1-colors/before|after`, `step2-telemetry/before|after`.
Two states were added to the matrix: `jammed-link-lost` and `reconnect-card`. The reconnect card had never been rendered before.

| Step | Problem seen | Change |
| --- | --- | --- |
| 1 | Estimated positions used the same blue as buttons and selection. | Own `estimated` colour (teal day, cyan night), plus the existing dotted line, ≈ and the word. |
| 1 | Panels, top bar and map were nearly one flat layer. | Four layers: map (`bg`), top bar (`header`), panels (`surface`), selected row (`selected`). |
| 2 | Telemetry was a 2×2 grid; numbers did not line up and units were mixed into values. | One table: label column, right-aligned tabular numbers, muted units; East / North rows. |
| 2 | Reconnect card: one long text line per drone, with "(-1)" wrapping onto its own line in a 300 dp panel. | Per-drone drift and battery badges; expired commands in a warning line. |
| 2 | First badge version ("−1 % · now 91 %") wrapped below the drift badge, so each drone took two lines. | Shortened to "−1 %"; the battery glyph names it. |

Seen, not fixed: the "Geofence" and "Home" map labels touch in the narrow layout (label placement is step 3, not done). The
"No link" card bug was fixed later the same day (see `fix-link-card/` and `glove-reconnect/`).

## 2026-12-12 (evening): map symbols, polish, restraint, layout experiment

Review set per step (normal, link lost, GNSS jammed, reconnect × day, night, glove, narrow), each with `before/` and `after/`:
`step3-restraint/` (with `NOTES.md`),
`step4-layout-experiment/` (`current/`, `experiment/`, and realistic `at-1440x900/` pairs). The original baseline is
`step0-baseline/`. Frames are tall so the whole side panel is in view; that leaves empty map space above and below the
mission area, which a real 900 px window does not have (see the `at-1440x900/` renders).

## Archived outside the repo

The repo keeps its images under 50 MB. These review sets were moved, not deleted, to `../NestAI-design-review-archive/design-review/`
(next to the repo folder on the author's machine, still in git history): `step1-structured-reconnect/`, `step1-map-symbols/`, `step2-map-polish/`,
`dense2-tokens/`, `dense3-screens/` and `dense4-command-dock/`. The first three were renders of the steps named in the review list above; the
`dense*` sets are intermediate renders of the density pass that no document cites. The current screens are always in
`docs/screenshots/`, regenerated by `./gradlew :desktopApp:screenshots`.
