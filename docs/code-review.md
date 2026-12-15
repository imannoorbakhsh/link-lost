# Code review: Link Lost (self-review, 2026-12-10)

Written as a strict senior reviewer of my own code, after tasks 1–4.
Severity: **S** = serious (fixed in this pass), **M** = medium (fix soon), **L** = low (note).
"Fixed" means changed and covered by the test named; nothing here is claimed without a run.

## Summary

The domain core is in good shape: a pure step function, `internal` sim types, legal-transition-only commands, and boundary tests.
The weak spots were at the edges: input validation, the coroutine loop's failure path, long-session growth, and Compose
gesture code that captured stale values. All serious items are fixed; the medium items are performance and test reach.

## Findings

| # | Area | Sev | Finding | Status |
| --- | --- | --- | --- | --- |
| 1 | Error handling | S | `IssueCommand`/`UploadRoute` for an unknown drone was accepted, then crashed the tick on delivery (`drones.first { }` throws). | **Fixed.** Ignored at intake (`World.hasDrone`). Test: `RobustnessTest.commandsForUnknownDronesAreIgnoredNotCrashing`. |
| 2 | Coroutines / error handling | S | `ConsoleController.run()` had no failure path: any exception in a tick propagated out of `LaunchedEffect` and took the app down, with no message. | **Fixed.** Non-cancellation exceptions stop the loop and are published on `failure`; the console shows "Simulation stopped: …". `CancellationException` is rethrown. Test: `aFailingLoopStopsAndReportsInsteadOfCrashing`. |
| 3 | State | S | `GroundState.commands` grew for the whole session and was walked every tick. | **Fixed.** Pruned to the newest 100, plus live commands and any command an open card refers to. Tests: `commandHistoryIsBounded`, `pruningKeepsCommandsThatOpenCardsReferTo`. |
| 4 | Compose state capture | S | The map tap handler lived in `pointerInput(snapshot.drones.size)`, so it captured the *first* snapshot and hit-tested drone positions that were never updated. | **Fixed** (during mission planning). Handlers read `rememberUpdatedState` values. **Test gap:** no pointer-level map test (see #11). |
| 5 | Compose side effects | S | `cam()` wrote `camera` state from inside the draw phase. | **Fixed.** The fitted camera is derived, not written. |
| 6 | State / UX | S | Any resize reset the camera (`onSizeChanged { camera = null }`), so the operator lost pan and zoom on a window resize or the narrow-layout switch. | **Fixed.** Only the initial fit depends on size. |
| 7 | Coroutines | M→fixed | The guided scenario used `LaunchedEffect(snapshot.nowMs)`: a new coroutine every 100 ms. | **Fixed.** One collector on `controller.state`. |
| 8 | Correctness | S→fixed | `DroneView.route` came from ground *truth*, so a route change would show before the ground could know it. | **Fixed** (mission planning). The ground keeps `routes`, updated only on acknowledgement. Test: `RouteUploadTest`. |
| 9 | Recomposition / perf | M | The whole `ConsoleScreen` recomposes 10×/s because the snapshot changes every tick. The map redraws a few thousand contour segments every frame and measures label text each frame; the video panel redraws too. It was smooth on the Pixel Tablet emulator and desktop, but that was not profiled. | Open. Cache static layers (grid, contours, geofence) with `drawWithCache` keyed on camera + theme; give panels stable, narrower inputs. |
| 10 | Time | M | `DelayTickClock` paces with `delay(100)` plus tick work, so sim time runs slow (about 20 s per 21 s seen in the browser). | Open. Schedule against a monotonic deadline (`TimeSource.Monotonic`). Documented in README limits. |
| 11 | Tests | M | No pointer-level tests for map gestures (tap select, tap add, drag move); no browser (wasm) test run; no Android instrumented test (Android was verified by a manual emulator walk). | Open. Map gestures call pure functions (`nearestWithin`, `RouteDraft`, `Camera`), which are tested. |
| 12 | Architecture | M | Human-readable card titles and details are built in `core` (domain). Fine for one language, but it couples wording to the sim. | Open. Move to a presentation mapper in `shared` if localisation matters. |
| 13 | Coupling | L | `resolve(IssueFor)` recovers the outage tick by parsing the card id (`link-<lastRx>`). | Note. Store `lastRx` on the card if the key format changes. |
| 14 | Threading | L | `ConsoleSimulation` is not thread-safe; it's safe because dispatch and ticks both run on the UI dispatcher. | Documented on the class. |
| 15 | Input | L | Number keys map the top row only; the numpad is not mapped. | Note. |
| 16 | Build | L | `designsystem` and `shared` declare an Android target but no Android host tests, so AGP warns. Tests run on the JVM target. | Note. |

## Not issues (checked)

- Command lifecycle: every transition goes through `CommandLifecycle`. The 25-pair legality table and the 20 s and 8 s boundaries are tested.
- No raw colours, sizes or sim imports in UI code (`designRules` fails the build; verified by planting a violating file).
- Contrast for every colour pair in use is tested.

## Run

After the fixes: `ktlintCheck designRules :core:jvmTest :designsystem:jvmTest :shared:jvmTest :desktopApp:assemble` passed,
with 52 core, 7 design-system and 54 console tests. Two attempts stalled on the known Windows file-call issue and the third passed.
