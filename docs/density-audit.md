# Density audit (before the density tokens)

Every corner radius, padding, border width, control height and text size in use on 2026-12-12, read from
`design-tokens/tokens.json` and the code that consumes it (`designsystem/Components.kt`, `Primitives.kt`,
`shared/ui/ConsoleScreen.kt`, `MissionMapView.kt`, `VideoPanel.kt`, `ReconnectCardBody.kt`). Values are dp (sp for text);
the map canvas draws the same tokens in pixels. "Desktop" and "Glove" are the two density modes.

## Tokens as they were

| Token | Value |
| --- | --- |
| `radius.sm` / `radius.md` | 4 / 8 dp |
| `stroke.hairline` / `regular` | 1 / 2 dp |
| `space` | 4, 8, 12, 16, 24, 32 dp |
| `type.small` / `body` / `title` | 12/16, 14/20, 16/24 sp (size / line height) |
| Numeric | IBM Plex Mono Medium, 14/20 sp |
| `density.desktop` | min target 32, gap 4, icon 16, padding 8 dp |
| `density.glove` | min target 56, gap 12, icon 24, padding 16 dp |
| `layout.topBar` | 56 dp minimum height (both modes) |

## Per component

| Component | Corner radius | Padding (Desktop / Glove) | Border width | Height (Desktop / Glove) | Text |
| --- | --- | --- | --- | --- | --- |
| Top bar | none | 8 h, 4 v / 16 h, 4 v | none | ≥ 56 / ≥ 56 | Body Strong 14 (title), Small 12 (SIMULATION), Numeric 14 (clock) |
| Status badge (outlined) | 4 | 8 h, 4 v | 1 (line style varies) | 24 content / 32 content | Small 12, icon 16 / 24 |
| Status badge (plain, healthy) | none | 8 h, 4 v | none | as above | Small 12 |
| Button (primary, secondary, quiet) | 8 | 8 h, 4 v / 16 h, 4 v | 1; 3 while pressed; none for quiet | 32 / 56 (minimum target) | Body Strong 14 |
| Focus ring | 8 | n/a | 3 | n/a | n/a |
| Slide to commit (glove only) | 8 | n/a | 2 | n/a / 56 | Body Strong 14 |
| Command status line | none | n/a | none | text | Small 12 |
| Drone row (roster) | 8 | 8 / 16 | 1; 3 when selected | about 76 / about 96 | Body Strong 14 (callsign), Small 12 (mode, battery), badge |
| Decision card | 8 | 8 / 16 | 2 (line style by severity) | content | Small 12 (severity, age, detail), Body Strong 14 (title) |
| Situation lines | none | n/a | none | 20 per line | Body Strong 14 (label, 84 dp column), Body 14 (value) |
| Section heading | none | n/a | none | 20 | Body Strong 14, muted |
| Telemetry row | none | n/a | none | 20 | Small 12 (label, 72 dp column), Numeric 14 (value, ≥ 88 dp), Small 12 (unit) |
| Selected drone name | none | n/a | none | 24 | Title 16 |
| Video panel | 4 | n/a | 2 (line style by trust) | 16:9 of panel width (about 160) | Small 12 (state chip) |
| Guide banner | 4 | 8 h, 8 v / 16 h, 8 v | 2 | content | Body Strong 14 |
| Chaos drawer | 4 | 8 / 16 | 1 dashed | content | Body Strong 14 |
| Staged confirm box | 8 | 8 / 16 | 2 dashed | content | Body Strong 14 |
| Simulation error bar | 4 | 8 / 16 | 2 | content | Body Strong 14 |
| Map legend | 4 | 8 h, 4 v | 1 | content | Small 12 |
| Map zoom controls | 8 (buttons) | as buttons | 1 | 32 / 56 | Body Strong 14 |
| Map drone label | 0 (square box) | 3 px | 1 px; 2 px when selected | 22 px | Small 12; semi-bold when selected |
| Map symbols | n/a | n/a | arrowhead 10 px half-size; halo 24 px radius, 3 px ring; velocity line 2 px; distance rings 1 px; geofence 1 px dashed | n/a | n/a |
| Side panel / roster panel | none (full height) | 8 / 16 | none | full height; 300 / 240 dp wide | n/a |

## What this shows

- Two radii (4 and 8) are mixed without a rule: cards and buttons use 8, badges and banners 4.
- Borders range from 1 to 3 dp; decision cards (2) and the selected row (3) are heavier than the 1 dp hairline elsewhere.
- Desktop controls are 32 dp tall with 4 dp gaps; the 56 dp top bar is taller than anything inside it.
- Labels and values use the same weight and case in most places; only the telemetry table separates muted labels from values.
