#!/bin/sh
# Save a named restore point: tag the current commit, push it to GitHub and
# write a bundle + source snapshot to ../essence-studio-backups.
# Usage: sh tools/save-point.sh [name]
set -e
cd "$(dirname "$0")/.."
name=${1:-checkpoint-$(date +%Y%m%d-%H%M%S)}
branch=$(git symbolic-ref --short HEAD)
git tag -a "$name" -m "Known good state: $name"
git push origin "$branch" "$name"
dest="../essence-studio-backups"
mkdir -p "$dest"
git bundle create "$dest/essence-studio-$name.bundle" --all
rm -rf "$dest/src-$name"; cp -r src "$dest/src-$name"
echo "Saved $name at $(git rev-parse --short HEAD) on $branch"
