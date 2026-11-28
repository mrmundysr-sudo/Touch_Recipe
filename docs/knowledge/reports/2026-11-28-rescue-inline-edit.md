# 2026-11-28 Recipe Rescue inline editing

Branch `ccr-rescue-inline-edit`, base `ccr-import-markup-all` @ 156769b (CI on that commit: iOS build check and Android CI both success). Not merged, not released.

## Request (owner)
In a Rescue text box, tapping inside should show a cursor that can be slid back and forth; text can be added or deleted; Enter creates a new step from all the text below the cursor.

## Reuse check
Touch-Modules registry (empty at 3f4e5ed) has nothing. Built on the existing `engine/rescue.js` edit/undo model and `ui` helpers.

## What changed
- `engine/rescue.js`: `splitLine(state, id, before, after, newId)`: one edit (one Undo), works for steps (timers recomputed for both halves) and ingredients; the new line is never a heading.
- `screens/rescue.js`: tapping a line swaps its text for an in-place text area with the cursor at the tapped character (caretPositionFromPoint / caretRangeFromPoint); the system's own cursor handling provides dragging the cursor. Leaving the line saves it without redrawing the screen (so a tap on another button still lands). Enter splits and moves the cursor into the new line in the same event (so the keyboard stays open). Escape cancels. Emptied lines are removed.
- The line menu moved to a ⋯ button on each line (the tap now edits).
- `www/css/app.css`: edit-mode styles; one existing class name (`sp-body`) was avoided because it already means the page scroller.

## Evidence (local)
- `tests/rescue-split.test.mjs`: 6 pass (split at cursor, one-step undo, end/start of line, ingredients, selection replaced, unknown id).
- `tools/e2e-rescue-edit.cjs` (Chromium, phone size): cursor lands where tapped, editor has focus, type/delete at cursor, leaving saves in place, undo, Enter splits and moves the cursor, typing continues, undo twice rejoins, empty new line removed, ⋯ menu opens. `tools/e2e-rescue.cjs` (existing, updated to use ⋯ for Delete line) passes.
- `node --test tests/*.test.mjs`: 120 pass, 6 fail (same six pre-existing `linkedom` files).
- The e2e caught a syntax slip that stopped the Rescue module loading; fixed before commit.
- CI on ab0f9ee: iOS build check success. Android CI first failed while downloading a Robolectric jar from Maven Central (`Could not download nativeruntime-dist-compat-1.0.16.jar`, no test ran); the re-run of the failed job succeeded.

## Limitations
- Not tried on a real iPhone: the system cursor drag (loupe) and keyboard behaviour are the platform's own and unverified here.
- Pasting several lines into a line joins them into one (Enter, not paste, makes new lines).
- Each line now has a ⋯, ↑ and ↓ button, so line text is a little narrower.
