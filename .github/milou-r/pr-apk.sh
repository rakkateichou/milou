#!/usr/bin/env bash
# Milou r CI, pull requests: the number and the artifact name of the pull request's APK. See milou-r.yml and FORK.md.
#   LAST: the latest release's tag (empty when there is none, otherwise fetched); PR: the pull request's number.
# Writes number=<N> and artifact=<name> to $GITHUB_OUTPUT. An empty number builds without -PrBuild (versionCode
# 1000); an empty artifact means the APK is not uploaded.
#
# The APK carries the latest release's number (1.0.5-r.N, versionCode 1000 + N), so it installs over the release and
# keeps its data. Not when its database version differs from the release's: installed over the release, it would
# migrate the owner's database, and a release without this exact schema (another pull request merged first, a review
# round changed it, its migration was renumbered) could then never open it again. Those are tried as the dev build.
set -euo pipefail
: "${PR:?the pull request number}" "${GITHUB_OUTPUT:?}"

db=app/src/main/java/com/santiifm/milou/data/local/MilouDatabase.kt
# The first `version = N` in MilouDatabase.kt, @Database's.
db_version() { sed -n '/^[[:space:]]*version[[:space:]]*=[[:space:]]*[0-9]/{s/^[^0-9]*\([0-9][0-9]*\).*$/\1/p;q;}'; }

number=$(printf '%s' "${LAST:-}" | sed -n 's/^.*-r\.\([0-9][0-9]*\)$/\1/p')
if [ -z "$number" ]; then
  echo "::warning::No release tagged <version>-r.N (latest: '${LAST:-none}'), so this APK keeps versionCode 1000, can't go over an installed release and is not uploaded. The tests still run."
  { echo "number="; echo "artifact="; } >> "$GITHUB_OUTPUT"
  exit 0
fi
echo "number=$number" >> "$GITHUB_OUTPUT"

ours=$(db_version < "$db")
theirs=$( (git show "$LAST:$db" 2>/dev/null || true) | db_version)
if [ -z "$ours" ] || [ "$ours" != "$theirs" ]; then
  echo "::warning::This pull request's database is v${ours:-?} and $LAST's is v${theirs:-?}, so its APK is not uploaded: installed over the release it would migrate the owner's database, and a release without this exact schema could never open it again. Try it as the dev build (com.santiifm.milou.dev, from ./gradlew :app:assembleDebug), which has its own database."
  echo "artifact=" >> "$GITHUB_OUTPUT"
  exit 0
fi
echo "database v$ours, like $LAST"
echo "artifact=milou-r-pr-$PR-r$number" >> "$GITHUB_OUTPUT"
