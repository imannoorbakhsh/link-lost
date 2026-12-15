# Step 3: whole-screen restraint

Before: `before/` (end of step 2). After: `after/`. Same four states in day, night, glove and narrow.

## The operator's main question, per screen

| Screen | Main question | What answers it first |
| --- | --- | --- |
| Normal | "Is everything OK, and what's next?" | Situation: "Current: all 4 drones" and "Next:" |
| Link lost | "What do I do now?" | The critical grouped card, first in Decisions, and the outlined "Link down" badge |
| GNSS jammed | "Where could my drones be?" | "Estimated: all 4 drones ±95 m" and the uncertainty rings on the map |
| Reconnect | "What changed while I was blind?" | The "While you were disconnected" card with per-drone drift and battery badges |

## Demoted or removed

| What | Change | Why |
| --- | --- | --- |
| Theme, density and Chaos buttons | Moved to the right of the top bar as quiet text buttons (outline only while pressed; focus ring kept) | They answer "how do I view this", not "what is wrong" |
| "Link up" / "GNSS ok" | Plain icon + word, no outline | Healthy status should be calm; a problem keeps its outlined, line-styled badge, so "something is wrong" is visible without colour |
| Section titles (Drones, Situation, Decisions, Commands, Mission plan) | 18 sp titles became 14 sp muted signposts | Five equal titles competed; the answers under them now carry the hierarchy |
| Title size | 18/24 → 16/24 sp (still on the 4 dp grid) | Only the selected drone's name uses it now |
| "Stale / estimated:" | Split into "Stale:" and "Estimated:", in a fixed 84 dp label column | The long label made answers wrap around it ("±110 / m"); now every answer starts at the same x |

Kept as they were: every semantic label and action (all UI tests still pass), the per-drone trust badges in the roster
(every telemetry surface shows its trust state), and the command buttons.
