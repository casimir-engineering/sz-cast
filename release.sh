#!/bin/zsh
# Builds a release of SZ Cast and, with --publish, puts it on GitHub, where the app's updater finds it.
#
#   ./release.sh 0.3            dry run: bumps the version, builds dist/0.3/, prints what it would publish
#   ./release.sh 0.3 --publish  the same, then creates the GitHub release v0.3
#
# Notes go in release-notes/<version>.md: a few "- " highlight bullets (shown in the app's update window and
# notification, under 500 characters), a line with only "---", then the detailed notes. See
# shenzhen-apps/docs/RELEASE-NOTES.md for what belongs in them.
set -e
cd "${0:A:h}"
version=$1; publish=$2
[[ -n $version ]] || { echo "usage: ./release.sh <version> [--publish]"; exit 1; }
notes=release-notes/$version.md
[[ -f $notes ]] || { echo "missing $notes"; exit 1; }

# The updater is how every later fix reaches people: never publish one that hasn't passed its end-to-end check.
updater_fp=$(cat src/com/intuition/updates/*.java | shasum -a 256 | cut -d' ' -f1)
[[ $updater_fp == "$(cat updater-tested.sha256 2>/dev/null)" ]] || {
  echo "The updater changed since its last end-to-end check: run ../sz-tunnel/tools/updater-e2e/run.sh first."; exit 1; }
highlights=$(awk '/^[[:space:]]*---[[:space:]]*$/{exit} {print}' $notes)
grep -qE '^[[:space:]]*---[[:space:]]*$' $notes || { echo "$notes needs a line with only --- under the highlights"; exit 1; }
[[ -n ${highlights//[[:space:]]/} ]] || { echo "$notes has no highlights above ---"; exit 1; }
(( ${#highlights} <= 500 )) || { echo "highlights are ${#highlights} characters; keep them under 500"; exit 1; }

current=$(sed -nE 's/.*android:versionName="([^"]*)".*/\1/p' AndroidManifest.xml)
code=$(sed -nE 's/.*android:versionCode="([0-9]+)".*/\1/p' AndroidManifest.xml)
if [[ $current != $version ]]; then
  code=$((code + 1))
  sed -i '' -E "s/android:versionCode=\"[0-9]+\"/android:versionCode=\"$code\"/; s/android:versionName=\"[^\"]*\"/android:versionName=\"$version\"/" AndroidManifest.xml
  echo "version $current -> $version (code $code)"
fi

./build.sh
out=dist/$version; mkdir -p $out
apk=SZCast.apk   # same name every release: the README's download button points at it
cp build/sz-cast.apk $out/$apk
(cd $out && shasum -a 256 $apk > SHA256SUMS.txt)
echo "built $out/$apk"; cat $out/SHA256SUMS.txt

if [[ $publish == --publish ]]; then
  git diff --quiet AndroidManifest.xml || { git add AndroidManifest.xml $notes; git commit -qm "SZ Cast $version"; }
  git push -q
  gh release create v$version $out/$apk $out/SHA256SUMS.txt --repo casimir-engineering/sz-cast --notes-file $notes --title "SZ Cast $version"
else
  echo "dry run: would commit the version, push, and run"
  echo "  gh release create v$version $out/$apk $out/SHA256SUMS.txt --notes-file $notes --title \"SZ Cast $version\""
fi
