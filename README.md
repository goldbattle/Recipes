# Recipes

A fast, private recipe manager for Android. Save recipes from any website, a shared link, a text message or a photo
of a handwritten card, then cook from them with scaling, cross-off and timers. Everything stays on the phone.
This entire app is vibe coded and was built for a single user, me, so use it at your own risk and verify the code
yourself.

## Features

- **Browser with recipe detection:** open a recipe page, tap Review Recipe, fix anything in an editor under the page.
  Ad blocking built in.
- **Share anything to it:** links, texts from family, screenshots. The original is always kept.
- **Scan cards, printouts, magazines and packets** on the phone, nothing uploaded. Handles sideways photos, two
  columns and details boxes; handwriting is hit and miss.
- **Crop** any photo into the recipe's picture, and widen it again later.
- **Cooking view:** cross off ingredients, scale ½× to 4×, tap a time to start a timer, screen stays on.
- **Cooking history** with dates, notes and photos.
- **Search, categories and ratings.**
- **Backups** as a plain .zip (`recipe.json` plus photos per recipe). No Android cloud backup, so export now and then.
- **Migrate** from Paprika, Mela, Nextcloud Cookbook or any schema.org recipe JSON.
- **Private:** no account, server or analytics; it only goes online for pages you open or links you share.
  Settings shows how much space recipes and photos take.

## Install

Build it with `./gradlew assembleRelease` and sideload `app/build/outputs/apk/release/app-release.apk`
(Android 10 or newer).

The screenshots come from an emulator loaded with a backup and made-up cooking history:
`tools/load_demo.sh "Recipes Backup.zip"` (see [tools/demo_data.py](tools/demo_data.py)). The scanned card is made up.

## Development

- `./gradlew testDebugUnitTest` runs the parser tests.
- `tools/e2e.sh` scores imports against a local, git-ignored `e2e/` folder: one folder per case holding the input
  (photos, a saved `page.html` or a `description.txt`) and an `expected.json` written by hand (`title`, `servings`,
  `ingredients`, `directions`). It's kept out of the repo because the pages and photos belong to other people.
  `tools/e2e.sh ocr <serial>` re-reads the photos with ML Kit on an emulator.
- `tools/release_check/check.sh <serial>` installs the shrunk release APK on an emulator and runs it through
  imports, sharing, a restart and an upgrade. Run it before releasing (see [CLAUDE.md](CLAUDE.md)).

## Screenshots

<p align="center"><img src="docs/screenshots/list.png" width="200" alt="Recipe list with categories"> <img src="docs/screenshots/ingredients.png" width="200" alt="Ingredients, scaled and crossed off"> <img src="docs/screenshots/directions.png" width="200" alt="Directions with a timer link"></p>
<p align="center"><img src="docs/screenshots/history.png" width="200" alt="Cooking history"> <img src="docs/screenshots/start.png" width="200" alt="Browser start page: search and your sites"> <img src="docs/screenshots/browser.png" width="200" alt="Browser with a detected recipe"></p>
<p align="center"><img src="docs/screenshots/review.png" width="200" alt="Reviewing a recipe under the page"> <img src="docs/screenshots/scan.png" width="200" alt="A scanned recipe card pinned above the editor"> <img src="docs/screenshots/crop.png" width="200" alt="Cropping the recipe's photo"></p>
<p align="center"><img src="docs/screenshots/prompt.png" width="200" alt="Cooking this now?"> <img src="docs/screenshots/settings.png" width="200" alt="Backup and migrate"></p>
