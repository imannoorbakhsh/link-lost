# Progress log (core run, started 2026-12-12 23:48)

Resume point for an interrupted run. Updated after every step: what is done, what failed, what is next, decisions.

Rules for this run: `core/` unfrozen; visuals frozen (no colour, layout, size or style changes; new UI only where a new
core feature needs a minimal control); every step ends with the gate (ktlintCheck, designRules, all JVM tests, desktop and
web builds) and a byte comparison of all rendered screenshots against the previous step. Android once at the end.

How the comparison works: `./gradlew :desktopApp:screenshots` renders 66 PNGs (top-level, `states/`, `review/`). Each set is
copied outside the repo and compared byte for byte. Two renders of the same code are byte-identical (checked at step 0),
so any difference is a real change and must be intended.

## Step 0: baseline (done, 23:51)

- Gate: ktlintCheck, designRules, 153 JVM tests (core 63, designsystem 11, shared 79; 0 failed, 0 skipped), desktop and
  web builds: all passed.
- Screenshots: 66 renders saved as the baseline; a second render was byte-identical (66/66).
- Backup: `../NestAI-backup-1212-2348-step0`.

## Step 1: command cancel (done, 00:17)

- Core: `Cancelled` state (only from Queued), `CancelCommand` action, drone-side refusal via `CancelNotice` or status.
- UI: Cancel button under a queued command in the dock (semantic label, 56 dp in glove).
- Tests: 165 (core 71, designsystem 11, shared 83), 0 failed, 0 skipped. New: 7 sim tests (cancel during outage, same-tick
  race won by cancel, one tick late ignored, finished/unknown ids, timed out, drone refuses by notice and by status), the
  lifecycle cancel test, 2 reducer tests, 2 UI tests. One test edited on purpose (transition table), see decisions.md.
- Gate: ktlint, designRules, JVM tests, desktop and web builds passed.
- Screenshots: 65/66 byte-identical to step 0. The one difference, `17-command-queued-night.png`, is intended: Cancel
  buttons under the two queued commands.
- Backup before this step: `../NestAI-backup-1212-2351-step1`.

## Step 2: per-drone links and partial failures (done, 02:50)

- Interrupted once by a usage limit after the core edits (00:26); resumed 02:20, compiled, finished and verified.
- Tests: 185 (core 91, designsystem 11, shared 83), 0 failed, 0 skipped. New: 12 link/sensor tests, 8 scenario JSON tests.
- Gate: ktlint, designRules, JVM tests, desktop and web builds passed.
- Screenshots: 65/66 identical to step 1; `13-chaos-drawer-night.png` differs on purpose (Run relay outage, Run sensor faults).
- Backup before this step: `../NestAI-backup-1213-0018-step2`.

## Step 3: message realism and command semantics (done, 03:05)

- Jitter (reordering), duplication, loss, latency, clock offset per link; sequence numbers; at-most-once commands with
  retransmission; expiry still checked on every copy. ADR 003 written.
- Tests: 192 (core 98, designsystem 11, shared 83), 0 failed, 0 skipped. New: 7 message-realism tests.
- Gate: ktlint, designRules, JVM tests, desktop and web builds passed. Screenshots: 66/66 identical to step 2.
- Backup before this step: `../NestAI-backup-1213-0250-step3`.

## Next

Steps 4-11 need their specification: the original prompt was cut off after "4. FLEET AND ASSET MANAGEMENT". Android is
checked once at the end of the run.
