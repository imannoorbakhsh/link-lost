# AI overrides

Times I changed, rejected or redirected what an AI agent proposed or built.

| Date | What the AI did or proposed | What I decided instead | Why |
| --- | --- | --- | --- |
| 2026-12-12 | Cut steps on its own when time ran short (map symbols, the layout experiment). | Every step runs in order; if time runs out, stop and list what's left. | A silent cut looks like done work. |
| 2026-12-12 | Ready to reuse Astro UXDS colours straight away. | Read the Astro licence first, keep our own meaning for each trust state, never claim compliance. | Licence and honesty before looks. |
| 2026-12-12 | Planned to try the full-bleed layout in the main code. | Try it in a separate copy and compare; don't merge. | Keep main shippable while exploring. |
| 2026-12-15 | Kept restyling the UI in code, and the screens barely changed. | Stopped code work; designed the four key screens in Figma first, then implemented them. | Design decisions belong in design tools, with code following. |
| 2026-12-15 | A UI skill recommended a sci-fi HUD style with terminal green for a drone fleet. | Rejected it; kept the plain, high-contrast operator style. | Operators need clarity under stress, not a film look. |
| 2026-12-15 | Built two directions: full-bleed map with floating panels (A), docked rails (B). | Chose B, accepting a smaller map. | Problem, age and next action read in one column. |
| 2026-12-16 | Review panel showed "battery on arrival" and a green "clear" geofence. | "Battery now", and "≈ clear" when the start position is only estimated. | The sim can't back those numbers; don't show certainty we don't have. |
| 2026-12-16 | Figma had Loiter and Land commands the core doesn't support. | Figma changed to the real commands: Hold, Resume, Return. | The design has to describe the product that exists. |
| 2026-12-16 | Figma used Bold weights the app doesn't bundle. | Figma aligned to the bundled weights; the parity test checks weight strictly. | One source of truth, enforced by a test. |
| 2026-12-16 | Shipped a map that drew over the left panel when zoomed (found in my manual run). | Clip the map to its bounds. | Caught by using the app, not by tests. |
