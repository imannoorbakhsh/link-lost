# Walkthrough (for the author)

How Link Lost fits together, the decisions that shape it, where it is weak, and the hard questions to expect.
All numbers here come from runs in this repo. Where something was not run, it says so.

## 1. How the code fits together

```text
core  (pure Kotlin, no UI)
 ├─ epistemic/   Epistemic<T> + EpistemicPolicy   ← every value carries how much to trust it
 ├─ command/     Command + CommandLifecycle       ← legal transitions only, 20 s expiry, 8 s ack timeout
 ├─ sim/         World, SimEngine.step (internal) ← pure 10 Hz step: (world, actions) -> world
 └─ console/     ConsoleSimulation, ConsoleController, ConsoleSnapshot, ConsoleAction
                 ↑ the only public door into the sim
designsystem  tokens.json -> generated theme; glyphs; components (StateChip, TelemetryValue, RosterRow, DecisionRow,
              FocalHeader, ReviewPanel, ReconnectPanel, LlButton, slide-to-commit); Canvas symbols. Depends on core types only.
shared        ConsoleScreen (stateless) + LinkLostConsole (stateful host), map, video panel,
              guided scenario, route planning. UI state = ConsoleUiState + pure reduce().
              MotionTracker: velocity from successive reported positions (pure, tested).
              LabelLayout: one placement pass for every map label, kept off symbols, lines and overlays.
desktopApp / webApp / androidApp   thin entry points (Android starts in Glove density)
```

**One tick, end to end:**
1. `ConsoleController.run()` waits on a `TickClock`, which paces against absolute deadlines.
2. `ConsoleSimulation.tick()` passes the queued operator actions to `SimEngine.step`.
3. The step runs: physics → ground station sends or expires commands → telemetry goes out → packets due now are delivered → decision cards are raised.
4. `project(world)` builds a `ConsoleSnapshot` of what the **ground station believes**: `Epistemic` values, commands, cards. It never contains ground truth.
5. Compose collects the `StateFlow`. Operator input becomes `UiIntent → reduce() → (new UI state, [ConsoleAction])`, and the actions are queued for the next tick.

**Rules the build enforces:**
- `designRules` fails on raw colours, dp, sp or density-scaled pixels in UI code, on own text styles, on clickables that skip
  `Modifier.interactive` (56 dp in glove mode), on modal dialogs, on "success" wording, and on any `core.sim` import outside `core`.
  It also checks the token floors: text at least 12, glove targets at least 56.
- `FigmaParityTest` compares colours (both modes), sizes, text styles and components with `design-tokens/figma-export.json`.
- Sim types are `internal`, so the compiler rejects imports even without that check.
- Contrast is tested for every colour pair in use.

## 2. Five decisions and their trade-offs

| Decision | Why | Cost / trade-off |
| --- | --- | --- |
| **Trust is part of the data type** (`Epistemic<T>`: Verified < 2 s, Stale, Extrapolated, Lost ≥ 60 s). Each state gets colour + line style + icon + words. | The UI cannot show a value without its trust level. That removes the main failure: acting on old data that looks live. | More verbose UI code, and every component needs four states. The thresholds are guesses (see the open questions in `design.md`). |
| **Commands never claim success early**: Queued → Sent → Acknowledged/Failed/TimedOut; queued expires at 20 s; the drone also refuses expired commands; a retry is a new command. | No silent "it worked". An old command can't fire minutes later after the link returns. | A late acknowledgement after a timeout is ignored, so the operator must check the drone's mode. More states to explain. |
| **Pure, deterministic sim** behind a facade: `step(world, actions)`, seeded hash noise, actions applied on the next tick. | Every rule is unit-testable with exact boundaries (the 30 s card, 20 s expiry, 60 s Lost). Runs replay identically. | The sim is simple: per-drone links with loss, delay and jitter but no propagation, synthetic terrain, no wind. The UI is honest about a toy world. |
| **Decisions, not alerts**: one docked queue, decisions first in the right rail; link loss grouped into **one card per cause** with group and per-drone actions. | What to do next is the first thing on screen; no modal interrupts. | The cause is the recorded outage (a relay, a link drop); a drone that went silent without one falls back to grouping by the tick it went silent. |
| **Canvas map and tokens, no SDKs**: everything drawn on Compose Canvas; theme generated from `tokens.json`. | No API keys, works on desktop, web (Wasm) and Android from one codebase; the design system is enforced, not suggested. | No real geography; map rendering and hit-testing are ours to maintain. |

## 3. Known weaknesses (honest list)

- **Testing reach:**
  - 244 JVM tests (core 101, designsystem 31, shared 112), a scripted browser smoke test, and pointer tests on the map.
  - **No** wasm unit tests in a browser, and **no** Android instrumented tests.
  - The Android build was checked by a manual emulator walk; the desktop app was never clicked through by hand.
  - The latest commits are not pushed, so CI has not run on them. The Android CI job has never run on GitHub; the Android build was run locally once.
- **Performance** was measured only offscreen on one desktop: 11.2 ms average and 14.4 ms p95 per 10 Hz tick for the whole console. It has not been measured on a real tablet or in the browser.
- **UX claims are desk assumptions** (`design.md`); there are no field tests yet (`field-test-notes.md` is an empty form).
- **Domain shortcuts:**
  - Card text is built in `core` (no localisation).
  - Inserting a waypoint between two others isn't supported, and there's no undo.
  - The drone keeps its last mode on link loss (real lost-link behaviour varies).
  - The console never sees a drone's velocity. The map's 20-second lines come from `MotionTracker`, which divides the distance
    between reported positions by the time between them over a 1–3 s window. They lag a turn by up to about three seconds.
  - The map's camera fits the whole canvas. The pointer tests assume that fit, which is one reason the full-bleed layout
    experiment was not adopted (`docs/layout-comparison.md`).
- **Build environment:** compiles on the development machine stalled intermittently inside Windows file calls, probably antivirus scanning (`decisions.md` → Build problems). A killed compile could leave stale classes; the retry script deletes compiled output before retrying.

## 4. Twelve hard interview questions and honest answers

1. **"How much of this did you write versus an AI agent?"**
   An AI coding agent wrote most of the code and docs under my direction. I set the brief, the rules, the order and the cuts, and I reviewed the results.
   *Give your own honest split here; `docs/ai-overrides.md` lists candidate moments where you redirected the agent, for you to confirm.*
2. **"Why not just show the last value with a timestamp?"**
   Timestamps make the operator do arithmetic under pressure. Trust as a type forces every surface to show the state, and the redundant cues (line style, icon, words) also work for colour-blind users and in glare.
3. **"How do you know the uncertainty ring is honest?"**
   It grows at 3 m/s, which is faster than the sim's worst INS drift (0.6 m/s). A test checks that the true position always stays inside the ring the operator sees. That is honest **for this sim**; a real system would need a calibrated error model.
4. **"What happens to a command sent just before the link drops?"**
   If no acknowledgement arrives within 8 s it becomes *Timed out · outcome unknown*. A late acknowledgement is ignored by design, so the history never moves backwards, and the mode telemetry shows what really happened.
5. **"Your 2 s / 60 s / 20 s numbers: where are they from?"**
   They're reasoned defaults, not research. They live in one place, and each boundary is tested; I would tune them with operators. That's listed as an open question.
6. **"How did you test the UI, not just the logic?"**
   - Compose UI tests: stale rendering, the command flow, keyboard, glove target sizes (asserted against the 56 dp requirement, not the token), and real pointer input on the map.
   - A scripted browser smoke test, and screenshots of every state, which I reviewed and fixed.
   - The drag test caught a real bug: drags started after the touch slop, so they missed the waypoint.
7. **"What was the hardest bug?"**
   Builds that hung at random, which looked like compiler bugs. Thread dumps showed them stuck inside Windows file calls. Killing a stuck build could also leave stale classes that looked up to date, so a fix appeared not to work. Both are written up with the evidence.
8. **"Is it fast enough?"**
   On desktop, offscreen, the whole console costs about 11 ms per 10 Hz tick (11 % of the budget), so I didn't optimise. I haven't measured a tablet or the browser; I would do that before any optimisation.
9. **"What would you change with two more weeks?"**
   - Field-test with three operators and act on the results.
   - Run CI for real and add browser and Android tests.
   - Move user-facing wording out of the domain.
   - Waypoint insert and undo.
   - Calibrated link and error models, so the thresholds come from data instead of reasoned defaults.
10. **"Where do the colours come from?"**
    The surface layers and the trust-state hues are adapted from Astro UXDS's published tokens, used under its license and credited in
    `docs/credits.md`. I kept the hues and moved only lightness until every text pair passes 4.5:1 on every layer, which the build tests.
    The meanings are mine: Astro grades *severity*; Link Lost grades *trust in a value*. The one deliberate change from before:
    "estimated" got its own teal so an uncertainty ring no longer looks like the blue of a selection or a button.
11. **"How does the map show what you don't know?"**
    With shape first, colour second. A verified drone has a solid frame; stale is the same frame, dimmed; an estimate has a dashed
    frame inside an error ring drawn to scale, with an empty outline where the drone was last really seen; lost is greyed and crossed
    out. The 20-second line ahead of a verified drone is worked out from the positions it reported, never invented. The frame is
    informed by NATO APP-6, where dashed already means "anticipated". Colour alone would not work: with deuteranopia, verified
    and stale are nearly the same colour at night, and a test documents that.
12. **"Why should we trust a demo built this fast?"**
    Trust the parts that are checked, not the speed:
    - the contracts have exhaustive boundary tests;
    - the design rules fail the build;
    - every claim in the docs points to a run.

    And look at what's listed as not done; that list is deliberately in the open.
