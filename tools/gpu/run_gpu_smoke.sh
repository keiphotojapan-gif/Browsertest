#!/usr/bin/env bash
set -euo pipefail
mkdir -p diagnostics
collect() {
  timeout 20s adb logcat -d -v threadtime > diagnostics/logcat.txt 2>&1 || true
  timeout 20s adb shell dumpsys activity exit-info com.aistudio.glassbrowser.kxmpzq.webkit > diagnostics/exit-info.txt 2>&1 || true
  timeout 20s adb shell dumpsys meminfo com.aistudio.glassbrowser.kxmpzq.webkit > diagnostics/meminfo.txt 2>&1 || true
  grep -E 'GlassPerf|GlassGpu|GlassWatchdog|GlassProbe' diagnostics/logcat.txt > diagnostics/performance.txt || true
}
trap collect EXIT
APP=$(find emulator-apks -name app-debug.apk -print -quit)
TEST=$(find emulator-apks -name app-debug-androidTest.apk -print -quit)
test -s "$APP"
test -s "$TEST"
timeout 15s adb logcat -c
timeout 120s adb install -r "$APP"
timeout 120s adb install -r "$TEST"
RUNNER=com.aistudio.glassbrowser.kxmpzq.webkit.test/androidx.test.runner.AndroidJUnitRunner
run_test() {
  local cls="$1"
  local log="diagnostics/$cls.txt"
  timeout --kill-after=15s 6m adb shell am instrument -w -r -e class "com.example.$cls" "$RUNNER" | tee "$log"
  grep -Eq '^OK \([1-9][0-9]* tests?\)' "$log"
  if grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' "$log"; then return 1; fi
}
run_test BareWebKitSmokeTest
timeout 15s adb shell am force-stop com.aistudio.glassbrowser.kxmpzq.webkit
run_test WebKitStartupSmokeTest
