# Touch Recipe — Decision Log

Record confirmed choices separately from open proposals. Never rewrite history silently.

## Confirmed decisions

### DEC-001 — Product ambition and import priority
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Aim for a highly ambitious, feature-rich recipe app; recipe capture from online sources and easy editing/correction are central.

### DEC-002 — Modular illustrated visual identity
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Use the selected modern food magazine concept: food photography, editorial type, deep green and tomato-orange accents, tasteful illustration, and polished backgrounds/buttons in the spirit of Touch games.

### DEC-003 — Owner-mapped replaceable artwork
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Keep illustrated artwork in separate replaceable pieces for the owner to cut and map using Pictureshop and Touch Toolkit. Initial examples include Import Recipe, Save Recipe and the grocery-list box/callout.

### DEC-004 — First-load clickable guidance
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Briefly illuminate clickable controls when a page first loads.
- **Open details:** Which screens, exact duration, replay/reset behavior, reduced-motion/accessibility alternative.

### DEC-005 — Include social-media recipe capture
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Plan for saving recipes from social-media sources, including TikTok, Instagram and Facebook, alongside ordinary recipe websites.
- **Implementation note:** Research platform restrictions and available captions/text; do not promise universal extraction until tested.

### DEC-006 — Android Share menu import entry
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Make Touch Recipe available from Android Share as “Import to Touch Recipe.” Selecting it starts import with the shared link/content ready for review.
- **Open detail:** Verify what content each source app shares.

### DEC-007 — Quick, forgiving review before saving
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Show the captured recipe for review and correction before saving. The usual path should be a quick check and save; when correction is needed, make the problem easy to spot and fix.
- **Design requirement:** Preserve extracted content, focus attention on missing or uncertain fields, allow direct edits, and avoid unnecessary steps when extraction is complete.

### DEC-008 — Capture printed recipes by camera or file
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Let users photograph/scan cookbook pages and recipe cards, and import recipe images or PDFs already saved on the phone, turning them into editable recipes.
- **Design requirement:** Let users correct recognized text before saving; preserve the source image/PDF when useful.
- **Feasibility:** Handwriting, varied layouts, file size, offline processing and device performance need testing.

### DEC-009 — One clear import hub with multiple input methods
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** The main “Import Recipe” action opens choices for a website/social link, a new photo, a saved image/PDF, or typed/pasted recipe text. Android Share imports can go directly to review.

### DEC-010 — User-selectable built-in and custom categories
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Provide a thorough built-in recipe category list whose categories users can enable or disable, plus a Custom category option. Allow up to 50 user-created categories.
- **Custom entry behavior:** Enabling Custom reveals a text box. Enter commits the typed category, adds it as an enabled/checked category and selects it for the recipe being edited, then leaves a fresh text box ready for another entry.

### DEC-011 — Simple category picker with visible Add Category
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Show only the short common set—Breakfast, Lunch, Dinner, Appetizers, Main Dishes, Side Dishes, Snacks, Desserts and Drinks—in the initial category picker, with a visible “Add Category” option.
- **Expanded behavior:** Add Category opens the broader built-in catalog and Custom option, so users can enable more built-in categories or create their own without crowding the normal recipe screen.

### DEC-012 — Add Category is a modular illustrated button
- **Status:** Approved · **Date:** 2026-10-29
- **Decision:** Create “Add Category” as its own replaceable illustrated button asset, consistent with the Import Recipe and Save Recipe controls.
- **Implementation detail:** Keep the actual label as app text over/alongside the art for readability, accessibility and easy wording changes.

### DEC-013 — First production implementation authorized
- **Status:** Approved by owner assignment · **Date:** 2026-10-30
- **Decision:** The owner's assignment “implement Touch Recipe as a polished, store-ready Android app” (repository `Touch_Recipe`, asset package `touch_recipe_visual_assets.zip`) authorizes implementation of the ten-page first release on the branch `claude/blissful-rubin-d0ni9m`. It does **not** authorize merging to `main`, publishing, or release signing; those remain owner-only.
- **Supersedes:** the “Implementation: not authorized” status in README/DEVELOPMENT_PLAN.

### DEC-014 — Native Kotlin + Jetpack Compose, local-first
- **Status:** Implemented, awaiting owner review · **Date:** 2026-10-30
- **Decision:** Native Android (Kotlin, Compose, Room, ML Kit on-device text recognition, jsoup). No account, no backend, no analytics. Only `INTERNET` is declared up front (plus `VIBRATE`, a no-prompt normal permission for the timer buzz, and `POST_NOTIFICATIONS`, requested at the first timer start after an explanation). Camera capture uses the system camera app, so no `CAMERA` permission exists; files use the system picker, so no storage permission exists.
- **Answers:** Q-004 (screen map), Q-005 (local-only + backup/export; sync deferred), Q-007 (see `docs/ART_WIRING.md`).

### DEC-015 — Illustrated pages are fixed art with code-rendered content windows
- **Decision:** Each page is its supplied 841×1870 artwork (same aspect as 720×1600 within 0.1%) fitted inside the safe area; touch regions come from the PSD cutout layers (alpha-aware hit testing, generous padding), and all dynamic text/photos/rows are drawn by code inside measured windows. Everything is wired by slot/target id through `assets/art/manifest.json`, generated by `tools/build_assets.py`.
- **Assumptions recorded (smallest reasonable):** (1) the package has no `coords.json` or markup images, so PSD cutout bounds and measured regions are used; (2) labels printed inside the art (e.g. “Cook Mode”, “Start Timer”) are kept as artwork, with state-aware code labels laid over the timer button, and every target has a code-defined accessibility label; (3) the Collection art contains a baked ghost layout that is covered by an opaque parchment panel; (4) Collection and Planner art have no back arrow, so a small code-rendered back chip is added; (5) the in-art ingredient/direction windows are small, so their headers open full-height editors.

### DEC-016 — First-load illumination policy (resolves DEC-004 open details)
- **Decision:** Every illustrated tap target glows briefly in a staggered sweep (about 0.5 s each) on the first **two** visits to each page, and on every tap. Reduced motion (system “remove animations” or in-app switch) replaces the sweep with one soft simultaneous fade and no scaling. Settings can switch the guide off or replay it. Glow never intercepts touches; semantic nodes carry a “Highlighted” state for assistive tech and tests.

### DEC-017 — Orientation locked to portrait
- **Decision:** Portrait only, because every page is a portrait composition whose touch regions, text windows and photo areas exist only in that layout. Tablets get the art centred with side margins. Revisit if landscape art is commissioned.

### DEC-018 — Category naming (resolves a catalog inconsistency)
- **Decision:** The built-in course names follow DEC-011 (“Appetizers”, “Main Dishes”, “Side Dishes”, “Snacks”, “Desserts”, “Drinks”) wherever the draft catalog used singular forms; Mediterranean-Style (dietary) was dropped as a duplicate of the cuisine entry. Custom categories: trimmed, case-insensitive uniqueness, 40 characters, maximum 50.

### DEC-019 — Backup and import trust model
- **Decision:** Backups are ZIP files (documented in `docs/BACKUP_FORMAT.md`) written only where the user chooses. Imports never save directly; social links use only public captions (TikTok oEmbed) and are always marked low confidence; blocked or login-walled pages are reported as such and never bypassed.

### DEC-020 — Star rating
- **Decision (owner, 2026-12-02):** Every recipe can carry a personal rating of 1 to 5 stars or none. It starts blank, is always changeable from the saved-recipe page (tap a star to set it, tap the same star to clear it), shows small on collection cards when set, and the collection can be sorted by it with a single **Top rated** chip (5 stars down to 1, unrated last, newest first within a rating; no "Lowest rated first"). The rating is an optional field in backups and in shared `.touchrecipe` files (older files restore as not rated; a shared copy starts with the sender's rating and the receiver can change it; replacing an existing recipe keeps the receiver's own rating). iOS first; Android with the Android update. Not filtered by rating.

### DEC-021 — Android parity with the iPhone app
- **Decision (owner, 2026-12-02):** The Android app is brought up to the iPhone app as far as the platform allows, in one update on `main`: star rating (DEC-020 rules, Room v2 migration, optional in backups), Cook Mode read-aloud with the shown word highlighted (Android `TextToSpeech`, on-device voices only, the same spoken-text cleanup), optional wake-word voice control (off until turned on, mic permission asked only after the explanation text, Android `SpeechRecognizer`, on-device when the phone offers it and disclosed when it may not be), the picture-import first-guess rules that need no boxes (phone furniture ignored, credit line to Notes, several-recipes warning, "I cup" read as "1 cup"), and app-to-app sharing of `.touchrecipe` files in both directions with the iPhone app (Print & Share > Send recipes / Open a shared recipe file; opening a file from Messages, email or Files; a preview that asks about every duplicate; Skip / Keep both / Replace mine; undo; photos included). Receiving never overwrites on its own; a replaced recipe keeps the receiver's id, favorite and rating; category ids this phone does not have are dropped.
- **Not ported, by design:** Apple Vision's 4-read vote and tall-observation cutting (ML Kit is a different engine with its own behaviour), the in-app browser box capture and screen-recording import (iOS-only technologies; Android has the Share sheet), the spelling repair (Android has no on-device spell-check API that works the same without a service), the reading report, and Personal Voice. Android cannot pause speech: Pause stops and Resume continues from the word it was on. Echo cancellation is not offered; the phone's own voice is filtered out of what it hears instead.
- Voice control on Android has a limit the iPhone does not: the recognizer ends each request after a pause and the next one starts straight away, so a phone may play its own listening sound.

### DEC-022 — Android "Pick the words" workspace
- **Decision (owner, 2026-12-03):** The Android app gets the iPhone's word-by-word review for pictures, PDFs and pasted text (phases 1 to 3 of the plan the owner approved with "1"): after the text is read, the page opens with the app's first guess already coloured by category (Title, Notes, Time, Ingredients, Steps); swipe right on a line keeps its words, left drops them; the Box tool gives every word inside a rectangle a category (the app guesses it; a floating picker changes it by swipe or arrows, tap to accept); Clear page, Remove page, Page up/down, Type text, Undo, Redo. "Make recipe" sends the kept words through the normal parser to the review; "Use automatic reading" and a Settings switch skip it. The original is kept as before.
- **Phase 4 built (owner, 2026-12-03: "the in-app web browser on the iPhone version"):** an in-app browser (WebView) with the iPhone's live page word selection (the same page script, `app/src/main/assets/livepage.js`, kept identical to `tools/livebundle.py` by a node test): box tool, category picker, swipes, undo/redo, an address bar, and "Use N words". It opens from the Browse tile, from a link whose page has no recipe data (no JSON-LD or microdata and no complete automatic read), from sites that refuse a plain fetch, from saved HTML pages, and from "Skip the check and pick the recipe's words on the page". Closing offers the automatic reading. Android has no box-and-photograph capture mode (the iPhone's second browser mode); live selection reads the real words instead. Browsing sends only what the person visits to those sites; the app sends nothing else.
- **Not in this step:** screen recording, joining overlapping pages (Android pages are separate photos or PDF pages and never overlap).
- **Limits:** the rules and the model are unit tested; swipe feel, box dragging and scrolling can only be judged on a phone.

### DEC-023 — Touch Grocery becomes Touch Recipe's grocery list
- **Decision (owner, 2026-12-28):** The polished Touch Grocery app is combined into Touch Recipe on a new branch and replaces the previous weekly Grocery List everywhere; the owner delegated the design decisions.
- **Implemented as (Android only):** one running shopping list (scan, receipts, stores, prices, budget, coupons, staples, aisles, undo) under `shop/`, dressed in the grocery page artwork and the app's palette and fonts. Recipes and the Meal Planner feed it; each line says which recipe it is for. Unbought items from the old weekly list move over on first opening. The old weekly list screen and its engine are removed; the Room tables stay so old data and backups still load.
- **Changes to earlier decisions:** `CAMERA` is now declared (DEC-014) for barcode/receipt/coupon scanning; it is requested only when the camera is used. The painted "Add Item" and "Clear Checked" buttons are no longer used (the list has its own composer and "Finish trip"). The shopping screens are Android Views rather than Compose, kept as built and tested in Touch Grocery.
- **Not done:** the iOS/web app (`www/`) keeps its previous grocery list.

### DEC-024 — The Meal Planner is a full planner
- **Decision (owner, 2026-12-28):** every date holds breakfast, lunch and dinner with as many recipes as wanted, plus the features common in current meal-planning apps, at flagship quality. Design decisions delegated.
- **Implemented as (Android only):** breakfast, lunch, dinner and snacks; several recipes added at once or written in; courses; move, copy, reorder, leftovers, cooked; week and month views; day notes; copy last week, saved menus, suggestions from saved recipes; choosing which days to shop; share, print, add to phone calendar.
- **Data:** database version 3 (`meals`, `day_notes`, `week_menus`). Each earlier one-recipe day becomes that day's dinner. App 1.4.0.
- **Changes to earlier decisions:** replaces the one-recipe-per-day plan and the seven painted day cards. The planner keeps the painted header (cat calendar and basket) above a native, themed layout, so the first-load glow no longer plays on this page.

### DEC-025 — Meal reminders
- **Decision (owner, 2026-12-28):** add meal reminders.
- **Implemented as (Android only):** off by default; breakfast, lunch, dinner, snacks and "tomorrow's meals", each with its own time, from the planner's ⋮ menu. The notification names what is planned; nothing is sent for an empty or already cooked meal; tapping it opens that week. Alarms are inexact and need no extra prompt beyond Android's notification permission; `RECEIVE_BOOT_COMPLETED` puts them back after a restart. App 1.5.0.

### DEC-026 — The iPhone app matches Android
- **Decision (owner, 2026-12-28):** bring the iPhone version up to parity wherever possible with a complete polish pass; both are at release-candidate stage.
- **Implemented as:** in `www/` on `claude/recipe-grocery-unified`: the combined shopping list (aisles, stores, prices, budget, staples, rescue, voice, scanning, receipts, coupons, store pages, backup), the full meal planner, and meal reminders. Both apps read and write the same backup, including `shopping.json`.
- **Platform differences:** see the table in `docs/IOS.md`. Not released; TestFlight was not run.

### DEC-027 — Voice adding keeps several entries
- **Decision (owner, 2026-12-28):** while dictating, a + button keeps what was just said as an entry and listening continues; without it, adding works as before.
- **Implemented as:** Android and iPhone show the same "Add by voice" sheet (kept entries, live words, Cancel, +, Review items). Words said before a pause are no longer replaced by words said after it. Android had no sheet before and went to the review list as soon as speech stopped; it now waits for Review items. Android 1.5.1.

### DEC-028 — The web address comes first
- **Decision (owner, 2026-12-30):** encourage people to import by web address first where that applies, without making the other ways any smaller; it works best and is easiest for most website recipes.
- **Implemented as (Android, `claude-premium-polish`):** a handwritten slip "On a website? Start here" on the envelope of the import page (drawn by the app, the artwork is unchanged and no other object moved); one button that pastes and brings in at once; when a web address was copied within the last half hour, a slip on the kitchen counter and on the import page offers to bring in its recipe (only Android's label of the clipboard is looked at until the person taps); an address pasted as text opens its page; quiet tips where a website recipe is being scanned or pasted; and the in-app browser brings in a page's whole recipe with one tap when the page carries it as data. Welcome, the empty collection and Help say so too.
- **Also:** as on the iPhone since 2026-12-01, a page with complete recipe data opens "Review and save" directly. Nothing is saved by itself.

### DEC-029 — The premium polish pass (1.6.0), for the owner's review
- **Status:** built on `claude-premium-polish`, **proposed**. The owner gave a free hand for this pass (assignment of 2026-12-30) and decides on it after testing with the family. Nothing here is merged.
- **How to use this list:** every point has a number, so single points can be accepted or turned down ("not C4"). Points marked **changes DEC-0NN** go beyond an earlier decision. Where a point has a switch, it says so.
- The reasons, pictures and test results are in `docs/PREMIUM_POLISH.md`.

**A. Look**

| No. | What is new | Where |
|---|---|---|
| A1 | Every page without a painted scene lies on the paper of the kitchen: torn or brass-edged cards, seals, handwriting for the family's own words, pen-drawn icons instead of Material's and instead of emoji. All corner decorations and still lifes are cut from the owner's own paintings. On the iPhone, Recipe Rescue, the planner and the grocery pages keep their earlier layout in the new colours and icons | both |
| A2 | In the dark theme the kitchen, the import page and the drawer are shown in the evening, by lamp light, instead of as a bright picture on a dark phone. Clock and navigation icons follow the page | both |
| A3 | Recipes without a photo show one of the owner's still lifes, chosen by the recipe's words, instead of a letter on green. The painting with raw meat is never used | both |
| A4 | Name tags appear with the first-visit glow, and again when somebody taps on nothing; Settings can keep them on ("Name tags on everything", off). The glow also plays on pages drawn by code and on the planner. **Changes DEC-016 and DEC-024** | both |
| A5 | The opening picture stays 0.9 s the first time and about 0.6 s afterwards | both |
| A6 | At very large text the drawer becomes a list, because painted labels cannot grow; Cook Mode keeps only the controls that are needed | both |
| A7 | On wide Android tablets a recipe lies open like a cookbook: ingredients on the left page, steps on the right. The iPhone app stays iPhone-only and upright, as the owner set it | Android |
| A8 | A one-colour app icon for Android's themed icons (1.5.1's was a shapeless blob) | Android |
| A9 | Messages lie on a slip of paper that a flick takes away | both |
| A10 | A quick second (third, fourth) tap, within half a second of the one before and at the same place, presses nothing that has only just come up (a page, a sheet, a question, the next row of a list) and does not take the first one back (a tick, an opened answer, a timer that was just started). Everything that stays in its place can be tapped as fast as before, and a finger that slides or scrolls is heard at once. On the iPhone a ticked grocery now also waits a second before it moves | both |

**B. The kitchen lives**

| No. | What is new | Where |
|---|---|---|
| B1 | The calendar on the wall shows the real month, with today and the planned days; the Rolodex shows one of the family's own dishes; the bag carries a tag with what is still to buy; the pot steams while something is on the stove | both |
| B2 | A family photo hangs on the fridge, another one each day, or one that was pinned there. Switch: "A family photo on the fridge" (on) | both |
| B3 | A slip lies on the counter when there is something worth saying: what is on the stove, a copied web address, a recipe that is not saved yet, an import to look over, recipes that are in no backup, today's meal, a memory of this day, a holiday for which the family has a recipe. One at a time, and it can be put away | both (Android also: the family cookbook) |
| B4 | A first welcome that asks one thing: start fresh, or move in from another phone | both |

**C. Bringing recipes in**

| No. | What is new | Where |
|---|---|---|
| C1 | The web address comes first (DEC-028), without making another way smaller | both |
| C2 | "Bring it in": when the page open in the app's browser carries a whole recipe, one tap is enough. A page that opens only in a real browser is brought in from there by itself | both |
| C3 | A website that first checks whether a person is reading is explained and waited for, never worked around. A website that turns the app away with any other answer but "no such page" opens in the app's own browser. A wrong address is said in plain words and can be mended | both |
| C4 | A blank card to write a recipe by hand, and a way to keep a photographed card as it is, without reading it | both |
| C5 | An import that was not looked over yet waits under Unfinished recipes; leaving never loses it. What is being written is saved as it is typed | both |
| C6 | "Pick the words" for pasted text: the letters follow the text size, a long line stays one line, a name with a short introduction is recognized, messages stand at the lower edge | both |
| C7 | Recipe Rescue: the sending buttons in the bottom bar, the picture tools on one slip | Android |
| C8 | The app is offered for files of unknown kind, because mail and file apps often hand a recipe over that way; it looks into the file and says so if it is something else | Android |
| C9 | Long introductions of websites are folded to five lines with "Read more" | both |
| C10 | In the app's browser the phone's navigation line steps aside only while words can be picked, because Android's Back gesture takes the page's edges otherwise. Leaving with picked words asks first | Android |
| C11 | The first sorting of lines on "Pick the words" goes by clearer rules: a line is about time only when it says so, "3-4 lb" and "1.5 cups" are no step numbers, the rest of a wrapped line stays with its beginning, and without headings the first sentence after the ingredients begins the steps | both |
| C12 | The words of a PDF are taken from where they really stand on the page | iPhone |
| C13 | Step numbers in a column of their own belong to the words on their line, however close the rows stand | both |
| C14 | "Pick the words" looks for the name upward from the ingredients, so that a chapter's title, a page number, the end of the recipe above and the next recipe stay out. Who it is from, the words about it, its notes and its last steps are sorted too | both |
| C15 | When a page holds several recipes, the app says which one it colored and offers "Use the other one" (or "the next one"), also in the menu. It starts that recipe afresh; Undo brings back what was marked before | both |
| C16 | A 1 that was read as the letter l or as an upright line is put right where an amount must stand ("l cup butter"), also in recipes saved earlier when their amounts are scaled | both |
| C17 | An amount that seems to have lost the line of its fraction ("12 teaspoon salt") is pointed out with what it may mean, on the slip after an import and at the ingredients on "Review and save". It is never changed by itself, because a family may really cook with 12 cups | both |
| C18 | A page says nothing before it knows it. While recipes, meal plan and notes are still being read, the meal plan, the month, the kitchen, "Print & Share" and the backup page keep the place free and stay silent, and a button that depends on it waits. So nothing is called "Deleted recipe", "Nothing planned" or "Everything is backed up" for a moment | Android (the iPhone app has everything in memory) |
| C19 | What is sent from the app is not offered to the app itself: "Import to Touch Recipe" and "Add to Grocery List" are left out of Android's share window there. For everything that comes from other apps they stay | Android |
| C20 | Every word that is colored on "Pick the words" arrives in the recipe; only a line that is nothing but a button of the page ("Print") does not. Times with fractions, times and servings that stand side by side or below their word, and lines that end in the middle of an ingredient are read the way they are meant | both |
| C21 | From a whole web page that is pasted, the recipe is colored, and the menu, the introduction and the comments stay out. "Home", a rating or a date is never taken for its name. More headings count, such as "Cooking Instructions" and "Ingredients (US cup = 240 ml)" | both |
| C22 | A pasted text in which nothing looks like a recipe starts with everything colored, as on the iPhone. A web address may hold every sign a browser accepts | Android |

**D. The family**

| No. | What is new | Where |
|---|---|---|
| D1 | A family page behind every recipe: from whom, since when, from where, for which occasion, the story, old photos with captions, dated memories. Ordinary recipes show none of it until somebody adds something | both |
| D2 | A variation keeps a link to the recipe it came from | both |
| D3 | The original (photo of the card, web page text, PDF) shows on the recipe page, can be read beside the lines while writing, and is part of every backup | both |
| D4 | Sending: one or many recipes, or a whole cookbook, with photos, story and original. **Extends DEC-021:** "Replace mine" is preselected only when the copy here was never changed; it still needs a tap, the old version is kept, and Undo is offered | both (cookbooks can be made on Android only) |

**E. Cooking**

| No. | What is new | Where |
|---|---|---|
| E1 | The amounts a step needs stand beside the step | both |
| E2 | Several timers at once; they survive a restart, ring on time without the exact-alarm permission (measured), and have the kitchen bell. The rule is in `core/timer/OnTime.kt`: ask Android early, then wait the last seconds awake. Meal reminders use the same rule. While another step is being cooked, its time stands at the head of the lower half, so that the step itself keeps its room. **Replaces the "may be late" notes of DEC-025** | Android (on the iPhone one timer at a time in Cook Mode, several under Timer & Tools, as before) |
| E3 | A lock against splashes; steps can be turned with the volume buttons (off) | Android |
| E4 | Coming back to a recipe opens the step where the cook left off, with the servings that were chosen; the recipe page shows those servings too | both |
| E5 | The screen stays on while cooking, but no longer than an hour after the last touch | both |
| E6 | Amounts for other servings are rounded to what a kitchen can measure; cloves, sprigs, slices and the like become whole from three upwards | both |
| E7 | Metric or US instead of the amounts as written, for looking only; the recipe is never rewritten | Android |
| E8 | A timer rings on its own page only while that page can be seen; everywhere else by a notification that stays until it is answered. Without the permission for notifications the bell alone sounds | Android |
| E9 | A step that is one line too long for its place is set a little smaller instead of hiding its last word | both |

**F. Planning and shopping**

| No. | What is new | Where |
|---|---|---|
| F1 | The planner lists every day with its dishes on paper; everything it could do is still there | Android |
| F2 | The grocery list after the owner's own painted aisle cards. "Clear checked" is back; each line has buttons for what was hidden behind swipes; a ticked line waits a second before it moves; the order of the aisles can be changed. The mottos of the aisles that have no painting are mine | Android |
| F3 | Groceries are sorted with a shared list of about 1,200 words (1.5.1 put 156 of 473 test groceries into a wrong aisle, now none) | both |
| F4 | Amounts are said the way people say them ("2 cups", "½ cup"), and "2 cloves garlic" written by hand joins the garlic of a recipe. The notes "Mixed units" and "Units need review" are gone | both |

**G. On paper**

| No. | What is new | Where |
|---|---|---|
| G1 | Recipes, the week and the grocery list are set as real pages (Letter, A4, recipe card), with photos, embedded print typefaces and a preview, instead of plain text. A printed page can be imported again | Android |
| G2 | A family cookbook: chapters, order, cover, dedication; to print, save or send. It is the base for the later print edition. Whether recipes that came from websites may go into a book that is sold has to be settled then | Android |
| G3 | The last page of a printed cookbook carries the small line “Set at the kitchen table with Touch Recipe”. Printed recipes can be signed “From the kitchen of …”; that line is empty until somebody writes a name | Android |

**H. Nothing gets lost**

| No. | What is new | Where |
|---|---|---|
| H1 | Deleted recipes stay under Recently deleted until somebody removes them for good; the search names a deleted recipe that would have matched | both |
| H2 | Every recipe keeps up to 30 earlier versions | both |
| H3 | Backups hold everything (family pages, originals, earlier versions, unfinished recipes, cookbooks, the shopping list) and are read back once before the app calls them done. A damaged backup is read piece by piece, and the app says what could not be read | both |
| H4 | Restoring never replaces silently: it says first what is new, the same or different, and it keeps a safety copy of what was there | both |
| H5 | Safety copies made by the app itself: before a restore, before "Delete everything" (can be declined there) and after an update. On the iPhone also once a day, and a second copy as files outside the web view's database | both |
| H6 | A folder of the owner's choice can receive a backup every day, only when something changed (off until a folder is chosen; the chooser starts at Documents) | Android |
| H7 | Android's own backup is prepared so that a new phone gets the recipes with their pictures back | Android |
| H8 | "Delete everything" also forgets the websites visited in the app | both |
| H9 | A restored library counts as backed up on the day of that backup | both |
| H10 | "Add to what I have" leaves today's notes, planned meals and saved menus alone and adds only what is missing. In 1.5.1 "Merge" put them back to what the file said | both |
| H11 | A restore changes everything or nothing. "Replace what I have" also brings back the card that lay behind a recipe at that time. "Delete everything" with a safety copy stops when the copy cannot be made | both |

**I. Privacy, stores and building**

| No. | What is new | Where |
|---|---|---|
| I1 | The usage figures that Google's ML Kit sends are switched off (`AndroidManifest.xml`; a test guards it). It keeps the promise of DEC-014. Google names no official switch, so this is a decision to confirm; the alternative is to leave it on and declare it in the store and the privacy policy | Android |
| I2 | A privacy policy inside both apps, from one text. The owner must also publish it at a web address; its contact is the address on the store page | both |
| I3 | Oldest iPhone system 16.4 (the project said 14.0, but parts of the app need 16.4) | iPhone |
| I4 | Android target 36, as Play requires; build tools and one library raised for it | Android |
| I5 | A third kind of build, `preview`: small and fast like a release, installs beside the app as "Recipe Preview" with its own data, for the family test. Never for the store | Android |
| I6 | Version 1.6.0 in both apps | both |
| I7 | A search that ignores accents, apostrophes, "&"/"and", one and many | both |
| I8 | The owner's side-by-side build (`-PsideBySide`, "Recipe Beta") stays as it was. `-PstudioAbi` also takes a list, so that one test build serves 64-bit and 32-bit phones. Test builds of this branch carry the version code 160 | Android |

## Open questions
| ID | Question | Status |
|---|---|---|
| Q-001 | What feature set belongs in the ambitious first release versus later phases? | Open |
| Q-002 | Is a built-in recipe browser needed in addition to Share, URL entry and paste? | Open |
| Q-003 | How should unsupported/partial imports recover and what parser sources are feasible? | Open |
| Q-004 | Which destinations/screens and navigation model are needed? | Answered by DEC-014/015 (owner review pending) |
| Q-005 | Local-only, optional cloud sync, household sharing, and backup/export model? | Local-only with backups and sending by file (recipes, collections, cookbooks) between Android and iPhone is built. A library that keeps itself in step between several phones does not exist; what it would take is in `docs/PREMIUM_POLISH.md` |
| Q-006 | Monetization/free limits? | Open |
| Q-007 | Exact artwork sizes, slice format, names, density variants and screen safe areas? | Answered in `docs/ART_WIRING.md`; density variants still open |

## Change history
| Date | Change |
|---|---|
| 2026-10-29 | Initial project decisions recorded. |
| 2026-10-29 | Confirmed social capture, Android Share, quick review, camera/file inputs, unified import chooser and flexible category system. |
| 2026-10-29 | Confirmed short category set and modular illustrated Add Category control. |
| 2026-10-30 | Implementation authorized by assignment; recorded DEC-013..DEC-019. |
| 2026-11-04 | Grocery List screen: owner supplied an open parchment background (one continuous list area; no per-category cards/badges/fields). It replaces `pages/page_09_grocery_list/clean.png` in `touch_recipe_visual_assets.zip`; `layers.psd` and `other_1.png` kept as reference of the earlier card layout. ZIP manifest.json/README.md updated. App code for this screen does not yet exist in this repo; category headings and items are to be drawn by the app over the open area. |
| 2026-11-04 | iOS: owner asked for a TestFlight-installable iOS Touch Recipe. Built as a Capacitor app on branch `claude/ios-testflight` (same repo, Android untouched) so the studio's existing portfolio TestFlight launcher can build it unchanged. See `docs/IOS.md`. Share-sheet entry replaced by clipboard paste; scan/PDF use Apple Vision. No new signing workflow and no credentials in this repo. |
| 2026-11-06 | Cook Mode: the lower panel now lists the recipe's ingredients (no repeated step list) and the baked-in clock + Start Timer were removed from `page_05` `clean.png`. The timer is a code-drawn button on the step card, shown only when a step has a timer (or the cook adds one). Ticks sync with Recipe Detail; amounts follow the servings chosen there. Android and iOS. The owner's edited background left a hard seam (y~1160) and a partial bottom edge, repaired in the ZIP's `clean.png` (see the page notes). |
| 2026-11-11 | Major update, Phase 1 audit approved by the owner as the basis for work (`docs/knowledge/reports/2026-11-11-import-audit-and-update-plan.md`). Owner decisions: (1) base on the most complete verified source, on a dedicated update branch, losing nothing: `ccr-c5e79198-7pqe4i` merges `claude/ios-testflight` @ `8018f84`; (2) start from known failures and the benchmark corpus, the owner's own failed PDFs and sites follow; (3) the visual-builder ZIP/JSON format stays compatible, new top / repeating-middle / bottom slots only after the real format is inspected and any change is documented first; (4) handwriting: free on-device recognition only, no paid cloud API without approval; (5) keep the source address, extracted text and a local source snapshot where feasible, with cleanup controls, never deleting originals silently; (6) deliver an early importer-only Android APK after the PDF and website extraction repairs, then stop for testing. Completeness validation is a priority: no import may lose ingredients or directions silently. Recipe Rescue, scrolling layouts and artwork integration stay separate stages. The 93% / under 5% / under 5% figures are initial targets, not proof of real-world reliability. |
| 2026-11-11 | Importer repair stage (Android): PDFs are read from their own text (PdfBox-Android, Apache-2.0) with on-device recognition only for picture-only or damaged pages; web imports are checked against the visible page; every import gets completeness findings; source lines that cannot be placed are kept (shown on the result sheet and carried into the recipe notes). CI and the DEV/TEST publisher now also accept the `ccr-**` update branch (same prerelease-only rules). iOS port of these repairs is not done yet. |
| 2026-11-12 | Complete functional update authorized by the owner in one pass (import reliability, recipe photographs, automatic cropping, dish-photo extraction, Recipe Rescue, unfinished recipes, originals, scrolling pages, Cook Mode, Grocery List), Android first, temporary visuals, artwork in a later pass. Decisions taken while building: drafts and originals are private files (`files/drafts`, `files/originals`), not database tables, so there is no migration and existing data cannot be affected; image clean-up is done by the app's own code (no OpenCV, no cloud, nothing paid), which keeps the photo as taken; one shared set of scroll artwork pieces is proposed for the four scrolling screens; the template expresses new artwork as additional pages (`page_11`..`page_19`) because the visual-builder format has no slot names for top / repeating / bottom pieces. |
| 2026-11-27 | iOS screen-recording import built on `claude/ios-screen-recording-import` (see `docs/knowledge/reports/2026-11-27-ios-screen-recording-import.md`): swipe selection, black-bubble first pass, green/yellow stitch, circles for doubted amounts, both OCR reads on every still. Kept pages are saved as the recipe's originals (differs from the plan's "temporary" wording; owner to confirm). Android follows later. |
| 2026-11-28 | Screen-recording review reworked on `ccr-screenrec-swipe-markup` (owner decisions, after trying the first build): (1) up and down always scrolls; a mostly horizontal drag marks; no Markup button; (2) the app's guess starts blue, a drag to the right turns the words it touches blue, a drag to the left turns them plain, and only blue text is the recipe; (3) a drag only touches the line it started on; (4) no tap-a-line, no circles at this stage (doubted amounts are settled later, with the audio input), no yellow/green continuation, no first-time demo until everything is locked; (5) the ✓ shows only on the last page and accepts the total; (6) the pictures from the recording are not kept as originals (this closes the open question in the 2026-11-27 row). The join word where two pages meet stays automatic and is underlined, never a colour. |
| 2026-11-28 | Screen-recording review, second round on `ccr-screenrec-tools-stitch` (owner decisions): (1) header = Back, box tool, eraser, delete page, then Undo, Redo, More; the title is gone; (2) box tool: while on, scrolling is locked and one drag draws one rectangle that turns the words inside it blue live; after one box it switches itself off; a box only works on the page it started on; (3) eraser and page delete act on the page with the most on screen, and every other page is slightly dimmed so the target is clear; the eraser touches that page only (a join word stays blue on the neighbouring page); (4) every action (swipe, box, eraser, page delete, flipping a join) is one undo/redo step; (5) stitch: the recipe is the blue words of each page in order; a word or sentence repeated across a page join is kept once (case, punctuation and one misread letter ignored; amounts must match exactly); a next-page blue start in the middle of a line continues the line above; each join chip says what was decided and a tap flips it; (6) the manual 'tap to choose the join word' step is removed; (7) deleting a page joins its neighbours by the same rules. |
| 2026-11-28 | Blue-word review for every import on `ccr-import-markup-all` (owner decisions): (1) photos, PDF pages, links, pasted text and handwriting use the same review as screen recordings (swipe right/left, box, eraser, delete page, undo/redo, stitch chips, check → Recipe Rescue); the Photo Review masks/labelled boxes are replaced on iPhone and the parser places the text; (2) originals are kept for photos, PDFs and links (recordings still keep nothing); (3) a page up/down control reorders pages (each is one undo step); (4) the dish photo and automatic cropping stay a separate step after the markup; (5) iPhone only for now: without the reading bridge (browser, Android) the earlier import flows are unchanged; (6) built in one pass, owner tests on iPhone. Touch-Modules registry checked at 3f4e5ed: empty, nothing to reuse. |
| 2026-11-28 | Recipe Rescue inline editing on `ccr-rescue-inline-edit` (owner request after testing the import review on iPhone): tapping inside a step or ingredient puts the cursor where it was tapped and edits in place (the system cursor can be dragged, text added or deleted); Enter splits the line at the cursor and everything after it becomes a new line below, with the cursor moving into it. Applies to ingredients as well as steps (owner asked for steps; same behaviour assumed for ingredients). The line menu (heading, ask the family, select, delete) moves to a new ⋯ button on each line. A line left empty is removed (one Undo brings it back). |
| 2026-11-28 | Next update on `ccr-next-update` (owner: "Agreed let's build it"): (a) Cook Mode overlap fixed; (b) amount tidy-up: decimals/slash fractions become tight fraction characters at import, on edit and in display, plus a one-time clean-up of saved recipes with backup and Undo (flag `amount_tidy_v1_done`); (c) Review & Save is one open scrolling page in the app's colors/fonts with Save pinned, no painted art; (d) in-app iPhone browser with a draggable capture box, steady auto-scroll capture, Stop, fixed/sticky elements hidden while capturing, WebKit ad/tracker blocking, pictures into the blue-word review. Cromite rejected (no iOS build, GPLv3, size). Exact DOM text for the box deferred. See `docs/knowledge/reports/2026-11-28-next-update.md`. |
| 2026-11-29 | Owner agreed (to-do item 5 in `docs/knowledge/archive/2026-12-02-next-update-todo.md`, from screenshots IMG_8517-8521 where 6 steps became 18): drop lone "Step N" label lines; short ":" lines before a paragraph become unnumbered section headings; join lines that stop mid-sentence; tidy fractions in directions. New imports only; saved recipes untouched. Not coded yet. |
| 2026-11-29 | Owner agreed (to-do item 6 in `docs/knowledge/archive/2026-12-02-next-update-todo.md`): Backspace at the start of a line joins it onto the line above (one Undo, nothing happens above a section heading or on the first line); Enter splits at the cursor; same behaviour in Recipe Rescue and Review & Save. Not coded yet. |
| 2026-11-29 | Owner agreed (to-do item 7): the Import page's "Continue to Review" art button is replaced by the owner's "Browse for a Recipe" art (opens the in-app browser; URL sheet on Android) and a coded bar shows only when an import is in progress ("Recipe waiting · Continue to Review") or saved unfinished recipes exist ("N unfinished recipes · Open"). Not coded yet. |
| 2026-11-29 | Owner requested the iOS PDF positional-reading repair from `ccr-ios-pdf-layout-fix` be included in `ccr-next-update`; the separate Rescue zoom/pan work is excluded.
| 2026-12-01 | Paste Recipe URL, live page word selection on `claude/ios-live-page-selection` (owner-specified, from `main` @ `cf94f9b`, branch kept separate so it can be merged or dropped after testing): URL → JSON-LD check → existing structured flow if found, otherwise the real page opens in the in-app browser and the person selects its own words (box icon, floating category picker with fixed colours, horizontal swipes, full undo/redo) → Create/Rescue as before. Only Paste Recipe URL changes; other import options untouched. No still-capture fallback in the live path (the old link import runs only where the live browser does not exist). See `docs/knowledge/reports/2026-12-01-live-page-word-selection.md`. Not merged, not released. |
| 2026-12-01 | Owner (after merging the live page selection to `main` and testing it): (1) Paste Recipe URL, when the page has JSON-LD recipe data, skips the word-selection screen and fills the recipe in, opening Review & Save (the edit controls are there); (2) the box select, floating category picker and category colours from the live page now also serve every other import through the review screen (photos, PDFs, pasted text, screen recordings, files), reusing `engine/livesel.js`; blue is replaced by the five category colours; (3) the work is done on `main`. Defaults chosen and open to change: category-coloured bubble with white text; existing tools carried over; Android untouched. See `docs/knowledge/reports/2026-12-01-categories-in-all-imports.md`. |
| 2026-12-02 | Owner: the whole next-update to-do list is built in one update on `main` (items 8-17 of `docs/knowledge/archive/2026-12-02-next-update-todo.md`), including DEC-020 (star rating). Found and fixed on the way: the collection sort ignored every option but the default. Report: `docs/knowledge/reports/2026-12-02-next-update.md`. |
| 2026-12-02 | Owner: bring Android up to the iPhone app as far as possible, in one pass (DEC-021). Report: `docs/knowledge/reports/2026-12-02-android-parity.md`. |
| 2026-12-03 | Owner: the Android app lacked the iPhone's box and swipe-to-select category workspace; build phases 1 to 3 (DEC-022). Report: `docs/knowledge/reports/2026-12-03-android-pick-the-words.md`. |
| 2026-12-04 | Owner: catch the whole to-do list up in one pass (iPhone Cook Mode split screen, the time-only description fix) and let Android choose several photos. Report: `docs/knowledge/reports/2026-12-04-todo-catch-up.md`. |
| 2026-12-30 | Owner: a premium polish pass with a free hand on a branch of its own, `claude-premium-polish`, not merged (DEC-029, for review); and, while it ran, the web address first (DEC-028). Report: `docs/knowledge/reports/2026-12-31-premium-polish.md`. |
| 2026-12-31 | DEC-029 completed: C11 to C16, E9, H10, H11 and I8 added after the second review and the trials with backups that 1.5.1 wrote itself. |
| 2027-01-01 | DEC-029 completed: C17 to C22 added. Words that are picked all arrive in the recipe, times with fractions are right, a whole web page can be pasted, and no page speaks before it has read everything. |
