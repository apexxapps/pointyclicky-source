#!/bin/sh
# Builds the libraries ScummVM needs for compressed speech and music (libFLAC,
# libogg + libvorbis/libvorbisfile, libmad), images (libjpeg) and TrueType text (FreeType) as iOS static
# libraries, from pinned release tarballs, with the same clang wrappers /
# sysroots as build-lib.sh (arm64-apple-ios17.0[-simulator], -Os, no shared libs).
#
#   usage: build-deps.sh <sim|dev> <scratch-dir>
#
# Tarballs go to <scratch>/deps-src (downloaded once, sha256-checked), sources
# are unpacked per target into <scratch>/deps-src/<target>/, and the result is
# installed into <scratch>/deps/<sim|dev>/{include,lib}, which build-lib.sh
# passes to configure as --with-{flac,ogg,vorbis,mad}-prefix and folds into
# libscummvm-*.a. No Homebrew, no cmake/autoconf: every tarball ships its own
# configure script. Delete <scratch>/deps-src/<target> to force a rebuild.
#
# `android` (26 Nov 2026, PointyClicky on Android): the same tarballs for
# arm64-v8a with the NDK's clang (aarch64-linux-android31, -fPIC: they end up in
# a shared library), plus Oboe (Apache-2.0, ScummVM's Android audio), built with
# the SDK's CMake. Needs ANDROID_NDK_ROOT (default: the SDK's NDK r29).
set -eu
target=$1; scratch=$2
toolchain=/Applications/Xcode.app/Contents/Developer/Toolchains/XcodeDefault.xctoolchain/usr/bin
case $target in
  sim) triple=arm64-apple-ios17.0-simulator; sdk=$(xcrun --sdk iphonesimulator --show-sdk-path);;
  dev) triple=arm64-apple-ios17.0;           sdk=$(xcrun --sdk iphoneos --show-sdk-path);;
  android)
    ANDROID_NDK_ROOT=${ANDROID_NDK_ROOT:-$HOME/Library/Android/sdk/ndk/29.0.14206865}
    [ -d "$ANDROID_NDK_ROOT" ] || { echo "no NDK at $ANDROID_NDK_ROOT" >&2; exit 1; }
    toolchain=$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/darwin-x86_64/bin
    triple=aarch64-linux-android31;;
  *) echo "target must be sim, dev or android" >&2; exit 1;;
esac
mkdir -p "$scratch/deps-src/$target" "$scratch/deps/$target"
scratch=$(cd "$scratch" && pwd); srcdir=$scratch/deps-src; work=$srcdir/$target; prefix=$scratch/deps/$target

# Pinned releases (name, file, url, sha256).
OGG_VER=1.3.6;     OGG_SHA=83e6704730683d004d20e21b8f7f55dcb3383cdf84c0daedf30bde175f774638
VORBIS_VER=1.3.7;  VORBIS_SHA=b33cc4934322bcbf6efcbacf49e3ca01aadbea4114ec9589d1b1e9d20f72954b
FLAC_VER=1.5.0;    FLAC_SHA=f2c1c76592a82ffff8413ba3c4a1299b6c7ab06c734dee03fd88630485c2b920
MAD_VER=0.15.1b;   MAD_SHA=bbfac3ed6bfbc2823d3775ebb931087371e142bb0e9bb1bee51a76a6e0078690
JPEG_VER=9f;       JPEG_SHA=04705c110cb2469caa79fb71fba3d7bf834914706e9641a4589485c1f832565b   # Myst Masterpiece Edition's images
FT_VER=2.13.3;     FT_SHA=0550350666d427c74daeb85d5ac7bb353acba5f76956395995311a9c6f063289       # The Longest Journey's text (stark needs FreeType)
OBOE_VER=1.9.3;    OBOE_SHA=9d2486b74bd396d9d9112625077d5eb656fd6942392dc25ebf222b184ff4eb61     # android only: ScummVM's Android audio

fetch() { # fetch <file> <url> <sha256>
  if [ ! -f "$srcdir/$1" ]; then curl -sSLo "$srcdir/$1.tmp" "$2" && mv "$srcdir/$1.tmp" "$srcdir/$1"; fi
  got=$(shasum -a 256 "$srcdir/$1" | cut -c1-64)
  [ "$got" = "$3" ] || { echo "sha256 mismatch for $1: $got" >&2; exit 1; }
}
fetch libogg-$OGG_VER.tar.gz       "https://downloads.xiph.org/releases/ogg/libogg-$OGG_VER.tar.gz"          $OGG_SHA
fetch libvorbis-$VORBIS_VER.tar.xz "https://downloads.xiph.org/releases/vorbis/libvorbis-$VORBIS_VER.tar.xz" $VORBIS_SHA
fetch flac-$FLAC_VER.tar.xz        "https://downloads.xiph.org/releases/flac/flac-$FLAC_VER.tar.xz"          $FLAC_SHA
fetch libmad-$MAD_VER.tar.gz       "https://downloads.sourceforge.net/project/mad/libmad/$MAD_VER/libmad-$MAD_VER.tar.gz" $MAD_SHA
fetch jpegsrc.v$JPEG_VER.tar.gz    "https://www.ijg.org/files/jpegsrc.v$JPEG_VER.tar.gz"                     $JPEG_SHA
fetch freetype-$FT_VER.tar.xz      "https://download.savannah.gnu.org/releases/freetype/freetype-$FT_VER.tar.xz" $FT_SHA
[ "$target" = android ] && fetch oboe-$OBOE_VER.tar.gz "https://github.com/google/oboe/archive/refs/tags/$OBOE_VER.tar.gz" $OBOE_SHA

# Same wrapper idea as build-lib.sh: a plain `clang` that always targets iOS (or Android).
for tool in clang clang++; do
  if [ "$target" = android ]; then
    printf '#!/bin/sh\nexec %s/%s -target %s -fPIC "$@"\n' "$toolchain" "$tool" "$triple" > "$work/$tool-wrap"
  else
    cat > "$work/$tool-wrap" <<WRAP
#!/bin/sh
exec $toolchain/$tool -target $triple -isysroot "$sdk" "\$@"
WRAP
  fi
  chmod +x "$work/$tool-wrap"
done
if [ "$target" = android ]; then
  export CC="$work/clang-wrap" CXX="$work/clang++-wrap" AR="$toolchain/llvm-ar" RANLIB="$toolchain/llvm-ranlib" \
         STRIP="$toolchain/llvm-strip" NM="$toolchain/llvm-nm"
  host=aarch64-linux-android
else
  export CC="$work/clang-wrap" CXX="$work/clang++-wrap" AR="$(xcrun -f ar)" RANLIB="$(xcrun -f ranlib)" \
         STRIP="$(xcrun -f strip)" NM="$(xcrun -f nm)" LIBTOOL="$(xcrun -f libtool)"
  # The autotools builds want a canonical host; the iOS target itself comes from the wrapper.
  host=aarch64-apple-darwin
fi
export CFLAGS="-Os" CXXFLAGS="-Os" LDFLAGS="" CPPFLAGS=""
# Only our own prefix may answer pkg-config queries (never Homebrew's macOS libs).
export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig"
common="--host=$host --prefix=$prefix --disable-shared --enable-static --disable-dependency-tracking"

unpack() { # unpack <tarball> -> prints the source dir inside $work (fresh)
  d=$work/$(printf '%s' "$1" | sed -E 's/\.tar\.(gz|xz)$//')
  rm -rf "$d"; tar xf "$srcdir/$1" -C "$work"
  echo "$d"
}
log=$scratch/build-deps-$target.log; : > "$log"
echo "building deps for $target into $prefix (log: $log)"

# libogg
d=$(unpack libogg-$OGG_VER.tar.gz); cd "$d"
./configure $common >>"$log" 2>&1
make -j"$(sysctl -n hw.ncpu)" >>"$log" 2>&1 && make install >>"$log" 2>&1
echo "  libogg $OGG_VER ok"

# libvorbis (+ libvorbisfile; ScummVM uses ov_open_callbacks)
d=$(unpack libvorbis-$VORBIS_VER.tar.xz); cd "$d"
# Its darwin branch hard-codes -force_cpusubtype_ALL (a PowerPC-era linker flag
# today's ld rejects) and -g; the -Os we pass is appended after its -O3 and wins.
sed -i '' -e 's/ -force_cpusubtype_ALL//g' -e 's/-Wall -g -O3/-Wall -O3/g' configure
./configure $common --with-ogg="$prefix" --disable-oggtest --disable-docs --disable-examples >>"$log" 2>&1
make -j"$(sysctl -n hw.ncpu)" >>"$log" 2>&1 && make install >>"$log" 2>&1
echo "  libvorbis $VORBIS_VER ok"

# libFLAC (decoder only is what ScummVM needs; no Ogg-FLAC, no C++ API, no tools)
d=$(unpack flac-$FLAC_VER.tar.xz); cd "$d"
./configure $common --disable-ogg --disable-cpplibs --disable-programs --disable-examples \
  --disable-doxygen-docs --disable-xmms-plugin --disable-oggtest >>"$log" 2>&1
make -j"$(sysctl -n hw.ncpu)" >>"$log" 2>&1 && make install >>"$log" 2>&1
echo "  flac $FLAC_VER ok"

# libmad 0.15.1b (2004): its config.sub/config.guess predate arm64 Macs, so take
# libogg's; its gcc-only -f flags are skipped because we pass -Os (not -O2).
d=$(unpack libmad-$MAD_VER.tar.gz); cd "$d"
cp "$work/libogg-$OGG_VER/config.sub" "$work/libogg-$OGG_VER/config.guess" .
./configure $common --enable-fpm=64bit --disable-debugging >>"$log" 2>&1
make -j"$(sysctl -n hw.ncpu)" >>"$log" 2>&1 && make install >>"$log" 2>&1
echo "  libmad $MAD_VER ok"

# IJG libjpeg (its tarball unpacks to jpeg-<ver>, not the archive's name).
rm -rf "$work/jpeg-$JPEG_VER"; tar xf "$srcdir/jpegsrc.v$JPEG_VER.tar.gz" -C "$work"; cd "$work/jpeg-$JPEG_VER"
./configure $common >>"$log" 2>&1
make -j"$(sysctl -n hw.ncpu)" libjpeg.la >>"$log" 2>&1 && make install-libLTLIBRARIES install-includeHEADERS >>"$log" 2>&1
cp jconfig.h "$prefix/include/"                                 # generated, so not in install-includeHEADERS
echo "  libjpeg $JPEG_VER ok"

# FreeType (10 Nov 2026, for The Longest Journey): no optional libraries (zlib,
# bzip2, png, harfbuzz, brotli), so the app links nothing new.
d=$(unpack freetype-$FT_VER.tar.xz); cd "$d"
./configure $common --with-zlib=no --with-bzip2=no --with-png=no --with-harfbuzz=no --with-brotli=no >>"$log" 2>&1
make -j"$(sysctl -n hw.ncpu)" >>"$log" 2>&1 && make install >>"$log" 2>&1
echo "  freetype $FT_VER ok"

# Oboe (android only): the SDK's CMake with the NDK's toolchain file, a static
# liboboe.a and its headers, folded into the Android library like the codecs.
if [ "$target" = android ]; then
  cmake=$(ls -d "$HOME"/Library/Android/sdk/cmake/*/bin/cmake | tail -1)
  d=$(unpack oboe-$OBOE_VER.tar.gz); mkdir -p "$d/build"; cd "$d/build"
  "$cmake" .. -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 -DBUILD_SHARED_LIBS=OFF \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON >>"$log" 2>&1
  "$cmake" --build . -j"$(sysctl -n hw.ncpu)" >>"$log" 2>&1
  cp liboboe.a "$prefix/lib/"; rm -rf "$prefix/include/oboe"; cp -R ../include/oboe "$prefix/include/"
  echo "  oboe $OBOE_VER ok"
fi

# Only static archives leave here; drop the libtool .la files and pkgconfig so
# nothing downstream can pick up a shared-library hint. FreeType's .pc stays:
# it is how ScummVM's configure finds FreeType (build-lib.sh points pkg-config
# at this folder only, so no Homebrew macOS library can answer).
rm -rf "$prefix"/lib/*.la "$prefix"/share "$prefix"/bin
find "$prefix/lib/pkgconfig" -type f ! -name freetype2.pc -delete 2>/dev/null || true
ls -la "$prefix/lib"
