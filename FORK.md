# Milou r

A personal fork of [milou](https://github.com/santiifm/milou) for an AYN Thor running the Cocoon frontend with an
ES-DE-style `ROMs/<platform>` library. Its release build installs as `com.santiifm.milou` (the original's id),
signed with the fork's own key, so the original's releases can't update it and it can't update the original:
uninstall the original first (that deletes the original's data). In the launcher it's called "Milou r"; its in-app
update check points at this fork.

Upstream has no license file.

## Releases

`.github/workflows/milou-r.yml` runs every 6 hours, on every push to `milou-r` and on demand (Actions > Milou r >
Run workflow). When upstream `master` or `milou-r` has changed since the last release, it rebases the fork's commits
onto upstream inside the run (the branch itself is not rewritten), runs the unit tests, builds the release APK,
checks it is signed with the fork's key, and publishes it as a release named after its version, e.g. `1.0.5-r.3`.
Obtainium on the device follows these releases.

- If the fork's commits no longer rebase cleanly, the run fails (GitHub emails about failed runs) and they need
  rebasing by hand.
- Pull requests to `milou-r` get the unit tests and a signed APK as a workflow artifact, without a release.

Secrets: `KEYSTORE` (the keystore, base64), `KEYSTORE_KEY_ALIAS`, `KEYSTORE_KEY_PASSWORD`, `KEYSTORE_STORE_PASSWORD`.
The keystore is also kept off GitHub; without it no update can be installed over the app.

Local release build: put the keystore and a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) in the repository root (both are gitignored), then `./gradlew :app:assembleRelease`.

## What the fork changes

- **Browse** is the start screen: the whole catalog as a grid or list with box art, full-text search, filters
  (console, region, language, library state, source, size, what to hide) and sorts, remembered across launches.
  Controller: D-pad moves focus, A opens, B goes back, X filters, Y search, L1/R1 console, Select sort.
- **Details** page per game: facts, whether it's in the library, where it will install, other versions, all discs.
- **ROM library installs** (Settings > ROM library, on by default, needs "All files access"): downloads go to
  `ROMs/<platform>/` with ES-DE folder names (`core/platform/PlatformCatalog.kt`). Cartridge systems keep single-ROM
  zips (setting), disc systems are extracted, multi-disc games get a game folder plus `<platform>/<Game>.m3u`, BIOS
  files go to `ROMs/bios/`. Consoles without a library folder (rom packs) go to `Download/Milou/<console>/`. A console
  can be mapped to another folder in the settings.
- The library is scanned at start and after installs, so games you already have show as "In library".
- The download queue is kept in the database: queued and interrupted downloads resume after a restart.
- Box art comes from [libretro-thumbnails](https://github.com/libretro-thumbnails) (no account or key), matched
  against each system's repo index, cached on the device.

### Frontends (Cocoon)

Cocoon only scans the ROM folders registered in it (Settings > ROM folders), one per platform. A game Milou r
installs for a platform Cocoon doesn't have a folder for won't show until that folder (`ROMs/<platform>`) is added
there. After an install, Milou r notifies the media scanner and, if the ROMs folder was picked once in its settings
("Frontend refresh"), the folder's document URIs that SAF-based frontends watch. Cocoon also rescans when it comes
back to the foreground.

### Database

Room version 3. The 2→3 migration parses every catalog row (title, regions, languages, flags, disc) and rebuilds the
FTS index, so the original app's database carries over.
