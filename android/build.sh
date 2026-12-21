#!/bin/bash
# Builds the dummy app for practicing with Phonescope: build/phonescope-practice.apk. Requires JDK and Android SDK.
# ./build.sh --install  build, install on the connected phone and launch
# ./build.sh --release  build signed with the permanent release key (for phonescope.app)
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
platform=$(ls -d "$sdk"/platforms/android-* | sort -V | tail -1)
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
api=${platform##*android-}
out=build
rm -rf "$out" && mkdir -p "$out/classes"

"$tools/aapt2" compile --dir res -o "$out/res.zip"
"$tools/aapt2" link -I "$platform/android.jar" --manifest AndroidManifest.xml \
  --min-sdk-version 24 --target-sdk-version "$api" --version-code 2 --version-name 1.1 \
  -o "$out/unsigned.apk" "$out/res.zip"
javac -nowarn --release 11 -cp "$platform/android.jar" -d "$out/classes" $(find src -name '*.java')
"$tools/d8" --release --min-api 24 --lib "$platform/android.jar" --output "$out" $(find "$out/classes" -name '*.class')
(cd "$out" && zip -q unsigned.apk classes.dex)
"$tools/zipalign" -f -p 4 "$out/unsigned.apk" "$out/aligned.apk"

if [ "${1:-}" = "--release" ]; then
  # The permanent key: every release must be signed with it, or it won't install over the previous one.
  # Its password is in the macOS keychain (service phonescope-practice-release); back up both.
  ks=${PRACTICE_KEYSTORE:-$HOME/.android/phonescope-practice-release.jks}
  pass=$(security find-generic-password -s phonescope-practice-release -a keystore -w)
  "$tools/apksigner" sign --ks "$ks" --ks-pass "pass:$pass" --key-pass "pass:$pass" --ks-key-alias practice \
    --out "$out/phonescope-practice.apk" "$out/aligned.apk"
  echo "$PWD/$out/phonescope-practice.apk"
  exit 0
fi

ks=$HOME/.android/debug.keystore
if [ ! -f "$ks" ]; then
  mkdir -p "$(dirname "$ks")"
  keytool -genkeypair -keystore "$ks" -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi
"$tools/apksigner" sign --ks "$ks" --ks-pass pass:android --key-pass pass:android \
  --out "$out/phonescope-practice.apk" "$out/aligned.apk"
echo "$PWD/$out/phonescope-practice.apk"

if [ "${1:-}" = "--install" ]; then
  adb install -r "$out/phonescope-practice.apk"
  adb shell am start -n app.phonescope.practice/.MainActivity
fi
