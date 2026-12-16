# How this was built

I set the questions and the rules. The code is a mix: I wrote and rewrote parts by hand, and AI coding agents wrote a large share of the rest inside those rules. I reviewed it, ran it, and sent work back. I have not tested it with real operators or on a physical tablet.

## What I decided

The product question: how do you show an operator what they actually know when the data stops arriving? The design system came
first, as Figma variables, text styles and components; `design-tokens/tokens.json` follows them and generates the Kotlin theme.
I also set the architecture rules. Every telemetry value is an `Epistemic<T>` (a value that carries how much to trust it),
commands follow a fixed lifecycle and show success only after the drone acknowledges, and the UI never imports the simulator.
The quality gate is `ktlintCheck`, `designRules`, the JVM tests, and the desktop and web builds.

## What the agents did

They wrote much of the Kotlin, many of the tests and first drafts of some docs, under `AGENTS.md`. The gate failed the build when they broke a rule.

## What I did

- Reviewed the changes, ran the app, and read the rendered screenshots for overlaps and clipped text.
- Rejected or redirected work that was wrong or cut corners. Cases are in [`ai-overrides.md`](ai-overrides.md); the reasons
  behind the choices are in [`decisions.md`](decisions.md).
- Checked the code against Figma. `FigmaParityTest` reads an export of the Figma file and fails when a colour, size, text style
  or component differs.
