#!/usr/bin/env bash
# Downloads the jars the build needs (dadb + okio + kotlin-stdlib + annotations).
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
lib="$root/tools/lib"
mkdir -p "$lib"

base=https://repo1.maven.org/maven2
urls=(
  "$base/dev/mobile/dadb/1.2.10/dadb-1.2.10.jar"
  "$base/com/squareup/okio/okio/2.10.0/okio-2.10.0.jar"
  "$base/org/jetbrains/kotlin/kotlin-stdlib/2.0.21/kotlin-stdlib-2.0.21.jar"
  "$base/org/jetbrains/annotations/13.0/annotations-13.0.jar"
)

for u in "${urls[@]}"; do
  f="$lib/$(basename "$u")"
  if [ -f "$f" ]; then
    echo "already: $f"
  else
    curl -fL --retry 3 -o "$f" "$u"
    echo "downloaded: $f"
  fi
done
