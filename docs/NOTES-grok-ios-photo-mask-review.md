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
- **Hold-to-drag:** short press threshold (~half a second) separates a tap that selects the tool from a hold that starts dragging. Prevents accidental moves when the user meant to use the tool.
- **Rotation handle:** small circular grip just outside the corner of the selected toolbar. Drag it to spin the toolbar between vertical rail and horizontal strip. Snap to vertical or horizontal at the endpoints — never land at an awkward angle. Icon design: L-shaped 90-degree corner with small dots tracing a quarter-circle arc from one arm to the other (classic rotate-cursor shape — reads instantly as "turn me"). Give it a bigger invisible tap target than it looks (roughly double the visible size) so it doesn't fight users on a phone.
- User can manually hit the handle to set whichever direction they want.

## Bug: pan gated behind magnification
- Pan button should work at 1x scale, not only when zoomed. Scooting the page around (even with black behind it) is useful for positioning before placing boxes.
- Likely cause: pan gesture gated behind a minimum-scale check, or tied to the same recognizer as pinch-to-zoom.
- Fix: pure translation on the canvas transform, fully decoupled from scale factor.

## Word-level range selection (replaces finger-drag)
- OCR returns bounding boxes per word, not just per line. Data is already there.
- **Two-tap range:** tap first word to anchor start, tap last word to close. Everything between highlights instantly. Works across line wraps and weird layouts because range is computed from sorted word positions (top-to-bottom, left-to-right), not visual lines. Masking doesn't move word coordinates. Finger can lift and continue on the next line if a stray item sits off to the side.
- Verb-noun pattern: tap section button (T / I / S / notes), tap start word, tap end word, tap button again or Keep to lock and advance. No separate confirm step.
- Section buttons: single letters for Title (T) and Ingredients (I); Steps gets its own glyph (numbered list icon) since S is ambiguous (servings/size/start). Ingredients can also be numbered, so a fork-and-knife or spoon icon is an alternative for I. Color-coding each section button helps too. Selected button illuminates so the user knows immediately what's active.
- Back button undoes the last range — cheap to fix slips.
- **Notes section added** to the flow alongside title/ingredients/steps — stray tips, oven quirks, substitutions, make-ahead notes don't fit the other three.
- Final template review is the safety net: catches OCR misreads (stylized fonts, handwritten notes) that tapping can't fix. Competent users should hit ~95% accuracy at capture; the last 5% is OCR failure, not UI failure.
- Failure mode: OCR drops or misreads a word → hole in sequence. Show a visual cue for detected words so gaps are visible. Mostly caught at final review anyway.
- **Coded screen with visual assets:** interaction logic (range selection, mask rendering, undo stack) in code; button art as image assets referenced by name. Hand over illustrations with a spec: which state each asset represents (title-idle, title-active, mask-outside, skip-link, etc.). Same modular pattern as other Touch apps.
- Target: under a minute for multi-page recipe capture. Time sink shifts to final review, not capture.
- PDF import already works at high accuracy — this photo/social flow fills the remaining gap (social posts are messiest: watermarks, story stickers, text baked into image).
- Title-boundary example: "would you try cheesy lasagna" — title is "cheesy lasagna" but sits inside a longer line spanning two rows. Word-level select handles this; simple edge dragging does not.

## Invisible OCR preprocessing bake-off
- White text on busy photo backgrounds (e.g., white font over spaghetti-making footage) is the hardest OCR case — no clean edge contrast.
- Outside-mask removes surrounding noise but doesn't create contrast. Inside-mask can isolate the text band but must be tight or it clips ascenders/descenders.
- **Solution: run multiple preprocessing variants behind the scenes before OCR** — boosted contrast, adaptive threshold, edge-sharpen. Score each on word confidence, keep the best, feed to box proposals. User never sees it.
- **CLAHE (Contrast-Limited Adaptive Histogram Equalization):** lifts local contrast in small tiles so faint text pops without blowing out bright areas. Exactly suited to white letters on photos. Two knobs: clip limit (contrast amplification) and tile grid size (sampling fineness). The bake-off sweeps a range of both per photo and locks in the best scorer — self-tunes per recipe, not one fixed setting.
- OpenCV has CLAHE built in — few lines, not a research project. OpenCV is a free, mature open-source computer vision library (face detection, barcode scanning, document scanning); has Swift and Kotlin bindings for both Android and iOS builds.
- Matt wants to learn more about OpenCV — reminder set.
- Matt wants to learn more about CLAHE — reminder set.
- **CLAHE-only baseline (no word select):** slow-moving video + masking + CLAHE bake-off should land around 90% on clean text-heavy sources. Word-select layer is what turns good into great — one wrong ingredient kills trust, so the extra effort is worth it.

## Screen recording import (NEW — primary build focus)
Goal: replace eight or nine screenshots of one Facebook recipe with a single screen recording imported and reviewed as one recipe. This is the differentiator — no other recipe app does it. Share-sheet apps (Sous Chef, Pluck, etc.) pull links/captions/audio or sample on-screen text from video files; nobody stitches frames from a user-made screen recording. Wide open.

### Import workflow
1. Add **Import Screen Recording** to the Junk Drawer. User selects a recording from Photos. Show tip: "Expand the recipe, scroll slowly, and pause every few lines. Leave a line or two visible from the previous view."
2. Extract clear still frames as new text comes into view. Skip duplicate and blurry frames when a clearer frame covers the same text. Keep each selected frame's timestamp.
3. **Always run two text recognition passes on every selected still frame** — original frame and a temporary CLAHE-enhanced copy. Run both automatically even when lettering looks clear or the first read reports high confidence. CLAHE applied after frame selection.
4. Compare the two reads line by line before assembling. Look for lines either pass missed; cross-check with neighboring frames. Pay particular attention to quantities, fractions, and units. If unresolved, flag for review.
5. Join overlapping text in scroll order, feed into existing recipe parser. Remove a repeated line when it's the same line carried across adjacent frames; preserve genuine repeats (flour listed separately for dough and topping). If overlap breaks and text may be missing, flag the possible gap.
6. Open one combined draft in Recipe Rescue. User can tap a flagged line or gap and jump to the relevant frame/timestamp. Reuse masking and word-selection controls where needed — but keep that work optional so the user can go straight through when the auto result looks right.

### Storage
- Extracted frames, enhanced copies, and any app-created copy of the video are temporary working files. Keep available while the draft needs them, clear when the user saves or discards.
- Same cleanup rule applies to app-created working copies from screenshot imports.
- Saved recipe keeps its content and any cover photo the user chose. Original recording/screenshots stay in Photos under the user's control.
- Tell the user: "Keep the original recording in Photos if you'd like to refer to it later."

### Acceptance check
- Test with a real Facebook recipe that previously took eight or nine screenshots.
- Verify every selected frame gets both reads, including frames with clear lettering.
- Compare finished recipe to source line by line, especially at frame joins.
- Include: a legitimate repeated ingredient, a conflicting fraction, and a fast scroll creating a possible gap.
- Verify saving and discarding both clear working files and leave the original recording in Photos.

### Floating record button (explored, rejected for now)
- Idea: app-only floating record button that doesn't appear in the video.
- Problem: iOS records the full screen buffer, so anything the app draws (including a floating button) ends up in the footage.
- ReplayKit broadcast extension records at system level and can composite UI separately, but shifts from one-tap float to authorizing a broadcast through the system picker — too much friction for a under-a-minute pitch.
- iOS 18 allows custom Control Center buttons, but Apple doesn't expose triggering the system recorder from a widget/button.
- iOS doesn't let third-party apps draw over other apps' screens; Picture-in-Picture is locked to video playback with no interactive buttons.
- **Decision: don't solve the recording. Solve the aftermath.** Pipeline already assumes fast/blurry/missing-context input via frame selection, dual CLAHE passes, and neighbor cross-checks. A too-quick scroll still yields a usable draft with flags at gaps.
- How-to for users (no app needed): Control Center → swipe down from top-right → tap circle-in-a-circle icon → three-second countdown → scroll recipe → tap red status bar or reopen Control Center to stop. Saves to Photos automatically. Most owners know it exists; fewer know the tricks that make output usable.

### Build priority
Screen-recording import is the headline feature and primary build focus. Photo import (multiple stills) stays as the proven baseline for users who can't or won't record. Video becomes the differentiator for the social-media crowd; PDF and cookbook scanning remain in the feature list below the headline. App Store subtitle direction: "Turn any social media recipe into a clean, cookable one," with before/after screenshots of a messy Instagram post.

## Next steps
1. Matt tests latest commit — check the received-type log line on import failure.
2. **Build screen-recording import first** (Junk Drawer entry, frame extraction, dual OCR passes, line-by-line compare, overlap join, Recipe Rescue draft with flag-to-frame jump, temp-file cleanup).
3. Implement mask-first flow with the three entry points + prompt line.
4. Visual pass: soft vignette/blur falloff, parchment tones, highlighter inside-mask, counter-wipe undo.
5. Draggable persistent toolbox with snap-back; phase-swapping toolbar contents; hold-to-drag threshold; rotation handle (L-with-dots icon, snap to vertical/horizontal, oversized invisible tap target).
6. Decouple pan from zoom.
7. Word-level two-tap range selection with verb-noun section buttons; add notes section; illuminated selected state.
8. Invisible preprocessing bake-off (CLAHE + variants) scored on OCR word confidence; self-tuning clip limit and tile grid size per photo.
9. OCR-first box proposals using masked-page text positions as fallback/assist.
10. Per-page mask → select → correct loop.
11. Matt supplies visual assets for toolbar buttons with state spec.
12. Pressure-test the full record-and-import loop cold with iPhone testers (no coaching) before launch — Matt is not an iPhone user and the friction point is unknown.
13. Year-one download target: 500–2,000 for a niche utility with no marketing budget; word of mouth compounds only if the first users hit the "clean recipe from a messy Instagram story in under a minute" moment.

## Open questions
- Exact visual asset for the draggable toolbox (Matt providing).
- Whether blur-vs-cover for outside mask is chosen per-app or per-photo.
- How box proposals degrade when OCR finds no keywords — fallback to centered defaults?
- Contrast slider for user override if auto bake-off still chokes (or keep fully invisible).
- Whether screen-recording import should also support pausing/resuming a long multi-part recording.
- App Store keyword and screenshot strategy for the social-recipe wedge vs. generic recipe-scanner terms.
