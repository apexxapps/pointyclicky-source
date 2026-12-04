#!/bin/bash
# The only way ScummVMKit/lib/android is built: the Android twin of
# tools/build-scummvmkit.sh, from the same tree. That script's --tree-only makes
# it (a pristine ScummVM v2026.4.0, every ScummVMKit/patches/*.patch in its
# PATCHES order, the room adapters), then build-deps.sh android, then
# ScummVMKit/build-lib-android.sh, checked, and copied into ScummVMKit/lib/android
# (the archive and its config.h), with ScummVM's own Java glue (the patched tree's
# org.scummvm.scummvm classes the native side calls) into android/engine.
#
#   tools/build-scummvmkit-android.sh [work-dir]     # ~20 min
#
# work-dir must not exist (default ~/Developer/pointyclicky-build/android-kit-<date>).
# Never build from ~/Developer/pointyclicky-build/scummvm.
#
#   DEPS_ROOT  codecs + Oboe from `build-deps.sh android`, as <root>/android
#              (default: built fresh into the work dir)
#   ANDROID_NDK_ROOT  default: the SDK's NDK r29 (16 KB pages: Play's rule)
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
KIT=$ROOT/ScummVMKit
BUILD_ROOT=$HOME/Developer/pointyclicky-build
WORK=${1:-$BUILD_ROOT/android-kit-$(date +%Y%m%d-%H%M%S)}
export ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}
export ANDROID_NDK_ROOT=${ANDROID_NDK_ROOT:-$ANDROID_SDK_ROOT/ndk/29.0.14206865}
die() { echo "build-scummvmkit-android: $*" >&2; exit 1; }

# 1. The one tree (fresh, every patch, the rooms): the iOS script's own steps.
"$ROOT/tools/build-scummvmkit.sh" --tree-only "$WORK"
WORK=$(cd "$WORK" && pwd)
SRC=$WORK/scummvm

# 2. Codecs and Oboe.
if [ -z "${DEPS_ROOT:-}" ]; then
  "$KIT/build-deps.sh" android "$WORK" > "$WORK/deps-android.log" 2>&1 || die "build-deps.sh android failed (see $WORK/deps-android.log)"
  DEPS_ROOT=$WORK/deps
fi
[ -f "$DEPS_ROOT/android/lib/liboboe.a" ] || die "no Android deps in $DEPS_ROOT/android"

# 3. The archive, into the work dir first.
echo "building android (log: $WORK/lib-android.log)"
DEPS=$DEPS_ROOT/android "$KIT/build-lib-android.sh" "$SRC" "$WORK/build-android" "$WORK/out" > "$WORK/lib-android.log" 2>&1 \
  || { tail -30 "$WORK/lib-android.log" >&2; die "build-lib-android.sh failed (see $WORK/lib-android.log)"; }
LIB=$WORK/out/libscummvm-android-arm64.a

# 4. The guards: the iOS ones that apply, and Android's own.
NM=$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-nm
syms=$("$NM" -A "$LIB" 2>/dev/null || true)
grep -q 'pt_state.o:.*instantiateScummFile' <<<"$syms" || die "pt_state.o does not reference instantiateScummFile"
grep -q 'hotspotman.o:' <<<"$syms" || die "no Grim Mouse (hotspotman.o)"
grep -q 'jni-android.o:.*T JNI_OnLoad' <<<"$syms" || die "jni-android.o has no JNI_OnLoad"
grep -qE ':android\.o: +[0-9a-f]+ [BD] android_hosted$' <<<"$syms" || die "no hosted mode (android_hosted): android_*.patch missing"
grep -qE 'main\.o: +[0-9a-f]+ [BDS] pt_launcherRefused$' <<<"$syms" || die "no pt_launcherRefused (base_main_no_launcher.patch: the launcher is never shown)"
grep -q ':ios7_[^:]*\.o:' <<<"$syms" && die "an ios7_ object in the Android archive"

# 5. Into the kit, and the Java glue into :engine.
mkdir -p "$KIT/lib/android"
cp "$LIB" "$WORK/out/config.h" "$KIT/lib/android/"
# The backend's touch controls load their picture at start, even hidden (hosted).
cp "$SRC/dists/android/gamepad.svg" "$KIT/lib/android/"
JAVA_SRC=$SRC/backends/platform/android/org/scummvm/scummvm
JAVA_DST=$ROOT/android/engine/src/main/java/org/scummvm/scummvm
mkdir -p "$JAVA_DST/net"
for f in ScummVM CompatHelpers SAFFSTree; do cp "$JAVA_SRC/$f.java" "$JAVA_DST/"; done
cp "$JAVA_SRC"/net/*.java "$JAVA_DST/net/"
ls -la "$KIT/lib/android"
echo "done: $WORK"
