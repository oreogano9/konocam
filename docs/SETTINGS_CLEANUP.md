# Settings cleanup - beta 35

Settings are organized by purpose: Shooting, Guides & feedback, Gallery,
Cloud sync, Appearance, and Advanced (Photo processing and Support).
Existing element IDs, preference keys and camera capture behavior are preserved.

- Import photos moved into a Gallery disclosure.
- Photo size, portrait columns and developer use explicit choices backed by the
  existing checkbox state and change handlers.
- Display limits use absolute counts; older photos are not deleted.
- Effects identify the active camera and provide a camera-only defaults reset.
- Cloud toggles persist immediately using a partial native configuration update.
  Connection fields retain an explicit Save action; toggle changes do not commit
  unfinished credential edits or replace stored connection information.
- Credentials and diagnostics are collapsed by default.
- Black background and existing accent preferences remain unchanged.

Validation: browser DOM confirmed unique IDs, retained controls, correct grouping,
Gallery import placement and closed diagnostics. Full web checks still encounter
existing iOS long-press invariant failures; these are not settings regressions.
Physical-device layout and AWS connection behavior require device verification.
