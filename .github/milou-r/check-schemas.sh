#!/usr/bin/env bash
# Milou r CI, after the build: the Room schemas in app/schemas. See milou-r.yml and FORK.md.
#   LAST: the latest release's tag (empty when there is none, otherwise fetched).
#
# Room writes the current version's schema to app/schemas whenever it compiles, so the tests always see the schema of
# the code they test, never the committed one. Two things would pass them and still break devices:
# - The build changed or added a schema: an entity changed without a new version, or the new version's schema wasn't
#   committed.
# - A schema the latest release has was changed (an entity and its migration edited in place instead of a new
#   version): every device at that version would fail to open its database ("Room cannot verify the data integrity").
set -euo pipefail
schemas=app/schemas

changed=$(git status --porcelain --untracked-files=all -- "$schemas")
if [ -n "$changed" ]; then
  echo "$changed"
  echo "::error::The build changed app/schemas: the code's database schema isn't the committed one. A changed entity needs a new database version and migration; a new version's schema must be committed."
  exit 1
fi

if [ -n "${LAST:-}" ]; then
  released=$(git ls-tree -r --name-only "$LAST" -- "$schemas")
  # Schema paths have no spaces.
  # shellcheck disable=SC2086
  if [ -n "$released" ] && ! git diff --exit-code --stat "$LAST" HEAD -- $released; then
    echo "::error::A database schema released in $LAST changed. Devices at that version couldn't open their database: add a new version and migration instead, and keep the released schema as it is."
    exit 1
  fi
fi
echo "app/schemas is the committed one${LAST:+, and the schemas in $LAST are unchanged}"
