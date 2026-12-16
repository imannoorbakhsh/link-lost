# ADR 001: Epistemic telemetry UI on a hand-drawn Canvas map

- Status: accepted
- Date: 2026-12-10

## Context

With GNSS jammed and the link dropping, the operator's biggest risk is acting on a value that *looks*
current but isn't. A normal dashboard shows the last number it received in the same style as a live one.
The demo also has to run on desktop and in the browser (Kotlin/Wasm) with no API keys or map SDK.

## Decision

1. Every telemetry value is an `Epistemic<T>`: `Verified`, `Stale`, `Extrapolated` (shown as Estimated) or `Lost`.
   One pure policy (`EpistemicPolicy`) assigns the state from the measurement age and GNSS fix:
   under 2 s is Verified, then Stale, and Lost from 60 s. Position is Extrapolated whenever GNSS is
   jammed or the report is stale, and its uncertainty radius grows with time since the last good fix.
2. Each state has four redundant cues, defined once in the design system (`EpistemicKind.style()`):
   colour (verified / stale / estimated / lost), line style (solid / dashed / dotted / long-dash), an icon,
   and words including "Last seen mm:ss". Colour is never the only cue (WCAG 1.4.1).
3. The map is drawn on Compose `Canvas`: grid, procedural terrain contours (marching squares in
   `:core`), geofence, routes, APP-6 style drone symbols with a line ahead, last-fix outlines, range rings and uncertainty rings. Markers and rings use the same line
   style as their trust state, so the map and the panels read the same way.

## Consequences

- The UI cannot forget the trust level: there is no telemetry API without it.
- No map tiles: the terrain is synthetic. That's appropriate for a simulation and avoids keys, network
  calls and licensing. It also means no real-world geography.
- All rendering is ours to test: map logic (projection, hit-testing) is plain Kotlin, and drawing
  uses only tokens.
- Thresholds live in one object, so tuning them is a one-line change covered by boundary tests.
