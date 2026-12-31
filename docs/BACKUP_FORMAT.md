# Touch Recipe backup format (version 1)

A backup is a ZIP archive. Nothing in it is encrypted or proprietary, so a user's recipes are never locked in.

```
touch-recipe-backup-YYYYMMDD.zip
├── data.json            everything below
├── shopping.json        the shopping list, price history, stores and coupons (since 1.3.0)
├── photos/<file>        every picture a recipe, a step, a family story, a memory or a cookbook uses
└── originals/<file>     handwritten cards, scans, PDFs and page copies kept with recipes (since 1.6.0)
```

`data.json` alone (the “Export recipes as JSON” option, which omits photos, plans, lists and preferences) is also accepted on restore.

A `.touchrecipe` file, sent from one family member to another, is the same archive with `"kind": "share"`. It holds the chosen recipes (or a cookbook) with all their pictures, and nothing about the sender except the name and the few words they typed.

## data.json

```jsonc
{
  "format": "touch-recipe-backup",   // must match
  "version": 1,                      // restore refuses a newer version with a clear message
  "exportedAt": 1761820000000,       // epoch ms
  "appVersion": "1.0.0",
  "recipes": [{
    "id": "uuid", "title": "…", "description": "…", "notes": "…",
    "photo": "uuid.jpg",             // name inside photos/, or null
    "sourceUrl": "https://…", "sourceName": "example.com", "cuisine": "Italian",
    "prepMinutes": 10, "cookMinutes": 20, "totalMinutes": 30, "servings": 4,
    "ingredients": [{ "id": "…", "text": "1 1/2 cups flour", "header": false, "checked": false }],
    "directions":  [{ "id": "…", "text": "Mix…", "timerSeconds": 540, "header": false, "image": null }],
    "categoryIds": ["b_dinner", "c_1a2b3c4d"],
    "favorite": false,
    "rating": null,                  // optional: 1 to 5 stars, or null / missing for not rated (older backups have no field; anything else restores as not rated)
    "rawSource": "original imported text or structured data, kept for correction",
    "family": {                      // since 1.6.0, or null
      "from": "Grandma Rose", "since": "1962", "place": "…", "occasion": "Every Sunday after church", "story": "…",
      "photos":   [{ "file": "uuid.jpg", "caption": "Rose's kitchen" }],
      "memories": [{ "id": "uuid", "date": "2026-12-24", "text": "…", "photo": "uuid.jpg", "by": "Anna" }]
    },
    "variationOf": "uuid", "variationOfTitle": "…",   // since 1.6.0: this recipe is somebody's own version of another one
    "createdAt": 0, "updatedAt": 0
  }],
  "categories":   [{ "id": "b_dinner", "name": "Dinner", "group": "Meal and course", "builtIn": true, "enabled": true, "sortOrder": 3 }],
  "mealPlan":     [{ "id": "uuid", "date": "2026-11-02", "slot": "DINNER", "position": 0, "recipeId": "uuid", "servings": 6,
                     "title": "", "course": "MAIN", "cooked": false, "leftover": false }],  // any number per meal; recipeId "" = written in
  "dayNotes":     [{ "date": "2026-11-02", "text": "Guests at six" }],                       // since 1.4.0
  "menus":        [{ "id": "uuid", "name": "School week", "createdAt": 0,
                     "items": [{ "day": 0, "slot": "DINNER", "recipeId": "uuid", "title": "", "course": "MAIN", "servings": 4 }] }],
  "groceryItems": [{ "id": "…", "weekStart": "2026-10-26", "name": "Milk", "quantityText": "1 l", "aisle": "dairy",
                     "checked": true, "sortIndex": 0, "key": "milk|VOLUME", "generated": false, "edited": true,
                     "sources": [{ "recipeId": "uuid", "title": "…" }] }],
  "preferences":  { "theme": "SYSTEM", "glow": "true", "motion": "SYSTEM", "keep_awake": "true", "sunday_start": "false", "vibrate": "true",
                    "fridge_photo": "true", "fridge_pinned": "uuid.jpg", "kitchen_names": "false" },   // the last three since 1.6.0

  // all since 1.6.0
  "cookbooks":    [{ "id": "uuid", "title": "…", "subtitle": "…", "dedication": "…", "cover": "uuid.jpg", "paper": "", "cards": true,
                     "chapters": [{ "id": "uuid", "title": "…", "intro": "…", "recipeIds": ["uuid"] }], "createdAt": 0, "updatedAt": 0 }],
  "originals":    [{ "recipeId": "uuid", "source": { "kind": "IMAGE", "url": "", "files": ["…"], "text": "…", "capturedAt": 0, "cleaned": "…", "dishPhoto": "…" }, "helpNotes": [] }],
  "unfinished":   [ /* recipes still being repaired or written; see below */ ],
  "contents":     { "photos": 36, "originals": 5 },
  "kind": null, "share": null        // "share" and { "from": "Anna", "message": "…" } in a .touchrecipe file
}
```

Unknown fields are ignored on restore, so later versions can add data without breaking older readers of the same major version. Everything added since version 1 is optional, so files travel both ways between app versions and between Android and iPhone.

**`contents`** says how many files belong in the archive, so a copy that was cut short is noticed and named. It is missing in files from before 1.6.0.

**`unfinished`** also holds whatever is being written at the moment of the backup. Work that was begun from a saved recipe has the id `open-<recipe id>`, so restoring twice never adds it twice.

## shopping.json
The shopping list's own format, `{"format":"touch-grocery-backup","version":1,…}`, unchanged from the separate
Touch Grocery app, so a Touch Grocery backup file can also be restored from the Grocery List's ⋮ menu.
`groceryItems` in data.json is only filled by versions before 1.3.0 (or a list not yet moved over); on restore
those unchecked items are added to the shopping list. **Merge** restores shopping.json only when the list on
the phone is empty; **Replace** replaces it.

The iPhone app writes and reads the same files.

## Restore behaviour (since 1.6.0)
- The whole file is read and checked **before** anything is changed. A damaged or foreign file leaves everything on the phone as it is.
- **Read piece by piece.** When something in the file cannot be read (another version, a hand-edited file), as small a piece as possible is left out, the rest comes in, and the app says how many things are missing. One odd value never costs a family all their recipes. Both apps are tested with the same file, `tests/fixtures/backup/odd.json`.
- **Add to what is here (merge)** adds what is new. A recipe that is newer in the file is taken over, and the version that was on the phone is kept under "Earlier versions". A recipe that is newer on the phone stays.
- **Replace** first keeps a safety copy of everything on the phone, then loads the backup. The safety copy is listed on the Backup page and can be brought back with one tap. On a phone without recipes this is the way a new phone moves in.
- A finished backup is opened again and compared with what should be in it before the app calls it done.
- File names are checked on the way in: `photos/` and `originals/` only, no path separators, plain names (`^[A-Za-z0-9_-]{1,80}$` for ids).

### Automatic copies
| What | Where | When |
|---|---|---|
| Safety copies (the newest five; words, plans and lists, while the clean-up keeps every picture they need) | in the app's own files | before a replacing restore, before "Delete everything" (unless declined), after an app update; on the iPhone also once a day (the newest three) |
| Automatic backup, a complete archive with all pictures | a folder the person chooses once (Android) | at most once a day, and only when something changed |
| Second copy | the app's Library folder (iPhone), as plain files | a little after each change, and when the app is left; it brings everything back if iOS clears the web view's storage |
| Android's own backup and phone-to-phone move | Google's service, if the person has it switched on | `FamilyBackupAgent`: words always, pictures and originals as far as Android's 25 MB allows |

### Shared examples
`tests/fixtures/backup/iphone.json` is a backup as the iPhone app writes it; the Android tests read it. `WRITE=1 node --test tests/safekeeping.test.mjs` writes it anew after a change on purpose.

Code: `core/backup/Backup.kt` (format), `data/BackupManager.kt` (archive and database), `data/SafetyCopies.kt`, `data/AutoBackup.kt`, `data/FamilyBackupAgent.kt`; iPhone: `www/js/data/{backup,copies,secondcopy,shape}.js`. Tests: `data/SafekeepingTest.kt` (repeated on simulated Android 8.0 and 9 by `OldPhonesTest.kt`), `data/DataTest.kt`, `tests/safekeeping.test.mjs`.
