# Design: operator, tasks, flows

> **Desk assumptions, not user research.** Everything below was written at a desk from the brief and general knowledge
> of supervisory-control interfaces. No operators were interviewed or observed, and no data was collected.
> Treat each statement as a hypothesis to test; `docs/field-test-notes.md` is the form for that.

## Operator (assumed)

- One trained operator supervising **four** semi-autonomous recon/relay drones from a ground station: a laptop at a desk,
  or a rugged tablet in the field.
- Their attention is split. They glance at the console between other tasks rather than watching it continuously.
- They may wear gloves (tablet use), work in bright daylight or at night, and act under time pressure.
- They understand the mission and the drones, but not the internals of the radio link or GNSS.
- The core risk: acting on information that *looks* current but isn't, or believing a command worked when it didn't.

## Main tasks (assumed, in priority order)

1. Know what is true now. Which drones are reporting live, which are stale or estimated, which are lost.
2. Notice what needs a decision, without hunting for it.
3. Act on a drone: hold, resume, return home. Know whether the drone has actually done it.
4. Recover from link loss: decide what each drone should do when the link is down and when it returns.
5. Change a mission: edit a route, check it, send it, confirm it arrived.
6. Check what a drone sees: the camera feed, and how old the picture is.

## Main flows

### A. Normal supervision

Glance at the **Situation** block (one headline, then what is waiting). Roster badges and map markers carry the same state
in colour, line style, icon and words. Nothing needs action, so the headline reads "Everything is current" and "no decisions waiting".

### B. Link lost

1. The top bar shows *No link mm:ss*, and telemetry turns Stale with *Last seen mm:ss*.
2. Positions become Estimated (Extrapolated in code, shown as Estimated), with rings that grow over time.
3. The video panel freezes on the last frame, dimmed and labelled with its age.
4. At 30 s, one **grouped card** appears: "Link lost · 4 drones", with the time since contact.
5. The operator either acts on all drones (*All: Return home*) or drone by drone. A command given while the link is down **queues**, and if the link
   stays down past 20 s it **expires** rather than firing late.
6. When the link returns, queued commands go out and the decision queue offers **Retry** for anything that timed out.

### C. GNSS jammed (link up)

Positions become Estimated even though data is fresh. The ring shows the error radius ("±140 m"). Video stays live, because the camera
doesn't depend on GNSS. The operator can keep working but should not trust exact positions.

### D. Command lifecycle

Desktop: select (`1`–`4`), stage (button or `Space`), confirm (`Shift+Enter` or Confirm). Glove: slide to commit.
The status reads *Queued → Sent → Acknowledged / Failed / Timed out*. **Success only shows after the drone acknowledges.**
A failure or timeout raises a card with Retry.

### E. Mission planning

*Edit route* opens a local draft. Tap to add a waypoint, drag to move one, select and delete. *Review* shows exactly what will be sent,
and blocks a waypoint outside the geofence. *Send* issues one upload command with the same states as above. The ground updates the route
only when the drone acknowledges it.

### F. First visit (demo context)

A one-line banner says what the console is and offers the 50-second guided scenario, which drops the link and jams GNSS on a timeline.

## Design assumptions (to test)

| # | Assumption | Why it matters | How to test it |
| --- | --- | --- | --- |
| A1 | Operators read state from **icons and words**, not just colour. | Colour-blindness, glare, night use. | Tester task 4 in the field form; ask what a dashed amber badge means. |
| A2 | "**Last seen mm:ss**" is understood faster than an absolute timestamp. | Age is what matters for trust. | Compare answers to "how old is this battery reading?" |
| A3 | An **uncertainty ring** is read as "the drone is somewhere in here", not as a zone or a target. | Misreading changes decisions. | Ask testers to describe the ring in their own words. |
| A4 | **The decision queue first** in the right rail beats details first when something is wrong. | Time to first correct action. | Time from link loss to the first command. |
| A5 | One **grouped** link-loss card beats one card per drone. | Less noise, same control. | Watch whether testers find the per-drone actions. |
| A6 | Two-step commands (stage + confirm) are worth the extra step on desktop; slide-to-commit is enough in gloves. | Errors versus speed. | Count accidental commands and abandoned confirms. |
| A7 | "**Timed out · outcome unknown**" leads operators to check the drone's mode rather than retry blindly. | Duplicate or conflicting commands. | Observe what they do after a timeout. |
| A8 | Glove targets of 56 dp are big enough on a tablet with gloves. | Mis-taps. | Gloved trial on a real tablet (not yet done; only an emulator was used). |

## Open questions

1. What lost-link behaviour do real drones of this class follow (hold, return home, continue)? The sim keeps the last mode.
   The card wording would need to change for other behaviours.
2. Should a queued command's 20 s expiry be fixed or set per command type (a route upload versus a hold)?
3. Who else sees this console (a supervisor, a second operator)? Is handover needed?
4. Is four drones the real number, or does the layout need to scale to 8–12?
5. Should the tablet open in Glove density by default?
6. What retention and logging of commands and decisions would an after-action review need?
7. Does the operator need to see the link quality before it drops (signal trend), or only the state?
