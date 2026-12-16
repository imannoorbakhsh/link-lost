# ADR 002: Command lifecycle with expiry and acknowledgement

- Status: accepted
- Date: 2026-12-10

## Context

Commands go over a link that can drop for tens of seconds or add seconds of latency. Two failure
modes matter most: the UI implying a command worked when the drone never got it, and an old command
being delivered and executed long after the operator's intent changed.

## Decision

- A command moves through `Queued → Sent → Acknowledged | Failed | TimedOut`, or `Queued → TimedOut`, or `Queued → Cancelled`
  (the operator withdrew it before it was sent; added later, see ADR 003).
  `CommandLifecycle` is the only code that changes status and it rejects any other transition.
  Terminal states are final.
- **Success is shown only on `Acknowledged`**, i.e. after the drone's reply arrives.
  `Sent` reads "awaiting acknowledgement"; it never shows a check mark.
- **Queued commands expire 20 s after creation.** Expiry is checked before sending in each tick, so a
  command can't go out at the boundary. The drone also refuses any command that arrives after its
  expiry, so latency can't make it fire late either.
- A sent command with no reply after 8 s becomes `TimedOut` with the reason "outcome unknown". The UI
  tells the operator to check the drone's reported mode rather than guess.
- **Retry creates a new command** with a fresh expiry and a `retryOf` link. The original keeps its
  terminal state, so the history stays honest. Failed and TimedOut can both be retried.
- Failures and timeouts raise a decision card (Retry / Dismiss) in the docked queue. Never a modal.

## Consequences

- The operator can always tell "not sent", "sent, unconfirmed", "confirmed" and "did not happen" apart.
- A late acknowledgement for a timed-out command is ignored by design, and the drone's mode telemetry
  shows the truth. This trades a small amount of information for a state machine that never moves
  backwards.
- 20 s and 8 s are constants in one place and covered by boundary tests.
