#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ "$(uname)" == Darwin ]]; then
  export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
  export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
fi
# Synthetic configuration and a separate installed application. Never reset the
# normal development app's migrated workouts or contact a live backup service.
export LAZARUS_WORKOS_CLIENT_ID=client_test
export LAZARUS_CLOUD_API_URL=https://backup.example.test
./gradlew -PtestAppSuffix=.uitest.debug testDebugUnitTest connectedDebugAndroidTest lintDebug "$@"
