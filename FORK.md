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
- Pull requests to `milou-r` get the unit tests and a signed APK as a workflow artifact, without a release. The APK
  carries the latest release's number (its versionCode and versionName), and the artifact is named after it
  (`milou-r-pr-12-r14` replaces r.14). `adb install -r -i dev.imranr.obtainium.fdroid <apk>` puts it over the
  installed release and keeps the data and Obtainium as the installer of record (plain `adb install -r` would make
  Obtainium's later updates ask instead of installing silently); Obtainium sees nothing new, and the next release
  replaces it.
  - Once a newer release is installed, an older artifact won't install (`INSTALL_FAILED_VERSION_DOWNGRADE`): re-run
    the pull request's workflow (`gh run rerun <run id>`) to renumber it.
  - A pull request that changes the database version gets no APK (the run says so in a warning). Installed over the
    release, it would migrate the owner's database, and a release without that exact schema (another pull request
    merged first, a review round changed it, its migration was renumbered) could then never open it again: Room
    refuses at every start, until the app's data is cleared. Those pull requests are tried as the dev build (below),
    which has its own database.
  - Pull request runs aren't rebased onto upstream: once upstream has moved, a pull request's APK lacks the upstream
    changes the release has, until the next release.
  - They do check that the release's rebase would go through after the merge (`.github/milou-r/replay.sh`). That
    rebase drops merge commits, so a conflict resolved in a merge commit stops it: rebase a branch onto `milou-r`'s
    tip and resolve conflicts in the commits themselves. A change a merge commit makes of its own (a call fixed for a
    rename the other side made) replays without a conflict and is lost all the same, so the rebased tree must also be
    the one the run built; put such a change in a commit of its own. Locally:
    `bash .github/milou-r/replay.sh upstream/master`.
- Each run also checks the Room schemas: `app/schemas` must be what is committed after the build (an entity changed
  without a new version, or a new version's schema wasn't committed, fails the run), and a schema the latest release
  has must not have changed. The checks are in `.github/milou-r/`, with their tests (`bash .github/milou-r/test.sh`).

Secrets: `KEYSTORE` (the keystore, base64), `KEYSTORE_KEY_ALIAS`, `KEYSTORE_KEY_PASSWORD`, `KEYSTORE_STORE_PASSWORD`.
The keystore is also kept off GitHub; without it no update can be installed over the app.

Local release build: put the keystore and a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) in the repository root (both are gitignored), then `./gradlew :app:assembleRelease`.

Debug builds are a separate app, "Milou r dev" (`com.santiifm.milou.dev`, named after `app_name` in `strings.xml`),
that installs next to the release with its own data, permissions and folder grants: `./gradlew :app:assembleDebug`,
then `adb install -r app/build/outputs/apk/debug/app-debug.apk`. It doesn't check for updates (it has no release
number, so every release would look newer).

The fork's own build settings (the dev build, Room's schemas, the fork's dependencies) are in `app/milou-r.gradle.kts`,
applied by one line at the end of `app/build.gradle.kts`.

## What the fork changes

- **Browse** is the start screen: the whole catalog as a grid or list with box art, full-text search, filters
  (console, region, language, library state, source, size, what to hide) and sorts, remembered across launches.
  Controller: D-pad moves focus, A opens, B goes back, X filters, Y search, L1/R1 console, Select sort. The shortcut
  buttons leave touch mode like the D-pad does, so they work as the first key after launch or after a touch.
- **Details** page per game: facts, whether it's in the library, where it will install, other versions, all discs.
- **ROM library installs** (Settings > ROM library, on by default, needs "All files access"): downloads go to
  `ROMs/<platform>/` with ES-DE folder names (`core/platform/PlatformCatalog.kt`). Cartridge systems keep single-ROM
  zips (setting), disc systems are extracted, multi-disc games get a game folder plus `<platform>/<Game>.m3u`, BIOS
  files (and SNES enhancement chip firmware, "(Enhancement Chip)") go to `ROMs/bios/`. Consoles without a library folder (rom packs) go to `Download/Milou/<console>/`. A console
  can be mapped to another folder in the settings.
- The library is scanned at start and after installs, so games you already have show as "In library".
- The download queue is kept in the database: queued and interrupted downloads resume after a restart, in their
  order. A download waiting for its turn is queued, with its place in line, and the badge counts only the running
  ones; the "concurrent downloads" setting applies to waiting downloads too (`data/service/DownloadQueue.kt`).
  Downloads are told apart by console, file name and source, so a GB and a GBC game of one name, or a game and its
  RetroAchievements twin, are two downloads (one after the other: they can share a cache path or a library folder).
- Torrents: libtorrent's session is started and stopped on a background thread (`data/service/TorrentSessionKeeper.kt`):
  the first time a torrent needs it, it starts; 10 s after the last download it is paused, and after 10 minutes with
  nothing to download it is stopped (stopping it on the main thread used to freeze the screen for at least 0.75 s
  each time the last download ended). The metadata of the last few torrents is remembered, so the next file from one
  of them starts without fetching it from peers again.
- HTTP downloads (in library mode) continue where they stopped (`data/service/RangeDownload.kt`): after a dropped
  connection, Stop and Retry, or a restart, the server is asked for the rest (`Range`). Attempts that get further
  don't count; three in a row that don't fail the download. A finished file must be the size the server said, the
  catalog's size (to the byte, or as closely as a directory listing showed it) and, when the catalog has one, its
  SHA-256; otherwise it is deleted and the download fails without retrying. Unfinished files wait in
  `cache/http_data/<link>/` while their download is in the list, and go when it is installed or removed. With library
  mode off, HTTP downloads go straight into the download folder and start again each time, as upstream's do.
- **Consoles reach existing installs** (`store/boot/CatalogBootstrap.kt`). The fork's consoles go in its own
  `assets/consoles_r.json` (same format as upstream's `consoles.json`, which the fork never edits; a console in both
  is the fork's). At every start, bundled consoles the database has never had are added and scraped, and a first
  scrape that was cut short is finished; before, the catalog was only made on an empty database. Consoles are added
  with IGNORE inserts, never REPLACE: replacing a console deletes its row, and the catalog's foreign key cascades to
  every file of it. A console deleted in Sources stays deleted. Which consoles were added and how far their scrape got
  is kept in the `milou_r_catalog` preferences; on an existing database, a console with catalog files counts as
  finished. Only a console whose start-up scrape was cut short is cleared and scraped again. One whose scrape failed
  without a single file is tried again at each start (its error is shown the first time only), until it has files:
  once a rescan or refresh in Sources has filled it, it counts as finished and the start-up work leaves it alone. A
  scrape that failed partway is finished as it is; Sources can refresh it. The start-up work (add consoles, library
  scan, download queue, store games, scrape) runs once per process (`store/boot/StartupWork.kt`), whichever activity
  starts first.
  - Upstream's list counts too: a console upstream adds to `consoles.json` is in the next release (the release CI
    rebases onto upstream), and the start after that adds and scrapes it, with the rescan progress. A console upstream
    drops stays, and one deleted in Sources stays deleted.
- **The store's games** (`store/catalog/`, for the Retro Store; no screen uses them yet). One row per title and
  console (`store_games`) instead of one per file: `VersionGrouper` makes a game's versions from its files (discs
  summed, so FF7 USA is 3 discs and 1.38 GB; a RetroAchievements file with the same name as a GAME file is that version,
  marked as having achievements; demos, betas, hacks, translations, BIOS and subsets go behind "+N other files"; USA
  first). `GameCatalog` reads them: shelves, console pages, search grouped by game ("zel oca" is one result), a game's
  versions, and the library's games and the files in it that aren't catalog games. `StoreGamesBuilder` builds a
  console's games after its start-up scrape, after every rescan or refresh in Sources, and at start for any console
  whose catalog changed since (`store_builds` keeps each console's file count, highest file id and grouping rules
  version). The Thor's catalog (60,740 files) makes about 28.5k games.
- Box art comes from [libretro-thumbnails](https://github.com/libretro-thumbnails) (no account or key), matched
  against each system's repo index, cached on the device. BIOS and firmware entries keep the plain console tile
  (libretro gives every SNES enhancement chip the same placeholder box).

### Frontends (Cocoon)

Cocoon keeps one registered folder per platform (its `rom_folders` table) and never imports new games silently:
it finds them and asks.

- Cocoon watches the document URIs of the ROMs folder and of each registered platform folder
  (`content://com.android.externalstorage.documents/tree/primary%3AROMs/document/primary%3AROMs%2F<platform>/children`,
  a WorkManager content-URI job with a 5-30 s delay), and also looks every 6 hours and when it comes back to the
  foreground (throttled).
- Files written with plain file access don't touch those URIs, so after each install or removal Milou r sends the
  change notifications itself. Android only allows that with a grant for the folder: pick the ROMs folder once in
  Settings > Frontend refresh.
- With the grant, about 15 s after an install Cocoon shows a notification "1 new game found. Open to choose what
  Cocoon imports." Opening it shows Library changes (per platform); Y imports, then Cocoon offers to scrape artwork.
  (Tested on the Thor with Cocoon EE, 2026-12-04.)
- The first game for a platform Cocoon has no folder for (say `ROMs/nes`) shows up the same way as "1 platform
  found": Library changes lists the platform as "New platform", and Y adds the folder and its games. Platforms can
  also be added by hand in Cocoon under Settings > Library & data > Platforms; Rescan games is next to it.
- Removing a game in Milou r ("Remove from library") deletes only the files it installed (saves next to them stay)
  and tells Cocoon the same way.

### Retro Store 3D kit (in progress)

`store/stage3d/` is the 3D object kit of the coming Retro Store: the mockup's d-kit.js objects rebuilt as Filament
meshes on one shared Engine, with a CSS-stage camera (1 world unit = 1 dp at the stage plane, so the mockup's layout
holds), frames only while something moves, and the box art, spines, backs and labels drawn with Canvas into a shared
texture pool. Filament 1.75.1 is pinned in `app/milou-r.gradle.kts`; its native libraries add about 17 MB to the APK
(6 MB on arm64), unused by the app until the store uses the kit. 1.75.1 never gives back the native window it takes
from a Surface for a SwapChain (fixed in 1.81.0, which needs compileSdk 37), which left a fence fd open for every
screen closed. So the screens hold that window themselves (`store/stage3d/WindowSwapChain.kt`) through the fork's own
small JNI library, `app/src/main/cpp` (libstore3d, built with the installed NDK 27.3.13750724 and CMake 3.22.1).

The cases (`store/stage3d/kit/`): jewel cases with a CD (PS1, Dreamcast's GD-ROM, Sega CD), keep cases with a disc
(PS2, GameCube's mini disc, generic), the PSP case with its UMD (the disc turns behind the back window), DS and 3DS
cases with their game card, and the PS Vita case and card (size and colour from research/vita.md, unverified). An
object builds its inside, its back print and its medium the first time it opens or turns round. The effects are
geometry and vertex colours, no custom shaders: the download fill splits the cover (and a card's label) at the
progress line with an accent edge, the spine's veil, the progress ring on the medium (one mesh, two index ranges),
the focus ring, the contact shadow and the lifted medium's shadow on the tray floor, and a small prefiltered cubemap
of a soft box for the gloss. The back prints only the facts the data has. `store/meta/CoverColors.kt` reads a
cover's vivid and average colours (as the mockup's scripts/images.py) and keeps them in `cover-colors.tsv` in the
app's files dir, so there is no database change.

The cartridges (`store/stage3d/kit/Cartridge*.kt`): SNES, NES, N64, Mega Drive, GBA (the mockup's), and the Game
Boy, Game Boy Color and Master System (sizes from Wikipedia and ConsoleMods, faces and crops a first drawing,
unverified). A cartridge is its outline extruded (concave ones too: the GBA's and the Game Boy's notches are
triangulated by ear clipping), with the format's face and back prints (shell light, the label's recess, grip ridges,
the step) shared by every game of the format, and the game's label (the box art cropped for the format, filling with
the download), end label on the left wall and sticker on the back. It opens by lifting toward the viewer and turning
(640 ms); its focus ring follows the outline.

The dev build has a kit viewer (no launcher entry): `adb shell am start -n
com.santiifm.milou.dev/com.santiifm.milou.store.stage3d.KitViewerActivity`. The top screen shows the mockup's PSP shelf
(for a 1:1 overlay with its screenshot) and a plank with one game of every other case format; L2/R2 (or the set
button) switch to the cartridges: the mockup's SNES shelf (as in its screenshot, with libretro's box art) and a plank
with one of every other cartridge at the mixed shelf's sizes. The bottom screen has the turntable (drag it) and the
controls. Controller: D-pad left/right selects, A focuses and opens, B closes, X spine, Y steps a download, L1/R1
turn the turntable.

### Database

Room version 6. The 2→3 migration parses every catalog row (title, regions, languages, flags, disc) and rebuilds the
FTS index, so the original app's database carries over. 4→5 keys the download queue by console, file name and source
(`DownloadQueueKey`): a saved entry gets the source of the catalog file it stands for, GAME when the file has twins.
5→6 adds the store's tables (`store_games`, `store_game_keys`, `store_builds`) empty; the first start after it builds
them (`Migration5To6Test`, through the whole chain from the owner's v4 database). Bump `StoreGamesBuilder.RULES` when
`VersionGrouper` changes, and every console is built again.

Room exports each version's schema to `app/schemas/`. The migrations are listed in `data/local/ForkSchema.kt`.
`MigrationHarnessTest` runs them on a database made from the exported v4 schema and on the schema of the Thor's real
database (`milou_db-4-thor.sql` in the test resources, which went through 2→3→4), and checks that the rows survive. A
new version bumps `MilouDatabase.version`, appends its migration to `ForkMigrations.ALL` and commits the new schema.
A released schema never changes: a change to it is a new version with its own migration (CI fails the run
otherwise). Pull requests that add a version are tried on the device as the dev build, never over the release.
