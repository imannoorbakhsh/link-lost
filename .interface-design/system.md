# Link Lost: interface system

Direction: **Precision & Density**. Seeded from `design-tokens/tokens.json` and the Figma variables
(Color, Density, Foundation). Used for the Figma pages "Final", "Design system" and "Handoff". It does not replace `docs/design.md`.

## Intent

- **Who:** one operator supervising four drones, glancing back at the console between other tasks. Gloves, sun or night.
- **Must do:** see what is current, what is stale and what to do next, then act without believing something false.
- **Feel:** a plotting table and a watch log. Quiet until something needs a decision.

## Domain

- **Concepts:** dead reckoning, last known position, age of a fix, error radius, watch log, radio silence, read-back.
- **Colour world:** night chart navy, chart-line grey, instrument white, amber caution lamp, cyan plot pencil, red-pink alarm flag.
- **Signature:** the **trust line**, one fixed reading order everywhere: `name · state chip · value with muted unit`.
  It appears in the roster, the decision rows, the review, the map labels and the video caption.
- **Rejected defaults:** floating cards over a map → docked rails; one alert box with a paragraph → one row per drone;
  a command bar at the bottom edge → the action next to its facts.

## Hard rules

| ID | Rule |
| --- | --- |
| H1 | Colour is never the only cue. Every state has border style + glyph + word. |
| H2 | Text is at least 12 px. |
| H3 | Radius is at most 4 px (`radius/sm` 2, `radius/md` 4). |
| H4 | Lines are 1 px hairlines. Emphasis comes from surface and type, not from thicker borders. |
| H5 | Targets are at least 32 px on desktop and 56 px in glove mode. |
| H6 | Numbers use IBM Plex Mono. Units are muted and keep their correct case (m, not M). |
| H7 | No modals. Decisions and reviews sit beside the map. |
| H8 | Never show success before Acknowledged. States that have not happened yet are muted. |
| H9 | No glow, gradients, shadows, crosshairs or other sci-fi HUD styling. Range rings are allowed when labelled and to scale. |

## Layout and hierarchy

| ID | Rule |
| --- | --- |
| L1 | Left rail = know (288 px). Centre = where (map). Right rail = act (360 px). The wider rail is where the decision is. |
| L2 | One focal point per view, set at 24/32 bold. Everything else is 16 px or smaller. |
| L3 | Rails are docked and never cover the map, its scale or the home point. |
| L4 | A fact, its trust state and its action share one row. Do not make the operator match rows across panels. |
| L5 | Say each fact once per panel. Remove a repeated label before shrinking it. |
| L6 | What is uncertain comes before what is planned. |

## Colour and surfaces

| ID | Rule |
| --- | --- |
| C1 | Trust colours mean trust or command state. Amber = stale or queued, cyan = estimated or sent, red = lost or failed, green = verified or acknowledged. One exception: the geofence uses `color/warn`, the same amber, with a 10/6 dash and its name on the map. |
| C2 | Accent blue is for the operator's own choices: selection, recommended or primary action, home and route. |
| C3 | Depth is borders only: `color/map` → `color/surface` → `color/elevated`, one hue, no shadows. A flat tint marks the focal header. |
| C4 | Map marks are to scale: 140 px = 500 m. This covers error rings, range rings (250, 500, 750 m, selected drone only), drift, route lengths and distance since the last fix. |

## Values

- Base unit 4 px. Rail padding `space/lg` 16. Row padding `space/md` 12. Between groups 16 to 24, inside a group 4 to 8.
- Type: 12 meta, 14 body and values, 16 section title, 24 focal. Weight and colour carry the steps between them.
- Text levels: `color/text` for facts, `color/muted` for labels, units and reasons, trust colour for state words.
- Added in Figma: `type/focal` 24, `type/focal-line` 32, `layout/rail-know` 288, `layout/rail-act` 360 (not in `tokens.json` yet)
  and `color/warn` (already in `tokens.json`).

## Patterns

- **Trust line:** name 52 px, TrustChip 22 px high, value right-aligned. The chip holds the word, never only a number.
- **Roster row:** trust line; reason + battery; then the drone's own command. The command slot is always 36 px, so rows
  never move. 12 px padding, hairline below.
  Selected = `color/selected` fill + `color/accent` hairline. Order is fixed at 1 to 4, because the keys are 1 to 4.
- **Decision row:** trust line, one-line reason, two equal buttons in a fixed order. The recommended one is Primary and has
  the word "Recommended" under it.
- **Command state:** CommandBadge (glyph inside) + detail. Countdowns sit in a fixed two-digit slot. Glyphs from `Glyphs.kt`: Queued clock, Sent arrow, Acknowledged check,
  Failed crossed circle, Timed out triangle, Expired cross.
- **Review and commit:** one panel, read top to bottom: headline, uncertain facts, plan, buttons, what happens next.
- **States:** Button hover = `color/selected` fill; focus = 2 px `color/accent` outline (the only exception to H4);
  disabled = muted text with the reason in words. Not drawn in the Figma frames.
- **Motion:** none on repeated actions or state changes. The text changes at once.

## Map symbols

Generated with milsymbol 3.0.6 (MIT), informed by STANAG APP-6. Not a compliant implementation.

| State | Symbol | Trust cue |
| --- | --- | --- |
| Verified | Friendly air UAV, solid frame (SIDC 130301000011030000000000) | Velocity line, 20 s of travel |
| Stale | Same frame, dimmed | Stale chip + "Last seen mm:ss" |
| Estimated | Dashed, anticipated frame (SIDC 130301100011030000000000) | Dotted error ring to scale + ghost of the last fix |
| Lost | Greyed symbol with a cross | Lost chip + "Last seen mm:ss" |
| Home | Rally point outline without letters (SIDC 130325000013150000000000) | The word "Home" |

## Colour vision check

Trust colours were compared with CIEDE2000 (a standard colour-difference score) after simulating colour blindness with the Machado 2009
model at full severity. A score under 10 is too close. For green-blind viewers (deuteranopia), night verified/stale scores 1.8 and
day stale/lost scores 2.7. Colour alone fails there, which is why H1 is a hard rule. The full table is on the Handoff page.
