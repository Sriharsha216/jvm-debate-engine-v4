#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
JAVA_BIN=java
if [ -n "${JAVA_HOME:-}" ]; then JAVA_BIN="$JAVA_HOME/bin/java"; fi
exec "$JAVA_BIN" --enable-preview -Xmx512m -Djvmdebate.threads="${DEBATE_THREADS:-2}" -jar dist/jvm-debate-engine-v4.jar "$@"
