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

1. **One link-loss card per drone is noisy.** A single link drop raises four near-identical critical cards. Group them into one card
   ("No link to 4 drones since T+00:20") with per-drone actions inside. This changes the decision model in `core`, so it needs its own task and tests.
2. The Commands keyboard hint wraps onto two lines at 300 dp. Shorten it, or show it once in the top bar.
3. Labels avoid each other and markers, but can still cover an uncertainty ring.
