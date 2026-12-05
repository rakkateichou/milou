#!/usr/bin/env bash
# Milou r CI, on pull requests: replays the fork's commits onto upstream the way the release run does after the merge
# (`git rebase upstream/base`), in a scratch worktree, and fails where that rebase would stop. See milou-r.yml.
#   bash .github/milou-r/replay.sh [upstream, default upstream/base] [commit, default HEAD]
# Locally, before merging an integration branch: bash .github/milou-r/replay.sh upstream/master
#
# The release's rebase drops merge commits and replays the other commits one after another. A conflict resolved in a
# merge commit comes back there, and the release stops at the rebase. A pull request run builds its branch as it is, so
# it passed such a branch, and only the release after the merge failed (and every release after it).
set -euo pipefail
base=${1:-upstream/base}
head=$(git rev-parse --verify "${2:-HEAD}^{commit}")
scratch=$(mktemp -d)
tree="$scratch/tree"
cleanup() {
  git worktree remove --force "$tree" > /dev/null 2>&1 || true
  rm -rf "$scratch"
  git worktree prune
}
trap cleanup EXIT

git worktree add -q --detach "$tree" "$head"
if git -C "$tree" -c user.name="Milou r CI" -c user.email=ci@localhost rebase "$base" > "$scratch/log" 2>&1; then
  echo "The fork's $(git rev-list --count --no-merges "$base..$head") commits replay onto $base."
  exit 0
fi
stopped=$(sed -n 's/^Could not apply \([0-9a-f]*\)\.\.\.[ #]*\(.*\)$/\1 (\2)/p' "$scratch/log" | head -n 1)
files=$(git -C "$tree" diff --name-only --diff-filter=U | paste -sd ' ' -)
git -C "$tree" rebase --abort > /dev/null 2>&1 || true
tail -n 20 "$scratch/log"
echo "::error::The release's rebase onto $base would stop at ${stopped:-a commit}${files:+, conflict in $files}. A conflict resolved in a merge commit is lost when the rebase drops it: rebase the branch onto milou-r's tip and resolve it in the commit itself. If milou-r itself no longer replays, upstream moved: milou-r needs rebasing by hand."
exit 1
