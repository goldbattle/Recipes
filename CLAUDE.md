# Notes for Claude

- Release builds are shrunk with R8 (`isMinifyEnabled`, `isShrinkResources`), and R8 breakage only shows up at
  runtime. Before shipping changes to build config, `app/proguard-rules.pro`, dependencies, how recipes are stored
  (recipe.json, backups, imports) or networking, run `tools/release_check/check.sh <emulator-serial>` on a
  userdebug emulator and get `RELEASE CHECK PASSED`. It tests the shipped APK itself: fresh install, imports over
  the network, shared text and photos, a restart, and an upgrade from the last pushed build with data in it.
- Size and memory over time: `docs/performance-history.md`; measure with `tools/release_check/measure.sh`.
