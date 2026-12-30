#!/bin/sh
# Restore main and the working tree to a saved point, and push it to GitHub.
# Usage: sh tools/restore.sh [tag-or-commit]   (default: v0.6.3-link-audio)
set -e
cd "$(dirname "$0")/.."
target=${1:-v0.6.3-link-audio}
git rev-parse --verify "$target^{commit}" >/dev/null
git reset --hard "$target"
git push --force-with-lease origin HEAD
echo "Restored $(git rev-parse --short HEAD) ($target)"
