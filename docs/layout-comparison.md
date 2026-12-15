# Layout comparison: docked panels (current) vs full-bleed map with floating panels (experiment)

The experiment lives in a separate copy of the project (`../NestAI-layout-experiment`, not merged, no git). It changes only
the wide layout: the map fills the window under a thin status strip, the roster and the decision queue float over it as
cards, the selected drone's details sit under the queue, and the commands are docked at the bottom centre. Narrow keeps the
stacked layout. Every semantic label, action and test tag is kept. In the copy: ktlint, designRules, all 142 JVM tests and
the desktop and web builds pass (2026-12-12). This is a judgement from renders, not from users: nobody has tried either.

Renders: `docs/design-review/step4-layout-experiment/`. The pairs at a realistic window size are in `at-1440x900/`
(`current-*` vs `experiment-*`). `current/` and `experiment/` are the full review set (4 states × day, night, glove, narrow),
rendered in tall frames.

## The three questions

| Question | Current (docked) | Experiment (floating) | Easier in |
| --- | --- | --- | --- |
| **What is wrong?** | Situation and the decision queue get the whole right column; at 1440×900 the critical "No link to 4 drones" card shows completely, with all four per-drone rows and the next card. | The queue shares the right column with the selected drone (60/40). The critical card's title, group actions and three of four per-drone rows show; the rest scrolls. In glove mode only the title and the first group action fit. | **Current** |
| **What do I do next?** | The answer ("Next:", the first card's primary button) is at the top right in both. Commands for the selected drone are below the fold at 1440×900; you scroll the side panel to reach them. | Same "Next:" and primary button. The commands are always in view, docked under the map, labelled with the drone they go to ("Commands · 1 Kestrel"). | **Experiment**, for acting on the selected drone |
| **Was my command delivered?** | The status line ("Queued · waiting for link", "Failed") sits under the command button, which may be scrolled out of view. | The status line sits under the docked button, always in view (`experiment-07-command-failed-night.png`: "Resume route · Failed" right under the map). | **Experiment** |

## Other differences seen in the renders

- **Map area.** Full-bleed gives the map more pixels, but the camera still fits the whole window (the pointer tests assume
  that fit), so the floating columns cover the east and west edges of the mission area: the geofence's right side and
  waypoints near it slide under the right column. Map labels avoid the panels; symbols do not. A real version needs an
  inset-aware fit, and the pointer tests' helper must learn the same insets.
- **Decision cards during a link loss.** They stay visible in both: the queue is pinned to the top of the right column in
  the experiment, and it is first in the side panel in the current layout. The experiment shows fewer of them at once.
- **Glove.** The docked slide-to-commit controls fit three across at 1440 px, but their labels wrap onto two lines. In the
  current layout they are full-width and on one line.
- **Narrow.** Unchanged in the experiment: floating panels over a 420 px map would cover most of it.

## Recommendation

Keep the docked layout as the default. It answers "what is wrong" better, which is the question that matters most when the
link fails. Take one idea from the experiment into it: a **command dock** that keeps the selected drone's commands and
their delivery status in view, without moving the decision queue out of the full column. Not done here; it is a candidate
for the next design pass.
