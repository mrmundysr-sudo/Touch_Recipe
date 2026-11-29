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

3. **Tidy ingredient amounts: decimals to fractions, shown tight like "1½".** Owner decisions (2026-11-28, from screenshot IMG_8514 showing `0.33333334326744 cup` and `1.75 cups` in Recipe Rescue; the odd digits are a 32-bit float artifact in the source data, and the quantity reader only understands decimals of one or two digits, so they pass through as plain text):
   - Convert at import, so Rescue, Review & Save, the saved recipe, scaling and grocery all see clean text. Examples: 0.3333… → ⅓, 1.75 → 1¾, 0.5 → ½, 0.6666… → ⅔. Only a number at the start of a line or before a unit (cups, tablespoons, etc.) is converted; oven temperatures, pan sizes (9 x 13) and times are left alone. Amounts not close to a normal fraction (for example 0.37) stay as short decimals.
   - Show fractions with the real fraction characters (½ ⅓ ¾ ⅔ ⅛ …) set tight against the whole number ("1½", no space), matching the saved-recipe page. Fractions with no character (such as 1/16) fall back to a styled "1/16". The existing quantity reader already understands the characters.
   - In the edit boxes, typing "1/2" or "1 1/2" auto-converts to ½ / 1½ when the person leaves the line.
   - Already-saved recipes: a one-time automatic clean-up after the update, not on every startup. The app records "amount clean-up version 1 done" in its settings and never repeats it; a later clean-up gets its own number. Before changing anything it writes a backup using the existing backup export. It only touches ingredient lines with an obvious decimal. Afterward one message, "Tidied N amounts · Undo", and Undo restores every changed line. (The app has no such mechanism yet; it needs a small settings flag and an undo record.)
   - Acceptance ideas: 0.33333334326744 → ⅓; 1.75 → 1¾; "350°F", "9 x 13", "20 minutes" unchanged; the clean-up runs once and a second launch changes nothing; Undo restores the originals exactly.

## How these get picked up
Read `docs/BRANCH_STATUS.md`, branch off the latest verified branch, record the decision in `docs/DECISIONS.md`, and add a dated report under `docs/knowledge/reports/`.
