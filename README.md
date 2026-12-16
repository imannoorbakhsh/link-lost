# Link Lost

> **This is a simulation.** Link Lost is a portfolio demo, not a product. It cannot connect to or control any real vehicle,
> radio or navigation system. All drones, telemetry, jamming and link loss come from a deterministic simulator in this repo.
> No weapons, no targeting, no real company branding.

**What it is:** an operator console where one person supervises four recon/relay drones while GNSS is jammed and the
command link drops. The design question: *how do you show an operator what they actually know, when the data stops arriving?*

**Live demo:** <https://imannoorbakhsh.github.io/link-lost/> (GitHub Pages, built from the `main` branch by CI).
**Figma file:** <https://www.figma.com/design/zazrk0cV2PtvjqLp0hNsoL> (variables, text styles and components; `FigmaParityTest` checks the code against an export of it).

Informed by Astro UXDS, NATO APP-6 symbols, QGroundControl and ATAK conventions. Not affiliated with, endorsed by or compliant with any of them; see [docs/credits.md](docs/credits.md).

![Three of four drones have been silent for 38 seconds: the fleet with its trust states on the left, estimated positions with error rings on the map, one decision per aircraft on the right](docs/screenshots/design-2-link-lost.png)

**The design in one paragraph.** The screen reads left to right as *know, see, act*. The left rail says how far each drone can be
trusted, the map shows where that leaves it, and the right rail holds the one thing to decide next, with the commands docked below
it. When contact drops, nothing disappears and nothing pretends: each drone's frame turns dashed, an error ring grows to scale
around the estimate, and an empty outline stays where the drone was last really seen. The headline on the right counts the silence
and lists one decision per aircraft. A command is armed, reviewed against what is actually known, and then queued, and the word
"acknowledged" appears only when the drone has answered.

| All current | Reviewing a command | Link restored |
| --- | --- | --- |
| ![Everything current](docs/screenshots/design-1-current.png) | ![Return home armed for Drone 2, with the route on the map](docs/screenshots/design-3-armed.png) | ![What changed while the link was down](docs/screenshots/design-4-restored.png) |

Also: [day theme](docs/screenshots/design-2-link-lost-day.png), [glove mode](docs/screenshots/design-2-link-lost-glove.png),
[narrow screen](docs/screenshots/11-narrow-link-lost-night.png).

## Try it (about 2 minutes)

```bash
./gradlew :webApp:wasmJsBrowserDevelopmentRun   # opens in the browser (needs WasmGC: current Chrome, Edge, Firefox, Safari)
./gradlew :desktopApp:run                       # or the desktop app
./gradlew :androidApp:assembleDebug             # Android tablet APK (needs the Android SDK with platform 37.1)
```

Requires JDK 21 (JetBrains Runtime 21 recommended). On Windows use `gradlew.bat`.

1. Press **Run 50-second scenario** in the banner. It drops the link at 3 s and jams GNSS at 10 s. One line tells you what to try at each step.
2. While the link is down, select a drone (keys `1`–`4`) and press **Hold position**. It shows *Queued*, and after 20 s *Expired*:
   an old command never fires late.
3. When the link returns, **Retry** from the Decisions list. It shows *Sent*, then *Acknowledged by drone*; never success before the drone confirms.
4. Toggle **Day/Night** and **Glove/Desktop** in the top bar. Glove mode uses 56 dp targets and slide-to-commit.

**Skip** or **Restart** the scenario at any time, or use **Chaos** to inject faults yourself.

## Decisions worth a look

- **Trust is part of the data type.** Every telemetry value is `Epistemic<T>`: *Verified* (under 2 s), *Stale*, *Extrapolated* (position
  with a growing error radius) or *Lost* (60 s+). Each state has four cues: colour, line style, icon and words. Colour is never the only one.
  [ADR 001](docs/adr/001-epistemic-ui-and-canvas.md)
- **Commands are honest.** Queued → Sent → Acknowledged/Failed/TimedOut, legal transitions only. Queued commands expire after 20 s, and the drone
  also refuses anything past its expiry. [ADR 002](docs/adr/002-command-lifecycle.md)
- **The map shows how well each drone is known.** Drones use the APP-6 friendly-air frame, drawn on Canvas, and the frame carries the
  trust state: solid (verified), dimmed (stale), dashed inside an error ring drawn to scale (estimated), crossed out (lost). An
  empty outline marks the last real fix. A line ahead of a verified drone shows the next 20 s, worked out from the positions it
  reported. Every drone is also a screen-reader node: "Drone 2, estimated, error 114 m, last seen 38 s".
- **Checked for colour-blind operators: colour alone fails.** With simulated deuteranopia, verified and stale are almost the same
  colour at night (ΔE 1.8). So each state also has its own icon, border pattern and word, and a test fails if two states share one.
- **Decisions, not alerts.** Problems become cards in a docked queue, with no modal dialogs. The right rail's order is what's going on, then what needs a
  decision, then details, with the commands always docked at the bottom. See the [design review](docs/design-review/README.md) for why.
- **Design tokens are the source of truth.** `design-tokens/tokens.json` generates the Kotlin theme at build time. `designRules` fails the
  build on raw colours or sizes outside the design system, own text styles, clickables that skip the 56 dp target, modal dialogs and
  "success" wording. `FigmaParityTest` fails when a colour, size, line height, font weight or component drifts from the Figma export.
  Contrast is tested for every colour pair in use.
- **Deterministic sim.** A pure 10 Hz step function with a seed; the UI only sees the ground station's beliefs, never ground truth.

More: [`docs/decisions.md`](docs/decisions.md) (running log), [`AGENTS.md`](AGENTS.md) (rules for contributors and coding agents).

## How this was built

I set the design system, the rules and the gate; AI agents wrote most of the code inside them: [how this was built](docs/how-this-was-built.md).

## Built with

Kotlin 2.5 Multiplatform and Compose Multiplatform 1.13 (desktop + Kotlin/Wasm). The map is hand-drawn on Compose Canvas: no map SDK, no API keys.
238 JVM tests (core 98, designsystem 31, shared 109; last run 2026-12-16): domain rules, every command transition, contrast on every surface layer, colour vision, parity with the Figma export, that every
figure on screen follows the snapshot, the map's visual hierarchy, components, keyboard flow, glove target sizes, map pointer input, label placement, velocity from reports,
the guided scenario and the reconnect card.

```bash
./gradlew ktlintCheck designRules :core:jvmTest :designsystem:jvmTest :shared:jvmTest
```

## Limits

- Synthetic 4 × 3 km terrain; a simple radio model (per-drone links, loss and delay; no propagation).
- Android: a debug APK builds and runs on a Pixel Tablet emulator (API 37.1), operated by touch. Not tested on a
  physical tablet. It opens in Glove density (56 dp targets, slide-to-commit).
- Only JVM tests run; the web build is verified by building and by a scripted walk in Edge, not by browser tests.
- The desktop app has not been walked through by hand by me; its logic is covered by the JVM UI tests.
- The console never sees a drone's velocity; the map's 20-second lines are derived from successive reported positions, so
  they lag a turn by up to about three seconds.
- The console doesn't predict battery on arrival: the sim doesn't report how fast the battery drains, so the review shows battery now.
- A full-bleed layout with floating panels was tried in a separate copy and not adopted; see
  [docs/layout-comparison.md](docs/layout-comparison.md).
- Builds on the development machine sometimes stalled inside Windows file calls; see "Build problems" in `docs/decisions.md`.
