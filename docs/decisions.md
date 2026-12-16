# Decisions log

Short, dated record of choices made while building. Bigger, longer-lived decisions get an ADR in `docs/adr/`.

## 2026-12-10

### Modules

- `core` (Kotlin Multiplatform, jvm + wasmJs, no Compose): contracts (`Epistemic`, `Command`), the sim, and the console facade.
  The sim lives in `dev.linklost.core.sim` and every type there is `internal`, so UI modules *cannot* import sim internals.
  The compiler enforces it, not a convention.
- The only public way into the sim is `ConsoleSimulation` / `ConsoleController`, which publish `ConsoleSnapshot`.
  A snapshot holds the ground station's beliefs (epistemic telemetry), never ground truth.

### Epistemic thresholds

- Age is measured from when a value was **measured** on the drone, not when it arrived. Latency therefore makes data older, as it should.
- Boundaries are inclusive on the worse side: age `< 2 s` Verified, `2 s ≤ age < 60 s` Stale, `≥ 60 s` Lost.
- Position is Verified only with a fresh report **and** a GNSS fix. Otherwise it is Extrapolated: dead-reckoned by the last reported velocity.
  The radius is `5 m + 3 m/s × time since position was last known`. With GNSS jammed that clock starts at the last GNSS fix; with a stale link it starts at the last measurement.
- 3 m/s growth is deliberately larger than the sim's INS drift (0.6 m/s). A test checks that the true position always stays inside the ring the operator sees.
- `Lost` keeps the last known value so the map can show a ghost of where the drone was.

### Command lifecycle

- Legal transitions only: `Queued→Sent|TimedOut`, `Sent→Acknowledged|Failed|TimedOut`. Every terminal state is final. A test checks all 25 pairs.
- Queued commands expire at **exactly** 20 s after creation. Expiry is checked *before* sending in each tick, so a command can't slip out at 20.0 s.
- Defence in depth: the drone also refuses any command that arrives after its expiry. An old command can't fire late even if it was sent at 19.9 s with high latency.
- Sent commands with no reply time out after 8 s (the round trip with extra latency is 5.4 s). TimedOut means "outcome unknown", and the card says so.
  A reply that arrives after TimedOut is ignored, because TimedOut is terminal. The mode telemetry shows what actually happened.
- Retry = a new command with a fresh 20 s expiry and `retryOf` pointing at the original, so the original keeps its terminal state.
  Both Failed and TimedOut can be retried (the spec only names Failed; retrying a timeout is the same operator need).
- To get a reproducible Failed path, the drone refuses `Resume route` below a 25 % battery reserve. Plover starts at 24 %.

### Sim

- 10 Hz, `tick × 100 ms` is sim time. `SimEngine.step(world, actions)` is a pure function. Randomness comes from a stateless SplitMix64 hash of `(seed, a, b)`, so there's no hidden RNG state.
- Fixed order within a tick: restore link → operator actions → physics → ground sends/expires commands → telemetry out → deliver due packets → raise cards.
- Operator actions are queued and applied at the start of the next tick. Same seed plus same actions on the same ticks gives identical snapshots (tested).
- Pacing is an injectable `TickClock`. The default uses coroutine `delay`, so tests run on virtual time.
- Radio: baseline 200 ms one-way. The latency chaos option adds 2.5 s, which makes telemetry Stale on purpose so the effect is visible.
  A link drop also discards packets already in flight.
- Recovery card: raised once per outage per drone when `now − last packet received ≥ 30 s`. Chaos link drops last 30 s, so the card appears right as the outage ends. Re-dropping extends it.
- Decision cards are de-duplicated by key (`link-<drone>-<lastRx>`, `cmd-<id>`, `battery-<drone>`), so a dismissed card is not raised again.

### Design system (phase 2)

- Fonts: IBM Plex Sans (400/600) plus **IBM Plex Mono 500 for numbers**. The Latin subset of Plex Sans
  has no `tnum` feature, so tabular figures come from a monospaced face instead of a font feature. OFL license in `designsystem/FONT-LICENSE-OFL.txt`.
- Added two decorative tokens, `line` and `contour`. The surface vs bg contrast is only 1.10:1, so panels need a divider.
  They are exempt from contrast rules and never the only cue.
- Text on filled accent uses `bg`, not `text`. Measured: text-on-accent is 1.59:1 at night, while bg-on-accent is 9.0:1.
- Status colours appear only as outlines, icons and text, never as fills. All 24 status/text pairs measure ≥ 5.7:1.
- `designRules` (root Gradle task, run in CI lint) fails the build on raw `Color(…)`, raw `dp/sp` or `core.sim` imports in UI modules.
  It was verified by planting a probe file with all three violations.

### Console (phase 3)

- Desktop commands are two-step: click or Space *stages*, then Shift+Enter or Confirm sends. Glove mode uses slide-to-commit, where the gesture is the confirmation.
  Decision-card choices send immediately, since the card is already a deliberate choice.
- The chaos drawer is a non-modal strip under the top bar. Esc cancels a staged command first and closes the drawer second.
- Extrapolated values show their **error radius** (±m) instead of an age. With GNSS jammed and the link up the age is ~0 s, which says nothing.
- The glove 56 dp test asserts the *requirement* (56), not the token. The first version read the token and passed with `minTarget = 40`.
  A mutation test caught that, and it now fails at 40.

### Build problems (honest record)

- Twice a Gradle daemon was left orphaned and held the cache lock. Builds also stalled intermittently in Kotlin compile tasks
  (`:shared:compileKotlinJvm`, `:designsystem:compileKotlinWasmJs`, `:shared:compileKotlinWasmJs`).
- 2026-12-10, time-boxed investigation (about 15 min):
  - Not memory. `jstat` during a stall showed under 1.5 s of total GC time.
  - Not stale Kotlin daemon session files. Three cold runs passed with up to four stale `.run` files present.
  - Not reproducible on demand. 5 warm and 3 cold re-runs all passed.
  - Two stalls caught live with `jhsdb jstack` (`jstack` itself could not attach). Both times the compiler thread
    was blocked inside a native Windows file call while writing output: `SetEndOfFile` (JVM class output) and
    `CreateFile` (Wasm output). The OS file layer did not return. This is not compiler logic.
  - Windows Defender real-time/on-access scanning is on (`MsMpEng`), and the OneDrive sync service is running.
- Probable cause (not proven): a filesystem filter driver (antivirus scanning) holding freshly written build outputs.
  Proving it needs admin tools that show which driver holds the handle.
- Recommended fix (needs the machine owner, system-wide security setting, not changed by me): exclude the project
  folder, `~/.gradle` and `~/.konan` from Defender real-time scanning, as Gradle's performance guide suggests.
- Mitigations in the repo: test tasks time out after 4 minutes. A stalled build is recovered by killing the Gradle and
  Kotlin daemons and re-running; the second attempt has passed every time so far.

### Follow-up (2026-12-10 morning)

- Map labels: `placeLabels` (pure, unit tested) tries eight spots per label and takes the first that is in bounds and clear
  of other labels and of drone markers. If every spot collides it falls back to the least overlap. The selected drone is placed first.
- Favicon: the browser's automatic `/favicon.ico` request returned 404. An empty `data:` icon in `index.html` stopped it;
  a re-run in Edge showed no console errors.

### Guided scenario

- A pure 50 s timeline (`GuidedScenario`) fires chaos actions at sim-time offsets: reset at 0 s, link drop at 3 s, GNSS jam at 10 s, wrap-up at 50 s.
  Each step replaces one hint line of 70 characters or fewer (a test enforces this). It runs on sim time, so it can't race the sim.
- First visit: a non-modal banner under the top bar names the thing ("A simulated drone console") and offers one primary action
  ("Run 50-second scenario") plus "Explore on my own". A UI test checks that both are on the first frame, with no ticks and no input.
- Skip clears every chaos effect. Restart (or "Run again") starts the timeline over with a reset. After dismissal, "Run guided scenario" is in the Chaos drawer.

### Pre-push check (2026-12-10)

- `gradlew` was tracked as `100644`, so on the Linux CI runner `./gradlew` would fail with "Permission denied".
  It is now `100755` (`git update-index --chmod=+x`).
- Every Gradle task named in `ci.yml` exists in the build (checked against `./gradlew tasks --all`); actionlint reports 0 errors.
- Tracked files contain no local paths, usernames, emails or secrets. The remaining third-party names are tool, platform or license names
  (JetBrains Runtime, Gradle, browsers, the IBM Plex font license), not product branding.

### Grouped link-loss cards

- One card per shared cause. Each drone has its own link. Every outage records its cause when it starts (`all@5100` for a fleet-wide
  drop, `relay2@5100` for the relay, `drone3@5100` for one drone), and a drone routed through a down relay takes the relay's cause.
  Drones silent for 30 s or more with the same cause share a card; a drone silent without a recorded cause (heavy packet loss) is
  grouped by the tick it went silent (`rx<tick>`).
- The card key is `link-<since>-<cause>`, where `since` is the earliest last report in the group. Two outages that start together
  but have different causes get separate cards. When the relay's outage cut the others off, the title names the relay.
- Choices: *All: Return home* / *All: Hold position* / *Dismiss*, plus one row per drone (Return home, Hold). Resume route is only in the command dock.
  A per-drone action issues that command and removes only that drone. The card is rebuilt with the new count and title, and a single remaining
  drone gets the plain single-drone actions. The card closes when no drones are left.
- Commands still go through the normal lifecycle: while the link is down they queue and expire after 20 s.

### Android tablet target

- Layout follows the AGP 9 template: `androidApp` (application) plus the `com.android.kotlin.multiplatform.library` plugin on `core`,
  `designsystem` (Android resources on, for the bundled fonts) and `shared`. compileSdk 37.1 (required by Compose Multiplatform 1.13), minSdk 24.
- `MainActivity` pads the console with `WindowInsets.safeDrawing`, because edge-to-edge is enforced on current Android.
- The Android SDK is in the user folder (`%LOCALAPPDATA%\Android\Sdk`). `local.properties` points at it and is git-ignored.
- Verified on a Pixel Tablet AVD (API 37.1, 2560×1600 @ 320 dpi = 1280 dp wide, so the wide layout), headless, with WHPX acceleration.
  Launch, the guided scenario by tap, scrolling, and a per-drone action on the grouped card (Kestrel → Holding) all worked, with no crash entries.
  Screens are in `docs/android/`.
- CI has an `android-build` job. It runs on GitHub and passes, like the other jobs.

### Mission planning

- What existed before: fixed scenario routes, no editing, three one-tap commands. The console also read routes from ground *truth*,
  which would have shown an unconfirmed route change. Fixed: the ground keeps `routes`, updated only by an **acknowledged** upload.
- Flow: *Edit route* copies the current route into a local draft. Tap the map to add a waypoint, drag one to move it, select and
  *Delete waypoint* (or the Delete key). *Review* lists exactly what will be sent and blocks it if a waypoint is outside the geofence.
  *Send route* (slide-to-commit in glove mode) issues one `UploadRoute` command.
- That command uses the same lifecycle as the others: Queued without link, Sent, then Acknowledged / Failed / TimedOut, with 20 s expiry
  and Retry carrying the waypoints. The drone also refuses an empty or out-of-geofence route and, like Resume, any route below the battery reserve.
- Not built (cut for time): inserting a waypoint between two others (adds append to the end), undo, and an editing map test with real pointer drags.
  The map gestures call pure functions (`RouteDraft`, `nearestWithin`), which are unit tested.

### Simulated video panel

- Frames come over the same link as telemetry, so the feed is `Epistemic<VideoFrame>`, classified by capture time.
  Live under 2 s; Stale (the last frame frozen, dimmed by a `scrim` token, labelled "STILL FRAME · mm:ss old"); Lost from 60 s
  ("NO VIDEO · last frame mm:ss ago", no image at all). The panel border uses the same line style and colour as every other trust state.
- GNSS jamming doesn't stop the feed (tested): video depends on the link, not on position.
- The picture is a heading-up slice of the synthetic terrain under the drone. There's no reticle, crosshair or targeting overlay, by design.

### Pointer and browser tests

- `MapPointerTest` sends real touch input to the map canvas: tap selects a drone at its *current* position (after 15 s of flight),
  tap adds a waypoint while editing, drag moves a waypoint, tap + Delete removes one.
- The drag test **found a bug**: `detectDragGestures` reports the start *after* touch slop, so a quick drag began 20+ px from the waypoint,
  missed it and panned the map. The map now hit-tests at the press (`awaitFirstDown`), then follows with `drag`.
- `tools/web-smoke.mjs` loads the production wasm bundle in a real Chromium-based browser (Edge or Chrome via `playwright-core`; no
  browser download): title marks a simulation, canvas mounts, two frames differ (it ticks), no console/page/HTTP errors. Not in CI yet.

### Sim time drift and redraw cost (measured)

- Drift: `DelayTickClock` now paces against absolute deadlines on an injectable `TimeSource`, so per-tick work no longer
  accumulates (it was about 5 % slow in the browser). After a stall of more than 5 ticks it resets instead of bursting. Tested with virtual time.
- Redraw cost, `./gradlew :desktopApp:redrawBench` (offscreen JVM/Skia on the development machine; 300 ticks after 60 warm-up, GNSS jammed):

  | Measured | avg | p95 | max |
  | --- | --- | --- | --- |
  | sim step only | 0.13 ms | 0.24 ms | 7.25 ms |
  | full console 1440×900 | 11.19 ms | 14.39 ms | 24.47 ms |
  | map only 900×840 | 4.00 ms | 5.27 ms | 11.08 ms |
  | video panel only | 0.81 ms | 0.97 ms | 5.76 ms |

  About 11 % of the 100 ms tick on average, with no frame over 25 ms. **Decision: no rendering optimisation.** The measurement doesn't justify it.
  Not measured: a real tablet, and the browser. Measure there before optimising.

## 2026-12-12

### Colours and surfaces (adapted from Astro UXDS)

- Read the Astro LICENSE first (`docs/licenses/ASTRO-UXDS-LICENSE.txt`): public domain in the US, royalty-free license elsewhere,
  copies must keep the notice and waiver. Judged clear enough to reuse values. The `astro-design-tokens` repo has no LICENSE file
  of its own; the main license covers the design system's visual components and style guides.
- Took four surface layers (`bg`, `header`, `surface`, `selected`) and the hues of four status colours. Kept hue and saturation,
  moved only lightness until every text pair is ≥ 4.5:1 on every layer (solver: keep hue, step HSL lightness). Values in `credits.md`.
- Trust states got their own tokens (`verified`, `stale`, `estimated`, `lost`), separate from `ok`/`warn`/`danger`, which commands
  and severities keep. Reason: before, "estimated" used the interactive accent, so an uncertainty ring looked like a selection.
  `ContrastTest` now checks every foreground on all four layers and asserts that estimated ≠ accent and the four trust colours differ.
- Meanings stay ours; no claim of Astro compliance.

### Telemetry formatting and reconnect badges

- Selected-drone telemetry is one aligned table: a muted label on the left, then the trust icon, a right-aligned
  tabular value (bundled IBM Plex Mono) and a muted unit (`FactRow`; the label and value column tokens of this first version were
  replaced by flexible rows and `layout.valueSlot` in the reskin). Position is split into
  East / North rows so the digits line up.
- The reconnect card shows per-drone badges: drift ("120 m NE of estimate", or "As estimated") and battery change ("−1 %").
  **Trade-off:** `DecisionCard` only carries text, and `core` was out of bounds, so `ReconnectSummary` parses the text strictly and
  falls back to the plain text when anything doesn't match. Tested against real sim output. Proper fix: structured fields on the card.

### Found, not fixed (core was out of bounds)

- Right after the link returns, the grouped critical "No link to 4 drones" card can be raised although the link is up
  (render: `docs/screenshots/states/reconnect-card-*.png`; raised 00:05 ago at T+00:40, i.e. at the moment of reconnecting).
  Probably the link-card check runs before the returning packets are counted on that tick. Needs a core test and fix.

### Cut for time

- Step 3 (directional drone symbols with velocity vectors, range rings, coordinate readout) and step 4 (full-bleed layout experiment
  in a copy) were not started. Three compile stalls (the known Windows file-call hang) cost about 25 minutes of the 2 hours.

### Fixed: "No link" card after the link was back (2026-12-12, afternoon)

- Root cause: link-loss cards were raised purely on time since last telemetry (≥ 30 s) and nothing ever withdrew them, so with
  the default 30 s drop the card fired on the last tick of the outage. When the drones reported 0.3 s later, it stayed on screen
  as a critical "No link" card on a healthy link.
- Fix: a drone that reports again leaves any open link-loss card; an empty card closes (`SimEngine.withdrawFromLinkCards`).
  Tests first: `noLinkCardSurvivesOnceTheDronesReportAgain` and `aDroneThatReportsAgainLeavesTheGroupedCard` failed, then passed.
- Two older tests (`aSecondOutageGetsItsOwnCard`, `ConsoleUiTest.recoveryCardAppearsAfterThirtySecondsOfLostLink`) looked for the
  card 31 s into a 30 s outage, i.e. they depended on the bug. They now extend the outage so the link is still down when they look.
- Glove: the reconnect card's battery badge wrapped alone under the callsign. Both badges now wrap as one pair. Glove screenshots
  render 2 600 px tall so the card is in frame.

### Cut (second time)

- Structured reconnect fields in `core` (the UI still parses card text; see above) and the map symbology work (directional symbols,
  velocity vectors, range rings, the touching "Geofence"/"Home" labels in narrow). Four more compile stalls cost about 25 minutes.

## 2026-12-12 (evening): map symbols, map polish, restraint, layout experiment

- Structured reconnect report. `DecisionCard.reconnect: ReconnectReport` carries per-drone drift (metres and an 8-point
  `CompassPoint`, null under 1 m) and battery before/after. `detail` is derived from it for screen readers; the UI parser
  (`ReconnectSummary`) is gone.
- Velocity is derived, not invented. The console snapshot has no velocity (and `core/` stayed frozen for the map work), so
  `MotionTracker` divides the distance between reported positions by the time between them over a 1–3 s window. No new
  report means no new sample: during an outage the last motion stays and is drawn in the drone's trust style. Cost: a turn
  shows up about three seconds late.
- Shape carries trust on the map. Verified = filled arrowhead; stale = hollow dashed arrowhead; estimated = open chevron
  (solid stroke: a dotted 16 px chevron read as noise) inside the dotted, to-scale uncertainty ring; lost = crossed circle, no
  direction. The heading cones are gone: the symbol is directional and the 30-second line shows where it is going.
- One label placement pass for drone labels, "Home", "Geofence" and ring distances, kept clear of symbols, velocity lines,
  the zoom controls and the legend, with an 8 px edge margin. Unpushed positions are preferred, which fixed labels squashed
  against the right edge in narrow; a label pushed away from its drone gets a hairline leader.
- Hierarchy. Selected and problem drones (not verified, or named on a warning/critical card) are full size with boxed
  labels; healthy ones are 80 % size with quiet labels. Only the selected drone's route shows waypoints. New `grid` token,
  calmer contours, hairline geofence; a test keeps decoration quieter than every state colour.
- Restraint. Quiet `Emphasis` for settings; healthy statuses without outlines; section titles demoted; title 18 → 16 sp;
  Situation split into short labels in an 84 dp column. Per-screen questions: `docs/design-review/step3-restraint/NOTES.md`.
- Layout experiment (full-bleed map, floating panels, docked commands) built in a copy, not merged; see
  `docs/layout-comparison.md`. Recommendation: keep the docked layout, consider a command dock.
- Build stalls happened again (compile tasks hung in Windows file calls); each was recovered with the known workaround.

## 2026-12-13: core run

### Command cancel (step 1)

- New terminal state `Cancelled`, reachable only from `Queued` (`CommandLifecycle.markCancelled`, `canCancel`). A sent command
  cannot be called back: the drone may already be acting on it, so a cancel for it is a no-op.
- `ConsoleAction.CancelCommand(id)`. Operator actions are applied at the start of a tick, before the ground station sends, so
  a cancel that lands on the tick the link returns wins: the command is never sent. One tick later it was already sent and
  the cancel is ignored (both orders are tested).
- Defence in depth: the ground also sends a `CancelNotice`, and the drone refuses any copy of a cancelled command (by notice
  or by its status) with "Cancelled by the operator; the drone refused it." Replies to a cancelled command are ignored,
  because the ground only acts on replies to `Sent` commands.
- Cancelled commands raise no decision card and are not counted as pending, so the same command can be issued again.
- Test edited on purpose: `CommandLifecycleTest.transitionTableIsExactlyTheLegalSet` lists every legal transition; it now
  includes `Queued -> Cancelled`, because adding that transition is the point of this step.
- UI (minimal control, visuals otherwise unchanged): a "Cancel" button under a queued command in the dock, with the semantic
  label "Cancel queued <command> for <drone>"; it inherits the 56 dp minimum target in glove mode (tested).

### Per-drone links and partial failures (step 2)

- Each drone has its own link with separate uplink (ground to drone) and downlink legs, a loss rate and extra latency. Heron is
  the relay; a drone set to `routeViaRelay` also needs the relay's leg, and gets one extra 100 ms hop. Nobody routes through
  the relay by default, so the default sim, every existing test and 65/66 renders are unchanged.
- Every outage records its cause ("all@t", "relay2@t", "drone3@t"); a relayed drone inherits the relay's cause. Link cards
  group by cause: relay plus dependents in one card ("Relay Heron down: no link to 3 drones…"), an unrelated failure at the
  same moment in its own. A silent drone with no recorded cause (heavy loss) falls back to the old same-tick grouping.
- Packet loss uses seeded noise per tick, drone and channel, so lossy runs replay exactly; a loss rate of 0 draws nothing.
- Sensor faults (GNSS lost on one drone, stuck battery sensor, failed camera) freeze that reading with its own time, so each
  telemetry field has its own trust state. One card per drone and fault, raised only while the link is fresh and withdrawn
  when the fault clears. Area jamming raises no per-drone GNSS card (the top bar already shows it).
- Scenarios are JSON, read by a small hand-written parser (core has no JSON dependency) that reports every problem with an
  event number or a line and column. The guided scenario is one of three built-ins and maps to exactly the old actions.
- Test edited (API change, not behaviour): `SimulationTest` builds a `CommandReply` by hand and now passes its `droneId`.
- Pi-lens `kotlin-no-var` warnings left as they are: Compose state, the parser cursor, hash arithmetic, sim loops.

### Message realism and command semantics (step 3)

- Per-link jitter, duplicate rate and clock offset (new fault kinds, all off by default); loss and latency from step 2.
- Commands are at-most-once by id (the drone remembers its answer); the ground retransmits unacknowledged commands every
  2 s until the 8 s timeout; expiry is still checked on every copy. Telemetry is latest-wins by sequence number;
  timestamps are capped at arrival. Full reasoning: `docs/adr/003-delivery-semantics.md`.

## 2026-12-15: reskin to the approved Figma design

### Docked rails, not a full-bleed map

- Know on the left (fleet, trust key, video), see in the middle, act on the right (headline, decisions, details, command dock). The
  floating version was already tried (`docs/layout-comparison.md`): its panels covered the geofence and the drones at the edges.
  On this screen a covered drone is a wrong answer, so the map gets less area but nothing lies on top of it except zoom controls.
- The command dock has a fixed place and its status line sits *above* the buttons, so a new status never moves a button under
  the pointer. Figma has the note below. Each fleet row reserves its command slot for the same reason.
- A three-drone outage fits at 1440×900 in glove density with 56 dp targets, and a four-drone one fits on desktop. Both are
  tested against unclipped bounds, because a scrolling rail would otherwise hide the overflow. With four drones in glove
  density all rows still show, but Dismiss and the details below them need a scroll.

### Map symbols informed by APP-6

- Replaces our own arrowheads. The friendly-air frame is a shape operators may already know, and APP-6 already uses a dashed frame
  for "anticipated", which is what an estimate is. Informed by, not compliant: colour means trust here (`docs/credits.md`).
- Symbols stay upright, so course is shown by the line ahead, and only for verified drones. An estimate gets the track from
  its last fix instead: what we knew, and how far we have guessed since.
- Labels may not cover a last-fix outline, its track or the error ring. On a narrow map only the selected drone's label keeps
  its chip, because four chips hid the routes; symbol shape and the fleet list still carry the state.

### Colour vision: colour alone fails

CIEDE2000 distance (a standard colour-difference score) between trust colours, after Machado et al. 2009 at severity 1.0. Below about 10 we
treat a pair as too close. The columns are typical vision, deuteranopia (green-blind) and protanopia (red-blind).

| Pair | Night: normal / deut. / prot. | Day: normal / deut. / prot. |
| --- | --- | --- |
| verified – stale | 40.4 / **1.8** / **9.0** | 39.8 / **5.1** / **4.2** |
| verified – estimated | 54.8 / 55.4 / 52.1 | 44.3 / 43.4 / 42.5 |
| verified – lost | 72.7 / 16.0 / 28.7 | 64.8 / **7.7** / **9.9** |
| stale – estimated | 53.9 / 56.1 / 50.7 | 44.9 / 46.2 / 41.8 |
| stale – lost | 37.0 / 16.7 / 23.0 | 20.3 / **2.7** / **5.7** |
| estimated – lost | 58.9 / 41.7 / 32.3 | 52.5 / 47.1 / 41.3 |

- We kept the colours (they also have to pass the contrast tests) and rely on glyph, border and word. `ColourVisionTest` pins the
  table and fails if two states share any of those three. This is a calculation, not a test with colour-blind people.
- That is why **Lost has a long-dash border** where Figma draws it solid: solid is already Verified's border.

### Where the build differs from Figma, and why

- Commands: Hold, Resume, Return. Core has no Loiter or Land, and core was frozen. No digits on the buttons: `1`–`4` select drones.
- Figures: only what the snapshot has. No satellite count, no latitude and longitude (local metres instead), no battery on arrival
  (battery now instead). Time home is the straight-line distance at the current speed, marked "≈". `DataHonestyTest` feeds
  unusual values and checks that the screen follows.
- Recommended marks the first choice core offers for a card. Retry is never recommended: repeating a command whose outcome is
  unknown should be a deliberate choice.
- Restored card: no drift outlines on the map. The report holds distance and direction, not the estimated position itself.
- Kept although Figma leaves them out: Chaos, zoom and Fit, faint contours, Edit route.

### Figma parity (design-tokens/figma-export.json)

`FigmaParityTest` loads the Figma export and compares it with `tokens.json`, the generated Kotlin and the theme. Colours (21 variables, both modes), spacing, radius,
stroke, rail widths, density (control height, gap, body text) and every text style's size and line height match. Every Figma component maps to declared code
(the mapping is in the test; Status/Item, Video, Command/Panel, Status/Strip and the four Map/* pieces live in `:shared` because they only exist on the console screen).

Font weights match too (Plex Sans Regular and SemiBold, Plex Mono Medium): the test fails on any difference in family, size, line height or weight.

**In code, not in Figma:** the `ok` colour (command acknowledged, same hex as `verified`), the decorative `contour` colour, `space/xxl`, and `stroke/regular`, and the layout slots (`valueSlot`, `commandSlot`, and so on).

### Pixel-sharp lines (visual check at 1x and 2x)

`:desktopApp:screenshots` also renders the four design states in Night, Day and Glove at 1x and 2x into `desktopApp/build/visual-check`.
At 1x three things blurred. Map labels and waypoint squares landed between pixels, so their outlines drew as two grey pixels; they are
now snapped to whole pixels. The dotted style used 1.5 dp dots, which split unevenly across pixels; it is now 1 dp dots with 2 dp gaps
(`LineStyle.Dotted`, was 1.5 and 3). Figma's dotted borders and the error ring should use the same 1 and 2.
