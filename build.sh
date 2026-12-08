#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
BUILD_TOOLS_VERSION="${BUILD_TOOLS_VERSION:-36.0.0}"
ANDROID_PLATFORM="${ANDROID_PLATFORM:-android-35}"

if [[ -z "$SDK_DIR" ]]; then
  echo "Define ANDROID_SDK_ROOT o ANDROID_HOME." >&2
  exit 1
fi

TOOLS_DIR="$SDK_DIR/build-tools/$BUILD_TOOLS_VERSION"
ANDROID_JAR="$SDK_DIR/platforms/$ANDROID_PLATFORM/android.jar"
BUILD_DIR="$PROJECT_DIR/build"
for required in aapt d8 zipalign; do
  if [[ ! -x "$TOOLS_DIR/$required" ]]; then
    echo "Falta $TOOLS_DIR/$required" >&2
    exit 1
  fi
done

if [[ ! -f "$ANDROID_JAR" ]]; then
  echo "No se encontró android.jar en $SDK_DIR/platforms" >&2
  exit 1
fi

rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex"

"$TOOLS_DIR/aapt" package \
  -f \
  -m \
  -J "$BUILD_DIR/gen" \
  -M "$PROJECT_DIR/AndroidManifest.xml" \
  -S "$PROJECT_DIR/res" \
  -I "$ANDROID_JAR"

mapfile -d '' -t sources < <(find "$PROJECT_DIR/src" "$BUILD_DIR/gen" -name '*.java' -print0 | LC_ALL=C sort -z)
javac \
  -encoding UTF-8 \
  -source 8 \
  -target 8 \
  -bootclasspath "$ANDROID_JAR:$TOOLS_DIR/core-lambda-stubs.jar" \
  -d "$BUILD_DIR/classes" \
  "${sources[@]}"

mapfile -d '' -t classes < <(find "$BUILD_DIR/classes" -name '*.class' -print0 | LC_ALL=C sort -z)
"$TOOLS_DIR/d8" \
  --lib "$ANDROID_JAR" \
  --min-api 24 \
  --output "$BUILD_DIR/dex" \
  "${classes[@]}"

"$TOOLS_DIR/aapt" package \
  -f \
  -M "$PROJECT_DIR/AndroidManifest.xml" \
  -S "$PROJECT_DIR/res" \
  -I "$ANDROID_JAR" \
  -F "$BUILD_DIR/unsigned.apk" \
  "$BUILD_DIR/dex"

python3 - "$BUILD_DIR" <<'PYZIP'
import sys, zipfile
from pathlib import Path
d = Path(sys.argv[1])
with zipfile.ZipFile(d/'unsigned.apk') as src, zipfile.ZipFile(d/'canonical.apk','w') as dst:
    for name in sorted(src.namelist()):
        info = zipfile.ZipInfo(name)
        info.compress_type = src.getinfo(name).compress_type
        dst.writestr(info, src.read(name))
PYZIP
"$TOOLS_DIR/zipalign" \
  -f \
  4 \
  "$BUILD_DIR/canonical.apk" \
  "$BUILD_DIR/Collage-v1.16-unsigned.apk"

