# Design review notes

How the console changed after I looked at it critically. On every screen, what is wrong and what to do next should be obvious first. I reviewed rendered screens (`./gradlew :desktopApp:screenshots`) for hierarchy, spacing, alignment and wording, and kept the before and after renders for the passes that changed something. None of this is user research: it is my own review, and no operator has seen the app.

## First pass: order and wording

`before/` is the commit before this pass, `after/` is the result.

| Problem | Fix | Renders |
| --- | --- | --- |
| In "link lost" the critical cards sat below telemetry and command buttons, so the next action was off screen at 1440×900. | The side panel now reads Situation, decisions, then the selected drone. Order follows priority. | `03`, `11` |
| A long "stale / estimated" value wrapped into a right-floating block, detached from its label. | The value takes the remaining width and wraps left-aligned. | `03`, `06`, `11` |
| Telemetry footnotes wrapped onto two lines in the half-width columns. | The wording is now "Last seen mm:ss". Screen-reader map text keeps "ago". | `03`, `06` |
| First visit gave no orientation. | One line says what this is, with one primary action (run the 50-second scenario) and one secondary (explore on my own). | `00` |

Checked and left as is: the top bar reads identity, mission clock, link, GNSS and latency, then actions. Spacing is on the 4/8 scale through tokens, and `designRules` fails the build otherwise. Day and night pass the contrast tests for every pair in use (`ContrastTest`).

## State matrix

Six states in four variants (day, night, glove, narrow), 24 renders in `docs/screenshots/states/`: video live, video stale, video lost, route review, route blocked and the grouped link-loss card.

| Problem | Fix | Renders |
| --- | --- | --- |
| Stale video was unreadable at night. The frozen frame used the decorative contour colour, then a 55 % dimming layer. | The terrain uses the readable muted colour and the dimming is 30 %. The dashed amber border and "STILL FRAME" label still mark it as stale. | `states-before/` and `states-after/`, `video-stale-sheet.png` |
| In glove mode the grouped card filled the panel (4 drones × 3 full-width 56 dp buttons). | Per-drone actions wrap and use short verbs, since the row already names the drone. Group actions stay full width and every target is still 56 dp or more. | `states-before/` and `states-after/`, `grouped-cards-sheet.png` |

Live video, lost video, route review and route blocked were fine in all four variants.

## Clutter pass

For each screen I wrote down the operator's main question, then what did not help answer it. Renders: `clutter-before/` and `clutter-after/`.

| Screen | Main question | Removed or demoted |
| --- | --- | --- |
| Normal supervision | Is everything OK? | Empty "Stale: none" and "Lost: none" lines are hidden. Map labels drop the redundant "Verified". |
| Link lost or GNSS jammed | What do I do now? | Four identical per-drone footnotes became one line, and map labels got shorter. The grouped card is compact, so the next card and the selected drone are back above the fold. |
| Top bar | What is the link and GNSS state? | "Run scenario" (a demo tool) moved into the Chaos drawer, which also stops it clipping at narrow width. |
| Commands | What can I do with this drone? | The two-line keyboard paragraph is gone. The roster header says "keys 1–4" and the confirm step already shows Shift+Enter and Esc. |

Not changed: the roster badges (four identical "Verified" badges still say something per drone), the decision-card detail text and the video panel.

## Colours, surfaces, telemetry, reconnect

| Problem | Change |
| --- | --- |
| Estimated positions used the same blue as buttons and selection. | Estimated has its own colour (teal by day, cyan at night), plus the dotted line, the ≈ sign and the word. |
| Panels, top bar and map were nearly one flat layer. | Four layers: map, top bar, panels, selected row. |
| Telemetry was a 2×2 grid where numbers did not line up and units sat inside values. | One table with a label column, right-aligned tabular numbers and muted units. Position is split into East and North. |
| The reconnect card had one long text line per drone, with "(-1)" wrapping onto its own line. | Per-drone drift and battery badges, and expired commands in a warning line. |

## Two bugs found by looking at renders

| Problem | Fix | Renders |
| --- | --- | --- |
| A critical "No link" card stayed on screen after the link was back. Link-loss cards were raised on time since last telemetry and nothing withdrew them. | A drone that reports again leaves its link-loss card, and an empty card closes. Two tests failed first, then passed. Details are in `decisions.md`. | `fix-link-card/` |
| In glove mode the reconnect card's battery badge wrapped alone under the callsign. | Both badges wrap as one pair. | `glove-reconnect/` |

## Layout experiment

I tried a full-bleed map with floating panels against the docked rails. The comparison and the reason for keeping the docked layout are in [`../layout-comparison.md`](../layout-comparison.md). The renders are in `step4-layout-experiment/at-1440x900/`.

## Still open

- Map labels avoid each other and the markers, but can still cover an uncertainty ring.
- The Figma map is simplified compared with the app, as `decisions.md` records.
