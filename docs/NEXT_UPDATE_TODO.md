# Next update to-do list

Owner-reported items waiting for the next update. Nothing here is started or authorized for coding until the owner says go.

## 2026-11-28 (from owner screenshots IMG_8501 and IMG_8502)

1. **Review & Save is still the old style.** The screen the owner showed ("Review & Save", with the photo box, title and source fields, Ingredients / Directions / Categories, Edit Details and Save Recipe) has not been recoded to the selected modern food-magazine look. Needs: the current visual direction (clean editorial layout, deep green and tomato-orange, expressive headings, tasteful illustration), with artwork kept modular and replaceable per `docs/VISUAL_ASSET_SPEC.md` (separate art for Save Recipe and other controls; no text baked into reusable backgrounds). To confirm with the owner before coding: which parts of the concept sheet are the target for this screen.
2. **Cook Mode layout is broken (overlapping).** On the Cook screen for "Quick No-Knead Rolls" the step text ("Dissolve yeast in water and milk…") is drawn over the ingredient checklist and the "Ingredients" heading, the "Add a timer" link sits on top of an ingredient row, and the Previous / Next step buttons overlay the ingredients. The "Step 1 of 3" card is also nearly empty. The lower "All steps" list looks correct. Needs: a layout where the step, its timer, the ingredients and the Previous / Next buttons each have their own space on a phone-size screen, plus a browser check (390 px wide) that nothing overlaps.

## How these get picked up
Read `docs/BRANCH_STATUS.md`, branch off the latest verified branch, record the decision in `docs/DECISIONS.md`, and add a dated report under `docs/knowledge/reports/`.
