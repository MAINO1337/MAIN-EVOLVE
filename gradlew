#!/usr/bin/env sh
set -eu
VERSION=8.9
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/maino-evolve/gradle-$VERSION"
BIN="$BASE/gradle-$VERSION/bin/gradle"
if [ ! -x "$BIN" ]; then
 mkdir -p "$BASE"
 ARCHIVE="$BASE/gradle-$VERSION-bin.zip"
 command -v curl >/dev/null 2>&1 || { echo 'curl is required to bootstrap Gradle' >&2; exit 1; }
 curl -fL "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip" -o "$ARCHIVE"
 unzip -q -o "$ARCHIVE" -d "$BASE"
 rm -f "$ARCHIVE"
fi
exec "$BIN" "$@"
