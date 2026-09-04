#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ "$(uname)" == Darwin ]]; then
  export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
  export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
fi
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK directory}"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
avd="${1:-LazarusApi36}"
serial="${ANDROID_SERIAL:-$(adb devices | awk '/^emulator-.*device$/ {print $1; exit}')}"
if [[ -z "$serial" ]]; then
  if ! emulator -list-avds | grep -Fxq "$avd"; then
    echo "No AVD named $avd. Create one in Android Studio, then run: $0 <avd-name>" >&2
    exit 1
  fi
  nohup emulator -avd "$avd" > "${TMPDIR:-/tmp}/lazarus-emulator.log" 2>&1 < /dev/null &
  for _ in {1..90}; do
    serial="$(adb devices | awk '/^emulator-.*device$/ {print $1; exit}')"
    [[ -n "$serial" ]] && break
    sleep 2
  done
fi
: "${serial:?The emulator did not start. Check the emulator log.}"
booted=false
for _ in {1..90}; do
  if [[ "$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
    booted=true
    break
  fi
  sleep 2
done
if [[ "$booted" != true ]]; then echo "Android did not finish booting." >&2; exit 1; fi
./gradlew assembleDebug
adb -s "$serial" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$serial" shell am start -n com.lazarus.training.debug/com.lazarus.training.MainActivity
