#!/usr/bin/env bash
# Every version string in the repository, derived from one tag. Bash rather
# than zsh because this runs on Linux and macOS release runners alike.

set -euo pipefail

usage() {
  echo 'usage: scripts/release-version.sh v1.2.3[-rc.N]' >&2
  exit 2
}

[ $# -eq 1 ] || usage

# 99 keeps a release above every candidate for the same version, so installing
# a release over rc.2 retains a strictly increasing mobile build number.
pattern='^v?((0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?))(-rc\.([1-9][0-9]?))?$'
[[ "$1" =~ $pattern ]] || usage
core="${BASH_REMATCH[1]}"
major="${BASH_REMATCH[2]}"
minor="${BASH_REMATCH[3]}"
patch="${BASH_REMATCH[4]}"
suffix="${BASH_REMATCH[6]:-99}"

# Each segment has its own place in the build number. The Android installer
# must receive an integer no larger than the published versionCode limit.
(( major < 2100 )) || usage
[[ -z "${BASH_REMATCH[5]}" || "$suffix" -lt 99 ]] || usage

echo "MARKETING_VERSION=$core"
echo "CURRENT_PROJECT_VERSION=$(( (major * 10000 + minor * 100 + patch) * 100 + suffix ))"
