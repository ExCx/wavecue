#!/bin/sh
# Runs the instrumented suite, retrying once because the API 34 emulator can
# intermittently lose the SAF folder grant or put an ANR dialog over the UI.
# A genuine test failure fails both runs.

set +e

run_tests() {
  ./gradlew connectedDebugAndroidTest \
    --stacktrace --console=plain --no-build-cache --no-configuration-cache \
    -Dorg.gradle.caching=false -Dorg.gradle.configuration-cache=false \
    -Dorg.gradle.daemon=false --max-workers=1
}

run_tests > build/connected.log 2>&1
status=$?

if [ "$status" -ne 0 ]; then
  echo "Instrumented run failed (exit $status); retrying once..."
  run_tests > build/connected-retry.log 2>&1
  status=$?
  tail -120 build/connected-retry.log
fi

tail -120 build/connected.log
exit "$status"
