# The Android test build

**Recipe Preview** is the polished Touch Recipe 1.6.0 for you and the family to try. It is an app of its own and stands beside the Touch Recipe you use now. It cannot change or delete anything there.

| | |
|---|---|
| File | `Touch-Recipe-Premium-Preview-1.6.0-build160.apk` |
| Name on the phone | Recipe Preview |
| Version | 1.6.0 (160), shown in the drawer under Settings, About |
| Runs on | Android 8.0 and later. Phones and tablets with ARM processors, 64-bit and 32-bit, which is practically every one |
| Size | @@SIZE@@ |
| Built from | branch `claude-premium-polish`, commit @@COMMIT@@ |
| Checksum (SHA-256) | @@SHA@@ |
| Signed with | a throw-away key made for this one file. It is not a store build |

## Putting it on a phone

1. Get the file onto the phone, from the chat, by Quick Share or by cable, and tap it. Until January 9 it also lies on GitHub, at the bottom of [this page](@@WALKURL@@), for whoever is signed in there. It comes as a ZIP file, which has to be opened first.
2. Android asks whether this source may install apps. Allow it for the app you opened the file with.
3. Android may add that it does not know this app. That is normal for a file that does not come from the Play Store.
4. The new icon says **Recipe Preview**.

### If the preview of December 30 is still on the phone

Android will refuse the new file, because every test build so far has its own key. You can tell the old one by its version, 1.5.1 (120).

1. If you have put recipes into the old preview, open it, then the kitchen drawer, **Backup & Export**, **Back up everything now**, and save the file.
2. Uninstall the old Recipe Preview. The regular Touch Recipe is not touched by this.
3. Install the new file and bring the backup in as described below.

## Bringing your own recipes along

The regular app stays as it is. You are only making a copy.

1. In the **Touch Recipe you use now**: kitchen drawer, **Backup & Export**, **Back up everything**. Save the file, for example in Downloads. It is called `touch-recipe-backup-` and the date.
2. In **Recipe Preview**: tap **Bring my recipes from another phone** on the first page, then **Choose the file**, and pick that file.
3. Look at **What’s in this backup**. If the number of recipes is right, tap **Bring it all back**.
4. It ends with "Done", and the number of recipes.

If you have already tapped "Let’s cook", you find the same thing in the kitchen drawer under Backup & Export.

Three things to know:

- **The two apps do not know of each other.** A recipe you change in one does not change in the other. Write down in one place only while you are testing, or accept that the test copy goes away later.
- **On Android 8.0, 8.1 and 9 "Back up everything" of the old app fails.** That is a fault of 1.5.1 which 1.6.0 repairs. "Export recipes as JSON" on the same page should work there and brings the recipes without photos. This is read from the code and was not tried on such a phone.
- **A recipe file that somebody sends you** can be opened by both apps, so Android asks which one.

## What to try

The ten-minute tour is in [Premium polish](PREMIUM_POLISH.md#see-it-in-ten-minutes). What virtual phones cannot tell, and you can:

- photograph a real card in somebody's handwriting;
- let a timer ring in the kitchen with the screen off, and hear whether it is loud enough;
- cook one whole recipe with the phone on the counter;
- send a recipe from one phone to another, also to an iPhone;
- print a recipe;
- look at the text at the size your parents use.

## When something is wrong

Write down these four things, or send a screenshot: what you did, what you expected, what happened, and which phone it was. The version is in Settings, About. The table "Owner punch list" in the [work report](knowledge/reports/2026-12-31-premium-polish.md) is made for this.

## Taking it off again

Uninstalling Recipe Preview deletes the recipes inside **it** and nothing else. If you put something new into it that you want to keep, make a backup there first (**Backup & Export**, **Back up everything now**). The regular app can read that file with "Restore from a backup" and **Merge**. It does not know family stories, cookbooks and photographed cards, so these stay in the file until the regular app is 1.6.0 too.

## What the virtual phones did with this version

A script used the app the way a person does: it looked at the screen, tapped, typed and took pictures. The recipes in it are invented. @@RUN@@

| Area | What was done |
|---|---|
| Moving in | The welcome on a new phone; a file from the old phone brings 18 recipes, photos, plans and groceries |
| Collection | Searching "rose" finds the recipes that came from Grandma Rose; flipping through the cards |
| Recipe | Servings from 6 to 8, with the amounts read; the heart; the family story and a new memory; the handwritten card behind a recipe; the same card straightened in Recipe Rescue; deleting a recipe and bringing it back |
| Cooking | Step by step with a timer; leaving the app, having it closed by Android and coming back to the same step; the next steps while that timer goes on, each with as much room on the page as before; finishing |
| Planning and groceries | The week's dinners, a dessert for another day, shopping for the week; every amount on the list compared with the recipes; ticking off and undo |
| Bringing in | A recipe shared from another app; one by its web address; words picked from a page in the app's browser; one typed by hand and interrupted. A second recipe shared while the words of the first were still being picked, and both were there afterwards. The app closed by Android over pasted words and over lines being edited, and all of it was still there |
| Camera | A card and its back photographed with the phone's own camera app, which shows a test picture there. Android closed the app while the camera was open, and the photo arrived all the same. Both sides were kept with the recipe, and were gone when they were taken away |
| Scanning | A photographed typed card read and saved; a PDF with two columns; a PDF that is only a picture of a page; of each five lines and the name compared word for word, with the PDFs the times and the servings too; a text with two recipes, of which the second is taken with one tap |
| Websites | Eight well-known recipe sites by their address |
| Keeping safe | A backup through Android's own file picker; a folder for the daily backup |
| Sharing | Sending through Android's share sheet; receiving a file with a new and a changed recipe; opening a file from the Files app |
| Printing | The pages of a recipe, Android's print dialog, the family cookbook |
| Drawer | Every page opens; the dark theme |
| Tapping twice | A recipe, its menu, Settings, the planner and "Delete everything", each opened with two quick taps: the same page as with one, and nothing on it touched. A tick and a kitchen timer stay as the first tap left them. Scrolling right after a tap is not held up |
| Bell | A timer with the app closed, with the phone in deep sleep, and behind another app; a timer that lives through a restart of the phone |
| New phone | Android's own backup, then the app removed and installed again: recipes, pictures and settings are back |
| Moving from 1.5.1 | The untouched 1.5.1 saves its backup, this version beside it brings it in, and both are compared line by line |
| Updating 1.5.1 | The new version installed over a filled 1.5.1, then compared field by field |
| Engines | 213 tests of reading, scaling and planning on the phones themselves |

These areas ran on Android 16, and many of them also on Android 9, 11 and 13, with dark theme, large text, on a tablet upright and lying down. The file you get holds the app twice, for 64-bit and for 32-bit ARM processors, and both were tried from this very file, on Android 16 and 11. Only the reading of pictures with 32 bits had to be tried with a twin of the app for Intel processors, because the virtual phone cannot translate that part ([K-048](knowledge/KNOWN_ISSUES.md)). How to start all this again is in [Testing](TESTING.md).
