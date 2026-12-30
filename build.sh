#!/usr/bin/env bash
# Build a locally signed APK. Install Android platform 34 and build-tools 34.0.0 first.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT to the Android SDK directory}"
: "${NEST_KEYSTORE:?Set NEST_KEYSTORE to a private signing keystore path}"
: "${NEST_KEYSTORE_PASSWORD:?Set NEST_KEYSTORE_PASSWORD}"
: "${NEST_KEY_PASSWORD:=$NEST_KEYSTORE_PASSWORD}"
export NEST_KEYSTORE_PASSWORD NEST_KEY_PASSWORD
BT="$ANDROID_SDK_ROOT/build-tools/34.0.0"
ANDROID="$ANDROID_SDK_ROOT/platforms/android-34/android.jar"
mkdir -p build/classes build/dex
# Either a JDK or an Eclipse Java compiler jar supplied by the developer.
if [[ -n "${ECJ_JAR:-}" ]]; then
 java -jar "$ECJ_JAR" -source 8 -target 8 -proc:none -classpath "$ANDROID" -d build/classes $(find src -name '*.java')
else
 javac -source 8 -target 8 -cp "$ANDROID" -d build/classes $(find src -name '*.java')
fi
"$BT/d8" --min-api 26 --lib "$ANDROID" --output build/dex $(find build/classes -name '*.class')
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$ANDROID" --manifest AndroidManifest.xml build/res.zip
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$NEST_KEYSTORE" --ks-key-alias nest --ks-pass env:NEST_KEYSTORE_PASSWORD --key-pass env:NEST_KEY_PASSWORD --out build/NEST-0.2.0.apk build/aligned.apk
"$BT/apksigner" verify --verbose --print-certs build/NEST-0.2.0.apk
"$BT/aapt2" dump badging build/NEST-0.2.0.apk | head -12
