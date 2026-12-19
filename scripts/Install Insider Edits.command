#!/bin/bash
# Double-click in Finder on the Mac that built Insider Edits.
set -eu
cd "$(dirname "$0")/.."
adb="${ANDROID_HOME:-$PWD/.tools/android-sdk}/platform-tools/adb"
apk=app/build/outputs/apk/debug/app-debug.apk
package=dev.btcpp.insideredits
if [[ ! -x "$adb" ]]; then adb="$PWD/.tools/android-sdk/platform-tools/adb"; fi
if [[ ! -x "$adb" || ! -f "$apk" ]]; then
    echo "The Android platform tools or Insider Edits APK are missing. See the build steps in README.md."
    exit 1
fi

echo "Unlock your Supernote and enable Settings → Security & Privacy → Sideloading."
echo "Keep it connected by USB. Approve this Mac on the Supernote if prompted."
"$adb" start-server
for ((tries=0; tries<60; tries++)); do
    if [[ "$("$adb" -d get-state 2>/dev/null)" == device ]]; then break; fi
    sleep 1
done
if ! serial=$("$adb" -d get-serialno); then
    echo "Connect only the Supernote, check Sideloading, then reconnect the USB cable and try again."
    exit 1
fi
model=$("$adb" -s "$serial" shell getprop ro.product.model | tr -d '\r')
brand=$("$adb" -s "$serial" shell getprop ro.product.manufacturer | tr -d '\r')
shopt -s nocasematch
if [[ ! "$brand $model" =~ supernote|ratta|nomad|manta|a[56]x2 ]]; then
    echo "The device identifies itself as $brand $model."
    read -r -p "Is this your Supernote? [y/N] " answer
    [[ "$answer" == y ]] || exit 1
fi
if ! "$adb" -s "$serial" shell pm path "$package" 2>/dev/null | grep -q '^package:' &&
    "$adb" -s "$serial" shell pm path dev.btcpp.notedita 2>/dev/null | grep -q '^package:'; then
    echo "This installs a separate app. Pair the new app to download your server drafts."
    echo "Keep the old app until you have saved your writing and sent or exported pending reviews."
fi
echo "Installing Insider Edits on ${model}…"
"$adb" -s "$serial" install -r "$apk"
echo "Insider Edits installed. Opening the app…"
"$adb" -s "$serial" shell am start -n "$package/.MainActivity"
