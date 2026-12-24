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
# Install the exact local packages from the dependency job, never silently
# fall back to a stock AAR or download an unpinned engine.
DEPS="$ROOT/native-deps/$ABI"
test -s "$DEPS/wpewebkit-android-$ARCH-2.50.6.tar.xz"
test -s "$DEPS/wpewebkit-android-$ARCH-2.50.6-runtime.tar.xz"
python3 - "$UP" "$DEPS" "$ARCH" <<'PY'
import importlib.util, pathlib, shutil, sys
up, deps = map(pathlib.Path, sys.argv[1:3])
arch = sys.argv[3]
spec = importlib.util.spec_from_file_location("wpe_bootstrap", up / "tools/scripts/bootstrap.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
boot = module.Bootstrap({"arch": arch, "version": "2.50.6"})
boot.ensure_script_deps()
dest = pathlib.Path(boot._project_build_dir)
dest.mkdir(parents=True, exist_ok=True)
for filename in (f"wpewebkit-android-{arch}-2.50.6.tar.xz",
                 f"wpewebkit-android-{arch}-2.50.6-runtime.tar.xz"):
    shutil.copyfile(deps / filename, dest / filename)
boot.extract_deps("2.50.6")
boot.install_deps()
PY
# Use the upstream build, but don't install repository QA hooks in CI.
# Their pip installation is not part of compiling the Android library.

python3 "$ROOT/scripts/patch_gpu_wrapper.py" "$UP"
# Retain the upstream native dependency ABI, Java API, generated service
# manifest, and all codecs. Only the Android wrapper is rebuilt.
(cd "$UP" && bash gradlew --no-daemon :wpeview:assembleRelease -x installGitHook -x installQATools)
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
