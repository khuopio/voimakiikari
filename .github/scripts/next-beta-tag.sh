#!/usr/bin/env bash
# Prints the next beta tag, given the existing tags (one per line) on stdin.
#   newest tag v0.1.0-beta.5 -> v0.1.0-beta.6
#   newest tag v0.2.0        -> v0.2.1-beta.1 (type a tag by hand for v0.3.0-beta.1 or v1.0.0-beta.1)
#   no release tags yet      -> v0.1.0-beta.1
# "Newest" means the highest versionCode (see version-from-tag.sh); tags in other formats are ignored.
set -euo pipefail
best_code=-1 best=""
while IFS= read -r tag; do
  tag="${tag#refs/tags/}"
  [[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+(-beta\.[0-9]+)?$ ]] || continue
  code=$("$(dirname "$0")/version-from-tag.sh" "$tag" 2>/dev/null | sed -n 's/^code=//p') || continue
  [[ -n "$code" ]] || continue
  if (( code > best_code )); then best_code=$code best=$tag; fi
done
if [[ -z "$best" ]]; then echo "v0.1.0-beta.1"; exit 0; fi
[[ "$best" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)(-beta\.([0-9]+))?$ ]]
major=${BASH_REMATCH[1]} minor=${BASH_REMATCH[2]} patch=${BASH_REMATCH[3]} beta=${BASH_REMATCH[5]:-}
if [[ -n "$beta" ]]; then
  if (( 10#$beta >= 98 )); then
    echo "Newest tag $best is the last allowed beta number. Type the next tag by hand." >&2
    exit 1
  fi
  echo "v$major.$minor.$patch-beta.$(( 10#$beta + 1 ))"
else
  echo "v$major.$minor.$(( 10#$patch + 1 ))-beta.1"
fi
