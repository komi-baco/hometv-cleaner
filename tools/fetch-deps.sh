#!/usr/bin/env bash
# Downloads the jars the build needs (dadb + okio + kotlin-stdlib + annotations).
# Tries two Maven Central hostnames and retries: CI runners occasionally get 429.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
lib="$root/tools/lib"
mkdir -p "$lib"

hosts=(
  "https://repo1.maven.org/maven2"
  "https://repo.maven.apache.org/maven2"
)
paths=(
  "dev/mobile/dadb/1.2.10/dadb-1.2.10.jar"
  "com/squareup/okio/okio/2.10.0/okio-2.10.0.jar"
  "org/jetbrains/kotlin/kotlin-stdlib/2.0.21/kotlin-stdlib-2.0.21.jar"
  "org/jetbrains/annotations/13.0/annotations-13.0.jar"
)

for p in "${paths[@]}"; do
  f="$lib/$(basename "$p")"
  if [ -f "$f" ]; then
    echo "already: $f"
    continue
  fi
  ok=0
  for h in "${hosts[@]}"; do
    if curl -fsSL --retry 6 --retry-all-errors --retry-delay 3 \
        -A "hometv-cleaner" -o "$f" "$h/$p"; then
      echo "downloaded: $f ($h)"
      ok=1
      break
    fi
    rm -f "$f"
    echo "retry with another host: $p"
  done
  [ "$ok" = "1" ] || { echo "failed to download: $p"; exit 1; }
done
