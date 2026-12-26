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
PACKAGE=com.aistudio.glassbrowser.kxmpzq.webkit
run_test() {
  # Each instrumentation invocation starts a fresh process. The cold-start
  # test must not inherit EngineRuntime.nativeReady from another test.
  adb shell am force-stop "$PACKAGE"
  local status=0
  timeout --kill-after=15s 8m bash gradlew --no-daemon :app:connectedDebugAndroidTest \
    -PglassAbi=x86_64 "-PglassExperimentalGpu=$1" \
    "-Pandroid.testInstrumentationRunnerArguments.class=$2" || status=$?
  sleep 2
  mkdir -p "diagnostics/tests/$3"
  if [ -d app/build/outputs/androidTest-results/connected/debug ]; then
    cp -a app/build/outputs/androidTest-results/connected/debug/. "diagnostics/tests/$3/"
  fi
  return "$status"
}
run_test false com.example.BareWebKitSmokeTest bare
run_test false 'com.example.WebKitStartupSmokeTest#coldStartAndSearchSubmission' cold-start
run_test false 'com.example.WebKitStartupSmokeTest#liveHttpsNavigationWithoutSyntheticHtml' live-https
# Keep experimental GPU tests available, but do not make the compatibility
# build depend on an experimental mode that is intentionally not distributed.
if [ "${GLASS_TEST_EXPERIMENTAL_GPU:-false}" = true ]; then
  run_test true 'com.example.WebKitStartupSmokeTest#coldStartAndSearchSubmission' experimental
fi
# Verify a real keyword search in the same minified release configuration
# that is distributed, not just a debug build or robots.txt.
adb shell am force-stop "$PACKAGE"
release_status=0
timeout --kill-after=15s 8m bash gradlew --no-daemon :app:connectedReleaseAndroidTest \
  -PglassAbi=x86_64 -PglassPreviewSigning=true -PglassExperimentalGpu=false \
  -PglassTestBuildType=release \
  -Pandroid.testInstrumentationRunnerArguments.class=com.example.LiveSearchReleaseSmokeTest || release_status=$?
mkdir -p diagnostics/tests/release-search
if [ -d app/build/outputs/androidTest-results/connected/release ]; then
  cp -a app/build/outputs/androidTest-results/connected/release/. diagnostics/tests/release-search/
fi
if [ "$release_status" -ne 0 ]; then exit "$release_status"; fi
sleep 3
collect
# Catch auxiliary process native crashes even when instrumentation says PASS.
if grep -E 'Fatal signal [0-9]+.*\(:WPE(Web|Network)Process[0-9]*\)' diagnostics/logcat.txt; then
  echo "WebKit auxiliary process native crash detected" >&2
  exit 1
fi
if grep -E 'Fatal signal [0-9]+.*\((com\.aistudio\.glassbrowser\.kxmpzq\.webkit|\.kxmpzq\.webkit)\)' diagnostics/logcat.txt; then
  echo "Browser main process native crash detected" >&2
  exit 1
fi
if grep -E 'ANR in com\.aistudio\.glassbrowser\.kxmpzq\.webkit' diagnostics/logcat.txt; then
  echo "Browser ANR detected" >&2
  exit 1
fi
