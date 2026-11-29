# Next update to-do list

Owner-reported items waiting for the next update. Nothing here is started or authorized for coding until the owner says go.

## 2026-11-28 (from owner screenshots IMG_8501 and IMG_8502)

1. **Review & Save: swap the old painted art for the current plain theme.** Owner decision (2026-11-28, with screenshot IMG_8503 of the saved-recipe page as the reference): Review & Save keeps its layout and everything it does (photo box, title, source, Ingredients, Directions, Categories, Edit Details, Save Recipe). It must NOT become the recipe detail page. Only the visual theme changes: remove the old painted artwork (lemons, herbs, paper edge, tomatoes/garlic corner art, leaf ornaments) and use the same look as the detail page: pale green background, plain outlined cards, the serif headings, flat tomato-orange primary button, green outlined secondary button. Keep any art as optional replaceable slots per `docs/VISUAL_ASSET_SPEC.md` (nothing baked into the background; Save Recipe and other controls stay separate pieces). To confirm when coding: the Save Recipe / Edit Details pills and the drag handle, ▲▼ and minus controls move to the flat button style too (assumed yes).
2. **Cook Mode layout is broken (overlapping).** On the Cook screen for "Quick No-Knead Rolls" the step text ("Dissolve yeast in water and milk…") is drawn over the ingredient checklist and the "Ingredients" heading, the "Add a timer" link sits on top of an ingredient row, and the Previous / Next step buttons overlay the ingredients. The "Step 1 of 3" card is also nearly empty. The lower "All steps" list looks correct. Needs: a layout where the step, its timer, the ingredients and the Previous / Next buttons each have their own space on a phone-size screen, plus a browser check (390 px wide) that nothing overlaps.

## How these get picked up
Read `docs/BRANCH_STATUS.md`, branch off the latest verified branch, record the decision in `docs/DECISIONS.md`, and add a dated report under `docs/knowledge/reports/`.
