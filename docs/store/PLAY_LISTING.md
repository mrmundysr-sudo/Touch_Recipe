# Google Play listing (draft for owner review)

Nothing here has been published. **App name:** Touch Recipe. **Package:** `com.mundymorning.touchrecipe`. **Version:** 1.6.0 (`versionCode` = `TR_VERSION_CODE`, or 1).
**Category:** Food & Drink. **Content rating:** Everyone. **Ads:** none. **In-app purchases:** none. **Target audience:** 18 and over is the simplest honest answer; the app is not made for children, although nothing in it is unsuitable.

**Pictures:** `docs/store/play_icon_512.png` is ready. The feature graphic (1024 × 500) and the phone screenshots are still to be chosen; the pictures of the walk on the virtual phones (384 × 832 dp, the owner's S26 Ultra size) are made from an invented kitchen and can be used.

## Short description (80 of 80 characters)
Your family’s recipes, with their stories. Import, cook, plan, shop. No account.

## Full description (1867 of 4,000 characters)
```
Touch Recipe is a warm, illustrated kitchen for the recipes that make a family.

BRING RECIPES IN, HOWEVER THEY COME
• Found one online? Paste its web address. Ingredients, steps and photo come along.
• Photograph an old recipe card, a cookbook page or a clipping. The words are read on your phone, and the picture of the card stays with the recipe.
• Open a PDF, paste text, or start with a blank card and write.
• You always look a recipe over before it is saved.

KEEP WHERE THEY COME FROM
• Who gave it to you, since when, and the story behind it.
• Old photos, and dated memories of the days you cooked it.
• Your own version beside Grandma’s original.

COOK WITHOUT LOSING YOUR PLACE
• The step you are on in large letters, with the amounts it needs right beside it.
• A timer for every step. They keep running when you leave the app, and they ring on time.
• Turn the steps by voice, with the volume buttons or with one large button. A lock keeps splashes from turning pages.
• Change the servings and every amount follows, in fractions a kitchen can measure.

PLAN AND SHOP
• A week or a month at a glance, with as many dishes a day as you like.
• One grocery list from all your recipes, sorted by aisle, with the amounts added up.

SHARE WITH THE FAMILY
• Send recipes with their photos and stories to anyone who has Touch Recipe on an Android phone or an iPhone. Nothing they have is overwritten.
• Put together a family cookbook with chapters, a cover and a dedication. Print it, or save it as a PDF.

NOTHING GETS LOST
• Deleted recipes wait until you let them go for good. Every recipe keeps its earlier versions.
• Save everything in one file, or let the app do it every day in a folder you choose.

YOURS ALONE
• No account, no ads, no tracking. Your recipes stay on your phone, and apart from fetching a web page everything works without the internet.
```

## Data safety answers (as built in 1.6.0)
| Question | Answer | Why |
|---|---|---|
| Does the app collect or share user data? | **No** | There is no server, no account, no analytics, no ads and no crash reporting. The part of Google's ML Kit that reports how it is used is taken out of the manifest (`PromisesTest` fails if it comes back). |
| Is data encrypted in transit? | Yes | Only `https`; clear-text traffic is refused. |
| Can users ask for deletion? | Not applicable, nothing is collected | In the app: Settings, "Delete everything". |
| Voice control | The phone's own speech service is used, on the phone where it can do that | Say so in the review notes if asked about `RECORD_AUDIO`. |

**This is the owner's decision to confirm:** Google documents that ML Kit [collects device information and usage figures](https://developers.google.com/ml-kit/android-data-disclosure) and names no switch for it. Leaving the sending part out keeps the promise "nobody counts what you do" (DEC-014), and reading pictures works the same on Android 9 and 16. The alternative is to leave it in and declare it here and in the privacy policy.

## Permissions
| Permission | When it is asked for | Reason |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | never asked | fetching a recipe page; telling "you are offline" from "there is no such website" |
| `CAMERA` | at the first photo, barcode, receipt or coupon | recipe photos are taken by the phone's own camera app, but Android wants the permission for that too once an app declares it |
| `POST_NOTIFICATIONS` | at the first timer or meal reminder, after an explanation | timers and reminders |
| `RECORD_AUDIO` | when voice control or speaking to the shopping list is turned on, after an explanation | |
| `SCHEDULE_EXACT_ALARM` | only offered in Settings | timers ring on time without it (measured on virtual phones, see `docs/PREMIUM_POLISH.md`) |
| `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `POST_PROMOTED_NOTIFICATIONS` | never asked | timers survive a restart, buzz, and show as a live chip on Android 16 |

## Privacy policy
The text is part of both apps (Settings, "Privacy policy") and stands ready as a page in `docs/store/privacy-policy.html`. Both stores want it in two places, [inside the app and at a web address](https://support.google.com/googleplay/android-developer/answer/10144311). **Owner action:** read it, put the page on a website, enter the address in the Play Console, and give the store page a contact e-mail address, because the policy points there. After a change to `app/src/main/assets/privacy.json` run `python3 tools/build_privacy.py`.

## Before the first upload (owner)
- **Signing.** The release build is unsigned unless Gradle finds `TR_KEYSTORE`, `TR_KEYSTORE_PASSWORD`, `TR_KEY_ALIAS` and `TR_KEY_PASSWORD`. No signing material is in the repository. Play wants an app bundle: `./gradlew :app:bundleRelease`.
- **Version.** Every upload needs a higher `TR_VERSION_CODE`.
- **Android 16.** The app targets API 36, which Play has [required since August 31, 2026](https://support.google.com/googleplay/android-developer/answer/11926878). All native libraries are laid out for [16 KB pages](https://developer.android.com/guide/practices/page-sizes).
- **Closed test, two weeks of it.** A personal developer account created after November 13, 2023 may only apply for release after a closed test with [at least 12 testers, opted in for 14 days without a break](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en). If that applies to the studio's account, plan for it; the family test is a good start.
