#!/usr/bin/env bash
# Run this before making ANY change: it fetches upstream main and ensures the
# current branch already contains the latest main, so nobody else's work is reverted.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
git fetch origin main
if ! git merge-base --is-ancestor origin/main HEAD; then
  echo "Branch is behind origin/main; merging latest main before edits..."
  git merge --no-edit origin/main
fi
if ! git merge-base --is-ancestor origin/main HEAD; then
  echo "ERROR: branch still does not contain latest origin/main" >&2
  exit 1
fi
echo "OK: HEAD $(git rev-parse --short HEAD) contains latest origin/main $(git rev-parse --short origin/main)"
