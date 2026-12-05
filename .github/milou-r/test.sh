#!/usr/bin/env bash
# Tests for pr-apk.sh, each case in a scratch repository: bash .github/milou-r/test.sh
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
failures=0
db=app/src/main/java/com/santiifm/milou/data/local/MilouDatabase.kt
schema=app/schemas/com.santiifm.milou.data.local.MilouDatabase

fail() { echo "FAIL $case: $*"; failures=$((failures + 1)); }
pass() { echo "ok   $case"; }

# A repository with milou-r's layout at database version 4, its 4.json committed.
repo() {
  dir="$scratch/$1"
  git init -q "$dir"
  cd "$dir" || exit 1
  git config user.name test; git config user.email test@example.com; git config core.autocrlf false
  mkdir -p "$(dirname "$db")" "$schema"
  set_version 4
  echo '{"version": 4, "identityHash": "17e75ea5"}' > "$schema/4.json"
  git add -A; git commit -qm v4
}
set_version() { printf '@Database(\n    entities = [],\n    version = %s,\n    exportSchema = true\n)\n' "$1" > "$db"; }
commit() { git add -A; git commit -qm "$1"; }
release() { git tag "$1"; }

# Runs pr-apk.sh with LAST=$1 and sets $out (its log) and $outputs (what it wrote to GITHUB_OUTPUT).
pr_apk() {
  : > "$scratch/outputs"
  out=$(LAST=$1 PR=7 GITHUB_OUTPUT="$scratch/outputs" bash "$here/pr-apk.sh" 2>&1) || fail "exit $?: $out"
  outputs=$(cat "$scratch/outputs")
}
expect_outputs() { [ "$outputs" = "$(printf 'number=%s\nartifact=%s' "$1" "$2")" ] || fail "outputs: $outputs"; }

case="pr-apk: the database is the release's: the APK goes over it"
before=$failures
repo same; release 1.0.5-r.14; echo x > other.kt; commit change
pr_apk 1.0.5-r.14; expect_outputs 14 milou-r-pr-7-r14
[ $failures = "$before" ] && pass

case="pr-apk: a new database version: number, no artifact, a warning"
before=$failures
repo bumped; release 1.0.5-r.14; set_version 5; commit v5
pr_apk 1.0.5-r.14; expect_outputs 14 ""
grep -q '::warning::.*database is v5 and 1.0.5-r.14.s is v4' <<< "$out" || fail "no warning: $out"
[ $failures = "$before" ] && pass

case="pr-apk: an older database version than the release's: no artifact"
before=$failures
repo older; set_version 5; commit v5; release 1.0.5-r.15; git checkout -q HEAD~1
pr_apk 1.0.5-r.15; expect_outputs 15 ""
[ $failures = "$before" ] && pass

case="pr-apk: the release's tag can't be read: no artifact"
before=$failures
repo untagged
pr_apk 1.0.5-r.14; expect_outputs 14 ""
[ $failures = "$before" ] && pass

case="pr-apk: no release: versionCode 1000, no artifact, the tests still run"
before=$failures
repo none
pr_apk ""; expect_outputs "" ""
grep -q '::warning::No release' <<< "$out" || fail "no warning: $out"
pr_apk v2; expect_outputs "" ""
[ $failures = "$before" ] && pass

echo
if [ $failures = 0 ]; then echo "all passed"; else echo "$failures failed"; exit 1; fi
