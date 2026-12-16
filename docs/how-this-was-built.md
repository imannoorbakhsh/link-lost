# How this was built

I set the questions and the rules. AI coding agents wrote most of the code inside them. I reviewed it, ran it, and sent work back. I have not tested it with real operators or on a physical tablet.

## What I decided

- **The product question:** how do you show an operator what they actually know when the data stops arriving?
- **The design system:** Figma variables, text styles and components came first. `design-tokens/tokens.json` follows them and
  generates the Kotlin theme.
- **The architecture rules:** every telemetry value is an `Epistemic<T>`; commands follow a fixed lifecycle and show success only
  after the drone acknowledges; the UI never imports the simulator.
- **The quality gate:** `ktlintCheck`, `designRules`, the JVM tests, and the desktop and web builds.

## What the agents did

They wrote most of the Kotlin, the tests and first drafts of the docs, under `AGENTS.md`. The gate failed the build when they broke a rule.

## What I did

- Reviewed the changes, ran the app, and read the rendered screenshots for overlaps and clipped text.
- Rejected or redirected work that was wrong or cut corners. Cases are in [`ai-overrides.md`](ai-overrides.md); the reasons
  behind the choices are in [`decisions.md`](decisions.md).
- Checked the code against Figma. `FigmaParityTest` reads an export of the Figma file and fails when a colour, size, text style
  or component differs.
