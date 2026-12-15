# ADR 003: Delivery semantics and retry policy

- Status: accepted
- Date: 2026-12-13

## Context

With per-drone links the simulated radio can now delay, jitter (and so reorder), duplicate and lose packets, and a drone's
clock can be off. A command that arrives twice must not run twice; a command must never run late; and the operator must
still only see success once the drone has said so (ADR 002).

## Decision

1. **Commands are at-most-once, identified by id.** The drone keeps how it answered each command id (accepted, or the
   refusal). A duplicate or a retransmission gets the same answer again and never runs a second time.
2. **The ground retransmits, the drone deduplicates.** A sent command with no acknowledgement is resent with the same id every
   2 s until the 8 s acknowledgement timeout. After that it is `TimedOut · outcome unknown`, and only a new command (a retry
   with a new id) can be sent.
3. **Expiry still wins.** The drone refuses any copy that arrives at or after the command's 20 s expiry, first copy or
   retransmission. A cancelled command (ADR 002 plus step 1) is refused too. Nothing an operator issued fires late.
4. **Telemetry is latest-wins by sequence number.** Each report carries the drone's tick as a sequence number; the ground
   keeps a report only if it is newer than the one it has, so jitter, reordering and duplicates never move it backwards.
5. **Timestamps are the drone's, capped at arrival.** A reading is never treated as newer than the moment it arrived, so a
   drone clock running ahead cannot make data look fresher than it is.
6. **Every random draw is seeded** (loss, jitter, duplication), so a lossy run replays exactly and stays testable.

## Consequences

- Duplicates and retransmissions are harmless; replies may arrive more than once and are ignored after the first.
- A command whose every reply is lost times out with an honest "outcome unknown" even if the drone ran it; the drone's
  reported mode then tells the truth.
- Limit: a drone clock running behind makes its data look older than it is (shown as stale). The ground does not estimate
  clock offset; doing so needs a time-sync exchange, which is out of scope.
- All of this is off by default (no jitter, duplication or offset), so the default scenario behaves exactly as before.
