# Link Lost

> **This is a simulation.** Link Lost is a portfolio demo of an operator console. It is not connected to,
> and cannot control, any real vehicle, radio or navigation system. All drones, telemetry, jamming and link
> loss come from a deterministic simulator in this repo. No weapons, no targeting, no real company branding.

One operator supervises four simulated recon/relay drones while GNSS is jammed and the link drops.
The interface is built around *what the operator actually knows*: every telemetry value says whether it is
**Verified**, **Stale**, **Extrapolated** or **Lost**, using colour, line style, icon and words together.

![Console with the link lost: stale telemetry, extrapolated positions and recovery cards](docs/screenshots/03-link-lost-night.png)

More states (day/night, glove, narrow, GNSS jammed, command failed) are in [`docs/screenshots`](docs/screenshots).

## Run it

You need JDK 21. JetBrains Runtime 21 is recommended because Compose Hot Reload requires it.
Point `JAVA_HOME` at it, or let Gradle provision it from `gradle/gradle-daemon-jvm.properties`.

```bash
./gradlew :desktopApp:run                          # desktop
./gradlew :desktopApp:hotRun --auto                # desktop with Compose Hot Reload
./gradlew :webApp:wasmJsBrowserDevelopmentRun      # web (Kotlin/Wasm) dev server
./gradlew :webApp:wasmJsBrowserDistribution        # web bundle -> webApp/build/dist/wasmJs/productionExecutable/
./gradlew :desktopApp:screenshots                  # re-render docs/screenshots from deterministic sim states
```

On Windows use `gradlew.bat`. The web build needs a browser with WasmGC (current Chrome, Edge, Firefox, Safari).

### Try the scenario

1. Open **Chaos** in the top bar and press **Drop link 30 s**. Telemetry turns Stale, positions become
   Extrapolated with growing rings, and recovery cards arrive in **Decisions** at 30 s.
2. **Jam GNSS**: positions are Extrapolated even with a live link, and the ±m radius grows.
3. Select **4 Plover** (key `4`) and send **Resume route**. The drone refuses it (battery below reserve),
   so the command shows **Failed** and a Retry card appears.
4. With the link down, send any command: it stays **Queued** and times out at 20 s, so it never runs late.

Keys (desktop density): `1`–`4` select, `Space` stages Hold, `Shift+Enter` confirms, `Esc` cancels/closes.
Glove density swaps buttons for slide-to-commit with 56 dp targets.

## Checks

```bash
./gradlew ktlintCheck designRules                                  # lint + design-system rules
./gradlew :core:jvmTest :designsystem:jvmTest :shared:jvmTest      # unit + UI tests
./gradlew :desktopApp:assemble :webApp:wasmJsBrowserDistribution   # both builds
```

## Architecture

| Module | What | Depends on |
| --- | --- | --- |
| `core` | Contracts (`Epistemic<T>`, `CommandLifecycle`), the 10 Hz seeded sim (`internal`), and the console facade (`ConsoleSimulation`, `ConsoleController`, `ConsoleSnapshot`) | coroutines |
| `designsystem` | Theme generated from `design-tokens/tokens.json` at build time, glyphs, components | core |
| `shared` | Console screen: top bar, roster, Canvas map, side panel, chaos drawer, keyboard | designsystem |
| `desktopApp`, `webApp` | Thin entry points | shared |

- The sim is a pure `step(world, actions)` function. The UI sees only `ConsoleSnapshot` (the ground station's
  beliefs), never ground truth. That rule is compiler-enforced: sim types are `internal`.
- Decisions: [`docs/decisions.md`](docs/decisions.md), [ADR 001](docs/adr/001-epistemic-ui-and-canvas.md),
  [ADR 002](docs/adr/002-command-lifecycle.md). Contributor rules: [`AGENTS.md`](AGENTS.md) / [`CLAUDE.md`](CLAUDE.md).

## Known limits

- Synthetic terrain and a 4 × 3 km local frame. No real geography or map tiles.
- One shared link for all drones; there are no per-drone radio paths.
- A late acknowledgement for a command that already timed out is ignored by design (see ADR 002).
- Android is not built yet.
- Web tests are not run (only JVM tests). Wasm is verified by building it.
- The sim clock advances by `delay(100)` per tick plus the tick's own work, so sim time runs slightly slower than
  wall time (measured in the browser: about 20 s sim per 21 s wall). The mission clock always shows sim time.
- Map labels avoid each other and the drone markers, but can still sit over a route line or an uncertainty ring.
- On the development machine, Kotlin compile tasks sometimes stall inside Windows file calls (probably real-time
  antivirus scanning). See "Build problems" in `docs/decisions.md`: kill the Gradle/Kotlin daemons and re-run.
