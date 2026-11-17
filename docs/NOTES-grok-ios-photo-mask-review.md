# Touch Recipe — iOS Photo Mask Review Branch Notes
*Session: 2026-11-17 (Helix/Grok)*

## Current state (as of last commit ~07:20 UTC)
- Photo review screen built: one-finger Toolbox-style controls, thin always-visible tool row (Undo/Redo/Magnify/Pan/Select/Move), slide-up panel for masks / Title / Ingredients / Steps / Keep.
- Handoff to existing importer: clean images + JSON markup. Importer was rejecting images-markup type intermittently.
- Defensive commits landed: surface real error messages on import failure, log received type, more robust acceptance of images-markup.
- **First thing to test:** the log line from the latest commit showing what type the importer actually receives. That tells us the mismatch instead of guessing.

## Known gap: auto-proposals not actually guessing
- Screen shows three colored boxes (title / ingredients / steps) but they land in the same fixed spots every time. No real detection effort.
- Commit message promised auto-proposals; either the logic isn't firing or it silently falls back to hardcoded defaults.
- **Proposed fix direction:** don't guess layout from the image alone. Run OCR on the unmasked image first, then use text position + keyword density ("ingredients", numbered lines, etc.) to seed boxes. Cleaner input from masking-first should also improve proposal quality.

## New flow: mask first, then boxes
- On photo arrival, three entry points presented as one decision:
  1. **Mask outside** (cover junk)
  2. **Mask inside** (keep only selected region)
  3. **Skip** — quiet text link, not a competing button. Some users prefer fixing on the back end; that's fine.
- Prompt line above: "Clean up the photo, or skip." Does the teaching without a tutorial.
- Masking is 5–10 seconds per page if feedback is instant. Instant overlay snap-on is what makes it feel like a tool, not a chore.
- **Per page, not batch.** Eight pages of the same two buttons gets robotic. One page at a time keeps clean-then-classify rhythm, and box proposals can use that page's mask as context.
- After hitting Done on masking → app attempts box guesses for that page.
- Wrong guess is a small nudge since the user is already hands-on from masking.

## Visual redesign: kitchen-craft feel, not utility
Goal: every gesture maps to something you'd physically do with a recipe card in your hands. Soften the geometry.
- **Outside mask:** soft vignette falloff (parchment/cream tones) instead of flat black rectangle. Behavior already exists — just swap the flat overlay for the soft falloff. Alternate idea: blur or desaturate the junk instead of covering it (fake shallow depth of field from cookbook photography — subject pops, noise recedes). Reads as "focusing on what matters" rather than "hiding stuff."
- **Inside mask:** highlighter swipe or loose finger-drawn circle, like circling something on a printed page.
- **Undo:** swipe that feels like wiping a counter.
- Warm cream and parchment palette over pure black/white.

## Toolbox panel redesign
- Replace toggle-and-hide panel with a **draggable, persistent visual element** (Matt will supply the visual asset).
- User can hold and move it around when it's in the way.
- **Snap-back or auto-reposition** when it drifts over the photo area, or users will park it somewhere useless.

## Bug: pan gated behind magnification
- Pan button should work at 1x scale, not only when zoomed. Scooting the page around (even with black behind it) is useful for positioning before placing boxes.
- Likely cause: pan gesture gated behind a minimum-scale check, or tied to the same recognizer as pinch-to-zoom.
- Fix: pure translation on the canvas transform, fully decoupled from scale factor.

## Next steps
1. Matt tests latest commit — check the received-type log line on import failure.
2. Implement mask-first flow with the three entry points + prompt line.
3. Visual pass: soft vignette/blur falloff, parchment tones, highlighter inside-mask, counter-wipe undo.
4. Draggable persistent toolbox with snap-back.
5. Decouple pan from zoom.
6. OCR-first box proposals using masked-page text positions.
7. Per-page mask → propose → correct loop.

## Open questions
- Exact visual asset for the draggable toolbox (Matt providing).
- Whether blur-vs-cover for outside mask is chosen per-app or per-photo.
- How box proposals degrade when OCR finds no keywords — fallback to centered defaults?
