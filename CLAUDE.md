# Agent and contributor rules — Link Lost

This file and `CLAUDE.md` contain the same rules. Change both or neither.

Link Lost is a **simulation** of an operator console. It has no weapons, no targeting, no real
vehicles and no real company branding. Keep it that way.

## Hard rules (`./gradlew designRules` enforces 1, 2, 4 (as copy), 5, 6 and the token floors; 3 by types and `DataHonestyTest`)

1. **No raw colours or dp/sp outside `:designsystem`.** UI code asks for a `Tone`, `TextRole`
   or a `LinkLost.*` token. New values go into `design-tokens/tokens.json` first.
2. **UI never imports sim internals.** `dev.linklost.core.sim` is `internal`. The UI only uses
   `ConsoleSimulation` / `ConsoleController`, `ConsoleSnapshot` and `ConsoleAction`.
3. **All telemetry UI takes `Epistemic<T>`.** Never render a bare value. Trust level is
   shown with colour, line style, an icon and words ("Last seen mm:ss"). Colour is never the only cue.
4. **Never show command success before `Acknowledged`.** Use `CommandStatus.style()`.
5. **No modal dialogs.** Decisions go into the decision queue beside the map.
6. Glove density: every clickable node is at least 56 dp (use `Modifier.interactive`, which enforces it). Text is at least 12 sp; there is no `TextStyle` or `fontSize` outside `:designsystem`.

## Quality bar

- Domain logic (`:core`) is pure and unit tested. Every state transition and boundary has a test.
- No TODOs, no dead code, no disabled or skipped tests.
- Before saying something works, run it:
  `./gradlew ktlintCheck designRules :core:jvmTest :designsystem:jvmTest :shared:jvmTest :desktopApp:assemble :webApp:wasmJsBrowserDistribution`
- Log non-obvious choices in `docs/decisions.md`; architecture-level ones get an ADR in `docs/adr/`.

## Map

- `core/`: contracts (`epistemic`, `command`, `model`), the sim (`sim`, internal), the console facade (`console`).
- `designsystem/`: generated tokens, theme, glyphs, components.
- `shared/`: the console screen (map, panels, chaos drawer, keyboard).
- `desktopApp/`, `webApp/`: thin entry points.
