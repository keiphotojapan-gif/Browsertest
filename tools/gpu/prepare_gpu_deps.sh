#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ABI="$1"
case "$ABI" in
  arm64-v8a) ARCH=arm64 ;;
  x86_64) ARCH=x86_64 ;;
  *) echo "Unsupported ABI: $ABI" >&2; exit 2 ;;
esac
VERSION=2.50.6
CERBERO_REV=18507b1a950111fe989faeb5730075452ae5426f
OUT="$ROOT/native-deps/$ABI"
mkdir -p "$OUT"
DEV="wpewebkit-android-$ARCH-$VERSION.tar.xz"
RUN="wpewebkit-android-$ARCH-$VERSION-runtime.tar.xz"
valid() {
  test -s "$OUT/$DEV" && test -s "$OUT/$RUN" &&
    xz -t "$OUT/$DEV" "$OUT/$RUN"
}
if valid; then
  echo "Using verified cached $VERSION packages ($ABI)"
  exit 0
fi
rm -f "$OUT/$DEV" "$OUT/$RUN" "$OUT/"*.part
BASE="https://wpewebkit.org/android/bootstrap/$VERSION"
download() {
  curl --fail --location --retry 2 --connect-timeout 20 --max-time 1200 \
    --output "$OUT/$1.part" "$BASE/$1" &&
    mv "$OUT/$1.part" "$OUT/$1"
}
if download "$DEV" && download "$RUN" && valid; then
  echo "Using official bootstrap archives"
else
  echo "::warning::Official bootstrap archives unavailable. Building the pinned 2.50.6 Cerbero release from source."
  rm -f "$OUT/$DEV" "$OUT/$RUN" "$OUT/"*.part
  CERB="$ROOT/.cerbero-$ABI"
  git init "$CERB"
  git -C "$CERB" remote add origin https://github.com/Igalia/wpe-android-cerbero.git
  git -C "$CERB" fetch --depth 1 origin "$CERBERO_REV"
  git -C "$CERB" checkout --detach FETCH_HEAD
  test "$(git -C "$CERB" rev-parse HEAD)" = "$CERBERO_REV"
  grep -Eq "^[[:space:]]*version = '2\.50\.6'" "$CERB/recipes/wpewebkit.recipe"
  grep -Eq "^[[:space:]]*version = '2\.50\.6'" "$CERB/packages/wpewebkit.package"
  sudo apt-get update -qq
  sudo apt-get install -y python3-distro python3-venv python3-setuptools ruby unifdef xz-utils
  CFG="config/cross-android-$ARCH.cbc"
  CFG="$(printf '%s' "$CFG" | sed 's/x86_64/x86-64/g')"
  (
    cd "$CERB"
    cat > local.cbc <<EOF
import os
home_dir = "$ROOT/.cerbero-build-$ABI"
local_sources = "$ROOT/.cerbero-sources-$ABI"
use_ccache = False
num_of_cpus = min(4, max(1, os.cpu_count() or 1))
EOF
    ./cerbero-uninstalled -t -c local.cbc -c "$CFG" bootstrap -y --system yes --toolchains yes --build-tools yes
    ./cerbero-uninstalled -t -c local.cbc -c "$CFG" package -o "$OUT" -f wpewebkit
  )
  valid
fi
(
  cd "$OUT"
  sha256sum "$DEV" "$RUN" > sha256.txt
  printf 'Version: %s\nCerbero fallback revision: %s\nABI: %s\n' "$VERSION" "$CERBERO_REV" "$ABI" > source-version.txt
)
echo "Verified WPE $VERSION development and runtime packages: $ABI"
