#!/usr/bin/env bash
set -eu
mkdir -p "$GITHUB_WORKSPACE/diagnostics"
collect() {
  timeout 20s adb logcat -d -v threadtime > "$GITHUB_WORKSPACE/diagnostics/logcat.txt" 2>&1 || true
  timeout 20s adb shell dumpsys activity exit-info com.aistudio.glassbrowser.kxmpzq.webkit > "$GITHUB_WORKSPACE/diagnostics/exit-info.txt" 2>&1 || true
}
trap collect EXIT
timeout 15s adb logcat -c
cd "$GITHUB_WORKSPACE"
timeout --kill-after=15s 8m bash gradlew --no-daemon :app:connectedDebugAndroidTest -PglassAbi=x86_64 -Pandroid.testInstrumentationRunnerArguments.class=com.example.BareWebKitSmokeTest
timeout --kill-after=15s 8m bash gradlew --no-daemon :app:connectedDebugAndroidTest -PglassAbi=x86_64 -PglassExperimentalGpu=false -Pandroid.testInstrumentationRunnerArguments.class=com.example.WebKitStartupSmokeTest
# Keep the experimental path exercised separately; the distributed APK uses recovery mode.
timeout --kill-after=15s 8m bash gradlew --no-daemon :app:connectedDebugAndroidTest -PglassAbi=x86_64 -PglassExperimentalGpu=true -Pandroid.testInstrumentationRunnerArguments.class=com.example.WebKitStartupSmokeTest
