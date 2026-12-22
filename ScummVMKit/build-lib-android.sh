#!/bin/sh
# Builds libscummvm-android-arm64.a from a patched ScummVM tree: the Android
# twin of build-lib.sh (the same engines, engines.sh; the same configure
# switches), with the NDK's clang for arm64-v8a, API 31 (Twin's minSdk).
#
#   usage: build-lib-android.sh <scummvm-src> <build-dir> [out-dir]
#
# Don't call this by hand for the committed library: tools/build-scummvmkit-android.sh
# makes <scummvm-src> (tools/build-scummvmkit.sh --tree-only: the one tree, every
# patch) and calls this. The codecs and Oboe come from `build-deps.sh android`
# ($DEPS, default <build-dir>/../deps/android) and are folded into the archive,
# so :engine's CMake links one archive (with the bridge and the JNI shell) into
# libscummvm.so, the name ScummVM's Java side loads.
#
# A static archive, not ScummVM's own libscummvm.so: the bridge (ScummVMKit/bridge)
# is compiled with the app's module, as Xcode compiles PTScummVM.mm against the
# iOS archive, so a bridge change never needs a library rebuild.
set -eu
src=$(cd "$1" && pwd); build=$2; out=${3:-$(cd "$(dirname "$0")" && pwd)/lib/android}
deps=${DEPS:-$(dirname "$2")/deps/android}
[ -f "$deps/lib/libFLAC.a" ] && [ -f "$deps/lib/liboboe.a" ] || { echo "no codec libs in $deps - run build-deps.sh android $(dirname "$2") first" >&2; exit 1; }
deps=$(cd "$deps" && pwd)
export ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}
export ANDROID_NDK_ROOT=${ANDROID_NDK_ROOT:-$ANDROID_SDK_ROOT/ndk/29.0.14206865}
export ANDROID_NDK_ANY_VERSION=1          # android_configure.patch: newer than ScummVM's own app pins
toolchain=$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/darwin-x86_64/bin
. "$(cd "$(dirname "$0")" && pwd)/engines.sh"
mkdir -p "$build" "$out"; build=$(cd "$build" && pwd); out=$(cd "$out" && pwd)

cat > "$build/clang++-wrap" <<WRAP
#!/bin/sh
exec $toolchain/clang++ -target aarch64-linux-android31 "\$@"
WRAP
chmod +x "$build/clang++-wrap"

cd "$build"
if [ ! -f config.mk ] || [ "$(cat .engines 2>/dev/null)" != "$ENGINES" ]; then
  enable=""
  for e in $(printf '%s' "$ENGINES" | tr ',' ' '); do enable="$enable --enable-engine=$e"; done
  for e in $(printf '%s' "$UNUSED" | tr ',' ' '); do enable="$enable --disable-engine=$e"; done
  # shellcheck disable=SC2086
  PKG_CONFIG_LIBDIR="$deps/lib/pkgconfig" PKG_CONFIG_PATH= CXX="$build/clang++-wrap" \
  CXXFLAGS="-I$deps/include" LDFLAGS="-L$deps/lib" \
  "$src/configure" --host=android-arm64-v8a --disable-all-engines $enable --disable-detection-full --enable-highres \
    --with-ogg-prefix="$deps" --with-vorbis-prefix="$deps" --with-flac-prefix="$deps" --with-mad-prefix="$deps" \
    --enable-freetype2 --disable-fluidsynth --disable-fluidlite --disable-tremor --disable-png --enable-jpeg --with-jpeg-prefix="$deps" --disable-theoradec --disable-gif --disable-mpeg2 --disable-vpx \
    --disable-fribidi --disable-faad --disable-mikmod --disable-openmpt --disable-a52 --disable-mpcdec \
    --disable-sdlnet --disable-cloud --disable-libcurl --disable-translation --disable-tts \
    --enable-mt32emu --enable-bink --disable-eventrecorder --disable-updates --disable-taskbar --disable-discord \
    --disable-retrowave --disable-sndio --disable-alsa --disable-lua --disable-readline --disable-sonivox \
    --enable-optimizations --disable-debug
  printf '%s' "$ENGINES" > .engines
fi
for e in $(printf '%s' "$ENGINES" | tr ',' ' '); do
  E=$(printf '%s' "$e" | tr '[:lower:]' '[:upper:]')
  grep -qE "^ENABLE_$E = " config.mk || { echo "engine $e is not enabled (see config.log)" >&2; exit 1; }
done
grep -q '^#define USE_FLAC' config.h && grep -q '^#define USE_VORBIS' config.h && grep -q '^#define USE_MAD' config.h \
  && grep -q '^#define USE_JPEG' config.h && grep -q '^#define USE_FREETYPE2' config.h \
  || { echo "configure did not pick up the codecs in $deps (see config.log)" >&2; exit 1; }
make -j"${JOBS:-$(sysctl -n hw.ncpu)}" libscummvm.so

# The link line's every object and per-module archive, into one archive with the
# codecs and Oboe (an MRI script: llvm-ar's way to merge archives).
rm -f libscummvm.so    # so make -n prints the link line (ScummVM's own .so isn't what ships)
objs=$(make -n libscummvm.so | grep -- '-o libscummvm.so' | tr ' ' '\n' | grep -E '\.(o|a)$')
lib=$out/libscummvm-android-arm64.a
rm -f "$lib"
{
  echo "CREATE $lib"
  for o in $objs; do case $o in *.a) echo "ADDLIB $o";; *) echo "ADDMOD $o";; esac; done
  for a in libFLAC libvorbisfile libvorbis libogg libmad libjpeg libfreetype liboboe; do echo "ADDLIB $deps/lib/$a.a"; done
  echo "SAVE"; echo "END"
} > merge.mri
"$toolchain/llvm-ar" -M < merge.mri
"$toolchain/llvm-ranlib" "$lib"
cp config.h "$out/config.h"
ls -la "$lib"
