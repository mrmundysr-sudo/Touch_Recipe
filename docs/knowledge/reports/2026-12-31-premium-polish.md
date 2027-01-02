# Work Report — 2026-12-31 — Premium polish pass (1.6.0)

**Status:** Awaiting review. Built, and tried on virtual phones. Nothing has run on a real phone yet.
**Repository / branch / commit:** `mrmundysr-sudo/Touch_Recipe`, branch `claude-premium-polish`, app code at @@CODE@@. It started from `main` at `d0f9d5a` (1.5.1). `main` is unchanged.
**Scope authorized by owner:** Assignment of 2026-12-30: a polish pass with a free hand, on a branch of its own, not merged. While it ran, also the web address first (DEC-028). No merge, release or store upload was authorized and none was made.
**Related issue / PR:** none.

What the owner needs to know is in [Premium polish](../../PREMIUM_POLISH.md), what is up for a decision in [DEC-029](../../DECISIONS.md), and how to try it in [Android test build](../../ANDROID_TEST_BUILD.md). This report holds the evidence.

## Baseline and knowledge reviewed

- The documents `CLAUDE.md` names, the decisions up to DEC-027, the knowledge registers and the reports of November and December.
- On GitHub: `main` at `d0f9d5a`, no open pull request for this work, 1.5.1 as the last released code.
- 1.5.1 was examined in three ways: by reading its code, by running the untouched app on virtual phones next to this version, and by tests that fail on it.
- Shared component registry `Touch-Modules`, read again on 2026-12-31: `components.json` is still empty (last change 2026-10-25). Nothing could be reused, and nothing outside this repository was changed.
- No library was added. Android Gradle Plugin 8.7.3 → 8.13.2, androidx.core 1.15.0 → 1.17.0, compile and target SDK 35 → 36. The unit tests use the Compose runtime 1.9.5, because 1.8.2 loses changes that another thread reports just before the test library asks; the app itself keeps its version.

## What was wrong in 1.5.1

**How it is known:** *code* = read in 1.5.1's own code. *run* = seen when 1.5.1 itself, or a part of its code, was run. *test* = a test that fails on 1.5.1 and passes now.

### Keeping recipes

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 1 | "Replace" emptied the library and wrote the backup into it table by table. If the phone stopped in between, the rest was missing | Android | code, test | Everything is unpacked and checked first, then changed in one step. When anything fails, the phone is as it was, to the last file |
| 2 | "Replace" only advised to make a backup first. It made no copy itself and did not show what was in the file | both | code | A safety copy is made and listed. What is new, the same or different is shown before anything changes |
| 3 | "Merge" put the file's newer copy of a recipe over the one on the phone, which was gone then | both | code | The earlier one is kept under "Earlier versions" |
| 4 | "Merge" with an older backup put today's notes, planned meals and saved menus back to what the file said | both | code, test | Only what is missing is added |
| 5 | Every backup and every restore failed on Android 8.0, 8.1 and 9. The shopping list's database helper cannot be closed that way there | Android | test, run | Works; the data tests also run on simulated Android 8.0 and 9 |
| 6 | Backups left out photographed cards, scans, PDFs and unfinished recipes, and were never looked at again after writing | both | code | Everything is in them, and each is opened again and counted before the app says it is done |
| 7 | One odd value, for example a word where a number belongs, made a whole backup unreadable | both | code, test | Read piece by piece; the app says how much could not be read |
| 8 | One unreadable line in the database emptied a recipe's whole list of ingredients or steps | Android | code, test | The other lines stay, and so does the text of the damaged one |
| 9 | A deleted recipe was gone once the Undo message had left, and an edit could not be taken back later | both | code | Recently deleted, and up to 30 earlier versions of each recipe |
| 10 | Android's own backup, which fills a new phone, did not get the newest changes (the database's second file), the originals or the unfinished recipes. Above 25 MB Android makes no copy at all | Android | code | An own backup agent sends the words first, then pictures as far as they fit; tried by removing and installing the app |
| 11 | A recipe being typed, and an import nobody had looked over, lived in memory only | both | code | Saved while typing; waits under Unfinished recipes |
| 12 | Ingredients edited on the recipe page could be written over by the old list a moment later | Android | code, test | Every change starts from what is stored |
| 13 | At every start all pictures that were not the cover of a saved recipe were deleted, for instance the photo already chosen for an unfinished recipe | iPhone | code | Files go only when nothing has needed them at two clean-ups |
| 14 | "Saved" was shown before it was written. A failed write reached only a log, and a lost connection to the database was not opened again | iPhone | code | Counts as saved when it is written; the connection is opened again |
| 15 | Everything was only in the web view's storage, which iOS may clear when space runs short | iPhone | code, [WebKit](https://webkit.org/?p=14403) | A second copy as ordinary files brings the recipes back by itself |
| 16 | "Delete everything" left photographed cards, unfinished recipes and the list of visited websites behind | both | code | Everything goes. If a safety copy is wanted and cannot be made, nothing is deleted |
| 17 | The photographed card was linked to its recipe only after the recipe had been saved, so a stop in between lost it. A card that could not be read ended in an error and was not kept | both | code, test | The card is stored first. A card can be kept as it is and typed in beside its picture |
| 18 | Originals above 40 MB were not kept. Files were written straight over the old ones | Android | code | Up to 150 MB, written beside the old file and only then put in its place |
| 19 | "Undo" vanished with the page it was started from | Android | test | It stays until it is used or times out |
| 20 | The data can hold a picture for a step, and an edit of the steps would have dropped it. No page or import of 1.5.1 could add such a picture, so nobody can have lost one | both | code, test | Kept. There is still no button to add one |

### Cooking

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 21 | On phones only the first number of an amount changed with the servings: "1 1/2 cups flour" from 6 to 8 people became "1 1/3 1/2 cups flour", "3-4 lb" became "4-4 lb". The grocery list said "/2 cup fresh basil", and "1/2 lb" for 1 1/2 lb of potatoes. Phones read text patterns differently from computers, so no test had shown it | Android | run (Android 9 and 16) | Right everywhere; 199 engine tests run on the phones themselves |
| 22 | With the fraction sign of web pages and PDFs, "1 1⁄2 cups" doubled was "2 1⁄2 cups" | both | run | 3 cups |
| 23 | Amounts nobody can measure: "5 1/3 cloves garlic", "2.9 cups flour" | both | run | "5 cloves garlic", "2 7/8 cups flour" |
| 24 | Timers used an inexact alarm, which Android may bring late by three quarters of the remaining time. After a restart of the phone they stayed silent. With Cook Mode open the phone only buzzed | Android | code | On time without a permission, set again after a restart, with a bell |
| 25 | At Android's largest text the timer and the buttons took the room of the step being cooked | Android | @@LARGE@@ | The step keeps its room at every text size |
| 26 | On an iPhone set to dark, the name of a recipe and the step being cooked were dark brown on dark green, a contrast of 1.1 to 1 | iPhone | run | 11.4 to 1 |
| 27 | The servings chosen for cooking were forgotten on the way back, and quick taps on plus and minus could undo each other | Android | test | Kept, and every tap counts |

### Bringing recipes in

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 28 | On "Pick the words" a long pasted line that wrapped lost words: "softened at room temperature for at least one hour before you start" became "softened at room start" | both | run | A line stays one line |
| 29 | The first sorting into title, times, ingredients and steps put many lines in the wrong place. In 24 invented recipes it had 88 percent of the lines right, 70 percent without headings, 89 and 64 percent when the lines were wrapped | both | run | All of them |
| 30 | The same step often missed the recipe's name, and lost or misplaced who it is from, the words about it, its notes and the last steps. Nothing at all to correct had 71 of 100 pasted recipes, 17 of 100 in a wide column and 1 of 100 in a narrow one; with an author and an introduction above the ingredients 8, 3 and 0 of 100, and there the whole name was right on 12, 8 and 4 of 100 | both | run (904 real English recipes, laid out as pages by a script) | Nothing to correct: 99, 96 and 88 of 100; with an author and an introduction 94, 85 and 71. The whole name: 98, nearly 100 and 99 of 100 |
| 31 | What stands around a recipe on a book's page was taken for its name or mixed into it: the title of the chapter, a page number, the end of the recipe above, the next recipe. On such pages exactly the name was found on 8 to 45 of 100 | both | run (7,232 pages of each of 12 kinds, laid out by a script) | 78 to 99 of 100. The hardest are pages on which every letter has the same size |
| 32 | On a page with two recipes only the first was colored. The iPhone app advised to draw a box over the other one, which gives everything inside it one and the same category; it also said so on 18 of 100 narrow pages that hold only one recipe. Android said nothing | both | code, run | The app names the recipe it colored, "Use the other one" changes to the other, and Undo takes that back. Said wrongly on at most 1 of 904 pages that hold one recipe, and on 4 of 189 whole web pages |
| 33 | A 1 that was read as the letter l or as an upright line joined two ingredients ("2 cups flour l cup butter") or vanished ("cup sugar") | both | run | "1 cup butter" and "1 cup sugar" |
| 34 | An amount that lost the line of its fraction on the way was taken over without a word. A coarse scan of a test page says "1/2 teaspoon fine sea salt"; on Android 9 and 11 it was read as "12 teaspoon" | both | run | The amount stays as it was read, and before anything is saved the app says what it may mean, with a mark at the ingredients. Of 13,509 ingredient lines from 1,129 real recipes it questions one, and that one is wrong on the website itself ("14 cup dried cranberries"). When the line is taken out of the 3,229 fractions among them, it notices 2,925 (91 of 100) |
| 35 | Pages whose step numbers stand in a column of their own never came out right: 0 of 360 invented pages. With ordinary numbering all 432 were right | both | run | All 792 |
| 36 | Several page layouts were read in the wrong order: a title over two columns, amounts centered beside long ingredients, a second recipe in the margin | both | test | Right; the shared test pages are read by both apps |
| 37 | The words of a PDF were taken from the wrong places on a real Mac: 1 to 3 of 9 lines right | iPhone | run | 9 of 9 in all four test files |
| 38 | A mistyped web address ended in "HTTP 404", a mistyped website name in "You seem to be offline" | both | code | Said in plain words, and "Look at the address" opens it for mending |
| 39 | A website that turned the app away with an unusual answer ended in an error, "HTTP 406" for example. In the app's own browser every part had to be picked by hand, even where the page held a whole recipe | both (the error: Android) | code | Every refusal opens the page in the app's own browser, and "Bring it in" takes a whole recipe with one tap |
| 40 | A PDF, a photo or a page that a mail or file app passed on as "some file" was not accepted | Android | code | The app looks into the file |
| 41 | An e-mail address or a bare number was taken for a web address | iPhone | run | No longer |
| 42 | Picking words from a web page also took text nobody can see | both | code | Left out |
| 43 | An unfinished recipe from an older version that lacked a list did not open | iPhone | run | Opens |
| 44 | On the whole way from a text to the recipe, with nobody correcting anything, words got lost. Of 900 real recipes that were pasted, 719 had lost more than one word, and 5 of 100 arrived whole; from the rows of a picture 9 of 100 in one wide column, 6 in two columns and fewer than 1 in a narrow one | both | run (laid out by a script) | 3 of 900 have lost more than one word. 95 of 100 arrive whole, and from a picture 89, 71 and 72 of 100. Without any headings 72 of 100 pasted ones, where it was none |
| 45 | What only begins like a time or a number of servings was taken for one. "Cooking spray" and "Cooked rice, for serving" vanished from the ingredients, and "Cook on low for 8 hours." took the steps behind it along | both | run, test | They stay what they are |
| 46 | Times with fractions: "1 1/2 hours" became 2 hours, "3/4 hour" 4 hours, "1 hour 30" 1 hour, "45 minutes to 1 hour" 1 hour 45 minutes. "1½ hours" was no time at all. Of 60 examples 33 were misread. "Chill for 1-1/2 hours" got a timer of one hour | both | run, test | All read right |
| 47 | On recipe cards the word often stands on one line and its value below ("Prep Time", then "15 minutes"): the times were lost, and the values became ingredients. Three facts on one line were lost when the gaps between them were not read ("Servings: 36Prep time: 20 minutesCook time: 11 minutes"). "2 dozen cookies" was for 2 | both | run, test | Read, and for 24 |
| 48 | A line that ended in the middle of an ingredient made two of it ("1/2 cup freshly grated", "Parmesan"). Steps typed in small letters, one on each line, became a single step | both | run, test | One ingredient, and one step for each line |
| 49 | Of a whole web page that was copied with its menu and its comments, 12 of 100 words of the directions arrived, and the name was right on 8 of 100 pages. Headings such as "Cooking Instructions" and "Ingredients (US cup = 240 ml)" were not known, and "Home" or "4.8 from 120 votes" above the name was taken for it | both | run (888 saved pages of English recipe websites), test | 97 of 100 words, and the right name on 76 of 100 pages. On 20 of 100 much more than the recipe is colored at first (K-049) |
| 50 | A web address with an upright line or curly brackets in it, as links from advertisements have them, was "not a web address" | Android | code, test | Opens |

### Shopping, planning, searching

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 51 | 156 of 473 example groceries stood in the wrong aisle, for example celery ribs under "Meat & seafood" | both | run | None |
| 52 | Amounts read "0.5 cup"; "Mixed units" stood beside amounts that were added correctly; garlic typed by hand stood beside the recipe's garlic | both | code | "½ cup", one line for garlic |
| 53 | Undoing "Add planned meals" on the grocery list left the week marked as added in the planner | Android | code | The mark goes too |
| 54 | A search for "creme brulee", "mac and cheese" or "mom's cookie" did not find Crème Brûlée, Mac & Cheese or Mom’s Cookies | both | run | Finds them |
| 55 | For a moment the meal plan could call a planned recipe "Deleted recipe", and the pages for saved menus and for printing could say "No menus yet" and "Save a recipe first" to a full kitchen: they spoke before everything had been read | Android | code, run (this branch) | They keep their place and say nothing until they know |
| 56 | Android's share window offered the app itself for what was being sent from it, as "Import to Touch Recipe" and "Add to Grocery List" | Android | code, run (this branch) | Left out |

### Looks

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 57 | Strips with the words "artwork: recipe_detail_top" and "artwork: import_review_top" on the recipe and review pages | Android | run | Finished pages |
| 58 | A letter on green for every recipe without a photo | both | run | One of the owner's still lifes |
| 59 | The dark theme left the kitchen and the recipe cards as bright as before, on Android the recipe pages too | both | run | Evening light, and dark paper |
| 60 | Painted pages stood in a plain frame, dark green around the kitchen | both | run | They fill the screen |
| 61 | On tablets a recipe was one narrow column with its name on the photo | Android | run | It lies open like a cookbook on wide tablets |
| 62 | Labels and rows cut off at large text and on phones 360 dp wide | both | run | All pages are tested at 200 percent and on small phones |
| 63 | Printing gave plain text | Android | code | Set pages with photos |
| 64 | The icon for Android's one-color icons was a shapeless blob | Android | code | Its own drawing |

### Privacy and stores

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 65 | Google's text recognition could send figures about its use | Android | code | Its sender is taken out; a test looks at the finished app (DEC-029, I1) |
| 66 | No privacy policy in either app; both stores ask for one | both | code | Settings, About |
| 67 | The iPhone project said iOS 14.0, but the code needs 16.4; on an older iPhone the app could not start. Apple's privacy file was missing | iPhone | code | 16.4, and the file is in the app |
| 68 | Built for Android 15 (level 35). Google Play has asked for 36 for updates since August 31, 2026 | Android | code | 36, with "Back" working on Android 16 |

### Tapping twice, typing fast

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 69 | Many people tap everything twice, and the second tap pressed what the first had only just brought up. The recipe at the top of the collection, opened that way, got five stars. "Delete everything?" and "Delete this recipe?" closed again before anyone could read them | iPhone | run | A quick second tap presses nothing that has just appeared, in both apps. Plus, minus and everything else that stays in its place can be tapped as fast as before |
| 70 | A timer in Cook Mode that was started with two quick taps stood still: the second one had paused it | both | run (iPhone), code (Android) | It runs. A tap a moment later pauses it |
| 71 | A grocery that was tapped twice was ticked and unticked again. One that was ticked went to the end of the list at once, and the next slid under the finger | both | run (iPhone), code (Android) | It stays ticked, and keeps its place for a second |
| 72 | Two quick taps on Save could store a new recipe twice, and on "Copy last week" plan every dish twice | Android | code | Once (`TappedTwiceTest`) |
| 73 | What was typed in Recipe Rescue while the draft was just being stored was missing from it afterwards, although the page still showed it. Of two questions that were ticked quickly only one stayed ticked | iPhone | run, test | Both are kept (`tools/e2e-rescue-edit.cjs`, `drafts.test.mjs`) |

### Recipe Rescue

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 74 | Straightening a photographed card by hand was practically out of reach on a phone. The five controls of that page stood in one row that needs about 450 dp, and a phone has 336 to 388 there: next to nothing was left of "Use this" at its end | Android | code, measured with the letters of the app | Two rows, and every button has its room on narrow phones and in the largest letters (`CropToolTest`). A screen reader can move the corners in small steps |
| 75 | Whoever opened a saved recipe there only to compare it with its original, and went back without changing anything, had an "unfinished recipe" waiting afterwards | Android | code, test | Nothing stays behind after a mere look. "Later" still keeps it |

### The smallest iPhones, and a slow website

Found last, by asking every one of about 1,150 controls of the iPhone app whether a finger can reach it, on the two smallest iPhones and in the largest letters, and in pictures of trials.

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 76 | On the page for cutting a photo out of the original, the two lower corners lay below the edge of the screen with an ordinary photo on a small iPhone, and with a screenshot on any iPhone | iPhone | run | The picture fits into its room, and a very long page is scrolled with a finger. The corners are named in words and move with the arrow keys (`tools/e2e-rescue.cjs`) |
| 77 | When a meal was planned on an iPhone SE or 8 with its enlarged display, the list of recipes had no room at all, and no dish could be picked. On the same iPhones with the usual display, but "Extra large" letters, a strip of 28 points was left | iPhone | run, measured | The whole sheet can be scrolled, and what is found stands right below the search (`tools/e2e-small.cjs`). Only the row that is ticked is drawn anew. In a browser, with real touches, the list of 1.5.1 jumped to its top with each tick (from 1,430 and 1,268 points down on two sizes of iPhone), so the recipe just ticked was out of sight; whether iPhones did so is not known |
| 78 | The app's own browser was a blank white page until the website's first picture was there, which takes seconds on a slow connection: no address, no Close button, no line to say that it is loading | Android | code; picture of a virtual phone with the same line of code | The page keeps to its own place, and all three can be seen from the start (walk area `bringing_in`) |
| 79 | On the painted heads of the planner and of the grocery list, the week and the totals could only be touched on 22 to 27 points of height | iPhone | measured | 42 to 54 points. Nothing looks different: the pictures before and after are the same, dot for dot |
| 80 | A coupon said its last day as "2031-01-01" on Android and without its year on the iPhone, and one that was over still said "Expires" | both | code, pictures | It is written out: "Expires January 1, 2031", "Expires today", "Expired December 31, 2026" |

### Begun, and then something comes in between

Found at the very end by reading the code once more, while every test was green. It takes something in between: another app, a phone short of memory, a phone without room.

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 81 | A recipe that had been brought in and not looked over yet was gone when the next one was brought in | both | code, test | It moves to the unfinished recipes, and the app says so |
| 82 | When another app shared a recipe while the words of the one before it were still being picked, the page of the earlier one came back on top, and one of the two was lost. The same with a page that was open in the app's own browser | Android | code, test | The newest opens. What was picked so far waits with the unfinished recipes |
| 83 | Phones short of memory close an app while its camera is open, or while somebody looks something up in the browser. Then the photo just taken was lost, and so were the pages taken before it, the words in the sheet for pasting and the lines being edited. What a scan had read was kept nowhere until "Make my recipe" | Android | code, test | All of it is still there. Tried on virtual phones too, with two photos and Android closing the app while the camera was open. On the iPhone a scan has to be read again when iOS closes the app before "Make my recipe" (K-052) |
| 84 | Work in Recipe Rescue can lie for weeks. Finishing it put the whole old copy over the recipe, so a heart, stars or ticks that had come meanwhile were undone | Android | code, test | Only what that page can change is changed |
| 85 | A card that was straightened once more, or a dish photo that was cut out once more, lost its former copy at once. Whoever then left without saving had a recipe that named a picture which no longer existed | Android | code, test | The former copy goes only when the recipe does not show it any more. Where 1.5.1 has left such a gap, the photo is shown as it was taken |
| 86 | What is said while a page closes, "Saved to your collection" for example, was gone after a moment | Android | test | It stays for four seconds, and a long message for ten |
| 87 | On a phone without any room a recipe that was finished in Recipe Rescue was called saved. After a restart it was gone, and so was the unfinished one it had been made from | iPhone | run | The unfinished one goes only when the recipe is stored. Until then the app says that it is not, and tries again by itself |
| 88 | An unfinished recipe that came back in a backup after it had become a recipe was saved over that one, whose heart and five stars were gone | both | run (iPhone), code, test (Android) | It is saved beside the finished one |
| 89 | On a phone without any room "Repair with Recipe Rescue" answered "This unfinished recipe is no longer here. It may have been saved or deleted." | Android | code | It says what is the matter: "Recipe Rescue can’t be opened right now. The phone may be full." |
| 90 | Bringing back the shopping list from a file deleted the pictures of the coupons that were there before the new ones were stored. On a phone without any room the barcodes were gone afterwards, and the app said "The quota has been exceeded." On Android the list had been replaced by then, while the app said that nothing had been changed, and a damaged file was answered with "No value for item" | both | run (iPhone), code, test (Android) | The new pictures come first. When they do not fit, nothing is changed, and the app says so in plain words. On Android the list and its coupons change together or not at all |

### Found by tapping at random

Two programs tap, type, scroll and go back at random, one on the iPhone's pages and one in the Android app. Now and then they close the app in the middle of it, and afterwards they compare everything it holds (`tools/random.cjs`, `RandomTapsTest`, `RandomGroceriesTest`). They led to the first three. The fourth was found by reading, while the Android one was prepared for a phone without any room.

| No. | In 1.5.1 | Where | How it is known | Now |
|---|---|---|---|---|
| 91 | A line in Recipe Rescue that had been corrected opened with its old words when it was tapped once more. What was written then was built on those, and the first correction was gone | iPhone | run | It opens with the words that stand there, also behind its menu (`tools/e2e-rescue-edit.cjs`) |
| 92 | When the phone closed the app in the middle of a line in Recipe Rescue, what had been typed there was gone | both | run (iPhone), code, test (Android) | It is stored as soon as the phone puts the app away. Whoever comes back finds the cursor where it was |
| 93 | The app's own browser and "Pick the words" did not tell a screen reader that another page had opened, as all other pages do | Android | test | Both say their names |
| 94 | On a phone without any room the app ended at the first tap that had to be stored: a heart, a planned meal, the next step in Cook Mode. Nothing caught it | Android | code, test | "That couldn’t be saved. The phone may be full.", and the app goes on. In Cook Mode it is said once. A memory, a family story, a note, a menu and edited lines stay in their sheet until they are stored, and a cookbook waits for room (`FullPhoneTest`) |

## Found in this branch's own work, and repaired

Kept here because each was a new fault that a test on the computer had not shown.

- Android's own backup gave back the recipes without pictures. Folders must be sent before their files. Found on a virtual phone.
- The clean-up after a start could delete the folder of a backup that was open at that moment.
- A timer that ended behind another app rang, but its notification was gone at once.
- A mirrored piece of the painting, with a second logo, stood behind the clock.
- A printed week left dishes off when a day was full.
- The first rule for step numbers in a column took the first word of the line above when the rows stood close together. 1.5.1 does not have this rule.
- On the iPhone the coupon barcode and the reminder time had caught styles of new pages.
- With a chapter's title in large letters above the recipe, the first version of the new guess took the title for the recipe's name.
- An empty line in the wrong place could have stopped the new reading of a text on Android. Found by comparing both apps on 29,832 pages; no build that was handed over had it.
- The note on the kitchen counter and the front card of the Rolodex were chosen before the meal plan had been read, and changed a moment later. Right after a backup the page could still say "1 recipe changed since your last backup". Both found in pictures of trials that had passed (lesson L-022).
- The better first guess had been measured only up to the colored page. Behind "Make my recipe" the old reading still dropped and glued lines. Found in the picture of a trial that had passed: the saved recipe had its servings, but not its times (lesson L-023). Rows 44 to 50 are the repair.
- A few of the new reading rules had no limit. A text that came as one endless line could have taken many seconds, and with the same word thousands of times over Android's reader ran out of room. Found with such texts on purpose; no build that was handed over had it. Both apps now read 12,000 signs of them in under a second (`ReadingTest`, `reading.test.mjs`).
- Two quick taps on "Delete everything" emptied this branch's iPhone app: the new sheet put its button exactly where the first tap had been. 1.5.1 asks in the middle of the page and has no such danger. Found by tapping each of 250 buttons on all pages twice. At 164 of them the second tap pressed something else, now at none (row 69, lesson L-024). No iPhone build with this fault was handed over.
- On a slow iPhone a deleted recipe that was brought back with two taps came back twice, and on Android a new cookbook could be begun twice. Found while looking for more of the same.
- The first version of the rule against second taps took a swipe for a tap. On the iPhone the tap that accepts a label was lost when it came right after a swipe on it, and on Android a new page would not have scrolled for the first moment. Found because one browser check failed only in some runs, and was not simply started again. A finger that slides is now heard at once (`aFingerThatSlidesIsNotTapping`, `tools/e2e-twice.cjs`, trial "Ticked and scrolled on in one go").
- On Android, as soon as a second timer was running, its row took a line or two from the step being cooked. On small phones one to three lines were left of it, and the letters became smaller to fit. The row now stands at the head of the lower half. Found because three tests failed after a change that had nothing to do with it.
- What is looked at closely on Android, an enlarged page or a family photo, had gray strips behind the clock and behind the navigation line, and the clock could not be read on them (K-051). Found in pictures of trials that had passed.
- The grocery page on Android came up without its tools and without the line for writing, which followed a moment later. Found in the picture of a trial that had passed.
- On the help page a question that was tapped slid away from under the finger in both apps, because the answer above it closed at the same time. Now a question opens and closes its own answer only.
- On Android, a recipe that is sure opens on its review page at once. On the way there its result, or the slip "Just brought in", could show for a moment. Found because a trial took that moment for the page it was waiting for.
- On the iPhone every pale painted button had a gray smudge at its right side, and beside long headings half a leaf or a dot of the golden line was left over. Both found by looking at every page at its full size; the line is now drawn whole or not at all.
- On Android, a change to a saved recipe that had been put aside in the editor was deleted when it was only looked at in Recipe Rescue. The rule behind it, that a mere look leaves nothing behind (row 75), asked whether the time of the last change had moved, and not whether the collection has every word. Found by reading; no build that was handed over had it (lesson L-027).
- On Android two messages of this branch took themselves back before they could be read, because what had called for them was over at once (lesson L-028).
- On the iPhone, whoever had changed only the groups of a recipe and went back was not asked, and the change was gone.
- On Android "Remove the stored copy" did nothing for a handwritten card that is kept only as a picture. On a full phone neither app could remove a stored copy, although that is how room is made. Found by looking at every place that deletes (lesson L-027). The preview of December 30 has both on Android.
- "Delete this copy" stands right below "Go back to this copy", and deleted the safety copy at once. Now both apps ask first. The preview of December 30 has this on Android.
- On an iPhone without any room the note "Your last change is not saved" stayed on the screen and lay on whatever is at the bottom of a page: on "Save Recipe", on the whole bar of the grocery list, on the Rolodex. It can be put aside now. A small tab at the edge stays until everything is stored, and then the app says so (lesson L-029). 1.5.1 says nothing at all when a change is not stored.
- On an iPhone that shows everything larger (320 points wide) the words "Details" and "Management" were torn apart in the middle, two times of a recipe ran into each other, and long names lost letters on the cards. Found in a picture that had been made for something else. On Android such words have been drawn smaller for a while; the recipe's own name and some headings had been forgotten, and a test now looks for torn words on every page.
- In the largest letters Android has, words were torn in the planner's settings and in the table of measures, a long grocery or recipe name could be torn in a narrow row, the browser's hint ended in dots, and "Pause" on a kitchen timer was so small in its narrow button that it could hardly be read. Found by drawing every page and every sheet once at that size and looking at each picture. They are drawn that way on every run now.
- On iPhones 375 points wide (the SE, the 12 and 13 mini) this branch tore the word "Pause" on a running kitchen timer, at the usual letter size. On a phone that shows everything larger, and in the largest letters, more words were torn: "Management" once more, "Remove for good", and long names on cards, in lists and at the head of a recipe. Found because the kitchen that the tool for looking brings along had a running timer for the first time. The iPhone app now has the rule that Android has (pattern P-014). The tool lists torn words on every page and every sheet, and the check in Apple's simulator asks for them too, also on an iPhone SE.
- Whoever discarded a recipe, began another one and then tapped "Undo" got the first one back. But on the iPhone the app also said that the phone may be full, which was not true, and on Android one of the two stood with the unfinished recipes as well. Neither lost a word of them. The reason: a page that is left wrote its words once more, although they were on the phone already. Found by a tool that taps, types and closes the app at random (`tools/random.cjs`), as soon as it also compared the words of an open editor.
- On the iPhone a name on a recipe card could be divided with a hyphen ("Risot-to") although it had room in the next line. Only Apple's own text engine does that. Found on the smallest iPhone in the simulator, by asking it about torn words on every page.
- Of two shopping lists that are brought back one after the other on a full iPhone, the first would have taken the barcodes of the second with it. Found by reading the repair of row 90 once more; no build that was handed over had it.
- On Android "Add a memory" at the foot of a recipe stored the memory but left its sheet open. Whoever tapped "Save" again had it twice. Found by reading, while the sheets learned to wait for a full phone. The preview of December 30 has it.
- On an empty phone both apps said to tap "Send everything" on the other phone. The version people have now calls that button "Back up everything", so both names are said.

## Changes made

@@STAT@@ The points up for a decision are A1 to I8 in DEC-029. By area:

- **Data (Android):** Room 3 → 4, which only adds columns and tables; `History.kt`, `SafeFiles.kt`, `Housekeeping.kt`, `SafetyCopies.kt`, `AutoBackup.kt`, `FamilyBackupAgent.kt`, `EditorStore.kt`, a rewritten `BackupManager.kt`.
- **Data (iPhone):** one safely written record for the library and its earlier versions, and a second copy as files (`www/js/data/{idb,repo,history,secondcopy,backup}.js`).
- **Pages:** `ui/art/{Paper,Pieces,Glyphs,ScrollPage}.kt` and all screens on Android; `www/js/ui` and `www/js/screens` on the iPhone.
- **New:** the family page, sending and receiving by file, cookbooks and printed pages (Android), moving in, the living kitchen.
- **Permissions:** added `ACCESS_NETWORK_STATE`, `SCHEDULE_EXACT_ALARM` (never asked for by itself) and `POST_PROMOTED_NOTIFICATIONS`. No other was added.
- **Backup format:** still version 1. Everything new is optional, so files go both ways between 1.5.1 and 1.6.0 and between Android and iPhone.

## Decisions and tradeoffs

- **Files, not a server, for the family.** There is no account and no cost, and also no library that keeps itself in step. The app never promises one.
- **Punctual timers without asking for a permission.** The alarm is asked for early and the last seconds are waited out awake. That costs a few seconds of battery for each timer.
- **More memory for the kitchen.** The painted room, the evening light and the living details stay ready.
- **Two apps, one set of examples.** Rules exist twice, in Kotlin and in JavaScript. Shared files in `tests/fixtures` hold them together.
- **A test build for ARM phones of both kinds.** It is @@BOTH@@ larger than for 64-bit phones alone and also runs on old family phones.
- **Not done on purpose:** switching off a website's check for robots, reading a page behind a login, a public release.

## Tests and evidence

@@TESTS@@

Not tried: a real phone or tablet, a real camera, real handwriting, a voice, a loudspeaker, a printer, Quick Share or AirDrop between two phones, TalkBack or VoiceOver in daily use.

## Owner punch list

Nothing has come back from the owner yet. Please add what you find with the family.

| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| | | | | | | |

## Problems and fixes

| Problem | Cause | What was done |
|---|---|---|
| The session that did most of this work could not be reached any more after its last push on 2026-12-31 (13:22 UTC) | Its unpushed files, mostly this report and the notes on the test build, were in a container that no longer exists | The pushed code was checked again from the start; the documents were written anew from the code, the logs and the commits. Lesson L-018 |
| Page tests stopped responding now and then | Compose runtime 1.8.2 loses changes that another thread reports just before a reset, which only the test library does. The old runtime lost 42,945 of 726,668 provoked changes, the newer one none | The tests use 1.9.5; `ChangesFromOtherThreadsTest` guards it |
| GitHub's virtual phones died in about half of the walks | A newer emulator, and its way of drawing | Twenty of them tried five ways of drawing (commit `fd481b3`; the workflow for it is gone again). The one with which all lived, and an emulator version that works, are set in `.github/workflows/device-walk.yml` |
| The most important iPhone test, a whole kitchen from Android and back, was skipped on GitHub's Mac | Python lacked the picture library Pillow there | It is installed before the tests now; no test is skipped there any more |
| Three of 29 trials on virtual phones failed on commit `01d6004`. All three faults were in the trials, not in the app | A test let go of its web page before the page had answered; one comparison of pages took longer than its limit at Android's largest text; one trial did not know the app's own browser as a way a recipe can arrive | Repaired in `cf29fb9` |
| Three Android tests failed on commit `1d940e2` ([53131702828](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53131702828)), while all trials on virtual phones passed | The tests now let a second pass before they pause a timer, and so for the first time there was another pot on the stove on a small phone. They were right: the step had too little room | The page was changed, not the limit in the test; the walk now measures the same |
| Nine trials stopped on commit `a44e812` ([53170384490](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53170384490)), all at the same step: "the timer of step 2 is not in sight" | The trial asked wrongly. What is said about a thing that holds other things stands on a child of it, and the trial read only the thing itself. In all nine pictures the timer was in its place | The trial reads what stands inside. A failed step now also writes down everything a screen reader is told at that moment. The tests on the computer check on every page of the tour that whatever can be pressed exists for a screen reader |
| Two trials stopped on commit `48b0881` ([53175095550](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53175095550)): picking words on a page, and bringing recipes in from websites | The website took longer than the trial waited, so the finger went over a page that was still blank. And the result of a recipe was seen in the moment before its review page opened | A finger now waits until the words are there. Both pictures also showed something to repair in the app: row 78, and the moment before the review page |
| One trial stopped on commit `f768264` ([53206900387](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53206900387)), and one Android test failed on `98a23e5` ([53208195357](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53208195357)), both in checks written just before | The trial looked for the Close button of the app's browser while Android's own notice "Viewing full screen" lay over it; what lies below another window Android does not report, and of 59 things in the list not one was from that part of the screen. The test did not expect the question "Leave without saving?", which the app rightly asks | Both explained before anything was changed. The trial looks once more when the notice is gone, and then the address and both buttons have to be seen and known to a screen reader. The test follows what really happens, and the change it was written for was taken back, because it mended something that cannot occur |
| The trial of the camera stopped on Android 9 ([53244757162](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53244757162)) | The camera of that virtual phone breaks off as soon as it takes a picture, also when nobody but its own camera app uses it | Tried on Android 11, 13 and 16 instead ([53272496498](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53272496498)) |
| 377 Android tests failed at once on commit `f9c76f8` ([53272495030](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53272495030)) | None of them had run. The copies of Android they run in could not be fetched: Maven Central turns away computers that ask too often, and GitHub's share their addresses with everybody. Every run had fetched the same 551 MB again | The copies are kept from run to run, compared with their checksums, and come from Google's mirror of Maven Central when they are not there |
| One of 33 trials stopped on commit `a9b7d82` ([53275106036](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53275106036)): the file it wanted to pick never showed up | Android's own picker sometimes takes half a minute to list a folder on a virtual phone. The trial chose the folder again every few seconds, and each time the picker began from the start. Shown with a pretend phone: the old script gives up after 47 seconds as soon as listing takes five | It waits before it chooses again |
| One of 797 Android tests failed on the same commit ([53275104401](https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/53275104401)): "Settings: Name tags on e\|verything" | The test was new and right: at Android's largest text a word in Settings was broken in the middle | Repaired, and all page tours now run at that text size as well |
| The longest trial used 1,181 of its 1,200 seconds | Too many steps for one slow virtual phone | It and the trial on the tablet are two trials each, and the limit is 1,500 seconds |
| Amounts were right in every test and wrong on phones | Android reads `\G` in text patterns differently | `matchAt` everywhere, a test that forbids the old way, and engine tests on phones |
| Near the end one browser check failed, once: a sideways swipe over the words of a website was said to have moved the page | The check itself. It flicked the page just before, and on a busy computer the flick was still rolling | It waits now until the page rests. In a copy that waited less, the old check failed every time and the new one passed |

## Knowledge updates

- Known issues: K-001, K-012, K-021 and K-041 updated; K-034 to K-052 were added or closed during this pass.
- Patterns P-008 to P-014, and P-004 brought up to date. Lessons L-009 to L-033. A row in the testing history.
- `ANDROID_TEST_BUILD.md` is new. `PREMIUM_POLISH.md`, `DECISIONS.md` (DEC-029), `ARCHITECTURE.md`, `BACKUP_FORMAT.md`, `TESTING.md`, `IOS.md`, `ART_WIRING.md`, `BRANCH_STATUS.md` and `NEXT_UPDATE_TODO.md` are up to date.

## Outstanding work and approvals

- **Merge/release authorized: No.** The branch waits for the owner's family test and for a yes or no to the points of DEC-029.
- I1 needs an explicit yes before a store release: Google names no official switch for the usage figures that are taken out.
- Every computer signs a test build with its own throw-away key. An update over an earlier test app is therefore refused, and it has to be removed first. A fixed key for test builds would end that; whether to have one, and where to keep it, is the owner's decision.
- What is still open before a store release is listed in [Premium polish](../../PREMIUM_POLISH.md#before-a-store-release).
