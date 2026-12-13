#!/usr/bin/env bash
# Usage: bump-version.sh <current_version X.Y.Z> <patch|minor|major>
# Prints VERSION_NAME=... and VERSION_CODE=... on stdout.
set -euo pipefail

if [ $# -ne 2 ]; then
  echo "Usage: $0 <X.Y.Z> <patch|minor|major>" >&2
  exit 1
fi

current="$1"
bump="$2"

if ! [[ "$current" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
  echo "Invalid version: '$current' (expected X.Y.Z)" >&2
  exit 1
fi
major=$((10#${BASH_REMATCH[1]}))
minor=$((10#${BASH_REMATCH[2]}))
patch=$((10#${BASH_REMATCH[3]}))

case "$bump" in
  patch) patch=$((patch + 1)) ;;
  minor) minor=$((minor + 1)); patch=0 ;;
  major) major=$((major + 1)); minor=0; patch=0 ;;
  *) echo "Invalid bump: '$bump' (expected patch, minor or major)" >&2; exit 1 ;;
esac

if [ "$minor" -gt 99 ] || [ "$patch" -gt 99 ]; then
  echo "minor and patch must not exceed 99 (versionCode would not stay increasing)" >&2
  exit 1
fi

echo "VERSION_NAME=${major}.${minor}.${patch}"
echo "VERSION_CODE=$((major * 10000 + minor * 100 + patch))"
