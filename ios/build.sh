#!/bin/bash
# Builds the dummy iOS app for testing Phonescope (the iPhone twin of ../android/).
#   ./build.sh                     build, install and launch on the booted simulator
#   TEAM=<team id> ./build.sh --device
#                                  build, sign with your Apple Development certificate and install on the
#                                  iPhone on the cable. Xcode must know your Apple account (Settings → Accounts).
# Extra arguments after "--" go to the app, e.g. ./build.sh -- -action products
set -euo pipefail
cd "$(dirname "$0")"
mode="${1:-}"
args=()
if [ "$mode" = "--" ]; then mode=""; shift; args=("$@"); elif [ "${2:-}" = "--" ]; then shift 2; args=("$@"); fi

if [ "$mode" = "--device" ]; then
  : "${TEAM:?set TEAM to your Apple Developer team id, e.g. TEAM=ABCDE12345 ./build.sh --device}"
  # The iPhone on the cable: its CoreDevice id for installing, its UDID for building (and registering it with
  # the team the first time, so a development profile can include it)
  json="$(mktemp)"
  xcrun devicectl list devices --json-output "$json" > /dev/null
  read -r device udid < <(python3 - "$json" <<'PY'
import json, sys
for d in json.load(open(sys.argv[1]))["result"]["devices"]:
    hw = d.get("hardwareProperties", {})
    if hw.get("platform") == "iOS" and d.get("connectionProperties", {}).get("transportType") == "wired":
        print(d["identifier"], hw["udid"])
        break
PY
)
  rm -f "$json"
  [ -n "${device:-}" ] || { echo "No iPhone on the cable" >&2; exit 1; }
  xcodebuild -project PhonescopePractice.xcodeproj -scheme PhonescopePractice -configuration Debug -destination "id=$udid" \
    -derivedDataPath build -allowProvisioningUpdates -allowProvisioningDeviceRegistration DEVELOPMENT_TEAM="$TEAM" \
    build -quiet
  app="build/Build/Products/Debug-iphoneos/PhonescopePractice.app"
  xcrun devicectl device install app --device "$device" "$app"
  xcrun devicectl device process launch --device "$device" app.phonescope.practice ${args[@]+"${args[@]}"}
else
  xcodebuild -project PhonescopePractice.xcodeproj -scheme PhonescopePractice -configuration Debug -destination "generic/platform=iOS Simulator" \
    -derivedDataPath build CODE_SIGNING_ALLOWED=NO build -quiet
  app="build/Build/Products/Debug-iphonesimulator/PhonescopePractice.app"
  xcrun simctl install booted "$app"
  xcrun simctl terminate booted app.phonescope.practice 2>/dev/null || true
  xcrun simctl launch booted app.phonescope.practice ${args[@]+"${args[@]}"}
fi
