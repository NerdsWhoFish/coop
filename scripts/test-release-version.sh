#!/usr/bin/env bash

set -euo pipefail

scripts="$(cd "$(dirname "$0")" && pwd)"
fixture=$(mktemp -d)
trap 'rm -r -- "$fixture"' EXIT
cd "$fixture"
git init --quiet
git config commit.gpgsign false
git config tag.gpgsign false
git -c user.name=Test -c user.email=test@example.invalid commit --quiet --allow-empty -m fixture

assert_output() {
  expected="$1"
  shift
  actual=$("$@")
  if [[ "$actual" != "$expected" ]]; then
    printf 'Expected:\n%s\nActual:\n%s\n' "$expected" "$actual" >&2
    exit 1
  fi
}

assert_rejected() {
  if "$@" > /dev/null 2>&1; then
    printf 'Expected command to fail: %s\n' "$*" >&2
    exit 1
  fi
}

assert_output $'MARKETING_VERSION=1.9.1\nCURRENT_PROJECT_VERSION=1090199' \
  "$scripts/release-version.sh" v1.9.1
assert_output $'MARKETING_VERSION=1.10.0\nCURRENT_PROJECT_VERSION=1100003' \
  "$scripts/release-version.sh" v1.10.0-rc.3
for invalid in v1.09.2 v1.9.100 v2100.0.0 v1.9.2-preview.1 v1.9.2-rc.99 v1.9.2-rc.0; do
  assert_rejected "$scripts/release-version.sh" "$invalid"
done

git tag v2.0.0
git tag android-v1.9.2-rc.2
git tag ios-v1.9.3

# A server or iOS release cannot advance Android's version, and the stable
# Android build must compare greater than its last candidate.
assert_output $'tag=android-v1.9.2\nversion=v1.9.2\nbuild=1090299' \
  bash "$scripts/mobile-release-version.sh" android 1.9.2
assert_rejected bash "$scripts/mobile-release-version.sh" android v1.9.1
assert_output $'tag=android-v1.9.2-rc.2\nversion=v1.9.2-rc.2\nbuild=1090202' \
  bash "$scripts/mobile-release-version.sh" android v1.9.2-rc.2
assert_rejected bash "$scripts/mobile-release-version.sh" ios v1.9.2

# A partial iOS publish can resume only for the commit that owns its tag.
assert_output $'tag=ios-v1.9.3\nversion=v1.9.3\nbuild=1090399' \
  bash "$scripts/mobile-release-version.sh" ios v1.9.3
git -c user.name=Test -c user.email=test@example.invalid commit --quiet --allow-empty -m changed
assert_rejected bash "$scripts/mobile-release-version.sh" ios v1.9.3
assert_rejected bash "$scripts/mobile-release-version.sh" android v1.9.2-rc.2
