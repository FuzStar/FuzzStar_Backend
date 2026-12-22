#!/usr/bin/env bash
# Run this before making ANY change: merge the latest upstream base branch into
# the current branch so nobody else's work is reverted.
# Usage: bash scripts/sync-main.sh [base-branch]   (default: release/dev)
set -euo pipefail
BASE_BRANCH="${1:-release/dev}"
cd "$(git rev-parse --show-toplevel)"
git fetch origin "$BASE_BRANCH"
if ! git merge-base --is-ancestor "origin/$BASE_BRANCH" HEAD; then
  echo "Branch is behind origin/$BASE_BRANCH; merging latest base before edits..."
  git merge --no-edit "origin/$BASE_BRANCH"
fi
if ! git merge-base --is-ancestor "origin/$BASE_BRANCH" HEAD; then
  echo "ERROR: branch still does not contain latest origin/$BASE_BRANCH" >&2
  exit 1
fi
echo "OK: HEAD $(git rev-parse --short HEAD) contains latest origin/$BASE_BRANCH $(git rev-parse --short "origin/$BASE_BRANCH")"
