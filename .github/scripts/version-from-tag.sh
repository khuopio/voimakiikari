#!/usr/bin/env bash
# Turns a release tag into the app's versionName and versionCode.
#   v0.2.0-beta.3 -> versionName 0.2.0-beta.3, versionCode 20003
#   v0.2.0        -> versionName 0.2.0,        versionCode 20099
#   v1.4.2-beta.1 -> versionName 1.4.2-beta.1, versionCode 1040201
# versionCode = major*1000000 + minor*10000 + patch*100 + (beta number, or 99 for the final
# release), so every later tag gets a higher code and Android installs it as an update.
set -euo pipefail
tag="${1:?usage: version-from-tag.sh <tag>}"
if [[ ! "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)(-beta\.([0-9]+))?$ ]]; then
  echo "Tag '$tag' is not vMAJOR.MINOR.PATCH or vMAJOR.MINOR.PATCH-beta.N" >&2
  exit 1
fi
major=${BASH_REMATCH[1]} minor=${BASH_REMATCH[2]} patch=${BASH_REMATCH[3]} beta=${BASH_REMATCH[5]:-}
if (( minor > 99 || patch > 99 )); then echo "minor and patch must be 0-99" >&2; exit 1; fi
if [[ -n "$beta" ]]; then
  if (( beta < 1 || beta > 98 )); then echo "beta number must be 1-98" >&2; exit 1; fi
  step=$beta prerelease=true
else
  step=99 prerelease=false
fi
echo "name=${tag#v}"
echo "code=$(( 10#$major * 1000000 + 10#$minor * 10000 + 10#$patch * 100 + 10#$step ))"
echo "prerelease=$prerelease"
