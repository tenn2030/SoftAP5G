#!/bin/bash
# Build SoftAP 5G APK without Gradle: ECJ -> d8 -> aapt2 -> zipalign -> apksigner.
# Requirements: JDK 17+ (java/keytool on PATH), Android SDK with build-tools
# and platform android-34. Set ANDROID_SDK_ROOT if the SDK is not in a
# default location. Linux/macOS/WSL.
set -e
cd "$(dirname "$0")"

JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
KEYTOOL="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ]; then
    for d in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk"; do
        if [ -d "$d" ]; then SDK="$d"; break; fi
    done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
    echo "Android SDK not found. Set ANDROID_SDK_ROOT."; exit 1
fi
BT=$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)
BT="${BT%/}"
AJAR="$SDK/platforms/android-34/android.jar"
if [ ! -f "$AJAR" ]; then
    AJAR=$(ls "$SDK"/platforms/*/android.jar | sort -V | tail -1)
fi
echo "SDK: $SDK"
echo "build-tools: $BT"
echo "android.jar: $AJAR"

mkdir -p libs
ECJ=libs/ecj.jar
if [ ! -f "$ECJ" ]; then
    echo "== downloading ECJ =="
    curl -fL -o "$ECJ" \
        https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/3.38.0/ecj-3.38.0.jar
fi
if [ ! -f libs/libxposed-api-102.jar ]; then
    echo "== downloading libxposed API =="
    curl -fL -o libs/libxposed-api.aar \
        https://repo1.maven.org/maven2/io/github/libxposed/api/102.0.0/api-102.0.0.aar
    unzip -p libs/libxposed-api.aar classes.jar > libs/libxposed-api-102.jar
    rm -f libs/libxposed-api.aar
fi
if [ ! -f libs/xposed-api-82.jar ]; then
    echo "== downloading Xposed API =="
    curl -fL -o libs/xposed-api-82.jar \
        https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar
fi

CP="$AJAR:libs/libxposed-api-102.jar:libs/xposed-api-82.jar"
VER=$(grep -o 'versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
OUT="build/SoftAP5G-v$VER.apk"

rm -rf build/classes build/dex
mkdir -p build/classes build/dex

echo "== ECJ =="
"$JAVA" -jar "$ECJ" -1.8 -encoding UTF-8 -cp "$CP" -d build/classes \
    $(find src -name '*.java')
NCLASS=$(find build/classes -name '*.class' | wc -l)
echo "classes: $NCLASS"
if [ "$NCLASS" -lt 10 ]; then echo "BUILD GATE FAIL: too few classes"; exit 1; fi

echo "== d8 =="
"$BT/d8" --lib "$AJAR" --output build/dex $(find build/classes -name '*.class')

echo "== aapt2 =="
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$AJAR" \
    --manifest AndroidManifest.xml -A assets build/res.zip

echo "== package =="
cp build/unsigned.apk build/packed.apk
(cd build/dex && zip -q ../packed.apk classes.dex)
(cd xposed-meta && zip -q -r ../build/packed.apk META-INF)

echo "== align + sign =="
"$BT/zipalign" -f 4 build/packed.apk build/aligned.apk
KS="${KEYSTORE:-}"
if [ -z "$KS" ] && [ -f ./debug.keystore ]; then KS=./debug.keystore; fi
if [ -z "$KS" ]; then
    KS=build/debug.keystore
    if [ ! -f "$KS" ]; then
        echo "generating debug keystore: $KS"
        "$KEYTOOL" -genkeypair -keystore "$KS" -storepass android \
            -alias androiddebugkey -keypass android \
            -dname "CN=Android Debug,O=Android,C=US" \
            -keyalg RSA -keysize 2048 -validity 10000
    fi
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
    --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT"
ls -l "$OUT"
"$BT/aapt2" dump badging "$OUT" | head -5
echo "BUILD OK: $OUT"
