#!/usr/bin/env bash
# Tests for pr-apk.sh, check-schemas.sh and replay.sh, each case in a scratch repository: bash .github/milou-r/test.sh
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
# Runs check-schemas.sh with LAST=$1; expect_schemas pass|fail.
expect_schemas() {
  out=$(LAST=$1 bash "$here/check-schemas.sh" 2>&1); code=$?
  case $2 in
    pass) [ $code = 0 ] || fail "should pass: $out" ;;
    fail) [ $code != 0 ] || fail "should fail: $out" ;;
  esac
}
# Runs replay.sh onto the branch upstream; expect_replay pass|fail. It must leave no worktree and HEAD where it was.
expect_replay() {
  local head; head=$(git rev-parse HEAD)
  out=$(bash "$here/replay.sh" upstream 2>&1); code=$?
  case $1 in
    pass) [ $code = 0 ] || fail "should pass: $out" ;;
    fail) [ $code != 0 ] || fail "should fail: $out" ;;
  esac
  [ "$(git worktree list | wc -l)" -eq 1 ] || fail "left a worktree: $(git worktree list)"
  [ "$(git rev-parse HEAD)" = "$head" ] || fail "moved HEAD"
}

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

case="schemas: committed and as released"
before=$failures
repo clean; release 1.0.5-r.15
expect_schemas 1.0.5-r.15 pass
expect_schemas "" pass
[ $failures = "$before" ] && pass

case="schemas: the latest release has none yet"
before=$failures
repo first; git rm -rq app/schemas; commit "no schemas"; release 1.0.5-r.14
git checkout -q HEAD~1
expect_schemas 1.0.5-r.14 pass
[ $failures = "$before" ] && pass

case="schemas: the build rewrote a committed schema (an entity changed without a new version)"
before=$failures
repo rewritten; release 1.0.5-r.15
echo '{"version": 4, "identityHash": "79b3f4e7"}' > "$schema/4.json"
expect_schemas 1.0.5-r.15 fail
expect_schemas "" fail
[ $failures = "$before" ] && pass

case="schemas: a new version's schema isn't committed"
before=$failures
repo uncommitted; release 1.0.5-r.15; set_version 5; commit v5
echo '{"version": 5}' > "$schema/5.json"
expect_schemas 1.0.5-r.15 fail
[ $failures = "$before" ] && pass

case="schemas: a new version, committed"
before=$failures
repo new; release 1.0.5-r.15; set_version 5; echo '{"version": 5}' > "$schema/5.json"; commit v5
expect_schemas 1.0.5-r.15 pass
[ $failures = "$before" ] && pass

case="schemas: a released schema edited in place and committed"
before=$failures
repo edited; set_version 5; echo '{"version": 5, "identityHash": "1aa206e7"}' > "$schema/5.json"; commit v5
release 1.0.5-r.15
echo '{"version": 5, "identityHash": "b864ebbc"}' > "$schema/5.json"; commit "v5 again"
expect_schemas 1.0.5-r.15 fail
expect_schemas "" pass
[ $failures = "$before" ] && pass

case="schemas: a released schema deleted"
before=$failures
repo deleted; release 1.0.5-r.15; git rm -q "$schema/4.json"; commit "no 4.json"
expect_schemas 1.0.5-r.15 fail
[ $failures = "$before" ] && pass

case="replay: straight-line commits replay onto upstream, which moved"
before=$failures
repo straight; git branch upstream
printf 'fork
' > FORK.md; commit "fork 1"; printf 'more
' >> FORK.md; commit "fork 2"
git checkout -q upstream; printf 'upstream
' > README.md; commit "upstream moved"; git checkout -q -
expect_replay pass
grep -q "The fork's 2 commits replay onto upstream" <<< "$out" || fail "says: $out"
[ $failures = "$before" ] && pass

case="replay: a pull request's own merge commit replays (no conflict in it)"
before=$failures
repo merged; git branch upstream; printf 'one
' > FORK.md; commit "fork"
git checkout -q -b pr; printf 'two
' > other.kt; commit "pr"
git checkout -q -; git merge -q --no-ff -m "Merge pull request #1" pr
expect_replay pass
[ $failures = "$before" ] && pass

case="replay: a conflict resolved in a merge commit stops the release's rebase"
before=$failures
repo conflict; git branch upstream; printf 'one
' > FORK.md; commit "fork"
git checkout -q -b track; printf 'one, from the track
' > FORK.md; commit "track"
git checkout -q -; printf 'one, from the integration branch
' > FORK.md; commit "integration"
git merge -q track > /dev/null 2>&1; printf 'one, from both
' > FORK.md; git add FORK.md; git commit -qm "merge track"
expect_replay fail
grep -q "::error::.*would stop at [0-9a-f]* (track), conflict in FORK.md" <<< "$out" || fail "says: $out"
[ $failures = "$before" ] && pass

# A track renames a(); the integration branch calls a(); the two merge cleanly, and the merge commit itself fixes the
# call. The rebase replays the three commits without a conflict, and drops the fix with the merge commit.
evil_merge() {
  printf 'fun a() = 1
' > A.kt; commit "fork"
  git checkout -q -b track; printf 'fun a2() = 1
' > A.kt; commit "track renames a"
  git checkout -q -; printf 'val b = a()
' > B.kt; commit "integration calls a"
  git merge -q --no-commit track > /dev/null 2>&1; printf 'val b = a2()
' > B.kt; git add B.kt; git commit -qm "merge track"
}

case="replay: a change made in a merge commit fails, though the rebase goes through"
before=$failures
repo evil; git branch upstream; evil_merge
expect_replay fail
grep -q "::error::.*doesn't give the tree this run built: it differs in B.kt\." <<< "$out" || fail "says: $out"
[ $failures = "$before" ] && pass

case="replay: upstream moved, and a change made in a merge commit still fails"
before=$failures
repo evil-moved; git branch upstream; evil_merge
git checkout -q upstream; printf 'upstream
' > README.md; commit "upstream moved"; git checkout -q -
expect_replay fail
grep -q "::error::.*doesn't give the tree this run built: it differs in B.kt\." <<< "$out" || fail "says: $out"
[ $failures = "$before" ] && pass

echo
if [ $failures = 0 ]; then echo "all passed"; else echo "$failures failed"; exit 1; fi
