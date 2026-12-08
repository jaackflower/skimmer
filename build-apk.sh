#!/bin/sh
# Builds Skimmer.apk with the Android SDK's own tools (no Gradle needed).
# Output: app/build/direct/Skimmer.apk, also copied to app/Skimmer.apk.
set -eu

HERE="$(cd "$(dirname "$0")" && pwd)"
MAIN="$HERE/src/main"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)"
ANDROID_JAR="$PLATFORM/android.jar"
STUDIO_JDK="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if [ -z "${JAVA_HOME:-}" ] && [ -x "$STUDIO_JDK/bin/javac" ]; then JAVA_HOME="$STUDIO_JDK"; fi
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

OUT="$HERE/build/direct"
rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "== resources"
# The Gradle-style manifest leaves the package name to build.gradle.kts; add it for aapt2.
sed 's|<manifest |<manifest package="com.skimmerkeyboard" |' "$MAIN/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
"$BT/aapt2" compile --dir "$MAIN/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 34 --version-code 11 --version-name 1.10 \
  -A "$MAIN/assets" --no-compress-regex '\.(png|txt|tsv)$' "$OUT/res.zip"

echo "== java"
find "$MAIN/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$ANDROID_JAR:$BT/core-lambda-stubs.jar" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== dex"
"$BT/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "== package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# Signed with the private release key when ~/.android/skimmer-release.properties is there (see build.gradle.kts),
# otherwise with Android's standard debug key.
PROPS="${SKIMMER_SIGNING:-$HOME/.android/skimmer-release.properties}"
if [ -f "$PROPS" ]; then
  prop() { sed -n "s/^$1=//p" "$PROPS"; }
  KEY="$(prop storeFile)" ALIAS="$(prop keyAlias)" STOREPASS="$(prop storePassword)" KEYPASS="$(prop keyPassword)"
  echo "== signing with the release key"
else
  KEY="$HOME/.android/debug.keystore" ALIAS=androiddebugkey STOREPASS=android KEYPASS=android
  if [ ! -f "$KEY" ]; then
    mkdir -p "$HOME/.android"
    keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias androiddebugkey \
      -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
  fi
  echo "== signing with the debug key (no release key found)"
fi
export STOREPASS KEYPASS
"$BT/apksigner" sign --ks "$KEY" --ks-key-alias "$ALIAS" --ks-pass env:STOREPASS --key-pass env:KEYPASS \
  --out "$OUT/Skimmer.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify "$OUT/Skimmer.apk"
cp "$OUT/Skimmer.apk" "$HERE/Skimmer.apk"
ls -la "$OUT/Skimmer.apk"
echo "built $OUT/Skimmer.apk"
