#!/bin/bash
# The only way ScummVMKit/lib/*.a are built: a pristine ScummVM v2026.4.0,
# every ScummVMKit/patches/*.patch in PATCHES order, the room adapters, then
# ScummVMKit/build-lib.sh for the simulator and the device, checked, and copied
# into ScummVMKit/lib (and include/config.h).
#
#   tools/build-scummvmkit.sh [work-dir]         # full build (~15 min)
#   tools/build-scummvmkit.sh --tree-only [dir]  # stop after the patched tree
#   tools/build-scummvmkit.sh --check-headers [dir]  # the patched tree, then
#             ScummVMKit/include's copies brought back to it; no compile
#             (for bridge-only work, e.g. a new reader's headers)
#
# work-dir must not exist (default ~/Developer/pointyclicky-build/kit-<date>):
# every build starts from a fresh extract, never from a tree something else has
# touched. Never build from ~/Developer/pointyclicky-build/scummvm: that shared
# tree went stale in Nov 2026 and shipped libraries missing committed patches.
#
#   TARBALL   the v2026.4.0 source tarball (default: the copy below; downloaded
#             from GitHub if missing). Its sha256 is checked either way.
#   DEPS_ROOT codec libs from ScummVMKit/build-deps.sh, as <root>/{sim,dev}
#             (default: the set the libraries have been built with since 11 Nov;
#             built fresh into the work dir if that folder is gone).
#   JOBS      how many compiles at once (default: every core).
set -euo pipefail

KIT=$(cd "$(dirname "$0")/../ScummVMKit" && pwd)
BUILD_ROOT=$HOME/Developer/pointyclicky-build
TARBALL=${TARBALL:-$BUILD_ROOT/tlj-fix/scummvm-v2026.4.0.tar.gz}
TARBALL_URL=https://github.com/scummvm/scummvm/archive/refs/tags/v2026.4.0.tar.gz
TARBALL_SHA256=e9615bad3794121be740aef7270fe3bec75e9b372fbaadaf8a07bb8fe2aa016a
DEPS_ROOT=${DEPS_ROOT:-$BUILD_ROOT/mi1wma/deps}

# Every patch, in the order applied. grim_edition.patch is written on top of
# grim_mouse.patch (it edits Grim Mouse's own files), so grim_mouse comes
# first; the rest apply to the pristine tree on their own and in any order
# (checked 17 Nov 2026), alphabetical here. The android_* patches are Android's
# hosted mode (26 Nov 2026): they touch only the Android backend and configure's
# Android branch, so the iOS libraries are the same with or without them; one
# list, one tree, for both (tools/build-scummvmkit-android.sh). Two more are written on top of
# others (29 Nov 2026): android_host_savefile.patch on android_android.cpp/.h.patch (android_screen_back.patch,
# 21 Dec 2026, on those, android_events.cpp.patch and android_ScummVM.java.patch), and
# log_ceiling.patch on that and on ios7_osys_main.cpp/.h.patch and ios7_osys_video.mm.patch;
# the alphabet already puts each after what it stands on. scumm_mise_subtitles.patch (6 Dec
# 2026) is written on top of scumm_se_repeated_speech.patch, so it follows it; ios7_audio_route.patch
# (11 Dec 2026) on the ios7_* patches and log_ceiling.patch, so it follows that. The four
# *_live_subtitles.patch (11 Dec 2026, docs/SUBTITLES.md) each stand alone. toon_idle_loops.patch (13 Dec 2026)
# is written on top of toon_flux_dance.patch (the same Character members), so it follows it.
# gob_saves_refused_screens.patch (23 Dec 2026) is written on top of gob_saves.patch (its pt_saves.cpp), so it follows it.
# ios7_host_draws.patch (30 Dec 2026) is written on top of the ios7_* patches and ios7_audio_route.patch, so it follows that.
# grim_actor_collision.patch (24 Dec 2026) stands alone on the pristine tree (it goes upstream as it is); listed after the
# grim patches, whose actor.cpp changes it sits beside. tony_verbs_stay_open.patch (25 Dec 2026) stands alone: a still
# right click leaves Tony's verbs open for the next click (a hold at Right-click, a tap then hold at Left hold: one grammar).
# tinsel_dw1_timbre_fallback.patch (26 Dec 2026) stands alone: Discworld on DOS without a timbre file plays its music
# with the standard AdLib instruments instead of stopping.
# saves_atomic.patch (28 Dec 2026) stands alone: every save is written as <name>.tmp and renamed only once
# whole and on the disk (DefaultSaveFileManager, StdioStream), so a save cut short never replaces the good one.
# asylum_end_credits.patch (29 Dec 2026) stands alone: Sanitarium's menu, first shown by THE END's script in a game
# loaded at start-up, no longer restarts the game under that script (the crash before the credits).
# scumm_save_other_edition.patch (29 Dec 2026) is written on the full tree (scumm.h.patch, saveload.cpp.patch and the
# scumm_* before it), so it follows them: a SCUMM save whose gamedata MD5 names another edition this one can't read
# (another SCUMM version, or FM-Towns against any other) is refused before anything is reset (a Loom VGA save
# Continued in Loom FM-Towns crashed the app).
# A patch in patches/ that is not listed, or listed and missing, stops the build: add a new one where it belongs.
PATCHES=(
  grim_mouse.patch
  grim_edition.patch
  grim_fixes.patch
  grim_host_save.patch
  grim_actor_collision.patch
  agos_live_subtitles.patch
  agos_saves.patch
  android_ScummVM.java.patch
  android_android.cpp.patch
  android_android.h.patch
  android_configure.patch
  android_events.cpp.patch
  android_host_savefile.patch
  android_jni-android.cpp.patch
  android_screen_back.patch
  asylum_end_credits.patch
  asylum_tap_walk.patch
  base_main_engine_in_run.patch
  base_main_no_launcher.patch
  bladerunner_fixes.patch
  dreamweb_saves.patch
  engine_host_signals.patch
  gob_map_no_waypoints.patch
  gob_saves.patch
  gob_saves_refused_screens.patch
  gui_dialog.cpp.patch
  gui_dialog.h.patch
  gui_saveload.cpp.patch
  input.cpp.patch
  ios7_app_delegate.h.patch
  ios7_app_delegate.mm.patch
  ios7_common.h.patch
  ios7_osys_events.cpp.patch
  ios7_osys_main.cpp.patch
  ios7_osys_main.h.patch
  ios7_osys_video.mm.patch
  ios7_video.h.patch
  ios7_video.mm.patch
  log_ceiling.patch
  ios7_audio_route.patch
  ios7_host_draws.patch
  lure_adlib_volume.patch
  lure_font_unknown_char.patch
  lure_npc_blocked_exit.patch
  module.mk.patch
  mt32_lcd_off.patch
  pt_state.patch
  release_lookups.patch
  saveload.cpp.patch
  saves_atomic.patch
  sci_audio32_fade_same_volume.patch
  sci_kq7_pathing.patch
  sci_sq6_pathing.patch
  sci_sq6_restore_planes.patch
  sci_sq6_street_walkers.patch
  sci_kq7_videos.patch
  sci_kq7_randcycle.patch
  sci_kq7_system_rooms.patch
  sci_live_subtitles.patch
  sci_pq1_park_fade.patch
  sci_qfg4_revenant.patch
  sci_release_reads.patch
  script.cpp.patch
  scumm.cpp.patch
  scumm.h.patch
  scumm_cd_restore.patch
  scumm_cursor_empty.patch
  scumm_se_repeated_speech.patch
  scumm_mise_subtitles.patch
  scumm_save_other_edition.patch
  sky_live_subtitles.patch
  soundse_wma.patch
  stark_fixes.patch
  string.cpp.patch
  tinsel_dw1_timbre_fallback.patch
  tinsel_host_save.patch
  tinsel_live_subtitles.patch
  tony_verbs_stay_open.patch
  toon_flux_dance.patch
  toon_idle_loops.patch
  toon_robot_maker.patch
  toon_subtitle_typo.patch
  toon_vent_hang.patch
)

die() { echo "build-scummvmkit: $*" >&2; exit 1; }

# ScummVMKit/include holds copies of the engines' headers, for the bridge's
# readers to compile against. Each is brought back to the patched tree's own
# (include/<path> is <tree>/<path>, or <tree>/engines/<path> for an engine's
# folder), so a patch that changes a header can't leave the bridge reading a
# stale layout. config.h is the build's, below. A copy the tree hasn't got is named.
sync_headers() {
  local src=$1 rel tree changed=0
  while IFS= read -r rel; do
    [ "$rel" = config.h ] && continue
    if [ -f "$src/$rel" ]; then tree=$src/$rel
    elif [ -f "$src/engines/$rel" ]; then tree=$src/engines/$rel
    else echo "include/$rel: not in the tree (left as it is)"; continue; fi
    cmp -s "$tree" "$KIT/include/$rel" || { cp "$tree" "$KIT/include/$rel"; echo "include/$rel brought back to the tree"; changed=1; }
  done < <(cd "$KIT/include" && find . -type f -name '*.h' | sed 's|^\./||' | sort)
  [ $changed = 1 ] || echo "include/: every copy matches the tree"
}

tree_only=0 check_headers=0
if [ "${1:-}" = "--tree-only" ]; then tree_only=1; shift; fi
if [ "${1:-}" = "--check-headers" ]; then tree_only=1; check_headers=1; shift; fi
WORK=${1:-$BUILD_ROOT/kit-$(date +%Y%m%d-%H%M%S)}
[ -e "$WORK" ] && die "$WORK already exists; give a new folder (every build starts clean)"

# The patch list and patches/ must agree exactly.
listed=$(printf '%s\n' "${PATCHES[@]}" | sort)
present=$(cd "$KIT/patches" && ls -1 *.patch | sort)
if [ "$listed" != "$present" ]; then
  diff <(echo "$listed") <(echo "$present") | sed 's/^</  listed, not in patches\/:/; s/^>/  in patches\/, not listed:/' | grep '^ ' >&2 || true
  die "PATCHES in $0 does not match ScummVMKit/patches/"
fi

mkdir -p "$WORK"
WORK=$(cd "$WORK" && pwd)
echo "work dir: $WORK"

# 1. Pristine source.
if [ ! -f "$TARBALL" ]; then
  TARBALL=$WORK/scummvm-v2026.4.0.tar.gz
  echo "downloading $TARBALL_URL"
  curl -fL -o "$TARBALL" "$TARBALL_URL"
fi
sum=$(shasum -a 256 "$TARBALL" | cut -d' ' -f1)
[ "$sum" = "$TARBALL_SHA256" ] || die "$TARBALL: sha256 $sum, expected $TARBALL_SHA256"
tar xzf "$TARBALL" -C "$WORK"
mv "$WORK/scummvm-2026.4.0" "$WORK/scummvm"
SRC=$WORK/scummvm
# git apply inside someone else's git work tree would take paths from that tree's root.
if git -C "$SRC" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  die "$SRC is inside a git work tree; use a work dir outside any repository"
fi

# 2. Every patch, no fuzz, no partial applies: any failure stops here.
for p in "${PATCHES[@]}"; do
  (cd "$SRC" && git apply "$KIT/patches/$p") || die "$p does not apply (after: ${applied:-nothing})"
  applied="${applied:+$applied }$p"
  echo "patched $p"
done
find "$SRC" \( -name '*.rej' -o -name '*.orig' \) | grep -q . && die "stray .rej/.orig files in $SRC"

# 3. The room adapters (pt_room.cpp + module.mk line + header.diff per engine).
"$KIT/rooms/apply.sh" "$SRC"

if [ $check_headers = 1 ]; then sync_headers "$SRC"; fi
if [ $tree_only = 1 ]; then echo "tree ready: $SRC"; exit 0; fi

# 4. Codec libraries.
if [ ! -f "$DEPS_ROOT/sim/lib/libFLAC.a" ] || [ ! -f "$DEPS_ROOT/dev/lib/libFLAC.a" ]; then
  echo "no codec libs in $DEPS_ROOT: building them (build-deps.sh)"
  "$KIT/build-deps.sh" sim "$WORK" > "$WORK/deps-sim.log" 2>&1 || die "build-deps.sh sim failed (see $WORK/deps-sim.log)"
  "$KIT/build-deps.sh" dev "$WORK" > "$WORK/deps-dev.log" 2>&1 || die "build-deps.sh dev failed (see $WORK/deps-dev.log)"
  DEPS_ROOT=$WORK/deps
fi

# 5. Both libraries, into the work dir first (ScummVMKit/lib is only touched
#    once both are built and checked). build-lib.sh writes config.h to out/../include.
mkdir -p "$WORK/out" "$WORK/include"
for t in sim dev; do
  echo "building $t (log: $WORK/lib-$t.log)"
  DEPS=$DEPS_ROOT/$t "$KIT/build-lib.sh" $t "$SRC" "$WORK/build-$t" "$WORK/out" > "$WORK/lib-$t.log" 2>&1 \
    || { tail -20 "$WORK/lib-$t.log" >&2; die "build-lib.sh $t failed (see $WORK/lib-$t.log)"; }
done

# 6. The guards that once went missing must be in both.
# (nm's output is captured first: `nm | grep -q` under pipefail fails on SIGPIPE.)
for lib in "$WORK"/out/libscummvm-ios-arm64.a "$WORK"/out/libscummvm-iossim-arm64.a; do
  syms=$(nm -A "$lib" 2>/dev/null || true)
  grep -q 'ios7_osys_events.o:.*glReadPixels' <<<"$syms" \
    || die "$lib: ios7_osys_events.o has no glReadPixels (3D host-screenshot guard)"
  grep -q 'pt_state.o:.*instantiateScummFile' <<<"$syms" \
    || die "$lib: pt_state.o does not reference instantiateScummFile"
  grep -q 'hotspotman.o:' <<<"$syms" \
    || die "$lib: no Grim Mouse (hotspotman.o)"
  grep -qE 'main.o: +[0-9a-f]+ [BDS] _pt_launcherRefused$' <<<"$syms" \
    || die "$lib: no pt_launcherRefused (base_main_no_launcher.patch: the launcher is never shown)"
done

# 7. Into the kit.
cp "$WORK/out/libscummvm-ios-arm64.a" "$WORK/out/libscummvm-iossim-arm64.a" "$KIT/lib/"
cmp -s "$WORK/include/config.h" "$KIT/include/config.h" || { cp "$WORK/include/config.h" "$KIT/include/config.h"; echo "include/config.h changed"; }
sync_headers "$SRC"
ls -la "$KIT/lib"
echo "done: $WORK"
