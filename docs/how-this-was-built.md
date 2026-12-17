# How this was built

I set the design system, the architecture rules and the quality gate. The code is a mix: I wrote parts by hand, and AI coding agents wrote much of the rest inside those rules. I reviewed the changes, ran the app and read the rendered screenshots for overlaps and clipped text. `FigmaParityTest` checks the code against an export of the Figma file.

Some places where I redirected the agents:

- An agent cut steps on its own when time ran short. I made it run every step in order and stop with a list of what was left.
- A UI skill suggested a sci-fi look with terminal green. I kept the plain, high-contrast style.
- The review panel showed "battery on arrival" and a green geofence "clear". The sim can't back either number, so it now says "Battery now" and "≈ clear".
- The map drew over the left panel when zoomed. I found it by using the app, not through a test, and it now clips to its bounds.

The reasons behind the design are in [`decisions.md`](decisions.md). It has not been tested with real operators or on a physical tablet.
