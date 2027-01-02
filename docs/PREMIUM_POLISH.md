# Touch Recipe 1.6.0: the polish pass

Branch `claude-premium-polish`, started from `main` at `d0f9d5a` (1.5.1). `main` is untouched, and nothing has been merged, published or sent to a store. Every step is a commit of its own with its reasons.

The painted kitchen is what makes this app unlike the others, and the recipes in it are what a family cannot replace. So the kitchen now belongs to the family that uses it, and what they put into it is kept safe.

Everything new that you may want to accept or turn down is listed point by point, with numbers, in [DEC-029](DECISIONS.md). How to install the test app is in [Android test build](ANDROID_TEST_BUILD.md).

## See it in ten minutes

1. Open the app. Tap **Let’s cook** to start fresh, or **Bring my recipes from another phone** if you made a backup in the app you use now.
2. Copy the web address of any recipe in your browser and come back. A slip on the counter says "You copied a web address. Bring in its recipe?" One tap, look it over, save.
3. In the recipe's menu (•••) tap **Add the family story**: from whom, since when, the story, an old photo. Then look at the recipe again, and at the fridge in the kitchen.
4. On the refrigerator's recipe card choose **Scan a Recipe** and photograph a handwritten card. The card stays with the recipe.
5. Change the servings from 6 to 8 and read the amounts. Then tap **Cook Mode**, start a timer, switch the screen off and wait for the bell. Tap the lock to guard the page against splashes.
6. Plan three dinners on the calendar and tap **Add to Grocery List**.
7. In the drawer, under Print & Share, tap **Make a cookbook** and look at its pages.
8. Delete a recipe on purpose. It waits under **Recently deleted**, at the end of the recipe list and on the Backup page.
9. In the drawer, under Themes, choose the dark look and go back to the kitchen.

## What was wrong in 1.5.1

Found by reading the code, by running the untouched 1.5.1 next to this version, and by tests that fail on it. This is a selection. All 94 points, each with how it is known, are in the [work report](knowledge/reports/2026-12-31-premium-polish.md#what-was-wrong-in-151).

**What could have cost a family its recipes**

| In 1.5.1 | Now |
|---|---|
| Android: "Replace" on the backup page emptied the library and then wrote the backup into it bit by bit. If the phone stopped in between, the rest was missing | Everything changes in one step or not at all. A safety copy is kept, and the app says first what is new, the same or different |
| "Merge" with an older backup put today's notes, planned meals and saved menus back to what they were then. A recipe that was newer in the file replaced yours without a trace | Only what is missing is added, and your version stays under Earlier versions |
| On Android 8.0, 8.1 and 9 every backup and every restore failed | They work; tried on an Android 9 virtual phone, and the data tests run on simulated 8.0 and 9 |
| Backups left out photographed cards, scans and unfinished recipes | Backups hold everything and are read back once before the app says they are done |
| Deleting was final once the Undo message had gone | Recently deleted, up to 30 earlier versions of every recipe, and safety copies the app makes by itself |
| Android's own backup, which fills a new phone, left out the newest changes and all originals, and makes no copy at all above 25 MB | Prepared for it, and tried: app removed, installed again, everything back with its pictures |
| A recipe being written, and an import nobody had looked over yet, lived only in memory | Saved while you type; they wait under Unfinished recipes |
| Android: an edit of the ingredients on the recipe page could be written over by the old list a moment later | Fixed |
| iPhone: at every start the app deleted each picture that was not a saved recipe's cover, such as the photo already chosen for an unfinished recipe | Fixed |
| iPhone: words typed in Recipe Rescue while the draft was just being stored were missing from it afterwards, although the page still showed them | Kept |
| iPhone: a line in Recipe Rescue that had been corrected opened with its old words when it was tapped once more, and the first correction was gone | It opens with the words that stand there |
| Android: shared from another app while the words of the recipe before it were still being picked, a new recipe and the earlier one got into each other's way, and one of the two was lost | The newest opens, and the other one waits under Unfinished recipes |
| Android: phones short of memory close the app while its camera is open. Then the photo was lost, and the pages taken before it | They are still there |
| iPhone: "saved" was said before it was true, and a dropped connection to the database was not opened again. On a phone without any room, a recipe finished in Recipe Rescue was gone after a restart, and the unfinished one with it | Counts as saved once it is written. Until then the app says so, and nothing is let go |
| iPhone: everything lived only in the web view's storage, which [WebKit may clear](https://webkit.org/?p=14403) when space runs short | A second copy as ordinary files brings everything back by itself |

**What went wrong while cooking and shopping**

| In 1.5.1 | Now |
|---|---|
| On Android phones only the first number of an amount changed with the servings. From 6 to 8 people "1 1/2 cups flour" became "1 1/3 1/2 cups flour" | Right on every phone. 213 engine tests now run on the phones themselves, because the computer never showed this |
| Timers on Android were left to an inexact alarm, which [may ring late](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android14-release/apex/jobscheduler/service/java/com/android/server/alarm/AlarmManagerService.java) by up to three quarters of the time that was left, an hour at most. After a restart of the phone they stayed silent. With Cook Mode open the phone only buzzed | Within a tenth of a second on virtual phones with Android 13 and 16, in deep sleep and behind other apps. They survive a restart and have a kitchen bell |
| On an iPhone set to dark, the name of a recipe and the step being cooked stood in dark brown on dark green, which nobody can read | Light letters on dark paper |
@@LARGE@@| The servings chosen for cooking were forgotten on the way back | Kept |
| Android: on a phone without any room the next step in Cook Mode, a heart or a planned meal ended the app | It says that this could not be saved, and the cooking goes on |
| "5 1/3 cloves garlic" for 8 instead of 6 people | "5 cloves garlic" |
| Many people tap everything twice. Then a timer stood still, a grocery was ticked and unticked again, and on the iPhone a recipe that was opened that way could get five stars | A quick second tap takes nothing back, and presses nothing that has only just come up |
| 156 of 473 example groceries stood in the wrong aisle | None |

**What had to be put right by hand after bringing a recipe in**

| In 1.5.1 | Now |
|---|---|
| On "Pick the words" the first sorting had 12 of 100 lines in the wrong place, and 30 of 100 when the text had no headings | None in the 24 test recipes |
| Of 904 real recipes, which a script laid out as pages, 71 of 100 needed no correction when they were pasted, and only 1 to 17 of 100 the way a picture shows them | 99 of 100, and 88 to 96 of 100 |
| With an author and an introduction above the ingredients, the whole name of the recipe was found on 4 to 12 of 100 pages | On 98 to nearly 100 of 100 |
| On a book's page the title of the chapter, a page number or the recipe next to it was taken for the name or mixed in. The name was right on 8 to 45 of 100 such pages | On 78 to 99 of 100 |
| Words got lost on the way into the recipe: "Cooking spray" and "Cook on low for 8 hours" were taken for times, lines were cut or glued together. Of 900 real recipes that were pasted and taken as they came, 5 of 100 arrived whole | 95 of 100. Only 3 of the 900 have lost more than one word, where it was 719 |
| "1 1/2 hours" became 2 hours and "3/4 hour" 4 hours, and a step that says "1-1/2 hours" got a timer of one hour | Right in all 60 ways of writing a time that were tried |
| Of a whole web page, copied with its menu and its comments, 12 of 100 words of the directions arrived. The name was right on 8 of 100 pages | 97 of 100 words, and the name on 76 of 100. Some pages still color more than the recipe; that can be wiped away before saving |
| With two recipes on a page it colored the first, and on Android it did not say so. What the iPhone app advised for getting the other one did not work | It names the recipe it colored, and "Use the other one" is one tap |
| A 1 that was read as the letter l joined two ingredients: "2 cups flour l cup butter" | "1 cup butter", in a line of its own |
| When a coarse scan was read, "1/2 teaspoon salt" could become "12 teaspoon salt", and nothing said so | The app points it out before you save: "may mean ½ teaspoon". It changes nothing by itself |
| A long pasted line lost words: "softened at room temperature for at least one hour before you start" became "softened at room start" | A line stays one line at every text size |
| A page or PDF with the step numbers in a column of their own never came out right | Right on all 360 test pages of that kind |
| iPhone: the words of a PDF were taken from the wrong places, so 1 to 3 of 9 lines were right | 9 of 9 in all four test files, read on a Mac |
| Android phones: a photographed card could hardly be straightened by hand. Next to nothing was left of the button "Use this" at the edge of the screen | Every button has its room, also on narrow phones and in large letters |
| Android phones: until a website's first picture was there, the app's browser was a blank white page, without an address, a Close button or a sign that it was loading | All three can be seen from the start |
| Small iPhones with an enlarged display: in the planner no dish could be picked, because the list of recipes had no room at all. With extra large letters a narrow strip was left | The whole sheet can be scrolled |
| iPhones: when a photo was cut out of a page, the lower corners could lie below the edge of the screen | The picture always fits, and every corner can be taken |

**What looked unfinished**

| In 1.5.1 | Now |
|---|---|
| Android: the recipe and review pages carried strips that said "artwork: recipe_detail_top" and "artwork: import_review_top" | Finished pages on the paper of the kitchen |
| Recipes without a photo were a letter on green | A still life from your own paintings, chosen by the recipe's words |
| The dark theme left the kitchen and the recipe cards as bright as before | It is evening in the kitchen, by lamp light, and every page follows |
| On tablets a recipe was one narrow column with its name over the photo | On wide Android tablets it lies open like a cookbook |
| Printing on Android meant plain text | Set pages with photos, on Letter, A4 or a recipe card |

## What changed

**The kitchen.** The calendar on the wall shows this month and the days you have planned. The Rolodex shows one of your own dishes. The bag says what is still to buy. A family photo hangs on the fridge. The pot steams while something is on the stove. A slip on the counter says the one thing worth saying right now.

**Bringing recipes in.** The web address comes first, as you asked, and all the other ways are still there at their old size. A site that turns the app away opens in the app's own browser, where one tap brings the recipe in. A wrong address gets a plain sentence instead of "HTTP 404". On cards and long pages you can still pick the words yourself, and the app’s first guess is right far more often. What is colored arrives in the recipe. When a page holds two recipes, it says which one it took and offers the other.

**The family.** Every recipe has a page for where it comes from; a plain recipe shows nothing of it. Sending a recipe sends its story, its photos and the picture of the card too. Receiving never overwrites.

**Cooking.** The step stands in large letters, with exactly the amounts it needs. Several timers at once, a lock against splashes, steps by voice or with the volume buttons. After an interruption you are back at your step. The two fixed halves are as you decided on December 2.

**Planning and shopping.** The planner lies on paper, a week or a month. The grocery list follows your own painted aisle cards and adds up what several recipes need.

**On paper.** Recipes, weeks, grocery lists, and a family cookbook with chapters, cover and dedication.

**On the iPhone.** The same kitchen, the same family pages, the same rules for keeping things safe. What is still different is listed under Known limits.

## My own ideas

You asked to be surprised. None of these is in the assignment:

1. **The living kitchen**, with the family's own month, dish, photo and shopping inside your painting.
2. **The slip on the counter.** "Tonight: Sunday Pot Roast, takes 3 hr 40 min." "3 years ago today", with the sentence somebody wrote that day. "Hanukkah is in 3 days", with the recipe the family makes. "8 recipes are not in a backup."
3. **Evening in the dark theme**, with lamp light instead of a dimmed picture.
4. **Dated memories.** After cooking, the app asks for one sentence about the day and never insists.
5. **A bell that is on time without asking for a permission.** The app asks Android early and waits the last seconds awake.
6. **A recipe that lies open like a cookbook** on wide tablets.
7. **Still lifes for recipes without a photo**, cut from your paintings.
8. **Moving in.** An empty phone offers one card, "Bring your recipes in", and one file holds everything.
9. **A damaged backup is read piece by piece**, and the app says what could not be read.
10. **A family cookbook that fills itself.** It proposes chapters from the recipes you have, and you move things around.
11. **One set of examples for both apps.** 473 groceries, 336 holiday dates, 24 recipes in many styles of writing and the amounts are tested against the same files, so Android and iPhone cannot drift apart unnoticed.
12. **Virtual phones that use the app.** A script taps through it on Android 9, 11, 13 and 16, on phones and tablets, and photographs what it sees. It can be started again for every later version.

## Before and after

The same recipes in both versions, photographed on the same virtual phone (Android 16). All recipes and names are invented.

*(follows with the last test run: pictures)*

## Measured

Both versions built as for the store, on the same virtual phone with Android 16 at one of GitHub's computers. The figures compare the two versions; they do not predict a real phone.

*(follows with the last test run: measured)*

The kitchen needs more memory because the painted room, the evening light and the living details stay ready. Phones with 3 GB and more have no trouble with that. On an older one Android may close the app sooner in the background, and nothing is lost then, because what is being written is saved.

Smoothness of scrolling, heat and battery were not measured. What can cost battery is limited by design: the screen stays on for an hour at most after the last touch, the steam is drawn on a layer of its own, and nothing runs in the background except the alarms you set and one daily backup if you choose a folder for it.

## Tested

*(follows with the last test run: tested)*

What the virtual phones did, step by step, is in [Android test build](ANDROID_TEST_BUILD.md).

## Family recipes: what was tried with the data

| What | How | Result |
|---|---|---|
| Update from 1.5.1 on Android | 1.5.1 was filled with its own code: 41 recipes, 36 pictures and scanned pages, a plan, a note, a menu, categories, 10 groceries, a pot on the stove, timers, settings. Then the new version was installed over it and compared field by field, pictures by checksum | *(follows with the last test run: upgrade)* |
| Update from 1.5.1 on the iPhone | 1.5.1's own pages were filled with their own code: 22 recipes, 9 pictures, 6 scanned pages, 3 unfinished or kept cards, 8 meals, a note, a menu, 9 groceries, a price, a receipt, a coupon, a pot on the stove, settings. Then this version opened the same store, in a browser and in Apple's simulator | nothing missing, nothing changed, also after the app has tidied up twice |
| Interrupted restore | Broken off on purpose, for adding and for replacing: on Android in the middle of the last step and on a phone without space, on the iPhone's storage at 14 different points | the old library is still there, to the last word and file, and the same backup works afterwards |
| Damaged and foreign files | Truncated, wrong kinds of values, a newer version's file, somebody else's zip | read piece by piece or refused in plain words, never a crash, nothing lost |
| Moving from 1.5.1 | The untouched 1.5.1 saved its own backup on a virtual phone, this version beside it brought it in, and both files were compared: 18 recipes with 159 lines, 6 pictures, 5 meals, a note, a category, 36 groceries | nothing missing, nothing changed |
| Backup from Android to iPhone and back | The same files read by both apps, also files that 1.5.1 wrote on either phone | nothing missing |
| Android's own backup | App removed and installed again on Android 16 | recipes, pictures and settings are back |
| Writing interrupted | The app was killed while a recipe was being typed | the words are there |
| Sending and receiving | New, same, changed and similar recipes; the same file twice | nothing overwritten, nothing doubled; Undo works |
| Large library | 2,500 recipes backed up and brought into an empty app; a photographed page of 90 MB kept with its recipe | nothing missing |

## Family sharing: what works and what does not exist

**It works by file.** One recipe, several, a whole cookbook or the whole kitchen goes out through the phone's own share sheet: Quick Share, AirDrop, a message, e-mail. It opens in the app on Android and iPhone. The receiver sees what is new, the same or different, and decides. No account, no server, no monthly cost. Everything stays private between the people who send and receive.

**There is no library that keeps itself in step between several phones.** I did not build one, and nothing in the app says so. Touch Share is a separate app for sending files between two phones, and its relay passes small messages between two players. Neither can hold a family's recipes and photos while some phones are switched off.

What it would take, if you want it later: a place every phone can reach (a shared folder in the family's own cloud costs you nothing), a list of changes per phone, and rules for two people changing the same recipe. The hardest part exists since this version: every recipe knows its earlier versions, changes can be told apart as same, changed or alike, and nothing is overwritten without a copy. My estimate is a version of its own with a month of family testing. I would not hold the release for it, but it is the one thing larger competitors have that this app does not. [Paprika](https://apps.apple.com/us/app/-/id1303222868), for example, keeps all devices in step by itself.

## Ready for the printed cookbook

Nothing is ordered or uploaded anywhere. What exists: a cookbook with title, subtitle, cover, dedication and chapters with introductions; recipes with stories, several photos and captions; page setting for 8 by 10 inches with 1/8 inch bleed, single pages and embedded typefaces. That much is what [Lulu's help pages](https://help.lulu.com/en/support/solutions/articles/64000255584) ask for; the resolution they want for photos has to be looked up before an order. The format is built but not offered yet.

Still to do before Mother's Day 2027: a cover sheet with a spine as wide as the pages need, flattened transparency, a warning for photos too small to print well, a real proof copy on paper, prices, and the question whether recipes that came from websites may go into a book that is sold.

## Not verified

- **No physical phone or tablet.** Not the S26 Ultra, not an iPhone. How fast it feels, heat, battery and the look on its screen have to be judged there.
- **A real camera and real handwriting.** The way to the camera app and back was tried on virtual phones, where the camera shows a test picture. Text recognition was tried with typed cards, scanned pages and a drawn handwriting typeface, which it read with mistakes ("7 cup sugar"). Expect to correct handwritten cards.
- **Sound.** The bell was timed, never heard. On an iPhone the silent switch and music playing at the same time are untested.
- **Voice.** Commands were tested as words, not with a voice in a noisy kitchen.
- **Paper.** Printed pages were checked as PDF files, not on a printer.
- **Sending between two real phones** by Quick Share or AirDrop. The files themselves were opened from other apps on virtual phones.
- **TalkBack and VoiceOver** with somebody who uses them every day.
- **The iPhone app on a device.** It was built and walked through in Apple's simulator only.
- **Websites from a home connection.** Eight well-known recipe sites were tried by pasting their address. Five came in complete in every test run, and a sixth in some of them. The others first asked GitHub's computer to prove that a person is reading; the app says so and waits. A phone at home may never see that question.

## Known limits

- iPhone: in Cook Mode one timer at a time (under Timer & Tools several run side by side), no lock against splashes and no steps by volume button; a recipe prints as plain text, without photos or typesetting; cookbooks that arrive are kept but not made there; no grams-or-cups view; no daily backup into a folder. Recipe Rescue, the planner and the grocery pages keep their earlier layout in the new colors.
- iPhone: what was scanned or pasted is kept once "Make my recipe" was tapped. If iOS closes the app before that, it has to be scanned again. Android keeps it from the first moment.
- iPhone: once 1.6.0 has opened the library, an older build cannot open it until it is updated again. Nothing is lost by that.
- The paintings are 841 dots wide. On large tablets they look a little soft.
- The recipe and Cook Mode can show a picture with a step, but nothing adds one yet: no import brings it and there is no button.
- English only.

The full register is in [Known issues](knowledge/KNOWN_ISSUES.md).

## Is it ready to be sold?

**For your family test: yes.** For a public release: close, with the points below settled first.

*What speaks for it.* It looks like nothing else in the store, and the look has a purpose. It treats recipes as something that can be lost, which matters here: people do report [losing years of recipes](https://www.complaintsboard.com/paprika-recipe-manager-3-b149019/contacts) in established apps, or [453 of them after a system update](https://discussions.apple.com/thread/252840008?page=1). It needs no account and works without a network. The family pages give a reason to stay that a plain recipe list does not have.

*What a professional reviewer would criticize.* No automatic sync within a family. An iPhone app that is a step behind the Android app, and no iPad version. English only. No nutrition figures. A painted menu takes a newcomer a moment longer than a list, which the name tags on the first visits are meant to shorten.

*What could bring a bad review.* A handwritten card that is read wrongly. A website that cannot be read. Somebody who expects the other phone to know about a new recipe by itself. For the first two the app says openly what it is unsure about. For the third the store text must not promise more than there is, and it does not.

*My advice.* Give it to the family for two weeks, with at least one iPhone and one older Android phone among them. Release when nobody has lost anything and everybody has cooked from it at least twice.

## Before a store release

1. Try the list under "Not verified" on real phones, the camera and the bell first.
2. Go through [DEC-029](DECISIONS.md) and say which points you do not want. One needs your explicit yes: I1, switching off the usage figures of Google's text recognition, for which Google names no official switch.
3. Decide how the app earns money (Q-006). Nothing about it was built or changed.
4. Put the [privacy policy](store/privacy-policy.html) on a web address and name it in both stores. Google requires a link in the Play Console [and in the app](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en-GB).
5. Sign with the studio's own key. None is in this repository.
6. Check whether your Play account needs the [closed test](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) with 12 testers for 14 days. It applies to personal accounts opened after November 13, 2023.
7. New store pictures. The texts in [docs/store](store/) are up to date, the pictures are not.
8. For the iPhone: run the TestFlight workflow after merging, with version 1.6.0.

Already met: Android target 36, which [Google requires](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en) for updates since August 31, 2026, and [16 KB memory pages](https://developer.android.com/guide/practices/page-sizes).

## After the release

In this order, by what I believe a family would thank you for:

1. **The printed cookbook**, in time for Mother's Day.
2. **The iPhone on a level with Android**: several timers in Cook Mode, typeset pages for the printer, making cookbooks, then an iPad layout.
3. **A family library that keeps itself in step** through the family's own cloud folder.
4. **Recording a voice.** Grandma telling how she does it belongs on the family page.
5. **"Import to Touch Recipe" in the iPhone's share sheet.**
6. **Spanish**, then other languages. The texts are ready to be gathered in one place, which is not done yet.
