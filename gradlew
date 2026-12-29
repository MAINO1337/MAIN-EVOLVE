#!/usr/bin/env sh
set -eu
VERSION=9.8.1
SHA256=dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/maino-evolve/gradle-$VERSION"
BIN="$BASE/gradle-$VERSION/bin/gradle"
if [ ! -x "$BIN" ]; then
 mkdir -p "$BASE"
 ARCHIVE="$BASE/gradle-$VERSION-bin.zip"
 command -v curl >/dev/null 2>&1 || { echo 'curl is required to bootstrap Gradle' >&2; exit 1; }
 command -v unzip >/dev/null 2>&1 || { echo 'unzip is required to bootstrap Gradle' >&2; exit 1; }
 command -v sha256sum >/dev/null 2>&1 || { echo 'sha256sum is required to verify the Gradle distribution' >&2; exit 1; }
 curl -fL "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip" -o "$ARCHIVE"
 if ! printf '%s  %s\n' "$SHA256" "$ARCHIVE" | sha256sum --check --status; then
   rm -f "$ARCHIVE"
   echo 'Gradle distribution SHA-256 mismatch; refusing to execute unverified Gradle.' >&2
   exit 1
 fi
 unzip -q -o "$ARCHIVE" -d "$BASE"
 rm -f "$ARCHIVE"
fi
exec "$BIN" "$@"
