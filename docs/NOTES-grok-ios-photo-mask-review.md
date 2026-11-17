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
- Toolbar contents swap between phases: masking phase needs select/undo/clear-all; box phase brings back move/resize/section toggles.

## Bug: pan gated behind magnification
- Pan button should work at 1x scale, not only when zoomed. Scooting the page around (even with black behind it) is useful for positioning before placing boxes.
- Likely cause: pan gesture gated behind a minimum-scale check, or tied to the same recognizer as pinch-to-zoom.
- Fix: pure translation on the canvas transform, fully decoupled from scale factor.

## Word-level range selection (replaces finger-drag)
- OCR returns bounding boxes per word, not just per line. Data is already there.
- **Two-tap range:** tap first word to anchor start, tap last word to close. Everything between highlights instantly. Works across line wraps and weird layouts because range is computed from sorted word positions (top-to-bottom, left-to-right), not visual lines. Masking doesn't move word coordinates.
- Verb-noun pattern: tap section button (T / I / S / notes), tap start word, tap end word, tap button again or Keep to lock and advance. No separate confirm step.
- Section buttons: single letters for Title (T) and Ingredients (I); Steps gets its own glyph (numbered list icon) since S is ambiguous (servings/size/start). Color-coding each section button helps too.
- Back button undoes the last range — cheap to fix slips.
- **Notes section added** to the flow alongside title/ingredients/steps — stray tips, oven quirks, substitutions, make-ahead notes don't fit the other three.
- Final template review is the safety net: catches OCR misreads (stylized fonts, handwritten notes) that tapping can't fix. Competent users should hit ~95% accuracy at capture; the last 5% is OCR failure, not UI failure.
- Failure mode: OCR drops or misreads a word → hole in sequence. Show a visual cue for detected words so gaps are visible. Mostly caught at final review anyway.
- **Coded screen with visual assets:** interaction logic (range selection, mask rendering, undo stack) in code; button art as image assets referenced by name. Hand over illustrations with a spec: which state each asset represents (title-idle, title-active, mask-outside, skip-link, etc.). Same modular pattern as other Touch apps.
- Target: under a minute for multi-page recipe capture. Time sink shifts to final review, not capture.
- PDF import already works at high accuracy — this photo/social flow fills the remaining gap (social posts are messiest: watermarks, story stickers, text baked into image).

## Invisible OCR preprocessing bake-off
- White text on busy photo backgrounds (e.g., white font over spaghetti-making footage) is the hardest OCR case — no clean edge contrast.
- Outside-mask removes surrounding noise but doesn't create contrast. Inside-mask can isolate the text band but must be tight or it clips ascenders/descenders.
- **Solution: run multiple preprocessing variants behind the scenes before OCR** — boosted contrast, adaptive threshold, edge-sharpen. Score each on word confidence, keep the best, feed to box proposals. User never sees it.
- **CLAHE (Contrast-Limited Adaptive Histogram Equalization):** lifts local contrast in small tiles so faint text pops without blowing out bright areas. Exactly suited to white letters on photos. OpenCV has it built in — few lines, not a research project. OpenCV is a free, mature open-source computer vision library (face detection, barcode scanning, document scanning); has Swift and Kotlin bindings for both Android and iOS builds.
- Matt wants to learn more about OpenCV — reminder set.
- Matt wants to learn more about CLAHE — reminder set.

## Next steps
1. Matt tests latest commit — check the received-type log line on import failure.
2. Implement mask-first flow with the three entry points + prompt line.
3. Visual pass: soft vignette/blur falloff, parchment tones, highlighter inside-mask, counter-wipe undo.
4. Draggable persistent toolbox with snap-back; phase-swapping toolbar contents.
5. Decouple pan from zoom.
6. Word-level two-tap range selection with verb-noun section buttons; add notes section.
7. Invisible preprocessing bake-off (CLAHE + variants) scored on OCR word confidence.
8. OCR-first box proposals using masked-page text positions as fallback/assist.
9. Per-page mask → select → correct loop.
10. Matt supplies visual assets for toolbar buttons with state spec.

## Open questions
- Exact visual asset for the draggable toolbox (Matt providing).
- Whether blur-vs-cover for outside mask is chosen per-app or per-photo.
- How box proposals degrade when OCR finds no keywords — fallback to centered defaults?
- Contrast slider for user override if auto bake-off still chokes (or keep fully invisible).
