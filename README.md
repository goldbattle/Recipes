# Recipes

A fast, private recipe manager for Android. Save recipes from any website, a shared link, a text message or a photo
of a handwritten card, then cook from them with scaling, cross-off and timers. Everything stays on the phone.
This entire app is vibe coded and was built for a single user, me, so use it at your own risk and verify the code
yourself.

<p align="center"><img src="docs/screenshots/list.png" width="200" alt="Recipe list with categories"> <img src="docs/screenshots/ingredients.png" width="200" alt="Ingredients, scaled and crossed off"> <img src="docs/screenshots/directions.png" width="200" alt="Directions with a timer link"></p>
<p align="center"><img src="docs/screenshots/history.png" width="200" alt="Cooking history"> <img src="docs/screenshots/start.png" width="200" alt="Browser start page: search and your sites"> <img src="docs/screenshots/browser.png" width="200" alt="Browser with a detected recipe"></p>
<p align="center"><img src="docs/screenshots/review.png" width="200" alt="Reviewing a recipe under the page"> <img src="docs/screenshots/scan.png" width="200" alt="A scanned recipe card pinned above the editor"> <img src="docs/screenshots/crop.png" width="200" alt="Cropping the recipe's photo"></p>
<p align="center"><img src="docs/screenshots/prompt.png" width="200" alt="Cooking this now?"> <img src="docs/screenshots/settings.png" width="200" alt="Backup and migrate"></p>

## Features

- **Browser with recipe detection.** Open any recipe page and a Review Recipe button appears. The recipe opens in an
  editor under the live page: fix any field, select text on the page and tap Use Selection to fill a section, or
  press and hold a picture to use it. Works on print pages too. Built-in ad blocking (can be turned off). It opens on a
  start page with a search, the sites your recipes come from (most recently used first; swipe to hide) and popular sites.
- **Share anything to the app.** A link is downloaded and parsed; text (a recipe from a family member) is split into
  ingredients and directions. The original text and photos are kept with the recipe, so nothing is lost to a bad parse.
- **Scan a recipe card, printout, magazine page or the back of a packet** with the camera (front, back, next page)
  or from your photos. It's read on the phone, nothing is uploaded. Sideways photos are turned upright, two-column
  magazine layouts are read in the right order, and details boxes (prep and cook times, servings) are picked up.
  The editor keeps the photos pinned above the fields so you can pinch, zoom and flip between pages while you fix
  anything it misread. Printed recipes work well; handwriting is hit and miss.
- **Crop a photo** to use as the recipe's picture: the dish photo on a printout, or a closer crop of your own.
  The whole picture is kept, so you can widen the crop again later.
- **Cooking view.** Ingredients and directions on the first screen, swipe between tabs, tap to cross off, the current
  step highlighted, and the screen kept awake. Scale ½× to 4×: every amount in a line scales and is shown bold,
  including conversions like "1 pound (455g)" or "about 3 1/2 cups". Times like "1 hour 35 minutes" start a timer.
- **Cooking history.** Keep a recipe open a while and it asks whether you're cooking it. Each time you cook gets a
  date, a note and photos. Add Photo takes a picture that also lands in your gallery. Sort by recently cooked,
  A–Z or rating.
- **Search, categories and ratings** across every recipe and ingredient. New recipes get short, broad categories
  from their name (Breakfast, Mains, Sides, Soups, Salads, Snacks, Breads, Desserts, Drinks, Sauces), which you can
  change. Imported ones like "Main Dishes" or "Cookies" are folded into the same set.
- **Backups** are a plain .zip with a folder per recipe: `recipe.json` plus its photos.
- **Migrate** from Paprika, Mela, Nextcloud Cookbook, or any app that exports schema.org recipe JSON.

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

## Privacy

There's no account, no server and no analytics. The app only goes online for pages you open in the browser, links
you share to it, and the recipe pictures on those pages. Text recognition runs on the phone (Google ML Kit).

---

Copyright (C) 2026 Patrick Geneva. Licensed under the [GPL-3.0](LICENSE).
