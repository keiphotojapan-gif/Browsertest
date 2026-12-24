#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ABI="$1"
case "$ABI" in
  arm64-v8a) ARCH=arm64 ;;
  x86_64) ARCH=x86_64 ;;
  *) echo "Unsupported ABI: $ABI" >&2; exit 2 ;;
esac
UP="$ROOT/.wpe-gpu-$ABI"
REV=1a8e367ff6a20b65eeb33e9a547f3ccf3017fc4d
git clone --depth 1 --branch v0.3.3 https://github.com/Igalia/wpe-android.git "$UP"
test "$(git -C "$UP" rev-parse HEAD)" = "$REV"
(cd "$UP" && python3 tools/scripts/bootstrap.py --arch "$ARCH" --version 2.50.6)
python3 "$ROOT/scripts/patch_gpu_wrapper.py" "$UP"
# Retain the upstream native dependency ABI, Java API, generated service
# manifest, and all codecs. Only the Android wrapper is rebuilt.
(cd "$UP" && bash gradlew --no-daemon :wpeview:assembleRelease)
AAR="$UP/wpeview/build/outputs/aar/wpeview-release.aar"
test -s "$AAR"
OUT="$ROOT/native-output/$ABI"
mkdir -p "$OUT"
cp "$AAR" "$OUT/wpeview-gpu.aar"
python3 - "$OUT/wpeview-gpu.aar" "$ABI" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    names=set(z.namelist())
    assert "classes.jar" in names
    assert f"jni/{sys.argv[2]}/libWPEAndroidRuntime.so" in names
    assert any(x.startswith(f"jni/{sys.argv[2]}/libWPEWebKit") for x in names)
    assert z.testzip() is None
PY
# Include the modified LGPL wrapper sources and notices, alongside the
# exact upstream source revision and the bootstrap version.
git -C "$UP" diff > "$OUT/upstream-wrapper.patch"
cp "$UP/LICENSE.md" "$OUT/WPE-LICENSE.md"
cp "$ROOT/native/glass/GpuFrameTap."{cpp,h} "$OUT/"
printf 'WPE Android: %s\nWPE WebKit: 2.50.6\nABI: %s\n' "$REV" "$ABI" > "$OUT/source-version.txt"
sha256sum "$OUT/wpeview-gpu.aar" > "$OUT/sha256.txt"
