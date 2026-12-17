# Link Lost

> This is a simulation. Link Lost is a portfolio demo, not a product. It can't connect to or control any real vehicle,
> radio or navigation system. Every drone, reading, jam and dropout comes from a deterministic simulator in this repo.
> No weapons, no targeting, no real company branding.

One operator supervises four recon and relay drones while GNSS (satellite navigation, like GPS) is jammed and the command link drops. The question I wanted
to answer: how do you show an operator what they actually know once the data stops arriving?

Live demo: <https://imannoorbakhsh.github.io/link-lost/> (GitHub Pages, built from `main` by CI)

Figma file (view only): <https://www.figma.com/design/zazrk0cV2PtvjqLp0hNsoL> (variables, text styles, components and a handoff page; `FigmaParityTest` checks the code against an export of it)

Informed by Astro UXDS, NATO APP-6 symbols, QGroundControl and ATAK conventions. Not affiliated with, endorsed by or compliant with any of them; see [docs/credits.md](docs/credits.md).

![Three of four drones have been silent for 38 seconds: the fleet with its trust states on the left, estimated positions with error rings on the map, one decision per drone on the right](docs/screenshots/design-2-link-lost.png)

## The design

The screen reads left to right: what I know, where that leaves each drone, what to do next. The left rail shows how far each
drone can be trusted. The map shows where that puts it. The right rail holds the next decision, with the commands docked below.

When contact drops, nothing disappears, and nothing is drawn as if it were still current. The drone's frame turns dashed, an error ring grows around the
estimate at true scale, and an empty outline stays where the drone was last really seen. The right rail counts the silence and
offers one decision per drone. A command is armed, checked against what is actually known, then queued. The word
"acknowledged" only shows up after the drone answers.

| All current | Reviewing a command | Link restored |
| --- | --- | --- |
| ![Everything current](docs/screenshots/design-1-current.png) | ![Return home armed for Drone 2, with the route on the map](docs/screenshots/design-3-armed.png) | ![What changed while the link was down](docs/screenshots/design-4-restored.png) |

Also: [day theme](docs/screenshots/design-2-link-lost-day.png), [glove mode](docs/screenshots/design-2-link-lost-glove.png),
[narrow screen](docs/screenshots/11-narrow-link-lost-night.png).

## Try it

```bash
./gradlew :webApp:wasmJsBrowserDevelopmentRun   # opens in the browser (needs WasmGC: current Chrome, Edge, Firefox, Safari)
./gradlew :desktopApp:run                       # or the desktop app
./gradlew :androidApp:assembleDebug             # Android tablet APK (needs the Android SDK with platform 37.1)
```

You need JDK 21 (JetBrains Runtime 21 works best). On Windows, use `gradlew.bat`.

1. Press **Run 50-second scenario** in the banner. The link drops at 3 s and GNSS is jammed at 10 s. A line in the banner says what to try at each step.
2. While the link is down, pick a drone with `1`–`4` and press **Hold**. It shows Queued, then Expired after 20 s, because an old command should never fire late.
3. When the link comes back, press **Retry** in the decision list. You'll see Sent, then Acknowledged, never the other way round.
4. Switch **Day/Night** and **Glove/Desktop** in the top bar. Glove mode uses 56 dp targets and slide-to-commit.

You can skip or restart the scenario at any point, or open **Chaos** and break things yourself.

## Design system and engineering practice

- Figma first. One file holds the variables (colour in night and day, spacing, density with a glove mode), nine text styles and 25 components, plus a handoff page.
- One source of tokens. `design-tokens/tokens.json` generates the Kotlin theme at build time and mirrors the Figma variables. `FigmaParityTest` fails when a colour, size, line height, font weight or component drifts from the Figma export.
- Rules the build enforces. `designRules` fails on raw colours or sizes outside the design system, custom text styles, clickables under 56 dp, modal dialogs and "success" wording. The UI cannot import the simulator.
- Accessibility in tests. Every colour pair in use has a contrast test, a colour-vision simulation checks that no two trust states rely on colour alone, and glove target sizes and keyboard flow are tested.
- Domain logic stays pure. `core/` is plain Kotlin with a test for every state transition and boundary, and the design decisions behind it are written up as [ADRs](docs/adr/) and in [`docs/decisions.md`](docs/decisions.md).
- Delivery. CI runs lint, desktop tests, the web build and the Android build on every push, and deploys the web build to Pages from `main`. Screenshots render in day, night, glove and narrow variants at 1x and 2x, so blur and clipping show up before a human looks.

## Decisions worth a look

- Trust is part of the data type. Every telemetry value is an `Epistemic<T>`, a value that carries how much to trust it: Verified
  (under 2 s), Stale, Estimated (the code calls it Extrapolated: a position with a growing error radius) or Lost (60 s and more).
  Each state has a colour, a line style, an icon and a word, so colour is never the only cue. [ADR 001](docs/adr/001-epistemic-ui-and-canvas.md)
- Commands only move through legal states: Queued, Sent, then Acknowledged, Failed or TimedOut. A queued command expires after 20 s,
  and the drone also refuses anything past its expiry. [ADR 002](docs/adr/002-command-lifecycle.md)
- Each drone uses the APP-6 friendly-air frame, drawn on Canvas, and the frame shows the trust state: solid when verified, dimmed when
  stale, dashed inside a to-scale error ring when estimated, crossed out when lost. An empty outline marks the last real fix. A verified
  drone gets a line showing its next 20 s, worked out from the positions it reported. Screen readers hear each drone as, for example,
  "Drone 2, estimated, error 114 m, last seen 38 s".
- I checked the trust colours the way a colour-blind operator would see them (simulated red-green colour blindness, Machado 2009
  model). Colour alone fails: at night, verified and stale look almost the same to someone who is green-blind, with a difference
  score of 1.8 (under 10 is too close). That's why every state also has its own icon, border pattern and word, and a test fails if
  two states ever share one.
- Problems become decisions in a docked queue, never modal dialogs. The right rail goes from what's happening, to what needs a decision,
  to details, with the commands always at the bottom. The [design review](docs/design-review/README.md) explains why.
- The simulator is a pure 10 Hz step function with a seed. The UI only ever sees what the ground station believes, never the truth.

More in [`docs/decisions.md`](docs/decisions.md) (running log) and [`AGENTS.md`](AGENTS.md) (rules for contributors and coding agents).

## How this was built

I set the design system, the rules and the quality gate. AI coding agents helped with the implementation inside them, and my decisions and overrides are logged. Details: [how this was built](docs/how-this-was-built.md).

## Built with

Kotlin 2.5 Multiplatform and Compose Multiplatform 1.13, for desktop and Kotlin/Wasm. The map is drawn by hand on Compose Canvas,
so there's no map SDK and no API key.

There are 246 JVM tests (core 101, designsystem 31, shared 114; last run 2026-12-17). They cover the domain rules, every command
transition, contrast on every surface, colour vision, parity with the Figma export, that every figure on screen comes from the
snapshot, the map's visual hierarchy, components, keyboard flow, glove target sizes, map pointer input, label placement, velocity
from reports, the guided scenario and the reconnect card.

```bash
./gradlew ktlintCheck designRules :core:jvmTest :designsystem:jvmTest :shared:jvmTest
```

## Limits

- The terrain is a made-up 4 × 3 km area, and the radio model is simple: per-drone links with loss and delay, no propagation.
- Android: a debug APK builds and runs on a Pixel Tablet emulator (API 37.1) by touch. I haven't tried it on a real tablet. It opens
  in Glove density (56 dp targets, slide-to-commit).
- Only the JVM tests run in CI. The web build is checked by building it and by a scripted walk in Edge, not by browser tests.
- It hasn't been tested with real operators yet.
- The console never sees a drone's velocity. The 20-second lines come from successive reported positions, so they lag a turn by up
  to about three seconds.
- The console doesn't predict battery on arrival, because the sim doesn't report how fast the battery drains. The review shows the
  battery as it is now.
- I tried a full-bleed map with floating panels in a separate copy and didn't adopt it; see [docs/layout-comparison.md](docs/layout-comparison.md).
