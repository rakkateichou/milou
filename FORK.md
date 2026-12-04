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
