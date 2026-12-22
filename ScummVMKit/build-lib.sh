#!/bin/sh
# Builds libscummvm-<iossim|ios>-arm64.a from a patched ScummVM clone.
#
#   usage: build-lib.sh <sim|dev> <scummvm-src> <build-dir> [out-dir]
#
# Don't call this by hand for the committed libraries: tools/build-scummvmkit.sh
# makes <scummvm-src> (a fresh v2026.4.0 with every patch, in the order that
# works, and the room adapters) and calls this. The build dir is created and reused
# (incremental; delete it when ENGINES changes). The audio codecs (libFLAC,
# libogg/libvorbis, libmad) come from build-deps.sh: $DEPS, default
# <build-dir>/../deps/<sim|dev>, and their archives are folded into the output
# library, so the app links nothing beyond the SDK's libz. Detection tables for
# other engines are left out (--disable-detection-full), so only the games of
# ENGINES can be booted.
set -eu
target=$1; src=$(cd "$2" && pwd); build=$3; out=${4:-$(cd "$(dirname "$0")" && pwd)/lib}
deps=${DEPS:-$(dirname "$3")/deps/$target}
[ -f "$deps/lib/libFLAC.a" ] || { echo "no codec libs in $deps - run build-deps.sh $target $(dirname "$3") first" >&2; exit 1; }
deps=$(cd "$deps" && pwd)
toolchain=/Applications/Xcode.app/Contents/Developer/Toolchains/XcodeDefault.xctoolchain/usr/bin
# The engines (and the sub-engines switched off): one list for iOS and Android.
. "$(cd "$(dirname "$0")" && pwd)/engines.sh"
case $target in
  sim) triple=arm64-apple-ios17.0-simulator; sdk=$(xcrun --sdk iphonesimulator --show-sdk-path); name=iossim;;
  dev) triple=arm64-apple-ios17.0;           sdk=$(xcrun --sdk iphoneos --show-sdk-path);        name=ios;;
  *) echo "target must be sim or dev" >&2; exit 1;;
esac
mkdir -p "$build" "$out"; build=$(cd "$build" && pwd); out=$(cd "$out" && pwd)

# configure --host=ios7-arm64 hard-codes -miphoneos-version-min / -arch; these
# wrappers drop them and force an explicit target + sysroot instead.
for tool in clang clang++; do
  cat > "$build/$tool-wrap" <<WRAP
#!/bin/sh
args=""
for a in "\$@"; do case "\$a" in -miphoneos-version-min=*) ;; *) args="\$args \"\$(printf '%s' "\$a" | sed 's/"/\\\\"/g')\"";; esac; done
eval set -- \$args
exec $toolchain/$tool -target $triple -isysroot "$sdk" "\$@"
WRAP
  chmod +x "$build/$tool-wrap"
done

cd "$build"
# Reconfigure whenever the engine list changes (a stale config.mk once
# quietly kept Broken Sword's engines out).
if [ ! -f config.mk ] || [ "$(cat .engines 2>/dev/null)" != "$ENGINES" ]; then
  enable=""
  for e in $(printf '%s' "$ENGINES" | tr ',' ' '); do enable="$enable --enable-engine=$e"; done
  for e in $(printf '%s' "$UNUSED" | tr ',' ' '); do enable="$enable --disable-engine=$e"; done
  # shellcheck disable=SC2086
  PKG_CONFIG_LIBDIR="$deps/lib/pkgconfig" PKG_CONFIG_PATH= CC="$build/clang-wrap" CXX="$build/clang++-wrap" LD="$build/clang++-wrap" \
  "$src/configure" --host=ios7-arm64 --disable-all-engines $enable --disable-detection-full --enable-highres \
    --with-ogg-prefix="$deps" --with-vorbis-prefix="$deps" --with-flac-prefix="$deps" --with-mad-prefix="$deps" \
    --enable-freetype2 --disable-fluidsynth --disable-fluidlite --disable-tremor --disable-png --enable-jpeg --with-jpeg-prefix="$deps" --disable-theoradec --disable-gif --disable-mpeg2 --disable-vpx \
    --disable-fribidi --disable-faad --disable-mikmod --disable-openmpt --disable-a52 --disable-mpcdec \
    --disable-sdlnet --disable-cloud --disable-libcurl --disable-translation --disable-tts \
    --enable-mt32emu --enable-bink --disable-eventrecorder --disable-updates --disable-taskbar --disable-discord \
    --disable-retrowave --disable-sndio --disable-alsa --disable-lua --disable-readline --disable-sonivox \
    --enable-optimizations --disable-debug
  # configure has no size-optimisation switch; the lib ships inside an app bundle, so trade speed for size.
  sed -i '' 's/ -O2 / -Os /' config.mk
  printf '%s' "$ENGINES" > .engines
fi
# configure drops an engine whose needs aren't met without failing: stop here instead.
for e in $(printf '%s' "$ENGINES" | tr ',' ' '); do
  E=$(printf '%s' "$e" | tr '[:lower:]' '[:upper:]')
  grep -qE "^ENABLE_$E = " config.mk || { echo "engine $e is not enabled (see config.log)" >&2; exit 1; }
done
make -j"${JOBS:-$(sysctl -n hw.ncpu)}" AR="$(xcrun -f ar) cr" RANLIB="$(xcrun -f ranlib)" STRIP="$(xcrun -f strip)" scummvm

# The Makefile only knows how to link an executable. Take its exact link line
# (every .o and per-module .a) and archive it, minus main() in ios7_main.o,
# plus the codec archives (libtool unpacks them), so one .a is all the app links.
rm -f scummvm
objs=$(make -n AR="$(xcrun -f ar) cr" RANLIB="$(xcrun -f ranlib)" scummvm | grep -- '-o scummvm' | tr ' ' '\n' | grep -E '\.(o|a)$' | grep -v 'ios7_main\.o')
grep -q '^#define USE_FLAC' config.h && grep -q '^#define USE_VORBIS' config.h && grep -q '^#define USE_MAD' config.h \
  && grep -q '^#define USE_JPEG' config.h && grep -q '^#define USE_FREETYPE2' config.h \
  || { echo "configure did not pick up the codecs in $deps (see config.log)" >&2; exit 1; }
codecs="$deps/lib/libFLAC.a $deps/lib/libvorbisfile.a $deps/lib/libvorbis.a $deps/lib/libogg.a $deps/lib/libmad.a $deps/lib/libjpeg.a $deps/lib/libfreetype.a"
# shellcheck disable=SC2086
xcrun libtool -static -no_warning_for_no_symbols -o "$out/libscummvm-$name-arm64.a" $objs $codecs
cp config.h "$out/../include/config.h"
ls -la "$out/libscummvm-$name-arm64.a"
