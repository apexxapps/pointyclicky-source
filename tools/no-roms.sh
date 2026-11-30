#!/bin/zsh
# The app never carries Roland's MT-32 / CM-32L ROMs (docs/DESIGN.md › MT-32
# sound): players add their own in Setup. A build phase after the bundle is
# assembled; any *.ROM inside it fails the build, Release above all.
#
#   tools/no-roms.sh [bundle]      # default: the bundle Xcode just built
set -u
app=${1:-"${TARGET_BUILD_DIR:-}/${WRAPPER_NAME:-}"}
[ -d "$app" ] || { echo "no-roms: no bundle at $app"; exit 0 }
found=$(find "$app" -type f -iname '*.rom')
if [ -n "$found" ]; then
  for f in ${(f)found}; do echo "$f: error: a ROM file is in the app bundle; MT-32 ROMs must never ship"; done
  exit 1
fi
echo "no-roms: clean"
