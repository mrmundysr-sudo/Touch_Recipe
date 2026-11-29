# Next update to-do list

Owner-reported items waiting for the next update. Nothing here is started or authorized for coding until the owner says go.

## 2026-11-28 (from owner screenshots IMG_8501 and IMG_8502)

1. **Review & Save: give it the look and the information entry of the saved-recipe page.** Owner decision (2026-11-28, reference screenshot IMG_8503 of the saved-recipe page). Review & Save keeps its purpose and the ways it is reached today (Edit details on a saved recipe; Continue to Review after an import). It does not become the detail page and loses no feature (photo, title, source, ingredients, directions, categories, reorder, delete, Edit Details, Save Recipe). What changes is how it looks and how information is entered:
   - The old painted art layout, with small framed areas that have to be scrolled inside, goes away. The screen is one open, full-width page that scrolls as a whole; Ingredients, Directions and Categories show at full height.
   - Same colors and fonts as the rest of the app (pale green background, outlined cards, serif headings, tomato-orange primary button, green outlined secondary button, green number badges on directions).
   - Same way of showing and entering information as the detail page: Prep / Cook / Total as tiles, a Servings row with − and +, full-width ingredient cards, numbered direction cards, section headings with the ✎ mark.
   - Any artwork stays as optional replaceable pieces (`docs/VISUAL_ASSET_SPEC.md`), not part of the layout.
   Decided (owner delegated the choice, 2026-11-28; change anything that does not feel right after trying it):
   - Save Recipe is pinned in a bottom bar (same as Create recipe in Recipe Rescue). Edit Details, if kept, sits beside it in the same bar.
   - ▲ / ▼ / minus controls use the flat style (plain green and tomato strokes) at least 44 px, like Rescue; each ingredient and step ends in ⋯ ▲ ▼.
   - Deleting a line shows the usual "Line deleted · Undo" bar.
   - The drag handle is dropped (▲ ▼ cover reordering; dragging fights page scrolling on a phone).
2. **Cook Mode layout is broken (overlapping).** On the Cook screen for "Quick No-Knead Rolls" the step text ("Dissolve yeast in water and milk…") is drawn over the ingredient checklist and the "Ingredients" heading, the "Add a timer" link sits on top of an ingredient row, and the Previous / Next step buttons overlay the ingredients. The "Step 1 of 3" card is also nearly empty. The lower "All steps" list looks correct. Needs: a layout where the step, its timer, the ingredients and the Previous / Next buttons each have their own space on a phone-size screen, plus a browser check (390 px wide) that nothing overlaps.

## How these get picked up
Read `docs/BRANCH_STATUS.md`, branch off the latest verified branch, record the decision in `docs/DECISIONS.md`, and add a dated report under `docs/knowledge/reports/`.
