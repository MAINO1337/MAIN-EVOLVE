#!/usr/bin/env bash
set -euo pipefail

# Hash only tracked source and build/test configuration. This deliberately
# excludes generated app/build outputs so lookup and post-test recording match.
git ls-files -z -- \
  'app/**' \
  'gradle/**' \
  'gradlew*' \
  '*.gradle*' \
  '*.properties' \
  'settings.gradle*' \
  'buildSrc/**' \
  'build-logic/**' \
  'scripts/**' \
  '.github/workflows/android-ci.yml' \
  '.github/workflows/branch-ci.yml' \
  '.github/workflows/pr-android-instrumentation.yml' \
  '.github/actions/**' \
  | xargs -0 -r sha256sum \
  | sha256sum \
  | awk '{print $1}'
