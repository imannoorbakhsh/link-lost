# AI overrides

Where a person changed, rejected or redirected what the AI coding agent proposed or did. Filled in by the project owner.

| Date | What the AI did or proposed | What was decided instead | Why | Confirmed by owner |
| --- | --- | --- | --- | --- |
| | | | | |

## Candidates, NOT confirmed

Listed by the agent from the working sessions for the owner to review. **None of these is a confirmed override.**
Keep, edit or delete each one. Wording is neutral on purpose: some may be scope instructions rather than overrides.

1. **Scope:** the original brief scheduled Android for day 3; the owner later set "Android is out for now".
2. **Process:** after a long autonomous session, the owner switched to "one local commit per finished task" and "report only what you ran".
3. **Time-box:** the agent spent time investigating intermittent build stalls; the owner capped it at 20 minutes and asked for documentation instead.
4. **Desktop walk:** the owner asked for both apps to be walked through; the agent stopped desktop automation because global input could reach other windows,
   and reported it as not done. Confirm whether this counts as an override in either direction.
5. **Docs:** the owner asked for `field-test-notes.md` and this file to be templates that the owner fills, not content written by the agent.
6. **Licensing gate (2026-12-12):** the owner required the Astro UXDS LICENSE to be read *before* any colour was reused, and the step
   dropped if reuse was unclear. The agent read it, judged it permissive (notice and waiver kept), and noted that the separate tokens
   repo has no LICENSE file of its own. Confirm you agree with that judgement.
7. **Meaning over source (2026-12-12):** the owner said "keep OUR meaning for each state; don't claim Astro compliance". The agent
   kept the four trust states and did not adopt Astro's six-level severity model.
8. **Copy only for the layout experiment (2026-12-12):** the owner required the full-bleed layout to be tried in a copy and never merged.
   The agent first ran out of time; in a later session it built it in `../NestAI-layout-experiment` and compared it in
   `docs/layout-comparison.md`, without merging.
9. **No silent cuts (2026-12-12):** the agent twice cut steps for time on its own (map symbols, the layout experiment). The owner
   then required every step in order, and a stop with a list of what is left instead of a cut.
10. **Structured fields instead of parsing (2026-12-12):** with `core/` closed, the agent made the UI parse the reconnect card's text.
    The owner opened `core/` for that one change and required the parser to be removed.
11. **"It looks the same" (2026-12-12):** the agent reported the colour, surface and telemetry changes as done; the owner tried the app
    and found it looked the same at first glance, and set the goal that the UI must look clearly different, not only in failure states.
12. **Android out of the per-step gate (2026-12-12):** after the Android build hung in the dex step several times, the owner took it out
    of the per-step gate and asked for one 10-minute run at the end. This may be a scope decision rather than an override.
