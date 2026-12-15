# Link Lost

> **This is a simulation.** Link Lost is a portfolio demo, not a product. It cannot connect to or control any real vehicle,
> radio or navigation system. All drones, telemetry, jamming and link loss come from a deterministic simulator in this repo.
> No weapons, no targeting, no real company branding.

**What it is:** an operator console where one person supervises four recon/relay drones while GNSS is jammed and the
command link drops. The design question: *how do you show an operator what they actually know, when the data stops arriving?*

![Console 34 s into a link loss: every value marked stale or extrapolated, recovery decisions first in the side panel](docs/screenshots/03-link-lost-night.png)

## Try it (about 2 minutes)

```bash
./gradlew :webApp:wasmJsBrowserDevelopmentRun   # opens in the browser (needs WasmGC: current Chrome, Edge, Firefox, Safari)
./gradlew :desktopApp:run                       # or the desktop app
./gradlew :androidApp:assembleDebug             # Android tablet APK (needs the Android SDK with platform 37.1)
```

Requires JDK 21 (JetBrains Runtime 21 recommended). On Windows use `gradlew.bat`.

1. Press **Run 50-second scenario** in the banner. It drops the link at 3 s and jams GNSS at 10 s. One line tells you what to try at each step.
2. While the link is down, select a drone (keys `1`–`4`) and press **Hold position**. It shows *Queued*, and after 20 s *Timed out*:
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
- **Decisions, not alerts.** Problems become cards in a docked queue, with no modal dialogs. The side panel order is what's going on, then what needs a
  decision, then details. See the [design review](docs/design-review/README.md) for why.
- **Design tokens are the source of truth.** `design-tokens/tokens.json` generates the Kotlin theme at build time, and a build check rejects
  raw colours or sizes outside the design system. Contrast is tested for every colour pair in use.
- **Deterministic sim.** A pure 10 Hz step function with a seed; the UI only sees the ground station's beliefs, never ground truth.

More: [`docs/decisions.md`](docs/decisions.md) (running log), [`AGENTS.md`](AGENTS.md) (rules for contributors and coding agents).

## Built with

Kotlin 2.5 Multiplatform and Compose Multiplatform 1.13 (desktop + Kotlin/Wasm). The map is hand-drawn on Compose Canvas: no map SDK, no API keys.
85 JVM tests: domain rules, every command transition, contrast, components, keyboard flow, glove target sizes and the guided scenario.

```bash
./gradlew ktlintCheck designRules :core:jvmTest :designsystem:jvmTest :shared:jvmTest
```

## Limits

- Synthetic 4 × 3 km terrain; one shared link for all drones.
- Android: a debug APK builds and runs on a Pixel Tablet emulator (API 37.1), operated by touch. Not tested on a
  physical tablet. It opens in Glove density (56 dp targets, slide-to-commit).
- Only JVM tests run; the web build is verified by building and by a scripted walk in Edge, not by browser tests.
- The desktop app has not been walked through by hand by me; its logic is covered by the JVM UI tests.
- Sim time runs slightly slower than wall time (tick pacing); the mission clock always shows sim time.
- A link drop raises one card per drone, which is noisy. Grouping them is the next design task.
- Builds on the development machine sometimes stalled inside Windows file calls; see "Build problems" in `docs/decisions.md`.
