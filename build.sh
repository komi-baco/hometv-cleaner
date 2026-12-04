#!/usr/bin/env bash
# Builds the APK without Gradle: aapt2 -> javac(R) -> kotlinc -> d8 -> zipalign -> apksigner
# Usage:  ANDROID_HOME=... bash build.sh
set -euo pipefail

root=$(cd "$(dirname "$0")" && pwd)
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
[ -d "$sdk" ] || { echo "Android SDK not found. Set ANDROID_HOME."; exit 1; }

bt=$(ls -d "$sdk"/build-tools/*/ 2>/dev/null | sort -V | tail -1)
android_jar=$(ls -d "$sdk"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)
[ -n "$bt" ] || { echo "build-tools not found in $sdk"; exit 1; }
[ -n "$android_jar" ] || { echo "platform android.jar not found in $sdk"; exit 1; }
bt=${bt%/}
echo "build-tools: $bt"
echo "android.jar: $android_jar"

lib="$root/tools/lib"
jarlist=(
  "$lib/dadb-1.2.10.jar"
  "$lib/okio-2.10.0.jar"
  "$lib/kotlin-stdlib-2.0.21.jar"
  "$lib/annotations-13.0.jar"
)
for j in "${jarlist[@]}"; do
  [ -f "$j" ] || { echo "missing $j -- run tools/fetch-deps.sh"; exit 1; }
done
cp="$android_jar"
for j in "${jarlist[@]}"; do cp="$cp:$j"; done

kotlinc_bin="${KOTLINC:-kotlinc}"
command -v "$kotlinc_bin" >/dev/null 2>&1 || {
  echo "kotlinc not found. Install Kotlin compiler or set KOTLINC=/path/to/kotlinc"
  exit 1
}

build="$root/build"
rm -rf "$build"
mkdir -p "$build/gen" "$build/rclasses" "$build/ktclasses" "$build/dex"

echo "== aapt2 compile"
"$bt/aapt2" compile --dir "$root/app/src/main/res" -o "$build/res.zip"

echo "== aapt2 link"
"$bt/aapt2" link -o "$build/base.apk" -I "$android_jar" \
  --manifest "$root/app/src/main/AndroidManifest.xml" \
  -R "$build/res.zip" --java "$build/gen" \
  --min-sdk-version 26 --target-sdk-version 34 --auto-add-overlay

echo "== javac (R.java)"
mapfile -t rsrc < <(find "$build/gen" -name '*.java')
javac -encoding UTF-8 -source 8 -target 8 -nowarn -cp "$android_jar" -d "$build/rclasses" "${rsrc[@]}"

echo "== kotlinc"
mapfile -t ksrc < <(find "$root/app/src/main/java" -name '*.kt')
"$kotlinc_bin" -no-stdlib -nowarn -classpath "$cp:$build/rclasses" -d "$build/ktclasses" "${ksrc[@]}"

echo "== d8"
mapfile -t classes < <(find "$build/ktclasses" "$build/rclasses" -name '*.class')
"$bt/d8" --min-api 26 --lib "$android_jar" --output "$build/dex" "${classes[@]}" "${jarlist[@]}"

echo "== package"
(cd "$build/dex" && jar uf "$build/base.apk" classes.dex)

echo "== zipalign"
"$bt/zipalign" -f 4 "$build/base.apk" "$build/aligned.apk"

ks="$root/keystore/debug.keystore"
if [ ! -f "$ks" ]; then
  mkdir -p "$(dirname "$ks")"
  keytool -genkeypair -keystore "$ks" -storepass android -keypass android \
    -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" \
    -keyalg RSA -keysize 2048 -validity 10000
fi

echo "== sign"
mkdir -p "$root/dist"
out="$root/dist/hometv.apk"
"$bt/apksigner" sign --ks "$ks" --ks-pass pass:android --key-pass pass:android \
  --out "$out" "$build/aligned.apk"

echo "== verify"
"$bt/apksigner" verify "$out"
"$bt/aapt2" dump badging "$out" | grep -E 'package:|launchable-activity' || true

launch=$("$bt/aapt2" dump badging "$out" | sed -n "s/.*launchable-activity: name='\([^']*\)'.*/\1/p" | head -1)
[ -n "$launch" ] || { echo "no launchable activity in manifest"; exit 1; }
mkdir -p "$build/dexcheck" && (cd "$build/dexcheck" && unzip -qo "$out" classes.dex)
desc="L$(echo "$launch" | tr '.' '/');"
if ! "$bt/dexdump" -f "$build/dexcheck/classes.dex" | grep -qF "$desc"; then
  echo "activity $launch declared in manifest but missing in classes.dex"; exit 1
fi

echo
echo "APK: $out"
