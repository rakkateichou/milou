#!/usr/bin/env bash
# Milou r CI, on pull requests: replays the fork's commits onto upstream the way the release run does after the merge
# (`git rebase upstream/base`), in a scratch worktree, and fails where that rebase would stop. See milou-r.yml.
#   bash .github/milou-r/replay.sh [upstream, default upstream/base] [commit, default HEAD]
# Locally, before merging an integration branch: bash .github/milou-r/replay.sh upstream/master
#
# The release's rebase drops merge commits and replays the other commits one after another. A conflict resolved in a
# merge commit comes back there, and the release stops at the rebase. A pull request run builds its branch as it is, so
# it passed such a branch, and only the release after the merge failed (and every release after it).
#
# A rebase that goes through must also give the tree the pull request run built and tested. A merge commit that carries
# a change of its own (callers fixed for a rename the track made, a schema exported again in the merge) merges cleanly
# and replays, but the rebase drops the change: the release then builds other code than the run tested, and fails after
# the merge or ships it.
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
  replayed=$(git -C "$tree" rev-parse "HEAD^{tree}")
  if git merge-base --is-ancestor "$base" "$head"; then
    tested=$(git rev-parse "$head^{tree}")
  elif ! tested=$(git merge-tree --write-tree "$base" "$head" | head -n 1) || [ -z "$tested" ]; then
    # Upstream moved and merging it conflicts where the rebase didn't: there is no tree to hold the rebase to.
    echo "::warning::The fork's commits replay onto $base, but merging $base into $head conflicts, so whether the release builds what this run tested can't be told."
    exit 0
  fi
  if [ "$replayed" != "$tested" ]; then
    differ=$(git diff --name-only "$tested" "$replayed" | paste -sd ' ' -)
    echo "::error::The release's rebase onto $base goes through but doesn't give the tree this run built: it differs in ${differ:-its files}. A merge commit carries a change of its own (a conflict git didn't see, fixed in the merge), and the rebase drops merge commits: move that change out of the merge commit into a commit of its own."
    exit 1
  fi
  echo "The fork's $(git rev-list --count --no-merges "$base..$head") commits replay onto $base, to the tree this run built."
  exit 0
fi
stopped=$(sed -n 's/^Could not apply \([0-9a-f]*\)\.\.\.[ #]*\(.*\)$/\1 (\2)/p' "$scratch/log" | head -n 1)
files=$(git -C "$tree" diff --name-only --diff-filter=U | paste -sd ' ' -)
git -C "$tree" rebase --abort > /dev/null 2>&1 || true
tail -n 20 "$scratch/log"
echo "::error::The release's rebase onto $base would stop at ${stopped:-a commit}${files:+, conflict in $files}. A conflict resolved in a merge commit is lost when the rebase drops it: rebase the branch onto milou-r's tip and resolve it in the commit itself. If milou-r itself no longer replays, upstream moved: milou-r needs rebasing by hand."
exit 1
