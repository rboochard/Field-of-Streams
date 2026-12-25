#!/usr/bin/env bash
# Build Field of Streams without Gradle or Android Studio.
# Needs: JDK 17 or 21, Android SDK Platform 36, Android SDK Build-Tools 36.0.0.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$HERE"

# ---------------------------------------------------------------------------
# Locate the Android SDK.
# ---------------------------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -n "${LOCALAPPDATA:-}" ] && command -v cygpath >/dev/null 2>&1; then
  SDK="$(cygpath -u "$LOCALAPPDATA")/Android/Sdk"
fi
if [ -z "$SDK" ]; then
  for candidate in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" "$HOME/AppData/Local/Android/Sdk"; do
    if [ -d "$candidate" ]; then SDK="$candidate"; break; fi
  done
fi
if [ ! -d "$SDK/platforms/android-36" ]; then
  echo "ERROR: Android SDK Platform 36 was not found under ANDROID_HOME=$SDK" >&2
  exit 1
fi
ANDROID_JAR="$SDK/platforms/android-36/android.jar"

BUILD_TOOLS=""
for candidate in "$SDK/build-tools/36.0.0" "$SDK/build-tools/36.1.0" "$SDK/build-tools/36.1.0-rc1"; do
  if [ -f "$candidate/aapt2" ] || [ -f "$candidate/aapt2.exe" ]; then
    BUILD_TOOLS="$candidate"
    break
  fi
done
if [ -z "$BUILD_TOOLS" ]; then
  echo "ERROR: Android Build-Tools 36.x were not found under $SDK/build-tools" >&2
  exit 1
fi

exe() {
  if [ -f "$1.exe" ]; then echo "$1.exe"; else echo "$1"; fi
}
AAPT2="$(exe "$BUILD_TOOLS/aapt2")"
ZIPALIGN="$(exe "$BUILD_TOOLS/zipalign")"

# ---------------------------------------------------------------------------
# Locate a JDK (17 or 21). The Android Studio JBR is used only when it is 17/21.
# ---------------------------------------------------------------------------
jdk_major() {
  "$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -n 1
}

JDK=""
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  major="$(jdk_major "$JAVA_HOME")"
  if [ "$major" = "17" ] || [ "$major" = "21" ]; then JDK="$JAVA_HOME"; fi
fi
if [ -z "$JDK" ]; then
  for candidate in "$HOME"/.gradle/jdks/*17* "$HOME"/.gradle/jdks/*21* \
      "/c/Program Files/Android/Android Studio/jbr" \
      "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
    if [ -x "$candidate/bin/javac" ]; then
      major="$(jdk_major "$candidate")"
      if [ "$major" = "17" ] || [ "$major" = "21" ]; then JDK="$candidate"; break; fi
    fi
  done
fi
if [ -z "$JDK" ]; then
  echo "ERROR: Install JDK 17 or 21 and set JAVA_HOME. JDK 25 is not supported by this script." >&2
  exit 1
fi

JAVA="$JDK/bin/java"
JAVAC="$JDK/bin/javac"
JAR="$JDK/bin/jar"
KEYTOOL="$JDK/bin/keytool"
D8_JAR="$BUILD_TOOLS/lib/d8.jar"
APKSIGNER_JAR="$BUILD_TOOLS/lib/apksigner.jar"

echo "Android SDK:   $SDK"
echo "Build-Tools:   $BUILD_TOOLS"
echo "JDK:           $JDK ($(jdk_major "$JDK"))"

# Keep Windows command-line limits in mind: use short relative paths below.
rm -rf build
mkdir -p build/res build/gen build/classes build/dex dist signing

# ---------------------------------------------------------------------------
# 1. Compile resources and link the APK skeleton.
# ---------------------------------------------------------------------------
"$AAPT2" compile --dir app/src/main/res -o build/res.zip
"$AAPT2" link \
  -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 26 \
  --target-sdk-version 36 \
  --version-code 53 \
  --version-name 1.44.0 \
  build/res.zip

# ---------------------------------------------------------------------------
# 2. Compile Java and convert it to DEX.
# ---------------------------------------------------------------------------
find app/src/main/java build/gen -name '*.java' > build/sources.txt
# --release 8 uses the JDK's Java 8 signatures (including lambda support) and
# takes the Android framework classes from android.jar on the classpath.
"$JAVAC" -encoding UTF-8 --release 8 -Xlint:-options \
  -classpath "$ANDROID_JAR" \
  -d build/classes \
  @build/sources.txt

"$JAR" cf build/classes.jar -C build/classes .
"$JAVA" -cp "$D8_JAR" com.android.tools.r8.D8 \
  --release --min-api 26 --lib "$ANDROID_JAR" \
  --output build/dex build/classes.jar
"$JAR" --update --file build/unsigned.apk -C build/dex classes.dex

# ---------------------------------------------------------------------------
# 3. Align and sign with a local key. Keep signing/streamfinder.keystore to
#    install future builds as updates over this one.
# ---------------------------------------------------------------------------
"$ZIPALIGN" -f 4 build/unsigned.apk build/aligned.apk

KEYSTORE="signing/streamfinder.keystore"
STORE_PASS="streamfinder-local"
if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair \
    -keystore "$KEYSTORE" -alias streamfinder \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$STORE_PASS" -keypass "$STORE_PASS" \
    -dname "CN=StreamFinder, OU=Personal, O=StreamFinder, L=Local, ST=Local, C=US" >/dev/null
fi

OUT="dist/FieldOfStreams-1.44.0.apk"
"$JAVA" -jar "$APKSIGNER_JAR" sign \
  --ks "$KEYSTORE" --ks-key-alias streamfinder \
  --ks-pass "pass:$STORE_PASS" --key-pass "pass:$STORE_PASS" \
  --out "$OUT" build/aligned.apk
rm -f dist/*.idsig dist/StreamFinder*.apk
cp "$OUT" dist/FieldOfStreams.apk

# ---------------------------------------------------------------------------
# 4. Verify the result.
# ---------------------------------------------------------------------------
"$JAVA" -jar "$APKSIGNER_JAR" verify --verbose "$OUT" | sed -n '1,12p'
"$AAPT2" dump badging "$OUT" | sed -n '1,16p'
echo
echo "APK ready: $HERE/$OUT"
