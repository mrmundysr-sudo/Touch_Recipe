# Touch Recipe backup format (version 1)

A backup is a ZIP archive. Nothing in it is encrypted or proprietary, so a user's recipes are never locked in.

```
touch-recipe-backup-YYYYMMDD.zip
├── data.json            everything below
├── shopping.json        the shopping list, price history, stores and coupons (since 1.3.0)
└── photos/<uuid>.jpg    one file per recipe photo referenced by recipes[].photo
```

`data.json` alone (the “Export recipes as JSON” option, which omits photos, plans, lists and preferences) is also accepted on restore.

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
  "preferences":  { "theme": "SYSTEM", "glow": "true", "motion": "SYSTEM", "keep_awake": "true", "sunday_start": "false", "vibrate": "true" }
}
```

Unknown fields are ignored on restore, so later versions can add data without breaking older readers of the same major version.

## shopping.json
The shopping list's own format, `{"format":"touch-grocery-backup","version":1,…}`, unchanged from the separate
Touch Grocery app, so a Touch Grocery backup file can also be restored from the Grocery List's ⋮ menu.
`groceryItems` in data.json is only filled by versions before 1.3.0 (or a list not yet moved over); on restore
those unchecked items are added to the shopping list. **Merge** restores shopping.json only when the list on
the phone is empty; **Replace** replaces it.

The iPhone app writes and reads the same files.

## Restore behaviour
- **Merge**: adds recipes that are new or newer (`updatedAt`) than what the phone has; categories keep the more-enabled state; plans and lists are upserted by key.
- **Replace**: clears recipes, meal plan, grocery lists and cooking progress first, then loads the backup (preferences included). The UI asks for a second confirmation.
- The whole file is read and validated **before** anything is changed; a damaged or foreign file leaves existing data untouched.
- Photos are only written as `photos/<name>.jpg` with no path separators (zip-slip safe).

Code: `core/backup/Backup.kt` (format), `data/BackupManager.kt` (zip + database). Tests: `data/DataTest.kt`, `core/EnginesTest.kt`.
