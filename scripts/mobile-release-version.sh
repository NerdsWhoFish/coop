#!/usr/bin/env bash

set -euo pipefail

[ "$#" -eq 2 ] || { echo 'usage: mobile-release-version.sh android|ios v1.2.3[-rc.N]' >&2; exit 2; }
platform="$1"
case "$platform" in
  android|ios) ;;
  *) exit 2 ;;
esac

version="v${2#v}"
release_version="$(dirname "$0")/release-version.sh"
version_settings=$("$release_version" "$version")
build="${version_settings##*=}"
tag="$platform-$version"

# v1.9.1 was the last combined release of both mobile apps and the server.
# Later server-only tags must not constrain mobile release numbers.
highest=1090199
previous_tags=$(git tag --list "$platform-v*")
while IFS= read -r previous; do
  [[ -n "$previous" ]] || continue
  if [[ "$previous" == "$tag" ]]; then
    # A partially published release can resume only against its original source.
    if [[ "$(git rev-parse "$tag^{commit}")" != "$(git rev-parse HEAD)" ]]; then
      echo "Mobile tag points to a different source commit: $tag" >&2
      exit 1
    fi
    continue
  fi
  previous_settings=$("$release_version" "${previous#"$platform"-}")
  previous_build="${previous_settings##*=}"
  if (( previous_build > highest )); then highest="$previous_build"; fi
done <<< "$previous_tags"

if (( build <= highest )); then
  echo "Build $build must be higher than $highest for $platform" >&2
  exit 1
fi
printf 'tag=%s\nversion=%s\nbuild=%s\n' "$tag" "$version" "$build"
