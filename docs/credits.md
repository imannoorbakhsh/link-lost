# Credits

Link Lost is a simulation. It is informed by public design systems and ground-control conventions,
but it is not built on, certified by, or compliant with any of them. All code, glyphs and map
drawing in this repo were written for this project; nothing was copied from another project.

## Borrowed: Astro UXDS colour values

**What:** the hues of four status colours and the four-step surface layering, taken from the
published token files of `@astrouxds/tokens` 1.14.0 (dark theme and `theme.light.css`).

| Link Lost token | Astro source | Changed? |
| --- | --- | --- |
| `bg`, `header`, `surface`, `selected` (night) | `background-base-default`, `-base-header`, `-surface-default`, `-surface-selected` (dark) | No |
| `bg`, `header`, `surface`, `selected` (day) | the same four tokens (light theme) | No |
| `text`, `muted` | `text-primary`, `text-placeholder` (dark); `text-primary`, `text-secondary` (light) | No |
| `verified` | `status-normal` | Night: no. Day: darkened from `#00E200` to `#007400` |
| `stale` | `status-serious` | Night: no. Day: darkened from `#FFAF3D` to `#945700` |
| `estimated` | `status-standby` | Night: no. Day: darkened from `#64D9FF` to `#006C8F` |
| `lost` | `status-critical` | Night: lightened from `#FF3838` to `#FF8585`. Day: darkened from `#FF2A04` to `#C61E00` |

**How it was adapted:** each colour keeps Astro's hue and saturation; only lightness moved, and only
as far as needed for 4.5:1 text contrast on all four surface layers (`ContrastTest` checks every pair).
Astro's light-theme status colours are meant as symbol fills, not text, which is why the day values moved.

**Added later, ours:** `grid` (the map grid, one step quieter than `line`) and calmer `contour` values. They are
decorative, not from Astro, and a test keeps them quieter than every state colour.

**What is ours, not Astro's:** the meaning of each state. Astro's status system has six levels of
*severity*; Link Lost has four levels of *trust in a value* (verified, stale, estimated, lost), each
also shown by an icon, a line style and words. The accent colour is ours, so that "estimated"
never looks like "interactive".

**License:** the Astro UXDS license (Copyright © 2024 Rocket Communications, Inc.) puts the design
system in the public domain in the US and grants a royalty-free license elsewhere to use, copy and
modify it, on condition that copies keep the copyright notice and the warranty waiver. The full text
is in [`licenses/ASTRO-UXDS-LICENSE.txt`](licenses/ASTRO-UXDS-LICENSE.txt), and the notice is repeated
in `design-tokens/tokens.json`. Note: the separate `astro-design-tokens` repository has no LICENSE file
of its own; the main Astro license explicitly covers the design system's visual components and style
guides, which is what these values are.

## Borrowed: Palantir Blueprint structural tokens

**What:** read from the published design tokens of `@blueprintjs/core` 6.24.0 (`src/design-tokens/tokens/base`,
`tokens/themes/dark` and `USAGE.md`), fetched with `npm pack` into a folder outside this repo; no package script was run and
no Blueprint file is in the repo.

| Link Lost token | Blueprint source | Changed? |
| --- | --- | --- |
| `space` 4 dp base, 8 dp padding | `surface.spacing` 4 px; components use multiples ("4px 8px" button padding) | No (ours already matched) |
| `stroke.hairline` 1 dp for component borders | `surface.border-width` 1 px | No |
| `radius.md` 4 dp, `radius.sm` 2 dp | `surface.border-radius` 4 px | `sm` (2) is ours, for chips |
| `density.desktop.minTarget` 28 dp control height | button height = spacing × 7.5 = 30 px | 28 (spacing × 7) to stay on the 4 dp grid |
| `type.label` 12 sp, `type.value` 14 sp | `typography.size.body-small` 12 px, `body-medium` 14 px | Uppercase muted labels and semi-bold tabular values are ours |

Not taken: Blueprint's colours (ours stay Astro-based), its shadows (we use luminance steps instead), its fonts and icons.

**License:** Apache License 2.0 (`@blueprintjs/core`, author Palantir Technologies). It allows use, copying and changes,
including in derived works, on condition that a copy of the license comes with them, changed files say so, and notices are
kept. The full text and a note of what we changed are in
[`licenses/BLUEPRINT-LICENSE.txt`](licenses/BLUEPRINT-LICENSE.txt); `design-tokens/tokens.json` names the source in
`$densitySource`. The package has no NOTICE file. Link Lost is not a Blueprint implementation.

## Conventions considered only (no code, assets or values taken)

These are widely known conventions of these tools, used as a checklist. Their source code was not
opened for this project, and nothing from them is in the repo.

- **QGroundControl** (open-source ground control station): the convention that a vehicle symbol
  points where the vehicle is heading, and that a stale vehicle must look different from a live one.
- **ATAK**: the convention of a compact coordinate readout and a scale bar on an operational map.
- **Open MCT** (NASA): the convention of showing a telemetry value's staleness next to the value,
  not only in a separate alarm list.

Status (2026-12-12, evening): these conventions are now reflected in the map, all drawn from scratch on Compose Canvas.
Drone symbols point along the reported heading and change shape when the data is no longer live; a line ahead of each
drone shows the next 30 s of travel; the selected drone gets labelled distance rings; one legend holds the scale bar and
a coordinate readout. The shapes, sizes and the trust-state mapping are our own; no symbol set (such as MIL-STD-2525 or
APP-6) was used.
