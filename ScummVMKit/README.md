# ScummVMKit

ScummVM (v2026.4.0, every engine behind content/master.csv) as a static library plus a tiny Objective-C
bridge, so PointyClicky can boot a real game inside its own SwiftUI `PlayView`.

```
ScummVMKit/
  lib/        libscummvm-iossim-arm64.a   (simulator)   ~54 MB each, -Os,
              libscummvm-ios-arm64.a      (device)      --disable-detection-full,
                                                        FLAC/Vorbis/MP3 decoders folded in
  include/    the ScummVM headers the bridge and its hint readers include, plus config.h from the build
  bridge/     PTScummVM.h / PTScummVM.mm — the whole engine behind one object (Swift sees only the .h)
  data/       engine data ScummVM looks for in the app bundle root: sky.cpt, kyra.dat,
              tony.dat, drascula.dat, queen.tbl, lure.dat, toon.dat, grim-patch.lab (ScummVM's fixes to Grim's
              scripts, dists/engine-data; Grim won't start without it); the GLSL shaders of the 3D engines
              (grim_*, stark_* .vertex/.fragment from engines/<engine>/shaders: on iOS
              ScummVM reads them from the bundle root, and without them Grim and The
              Longest Journey stop at "Could not open shader"); grim-mouse.lab
              (Grim Mouse's hotspots, scripts and cursors, built by grim-mouse/build-lab.py)
  grim-mouse/ Grim Mouse's data sources: hotspots, script patches, images, mouse.lua's source
  rooms/      one read-only "current room" adapter per engine + apply.sh (see rooms/README.md)
  patches/    one `git diff` per changed ScummVM file (backends/platform/ios7/, engines/scumm/*, gui/dialog.*; pt_state.patch adds a file)
  build-deps.sh libFLAC, libogg, libvorbis, libmad, libjpeg, FreeType for iOS from pinned tarballs (static)
  build-lib.sh  configure + make + libtool, reproducible
```

The app side lives in `PointyClicky/Play/ScummVMEngine.swift` (`GameEngine`
conformance + `ScummVMSurface`) and the `ScummVMKit` block in `project.yml`.

## Engines in the library

Since 8 Nov 2026: exactly the engines content/master.csv needs (`ENGINES` in
build-lib.sh): sky, scumm, agos, tinsel, queen, drascula, dreamweb, sword1,
sword2, sci (+sci32), gob, kyra, mohawk (+myst, mystme), cruise, tucker, saga,
tony, groovie. Sub-engines no listed game uses are switched off (riven, cstime,
lol, eob, ihnm, groovie2). Lure, Parallaction and CGE left with their games.
Since 10 Nov 2026 also bladerunner (Blade Runner: 2D, 16-bit), grim (Grim
Fandango, 3D; its monkey4 sub-engine is off) and stark (The Longest Journey,
3D; needs FreeType and bink, both on now). The 3D engines draw through the
OpenGL ES 2 shader renderer (TinyGL is the software fallback); the plumbing
was already compiled in. Libraries 40 -> 50 MB each.
The table below is the original ten.

| Engine | Games (ScummVM game ids) |
|---|---|
| `scumm` (+ `scumm_7_8`) | `monkey`, `monkey2`, `tentacle`, `atlantis`, `samnmax`, `loom`, `indy3`, `dig`, `comi`, `ft`, ... (not the HE games) |
| `agos` (+ `agos2`) | `simon1`, `simon2`, `feeble`, ... |
| `tinsel` | `dw`, `dw2` |
| `queen` | `queen` |
| `lure` | `lure` |
| `toon` | `toon` (Toonstruck; since 13 Dec 2026) |
| `asylum` | `asylum` (Sanitarium; since 27 Dec 2026: a tap on bare floor walks there, `asylum_tap_walk.patch`; since 29 Dec its credits play after THE END, `asylum_end_credits.patch`) |
| `lastexpress` | `lastexpress` (The Last Express; since 28 Dec 2026, no patch: it saves only through its own egg, `saves: "own-menu"`) |
| `drascula` | `drascula` |
| `dreamweb` | `dreamweb` |
| `parallaction` | `nippon` |
| `cge` | `soltys` |
| `sky` | `sky` |

Verified booting in the simulator: `sky`, `monkey2`, `monkey`, `tentacle`,
`simon1`. The other ids are what ScummVM's detection tables call the games; the
bridge accepts either `monkey2` or `scumm:monkey2`.

## Audio codecs

The libraries carry ScummVM's FLAC, Ogg Vorbis and MP3 decoders
(`USE_FLAC`, `USE_OGG`/`USE_VORBIS`, `USE_MAD` in `config.h`; Tremor stays
off because the real libvorbis is in). That covers every compressed-audio
file ScummVM's tools produce: talkie speech `monster.sof` / `.sog` / `.so3`
(SCUMM) and `simon.fla`-style `effects`/`voices` files (AGOS), ripped CD
audio `Track*.fla` / `.ogg` / `.mp3` (MI1 CD, Loom CD), and the `.fla/.ogg/.mp3`
variants of other engines' sound files. The decoders are plain static
archives built from pinned release tarballs by `build-deps.sh` (no Homebrew,
no frameworks) and folded into `libscummvm-*.a`, so the app links exactly one
library as before:

| Library | Version | What for | Size (arm64, -Os) |
|---|---|---|---|
| libFLAC | 1.5.0 | `.fla`/`.sof` (decoder only, no Ogg-FLAC, no C++ API) | 295 KB |
| libogg + libvorbis + libvorbisfile | 1.3.6 / 1.3.7 | `.ogg`/`.sog` | 27 + 180 + 24 KB |
| libmad | 0.15.1b | `.mp3`/`.so3` (`--enable-fpm=64bit`) | 130 KB |
| FreeType | 2.13.3 | The Longest Journey's TrueType text (no zlib/png/bzip2/harfbuzz/brotli; found by configure through its `freetype2.pc`, pkg-config pointed at the deps folder only) | 790 KB |

The bridge exposes the mixer for diagnostics: `isSpeechPlaying`,
`isMusicPlaying`, `mixerStatus` (`Audio::Mixer::hasActiveChannelOfType`).
MT-32 emulation is still off; MIDI music comes from the built-in AdLib/OPL
emulator.

## Rebuilding the libraries

`lib/*.a` are only ever built by one command, from a clean tree:

```sh
tools/build-scummvmkit.sh            # -> ~/Developer/pointyclicky-build/kit-<date>/, then ScummVMKit/lib
tools/build-scummvmkit.sh --tree-only <new-dir>   # just the patched tree (for a rig)
tools/build-scummvmkit.sh --check-headers <new-dir>   # the patched tree, then include/ brought back to it
```

It extracts the v2026.4.0 tarball (sha256-checked) into a new folder, applies
every `patches/*.patch` with `git apply` (no fuzz; any patch that doesn't
apply stops the build, and so does a patch in `patches/` the script doesn't
list), runs `rooms/apply.sh`, builds the simulator and device libraries with
`build-lib.sh` (codecs from `build-deps.sh`), checks that the guards which once
went missing are in both (the 3D host-screenshot guard: `glReadPixels` in
`ios7_osys_events.o`; `pt_state.o`'s `instantiateScummFile`; Grim Mouse's
`hotspotman.o`), and only then copies them into `lib/` (and `include/config.h`).
Every header copy in `include/` is then compared with the patched tree's own and
brought back where it differs (`include/<path>` is the tree's `<path>`, or
`engines/<path>` for an engine's folder), so a patch that changes a header a reader
compiles against can't leave a stale copy. Bridge-only work (a new reader) runs the
same comparison with `--check-headers`, which needs no compile (25 Nov 2026: Grim's
`actor.h`, `grim.h` and `savegame.h` were behind grim_mouse, grim_edition and grim_fixes).

### Android (26 Nov 2026, Twin's port)

`lib/android/` is built only by `tools/build-scummvmkit-android.sh [new-dir]`: the same
tree (`build-scummvmkit.sh --tree-only`, every patch: the `android_*` ones are the hosted
Android backend and touch nothing iOS builds), `build-deps.sh android` (the same codecs
plus Oboe, NDK r29), then `build-lib-android.sh` (the same `engines.sh`, the same configure
switches) into `libscummvm-android-arm64.a` with its `config.h`, guarded (Grim Mouse,
`pt_state.o`, `JNI_OnLoad`, `android_hosted`, no `ios7_` object), and ScummVM's own Java
glue copied into `android/engine`. That module's CMake links the archive with the bridge's
portable core (`bridge/pt_host.*` and `bridge/pt_cursor.*`, shared with `PTScummVM.mm`), the readers and the JNI
shell into `libscummvm.so` (16 KB pages). The hosted mode (`android_hosted`): one engine
thread for the process, `scummvm_main()` once per session, host jobs at every poll and
while paused, fatal errors heard by the shell's log watcher (`errorHeard`, `Common::setLogWatcher`)
and the engine thread parked, keys through the backend's own queue, the
engines' own key bindings (not Android's AC_BACK for Skip).

**Never build from `~/Developer/pointyclicky-build/scummvm`.** That shared tree
went stale: for a week (from bed00ff4 to 87928f7b, Nov 2026) the libraries were
built from it without committed patches (the 3D screenshot guard, the
session-restart guard, pt_state's `instantiateScummFile`), and v1.4.3 shipped a
crash on Continue and was pulled. Nor from any other tree an earlier build,
rig or agent has touched: a fresh extract every time.

Patch order (the `PATCHES` list in the script): `grim_mouse.patch` first,
then `grim_edition.patch` (written on top of Grim Mouse's files), then
everything else; the others apply to the pristine tree on their own and give
the same tree in any order (checked 17 Nov 2026), alphabetical in the list. A
new patch goes into `PATCHES` where it belongs; if it is made on top of another
patch, after that one. `JOBS=6` in front of either script limits how many files
compile at once (every core by default).

What the script runs underneath, step by step:

```sh
tar xzf scummvm-v2026.4.0.tar.gz && mv scummvm-2026.4.0 scummvm   # a NEW folder, outside any git repo
(cd scummvm && for p in <PATCHES in order>; do git apply ../pointandtap/ScummVMKit/patches/$p; done)
pointandtap/ScummVMKit/rooms/apply.sh ./scummvm
pointandtap/ScummVMKit/build-deps.sh sim .                       # -> ./deps/sim/{include,lib}  (~1 min)
pointandtap/ScummVMKit/build-deps.sh dev .                       # -> ./deps/dev
DEPS=./deps/sim pointandtap/ScummVMKit/build-lib.sh sim ./scummvm ./build-sim ./out
DEPS=./deps/dev pointandtap/ScummVMKit/build-lib.sh dev ./scummvm ./build-dev ./out
```

`build-deps.sh <sim|dev> <scratch>` downloads the four codec tarballs into
`<scratch>/deps-src` once (sha256-pinned), unpacks them per target, runs each
package's own `configure --host=aarch64-apple-darwin --disable-shared` with
a clang wrapper that targets `arm64-apple-ios17.0[-simulator]` + the matching
sysroot and `-Os`, and installs into `<scratch>/deps/<target>`. Only `.a`
files and headers are kept (no `.la`, no pkg-config). Quirks it handles:
libvorbis' darwin branch hard-codes `-force_cpusubtype_ALL` (today's `ld`
rejects it) and `-g` (sed'ed out); libmad (2004) gets libogg's `config.sub`/
`config.guess` so it recognises an arm64 Apple host, and its gcc-only `-f`
flags are never added because we pass `-Os` rather than `-O2`.

`build-lib.sh` then expects the deps in `$DEPS` (default `<build-dir>/../deps/<target>`),
passes them as `--with-{ogg,vorbis,flac,mad}-prefix`, refuses to go on if
`config.h` does not end up with all three `USE_*` defines, and appends the
five archives to the `libtool -static` line. Each run takes about a minute
for configure and ~2 min to compile on an M-series Mac (incremental after
that). The engine list is the `ENGINES` variable at the top of the script
(`--disable-all-engines` + one `--enable-engine` each, with `--enable-highres`
because `agos2`/Simon 2 needs it); delete the build dir when you change it
(delete `config.mk` + `config.h` to re-run configure only). The script wraps
clang so that `configure --host=ios7-arm64` targets
`arm64-apple-ios17.0[-simulator]` instead of its hard-coded
`-miphoneos-version-min=7.1`, swaps configure's `-O2` for `-Os`, then archives
exactly the objects of the Makefile's link line minus `ios7_main.o` (which
defines `main()`). The bridge defines the `iOS7_argc/argv` globals that file
would have provided. No external library is needed — only the SDK's `libz`.

**Simon 1 and 2's hint reader** (`bridge/PTAgosProbe.cpp`, 10 Nov 2026) reads
the AGOS engine's members straight from the bridge, as the walkthrough rig does,
so it compiles the engine's own headers: `include/agos/*.h` are copies from the
patched tree the library was built from. Whenever the library is rebuilt with a
change to `engines/agos/*.h` (a patch, a new ScummVM), copy them again
(`agos.h detection.h intern.h intern_detection.h vga.h`); a layout check against
the library's own accessors makes a stale copy read nothing rather than garbage
(and logs "PTAgosProbe: the engine's layout isn't what this build expects").

**Blade Runner's and The Longest Journey's hint readers** (`bridge/PTBladeRunnerProbe.cpp`,
`bridge/PTStarkProbe.cpp`, 15 Nov 2026) are built the same way, from
`include/bladerunner/` and `include/engines/stark/` (plus `include/stark/detection.h`),
copies from the 2026.4.0 tree (no patch touches either engine's headers), so the
library needed no rebuild. What each reads is the game's `probe.md` in
walkthroughs/games/<game>/. Blade Runner: the scene, McCoy's clues (names from the
CLUES text), the game flags (`b<n>`) and globals (`v<n>`), and by name `ended` (an
ending has played: `_gameOver`, 21 Dec 2026); its layout check is
GAMEINFO.DAT's counts (288 clues, 800 flags, 100 globals). The Longest Journey: the
room as level * 100 + location (the stark room adapter's `* 256` is no longer
asked: the bridge's currentRoom reads the reader), the inventory switched on (the
first four items are the interface's), and each value the book's `probe` table
names, from the loaded tree or the engine's state store (`PTScummVM.bookValues`).
Either logs "...the engine's layout isn't what this build expects" and reads nothing
if a copy goes stale.

**Broken Sword 1's hint reader** (`bridge/PTSword1Probe.cpp`, 15 Nov 2026) is built
the same way, from `include/sword1/` (plus `include/gui/debugger.h`, which its
console.h needs), copies from the 2026.4.0 tree (the only sword1 change in the tree
is `pt_room.cpp`, no header), so again no rebuild. The game keeps its whole story in
one static array, `Logic::_scriptVars` (walkthroughs/games/sword1/probe.md): the
room (SCREEN, 909), the pockets (item n while POCKET_1 + n - 1 is set, named as the
walkthrough names them: the designers' names, "beer towel"; the game shows none), every variable as `v<n>`, and the player's turn (MOUSE_STATUS
bit 1, no control panel; the end panel counts as the player's, so the last step ticks).
Its layout check is the library's `mouseIsActive` and `isPanelShown` against what it reads.

**Broken Sword II's hint reader** (`bridge/PTSword2Probe.cpp`, 16 Nov 2026), the same
way again, from `include/sword2/` (2026.4.0 copies; the tree's only sword2 change is
`pt_room.cpp`), no rebuild. The story is the 1345 global variables, resource 1
(walkthroughs/games/sword2/probe.md): the room (LOCATION, 62; 128-132 are title
screens, not play), the pockets as menu_master builds the bar (item n, by its menu
icon, while any of its variables is set: George's list and Nico's, the Mayan stone
v322 == 1 or 2; the table is generated from the script by walkthroughs/engine/sword2.py),
every variable as `v<n>`, who plays (`player`: 8 George, 90 Nico) and the player's turn
(the human on, no video, no conversation, nobody dead). The end (v831 = 3) is kept:
after the credits the game wipes every variable and sets DEAD, and the reader goes on
reporting the end until a game is loaded or started. Its layout check is the library's
`getMouseMode`, `getFadeStatus` and `canSaveGameStateCurrently` against what it reads.

It also keeps conversations out of saves. A sword2 save made inside a conversation
crashes the game when loaded (the subjects aren't saved: `openResource` asserts on a
bad id). The engine already refuses a save then (the human is off while the subjects
are up; proved on the rig), and the bridge holds it whatever the engine says
(`inConversation`: Mouse::_choosing or IN_SUBJECT set, in `canSaveNow` and every save).
Such a save from elsewhere is refused at load (`slotLoads`) and at a Continue boot
(`saveFileLoads`: the game opens on its own panel instead).

**Discworld's hint reader** (`bridge/PTDiscworldProbe.cpp`, 16 Nov 2026), the same way,
from `include/tinsel/` (copies from the library's tree, which carries
tinsel_host_save.patch: its tinsel.h is the patched one) plus `include/common/coroutines.h`
and `memstream.h`; no rebuild. Discworld (gameid dw, Tinsel 1) and, since 17 Nov 2026,
Discworld II (dw2, Tinsel 2), each by its own layout (see below).
What it reads (walkthroughs/games/dw/probe.md) goes through the engine's own public
calls: the room is the hash of the scene's file name, exactly as the room adapter
(`rooms/tinsel`) gives it (the title screen is -1), so journals and the published room map
(content/maps/dw.json) keep their ids; the walkthrough numbers scenes by their place in INDEX
(`GetSceneHandle() >> 23`, reported as `scene`), and books.py maps the book's rooms to the
hashes through the probe table; what's carried is every inventory object n with
`Dialogs::inventoryPos(n) != INV_NOICON` (the Luggage's, Rincewind's or in hand); every
Glitter global is `v<n>` (`GetGlobal`, 388). The player's turn is the runthrough's: control
on, the pointer shown, no video, no menu. The end (v281 = 5, the custard tart's sunset)
counts as the player's turn, so the last step ticks while the closing scenes play; the
restart after the credits puts v281 back to 1 and the journal keeps what it ticked. Its
layout check is the library's `pt_room_tinsel` and `canSaveGameStateCurrently` against
what it reads. Saves need no guard of the bridge's own: the engine's
`canSaveGameStateCurrently` (tinsel_host_save.patch) already refuses one with a window
(the conversation's included) or a menu open, without control or during a video.

Discworld II reads the same way (walkthroughs/games/dw2/probe.md), by a layout of its own
in the same file: gameid dw2, TinselVersion 2, 536 globals (GetGlobalCount, GDATA's), the
scene's place in INDEX `GetSceneHandle() >> 25` (`SCNHANDLE_SHIFT`), its 131 carriable
objects (197 the Ring, 65582 on; the conversation's subjects, 65537-65581, left out), the
end v463 = 1 ("Sometime later." after the tower). Its title is a scene like any other to
the room adapter, so the reader gives its hash too. The room is the name hash, as for
Discworld, so content/maps/dw2.json keeps its ids; books.py maps dw2's book through its
probe table's room_hash the same way.

**Beneath a Steel Sky's and Flight of the Amazon Queen's hint readers** (`bridge/PTSkyProbe.cpp`,
`bridge/PTQueenProbe.cpp`, 20 Nov 2026), the same way, from `include/sky/` and `include/queen/`
(2026.4.0 copies, plus `include/graphics/big5.h` and `font.h`, which sky.h and control.h need; the
tree's only change to either engine is its `pt_room.cpp`), no rebuild. Beneath a Steel Sky
(walkthroughs/games/sky/probe.md): the room is SCREEN (-1 until the intro is over), every script
variable is `v<n>` (838), what Foster carries is his pockets (Var[69-98]) and LINC-space's lists
(Var[512-601]) by compact id, the things on screen are the mouse list's (names from a table of the
game's cursor texts, decoded on the Mac by walkthroughs/engine/sky.py: the engine would decode
them into its own buffer), and the player's turn is the runthrough's (the pointer live, not
stopped, no control panel; the ending's screen, 85, counts as the player's so the last step
ticks). Its layout check is the Logic's own Control, Mouse and compacts, and the library's
`fetchCpt` against what it reads. Flight of the Amazon Queen (walkthroughs/games/queen/probe.md):
the room is `Logic::currentRoom`, the 211 game-state values are `v<n>`, each object's "shown"
(name > 0) is `o<n>` (in the object states), what Joe carries is every item with a positive name,
the room's things are its zones (boxes in room coordinates, `cameraX` from the scroll), and the
player's turn is no cutaway and Joe not walking or talking. The rig's three hooks
(rig/patches/queen.patch) are the rig's only. Its layout check is the library's `gameState`,
`findInventoryItem` and `pt_room_queen` against what it reads.

**Myst's hint reader** (`bridge/PTMystProbe.cpp`, 25 Nov 2026), the same way, from `include/mohawk/`
(2026.4.0 copies, byte for byte the release tarball's; no patch touches mohawk) plus `include/audio/timestamp.h`,
`include/common/rational.h` and `include/video/subtitles.h`, which mohawk/video.h needs; no rebuild. What it reads is
walkthroughs/games/myst/probe.md: the card as `pt_room_mohawk` gives it (-1 in the opening, the menu and the credits),
the page in hand (`holds`, named by the walkthrough's names), every MystGameState field as `v<n>` and the pages in the
books as `b<n>`, numbered by `bridge/PTMystFields.h`, the one table the walkthrough rig includes too (rig/build.sh
copies it) and engine/myst.py reads. The player's turn is `isInteractive`. Its layout check is `pt_room_mohawk` and
the stack's `getVar(106)` (MystGameState's ending) against what it reads.

**Sierra's SCI games' hint reader** (`bridge/PTSciProbe.cpp`, 30 Nov 2026), the same way, from `include/sci/`
(2026.4.0 copies, byte for byte the release tarball's; no patch touches sci) plus `include/audio/mididrv.h` and
`include/common/macresman.h`, `span.h` and `timer.h`, which sci's headers need; no patch, no rebuild. It defines
`ENABLE_SCI32` as the library's build does (the engine's layout depends on it). One reader for every SCI game
(SCI1 to SCI32), proved on Gabriel Knight (walkthroughs/games/gk1/probe.md): the room is global 13 as `pt_room_sci`
gives it, every global is `v<n>` (signed 16 bits; 0 where the game keeps an object), what's carried is each item of
the inventory's list (global 9) whose `owner` is the hero (global 0), numbered by its place in the list, and the
player's turn is User's (global 80) `controls` and `input` (`canInput` before SCI1.1). Properties are found by
selector name through the engine's own `lookupSelector`, so the reader never asks which SCI is running. What differs
from game to game is in the game's book, not here: its `probe` table gives each flag where the game keeps it
(`"b116": "g134&2048"`: global 134, mask 2048; `l<script>.<n>` reads a loaded script's local), written by
`server/api/books.py` from the walkthrough's probe table, and `inventory` / `ego` name other globals for a game that
keeps those elsewhere. Every address is checked before the engine's lookups are asked (theirs end the game on a bad
one). Its layout check: the Kernel's SegManager is the state's, the globals are script 0's locals, and
`pt_room_sci` agrees with global 13. Android compiles the same file (the engine's CMakeLists.txt; its library is
built with sci32, so `ENABLE_SCI32` holds there too), signed off in android/engine/API.md.

**The Legend of Kyrandia's hint reader** (`bridge/PTKyraProbe.cpp`, 1 Dec 2026), the same way, from `include/kyra/`
(2026.4.0 copies, byte for byte the release tarball's: kyra_v1.h, engine/kyra_lok.h and what they include; the
only patch near them, the room adapter's friend line, is in kyra_v2.h, which Book One doesn't need) plus
`include/common/rendermode.h` and `formats/iff_container.h`; no patch, no rebuild. None of the copies' `#if`s
(`RELEASE_BUILD`, `ENABLE_LOL`) touch a layout it reads. What it reads for Book One (`KyraEngine_LoK`) is walkthroughs/games/kyra1/probe.md: the scene as `pt_room_kyra` gives it, Brandon's ten slots and the item in his
hand (the game's item numbers, named by kyra.dat's table), the game's own tables as `v0`-`v15` and the 800
flags as `b<n>`, numbered as engine/kyra.py numbers them. The player's turn is `_isSaveAllowed` (set only while
the main loop polls, the app's save rule too), the ending counted as the player's once Malcolm is beaten. Its
layout check: Brandon is `&_characterList[0]`, the scene is `pt_room_kyra`'s, and all 800 flags agree with the
library's own `queryGameFlag`. Android compiles the same file (the engine's CMakeLists.txt).
Book Two, The Hand of Fate (`KyraEngine_HoF`, 12 Dec 2026), is a branch of its own in the same file, from
`include/kyra/engine/kyra_v2.h` (the patched copy: the room adapter's friend line, which moves nothing),
`engine/kyra_hof.h` and what they include (graphics/wsamovie.h, screen_v2.h, screen_hof.h, script/script_tim.h,
text/text.h, text_hof.h, gui/gui_v2.h, gui_hof.h; script_tim.h's `ENABLE_LOL` changes only TimAnimator, which HoF
holds by pointer). What it reads is walkthroughs/games/kyra2/probe.md, once the scenes and the item list exist:
the scene Zanthia is in (`_mainCharacter.sceneId`), her twenty slots and the item in her hand (the game's item
numbers, 0-175, named by its own C_CODE text, string 54 + the item, through the library's `getTableString`), the
chapter and the cauldron as `v0`-`v1` (engine/kyra2.py's VAR_FIELDS) and the same 800 flags. The player's turn is
`_isSaveAllowed`, the ending (flag 493, the Hand beaten) counted as the player's so its last step ticks as the
outro starts. Its layout check: the scene is `pt_room_kyra`'s, Zanthia's is in the scene list, and every flag
agrees with `queryGameFlag`. Book Three, Malcolm's Revenge (`KyraEngine_MR`), is a third branch
(9b203a59): the scene, Malcolm's ten slots and his hand, the 800 flags, chapter, mood, score and costume
(walkthroughs/games/kyra3/probe.md).

**Gobliiins' hint reader** (`bridge/PTGobProbe.cpp`, 1 Dec 2026), the same way, from `include/gob/` (copies of the
tree the library is built from: gob.h, game.h, inter.h, goblin.h, map.h, variables.h, hotspots.h (Bargon Attack's
turn, 23 Dec 2026) and what they include, three of
them patched by `gob_saves.patch`, whose members it doesn't read; `--check-headers` keeps them current) plus
`include/common/text-to-speech.h`; no patch, no rebuild. None of the copies' `#if`s (`USE_TTS`, off in both config.h
files; `REDUCE_MEMORY_USAGE`, macros only) touch a layout it reads. What it reads is walkthroughs/games/gob1/probe.md,
Gobliiins (`kGameTypeGob1`) only: the room is the running script as `pt_room_gob` hashes it (a level is one script,
the ending FINAL.TOT); every variable is `v<n>` by byte offset (rawVars element n is the 32 bits at offset n: degob's
`var32_n`, the app's saves' numbering); the level's things' objects' states are named vars `o<level*100+item>`
(`_objects[_itemToObject[item]]->state`); what's carried is Dwayne's pocket, `level*100 + _itemIdInPocket`, named by
the pocket box's own string (variable 1800, DOS code page 850, while 1164 says it names the pocket's object: "" for
the moment before). The level is the walkthrough's (1-22), from a table of the levels' scripts and their numbers in
v3012 (engine/gob.py's `_levels`). The player's turn: a level's script is up, v3012 is that level's (on a won level's
code screen it is already the next one's, and typing a code writes it for a moment), its things are loaded (Map's
`_sourceFile` is the script's name: for a moment after a level's script starts the pocket is the last level's), and
v236 and v1140 are 0; the ending counts as the player's, so the last step ticks. Nothing level-bound is reported
outside the player's turn. Its layout check: the game type is `getGameType()`'s, the script is `pt_room_gob`'s, and
once a level has loaded, Goblin's variable references are the ones `initVarPointers` set (456 and 420) into these
variables. Android compiles the same file (the engine's CMakeLists.txt).
**Gobliins 2** (11 Dec 2026) is the same file's other branch (`captureGob2`), from the same headers, no patch, no
rebuild. A script is a screen of a world, not a level (MENU.TOT calls each GOBnn.TOT as a sub-script; its saves are
the game's own, `kPtRecipes`). What it reads is what walkthroughs/engine/gob2.py and the walkthrough's probe table
name: the room is the screen as `pt_room_gob` hashes it (GOBnn.TOT; the book's `room_hash`, so the book's rooms map
as gob1's do), and while MENU.TOT runs, the screen it names in var8_14936 (the last shown or the next); what's carried
is the screen's world's items (world from the room: 1-3 and 100 world 1, 4-8 2, 9-11 3, 12-13 4, 14-16 5, 17-20 6,
21-23 7; each world's item count is MONDEn.CAT's), `world*100 + index`, while the item's byte var8_3172+40*index+39
is 1 or Fingus (v6804) or Winkle (v6820) holds it (gob2_run.py's `carried`), named by the item's own name in the
variables (var8_3172+40*index, the game's language, capitals said as "Bottle"). For both games the raw read gives
every `v<n>` (32 bits at byte n) and every `b<n>` (the byte at n: Gobliins 2's flags are bytes), so a book needs no
`probe` store. The player's turn: a screen's script waits at its hotspots (`GobEngine::_ptEvalWait`, gob_saves.patch's,
the one patch member read) and v240 (a screen change asked for) is 0; the ending (FINAL.TOT) counts as the player's.
The layout check is the game type and `pt_room_gob`.
**Goblins 3** (12 Dec 2026) is the third branch (`captureGob3`), the same headers, no patch, no rebuild; it reads what
walkthroughs/games/gob3/probe.md names. The room is the screen as `pt_room_gob` hashes it (EMAP10nn.TOT, EMAPBBnn.TOT,
FINAL.TOT; the book's `room_hash`), and while MENU.TOT runs, the screen it names in var8_2320. What's carried is the
screen's items (index k, 1-51): byte var8_29672+40*k+39 at 1, or v244 (the first goblin's hand, the only one that
holds) at k; an item's number is the screen it was first listed in * 100 + k, the inventory carrying over between
screens (`kG3Screens`, gob3.py's `item_id` printed from the game's lists: the coin is 101 from the ship to the end);
its name is the screen's own, var8_29672+40*(k-1). The player's turn: `_ptEvalWait`, byte 3670 (the screen being
left) 0, and neither goblin acting (v240, v4072 at 0); FINAL.TOT counts as the player's. Its saves are the game's own.
**Woodruff** (14 Dec 2026) is the fourth branch (`captureWoodruff`), the same headers, no patch, no rebuild; it reads
what walkthroughs/games/woodruff/probe.md names. The room is the screen as `pt_room_gob` hashes it (EMAP20nn.TOT; 35 the
ending, 44 the transportozon's map), and while MENU.TOT runs, the screen it names in var8_356. What's carried is every
item (index k, 0-119) whose byte var8_20336+40*k+39 is 1 (a box's contents too) or that Woodruff holds (v244 at k),
numbered 100 + k and named by its own record, var8_20336+40*k. The player's turn: `_ptEvalWait`, byte 3466 (the screen
being left) 0 and v240 (the thing he acts on) 0; EMAP2035 counts as the player's. Its saves are the game's own.
**Bargon Attack** and **Lost in Time** (23 Dec 2026, for 1.8.3) are the fifth and sixth (`captureBargon`, `captureLit`),
the same headers and hotspots.h, no patch for the reading. Bargon (walkthroughs/games/bargon/probe.md): the room is the
screen as `pt_room_gob` hashes it, and while MENU.TOT runs the last screen read; what's carried is every item (k 0-39)
whose byte var8_1180+40*k+39 is 1 (the wallet's and the arm unit's contents too) or that Bob holds (v312 at k),
numbered 100 + k and named by its record in sentence case, PRG and F kept (bargon.py `nice`). The player's turn:
`_ptEvalWait`, v240 0, and no line waiting for a click (the live hotspots all the whole screen or a pixel, bargon_run.py
`pause`, read from Hotspots' list); FIN.TOT counts as the player's. Lost in Time (walkthroughs/engine/lit.py): the room
is the screen (EMAM10nn, EMAM11nn: films), and while MENU.TOT runs the screen var8_4532 names; what's carried is the
part's items (byte 13433: 1-3), k 1-59, byte var8_5784+40*k+39 at 1 or v244 at k, numbered part*100 + k and named by
record k - 1 (as Goblins 3's). The player's turn: `_ptEvalWait` on a screen (or EMAM1110, the one film with hotspots),
byte 13366 (leaving) 0, v240 0; EMAM1042 (the bridge, the ending) counts as the player's. Both proved by a Continue
into every step save of their runthroughs, each read as the matcher twin reads the same save.

**Lure of the Temptress' hint reader** (`bridge/PTLureProbe.cpp`, 8 Dec 2026), the same way, from `include/lure/`
(copies of the tree the library is built from: lure.h, game.h, room.h, res.h, hotspots.h, fights.h, strings.h and
what they include; lure.h carries the room adapter's friend line, which moves nothing; sound.h, the one header
lure_adlib_volume.patch touches, isn't included); no patch, no rebuild. What it reads is what walkthroughs/games/lure's
steps test (its book's `probe`): the room as `pt_room_lure` gives it (-1 while a room fades, 999); what Diermot
carries, every hotspot whose room is his (1000), numbered by hotspot id and named by the game's own strings in the
inventory menu's order; the value table (`Resources::fieldList`, 90 fields) as `v0`-`v89` and the groats as `v90`,
as engine/lure.py numbers them. The player's turn is the runthrough's (lure_run.py's `control`) less what only the
rig's patch sees (a popup menu, an info dialog, a wait for a press) and Diermot walking: `_saveLoadAllowed` (off
while an animation plays), no fight, the cursor state CS_NONE, no talk, no room change pending (fields 7 and 8), no
restart, capture or restore under way, and Diermot in the room shown. Its layout check: the room is `pt_room_lure`'s,
the room and resources are the singletons the game uses, the first hotspot is the one `getHotspot` finds by its id,
and all 90 fields are `getField`'s. Android compiles the same file (the engine's CMakeLists.txt).

**Cruise for a Corpse's hint reader** (`bridge/PTCruiseProbe.cpp`, 11 Dec 2026), the same way, from `include/cruise/`
(copies of the tree the library is built from; no patch touches the engine): no rebuild. The room is SUPER's `salle`
(the number the game gives each room, as walkthroughs/engine/cruise.py numbers rooms; ScummVM's room adapter
`pt_room_cruise` still hashes the walk mask for the room map); what Raoul carries, every loaded overlay's object but a
talk topic whose state is below -1 (buildInventory's list), numbered overlay * 1000 + object by the game's sorted
overlay list; and the book's stored values (`probe`: "SUPER:10:w" a word of an overlay's own data, "...:b" a byte,
"S01#5" an object's state), read while that overlay is loaded. The player's turn is the runthrough's (cruise_run.py's
`control`) less Raoul's walk. Its layout check: SUPER's export table puts `salle` at the offset read, and every
loaded overlay is one of the game's. Android compiles the same file (the engine's CMakeLists.txt, 12 Dec 2026).

**Toonstruck's hint reader** (`bridge/PTToonProbe.cpp`, 14 Dec 2026), the same way, from `include/toon/` (copies of the
tree the library is built from, the `toon_*.patch` fixes in it; `--check-headers` keeps them current) plus
`include/video/smk_decoder.h`, `video_decoder.h`, `image/codec-options.h`, `common/bitarray.h`, `bitstream.h` and
`audio/audiostream.h`, which toon's headers need; everything it reads is public (ToonEngine's accessors, `State`,
`Location`, `HotspotData::getData`). What it reads is walkthroughs/games/toon/probe.md, all of it in `Toon::State`: the
place as `pt_room_toon` gives it, the credits (place -1 entered from a place: `loadScene(-1)`, the end) as 256, so the
app's journal, which records rooms 0 and up, sees them (the book carries 256: walkthroughs/engine/toon.py's
`probe_room`); what Drew carries, the bag's slots and the item in hand (`_mouseState`), by the game's item numbers
(no names: the inventory shows pictures); the 256 globals as `v<n>` and the 2048 flags as `b<n>`; and the book's
stored values (`probe`: `"o24000": "rif"`), a hotspot's priority (word 7) by place * 1000 + index, live in the place
Drew is in, else as its place was left. The player's turn is the game's own save rule with no event script running,
the credits counted as the player's so the last step ticks. Its layout check: the place is `pt_room_toon`'s and all
2048 flags agree with `State::getGameFlag`. Android compiles the same file (the engine's CMakeLists.txt).

**Sanitarium's hint reader** (`bridge/PTAsylumProbe.cpp`, 27 Dec 2026), the same way, from `include/asylum/` (the
fifteen headers it compiles against, copies of the tree the library is built from, `asylum_tap_walk.patch`'s `scene.h` among
them; `include/engines/asylum/shared.h` too, which `resources/data.h` names so). Everything it reads is public
(AsylumEngine's accessors and `isGameFlagSet`, `Scene`, `WorldStats`, `Actor`, `Object`). The room is the chapter
(1-13) as `pt_room_asylum` gives it; what the player character carries is the ring's items as `chapter * 100 + item`
(a chapter numbers its items from 1, and only speaks their names); the player's turn is the game's own save rule with
the pointer shown and the player not held by a script (`kActorStatusDisabled`); `ego` is who the player is playing
(SharedData's player index, which chapter 9 switches between its three characters); the 4160 flags are `b<n>` and the
chapter's objects' flags `v<index>`; the book's stored values (`probe`: `"o<id>": "obj"`) are an object's flags by its id
in the chapter loaded. It reads once a chapter is loaded, with the menu or a film in front too (the room -1 then, never
the player's turn), since THE END's flag 901 (`kGameFlagFinishGame`) is set just before the finale's film and the menu's credits: chapter 13's
script 5, as Max breaks the last globe, is the only place that sets it, and a new game clears it (`resetFlags`). A book's
`end` is `b901: 1`, which the matcher reads on every reading, cutscenes included. Its layout check: the chapter is the room adapter's, and the chapter's lists are no longer than
the game allows (400 objects, 50 actors), made with the scene in front (the room adapter reads only then) and standing
behind the menu or a film. Android compiles the same file.

**The Last Express's hint reader** (`bridge/PTLastExpressProbe.cpp`, 28 Dec 2026), from `include/lastexpress/` (the
twenty-one headers it compiles against, copies of the tree the library is built from, the room adapter's `header.diff` in
`game/logic.h`), with their members opened as DreamWeb's are: the game keeps its state in LogicManager's private arrays,
with no accessors. It reads once a game is under way (a game file open, the train laid out, the part 1-5 and the clock
started), with the egg or a film in front too. The room is where Cath is, as `pt_room_lastexpress`
gives it (`car * 100 + location * 10 + compartment`, rooms/README.md), and `roomName` the view's own scene file (the
node's `sceneFilename`), finer than the room; the room is -1 while the egg is open, at boot or mid-game (the egg's map
is a scene of its own, off the train: car 0, `CLOCK01`), seen 28 Dec 2026. What Cath carries is every item he has (`Item::haveIt`), by the game's item
numbers 1-31, named where the engine names them (`InventoryItem`: "match box", "telegram", "scarf", "firebird"...; the
rest numbered only). The player's turn is the game's own test for the train in front (its mouse handler is the
navigation's, as `engineEventHandler` asks) with no film, fight or egg over it. Named vars: `chapter` (the part), `time`
(the game clock in ticks, 900 a minute) with `clock` (hhmm) and `day`, `jacket`, `node`, `car`, `position`, `location`,
`closeUp`, `item` (the item in his hand), `egg` (which of the six save files plays), `savePoint` and `lastSavePoint`,
`grace` (a rewind still undoable), `menu`, `fight`, `film` and `ended`. Raw: the 128 globals are `v<n>` (`GameGlobals`:
`v11` the part, `v1` the jacket), every film seen `b<n>` (`_doneNIS`, 512), each item's place `o<n>` (`Item::floating`)
and whether Cath has it `w<n>`; the book's stored values (`probe`) are a door's status (`"d<n>": "door"`) or a
character's place (`"c<n>": "char"`, numbered as Cath's room). **THE END is `b191`**: `kEventFinalSequence`, set by
`playNIS` only as the final sequence (the win, `LogicManager::winGame`, from Anna's last scene; the F4 debugger's skip
also reaches it) has played, before the credits and the egg; no death or other ending plays it, and a rewind restores the films seen with
the rest of the save point. A book's `end` is `b191: 1`, which the matcher reads on every reading, cutscenes included.
Its layout check: the room adapter's number is Cath's place as read here. Android compiles the same file.

If you re-run the header dependency check after touching the bridge:
`clang++ -MM PTScummVM.mm` with the flags from `project.yml` (plus `-I<build-dir>
-I<scummvm-src>`) lists what to copy into `include/`; `--check-headers` keeps the copies current.

## What the patches do

- `bladerunner_fixes.patch` (16 Nov 2026): Blade Runner's known bugs that
  reproduce on GOG's release, fixed in our build only (docs/excellent/bladerunner.md
  has the triage, the evidence and what was left). Two script fixes from
  bugs.scummvm.org #12599, each behind `#if BLADERUNNER_ORIGINAL_BUGS` like
  ScummVM's own fixes in the engine: Dektora's vase no longer gives the KIA a
  recording of a conversation that wasn't spoken (after McCoy says he's from
  the LPD, `nr07.cpp`), and Runciter's parting line in Act 4 is the frightened
  one once McCoy has pulled his gun on him, even after a plain talk first
  (`rc02.cpp`). Script files only; no game data, no header (the bridge's
  `include/bladerunner/` copies stay good).
- `grim_actor_collision.patch` (24 Dec 2026): Grim Fandango's beaver dam: a
  beaver put out with the extinguisher runs at a burning one to catch fire again
  (`bd.beaver_re_ignite`: until within 0.2), and never got there, running on the
  spot for ever. `Actor::moveTo` gave a walking actor whose collision mode is
  Off a sphere of its own (cdb12116f7, 2011, for set hl: Manny's mode is never
  set there, but Raoul must stop him); the two beavers' spheres (0.154 each) held
  them 0.308 apart. Now an Off actor is a point in `handleCollisionWith`: it
  still runs into others' spheres and boxes, but takes up no room itself. A bug
  in stock ScummVM (master too): it stands alone on the pristine tree, prepared
  for upstream and not sent (docs/upstream/README.md, 20). `actor.cpp` only. The
  Grim repo's docs/proof.md, fix 46, has the evidence and what was rechecked.
- `grim_fixes.patch` (17 Nov 2026): Grim Fandango's known bugs that reproduce
  on our copy, fixed in our build only (docs/excellent/grim.md has the triage,
  the evidence and what was left). Both are ScummVM's own fixes made after
  2026.4.0, brought back: a costume's colormap no longer stays on the costume
  below it (bugs.scummvm.org #11818; f87be13f, 43da409c, 90c2bd1a: Manny's
  Thunder Boy suit went black after a knock, a ladder or the coffee pot, orange
  at the snow machine), and a spoken line takes the volume and pan the script
  gives it (#13047; c8dea40e, adapted to 2026.4.0's iMUSE: every line played at
  full volume, Glottis yelling over Nick). `costume.cpp`, `costume/*component*`,
  `actor.cpp/.h`, `lua_v1_text.cpp`; applies after grim_mouse.patch and
  grim_edition.patch (both touch actor.cpp/.h). The bridge's copy of
  `include/engines/grim/actor.h` is the patched one since 25 Nov 2026
  (`--check-headers`); PTGrimProbe reads only `g_grim` and Lua, never an Actor's layout.
- `scumm_se_repeated_speech.patch` (14 Nov 2026): Monkey Island 1 and 2
  Special Edition voices play to the end. The 1990 scripts print some lines
  several times in a few frames (the SCUMM Bar pirates' "GROG!!!" and "Har Har
  Har": three prints in one frame, three times over, with a blank `" "`
  between; MI2's "CRASH!"), and each print is a cue for the same whole SE clip,
  so stock ScummVM restarted the voice every time, or stopped it at the blank,
  and it was cut short after a few frames. Now a new message by the same
  speaker with the same line (the SE's own text hash, `SoundSE::getSpeechHash`)
  leaves a voice that is still playing alone, and so does a blank: the text
  still changes, the voice plays out. Only when the SE voices are in use
  (`shouldInjectMISEAudio()`); every other game, and MI with its original
  audio, is unchanged. `actor.cpp`, `scumm.h`, `sound.cpp/.h`, `soundse.cpp/.h`;
  against the tree as the other patches leave it (after `soundse_wma.patch`).
- `agos_live_subtitles.patch`, `sci_live_subtitles.patch`, `sky_live_subtitles.patch`,
  `tinsel_live_subtitles.patch` (11 Dec 2026): a Subtitles change mid-game (the pause
  menu's tickbox through `pt::engine::setSubtitles`, or ScummVM's own options) takes
  effect from the next line, where these engines read `subtitles` only at start. Each
  engine's `syncSoundSettings` now sets it as its own options do: Steel Sky CD's
  `SF_ALLOW_TEXT`/`SF_ALLOW_SPEECH`, AGOS talkies' `_subtitles` (with init's rules; the T
  key writes the key back), Tinsel's `_config->_useSubtitles` (a new override), SCI's
  message type (`syncMessageTypeFromScummVM`, as after a restore; not LSL6 hires). The
  review and every game's row: docs/SUBTITLES.md.
- `scumm_mise_subtitles.patch` (6 Dec 2026): Subtitles off works in Monkey
  Island 1 and 2 played with the Special Edition voices. Three causes. MI1's
  boot script sets `VAR_NOSUBTITLES = 0`, which `writeVar()` turns into
  `subtitles=true`: ignored when the SE voices are in use. At start
  the engine turned subtitles back on for any v5-7 game without a speech file
  (`scumm.cpp`, "talkie edition without sfx file"), and the SE has none: that
  now skips a game whose SE voices are in use. And the classic v5 game has no
  speech of its own, so `CHARSET_1()` drew every line: its "subtitles
  off and this line is spoken" test only knew a talkie's charset code 10
  (`_haveActorSpeechMsg = false`), and the SE voice is only queued, not yet
  playing, when the text is drawn. Now `Sound::startRemasteredSpeech()` says
  whether the line is spoken (its SE clip started, or is still playing as a
  repeat), and `CHARSET_1()` treats that as code 10 does: with `subtitles`
  off the text isn't drawn; the line still plays and times out as before. A
  line the SE has no voice for keeps its text. Only when
  `shouldInjectMISEAudio()`; `scumm.cpp`, `script.cpp`, `string.cpp`, `sound.cpp/.h`; written on top of
  `scumm_se_repeated_speech.patch` (listed after it in the build script).
- `soundse_wma.patch` (11 Nov 2026): Monkey Island 1 played from GOG's
  Special Edition (`Monkey1.pak` + `audio/*.xwb`) gets all its music. ScummVM
  plays the original game with the SE's audio banks, and 19 of the 25 tracks in
  `MusicOriginal.xwb` (and 19 effects in `SFXOriginal.xwb`) are xWMA, which
  stock 2026.4.0 skips ("createSoundStream: WMA codec not implemented"; the
  `HeaderlessWMAStream` was `#if 0`, upstream too): only the 6 PCM tracks played.
  ScummVM's own WMAv2 decoder (`audio/decoders/wma.cpp`, always compiled, but
  dead-stripped from the app until now) does the decoding; the patch turns the
  stream on and feeds it right: one block-align packet per call (XACT's packet
  size and bit-rate tables), the standard xWMA extradata (flags 0x1F, as FFmpeg's
  xWMA demuxer), FFmpeg's bit-rate normalisation (the mono effects claim 96 kbps
  but are 48 kbps), the codec's two-frame start delay dropped and its last frame
  flushed (`WMACodec::flush()`, the one addition to the decoder), so the length
  is the bank's exact sample count; seeking (CD start offsets, loop points,
  Continue) decodes from the start and drops. Every WMA entry of both banks
  decodes sample-for-sample like FFmpeg (70+ dB). MI2 SE uses the same banks.
  No build flag: nothing to switch on. App code +97 KB (the decoder and its tables, dead-stripped before).
  Also in it (11 Nov 2026, evening): effects by sound number. `SFXOriginal.xwb`
  names each entry after the sound it replaces (`8_sound_SBL_growl` is entry 6)
  and skips the ones it has none for; stock ScummVM took the sound number as the
  entry number, so past sound 3 effects were the wrong ones (the mansion's
  poodles growled with entry 8, `10_sound_SBL_cable-noise`, 3.4 s, restarted
  several times a second: a siren). Sounds the bank has no entry for play the
  original sample from the game (they were silent or wrong). Banks without
  names (MI2 SE) keep the old numbering.
- `scumm_cd_restore.patch` (11 Nov 2026): CD music comes back after a load on
  the engine's own file-based CD player (MI1 SE; Loom's `CDDA.SOU`). A save
  stored the system CD player's status, which never sees that player, so it
  said "not playing" and a load (Continue) restored no music: silence in the
  SCUMM Bar until you left. Saves now store `SoundCD::getCDStatus()` (the system
  player's status for every other game, so nothing changes there); saves made
  before restore their music if it was a looping track still set as the current
  CD sound (stopping a track clears that). And a CD track asked for "to the
  end" (duration 0) from a start point plays to the end, as the system player
  does: the lookout's part of track 17 (from 1:35.6) was dropped (start == end).
  Against the tree as the other patches leave it (saveload.cpp.patch first).
- 3D games (10 Nov 2026), in `ios7_osys_events.cpp.patch` and
  `ios7_osys_video.mm.patch`: a 3D engine (Grim, The Longest Journey) has no
  game surface, so `lockScreen()` is null. The host screenshot now reads the
  last frame with `glReadPixels` instead (it called `unlockScreen()`, which
  asserts on the missing surface), and `hostSessionRestart()` only clears the
  previous frame when there is a surface (`fillScreen(0)` asserted after a 3D
  game, so the next game launched would have crashed). The bridge's ini sets
  `touch_mode_3d_games=direct` (the default is a gamepad) and
  `warn_about_missing_files=false` (The Longest Journey's "recommended files"
  dialog).
- `grim_host_save.patch` (10 Nov 2026): Grim Fandango saves from outside
  (stock ScummVM only loads), so the app's quicksave, autosave and Continue
  work. `saveGameState` sets the engine's own save request (`grimNN.gsv`),
  which its main loop carries out between frames exactly as the game's own
  menu does; allowed in normal play, not in a film or with a save or load
  pending. A host save writes the lines the game's menu would (its name twice,
  then the set file): Grim's Lua writes them only from its own menu, and
  ScummVM's save list stops the engine without them. The name is the host's,
  so the app's list tells autosaves from quicksaves. `getSaveStateName` gives
  the real file name (`grimNN.gsv`). Grim (not the Remastered, not Escape from
  Monkey Island) only.

- `grim_edition.patch` (14 Nov 2026), after `grim_mouse.patch`: Grim Fandango:
  PointyClicky Edition (its own project, github.com/apexxapps/grim-fandango-pointyclicky).
  Manny finds, the cursor confirms: a `NoticeHotspot(id)` opcode, which
  mouse.lua calls each time the game's own `Head_Control` turns Manny's head to
  an object (`hot_object`); `HotObject::_noticed`, kept in the save in a section
  of its own (`HNOT`, so older saves load); the cursor lit (cursor1) only over a
  noticed object or door, at rest (cursor0) otherwise. A tap on Manny opens his
  coat (I), or with something in hand puts it away (P); the right click no
  longer does. Hover labels are off (the app no longer sets `grim_mouse_names`).
  The coat (same day): in the inventory mode the engine draws no grid; a tap
  sends the original's coat keys (left third Left, right third Right, middle U,
  two fingers E) through `GrimEngine::pressGameKey`; mouse.lua points Grim
  Mouse's inventory hooks back at the 1998 coat routines.
  Saves carry the scripts (15 Nov 2026): after a load the engine sets the Grim
  Mouse opcodes' globals again by name (`Lua_V1::restoreMouseOpcodes`: a save
  holds the Lua globals and names C functions by table index, so new opcodes go
  last and appear in old saves), runs mouse.lua again (it is written to be run
  twice), and takes the outlines from set.bin again instead of the save's
  (`HotspotMan::refreshOutlines`; a hotspot a script moved keeps its place).
  Characters live (same day): `LinkHotspotActor(id, actor)` ties an object to
  the character it stands for (mouse.lua: the game's X_obj for actor X); the
  pointer finds it in the costume's box on screen as last drawn
  (`Actor::_screenBox`, measured only for linked actors, as the engine
  measures it to place speech), a nearer object under the pointer still wins,
  and the fixed outline is the fallback when the character isn't drawn.
  The Bone Wagon, tap where to go (15 Nov 2026, to try;
  docs/moments.md line 1 in the Grim repo): while the game's
  `bone_wagon_button_handler` is installed, HotspotMan::driveEvent takes every
  tap. It finds the game's own route there (`Actor::findPath`, split out of
  `walkTo` with no change to walking) and driveUpdate holds the original's
  arrows through `GrimEngine::holdGameKey` (↑, or ↓ for a near point behind;
  ←/→ by the rule of `bonewagon.monitor_turns`) until it's there, blocked,
  25 s, a cut scene or a new scene. A new tap re-targets. A tap on or near a
  hot sector drives into it (the game's Doorman does the rest). A tap on the
  wagon = U, two fingers = E.
  Every vehicle (15 Nov 2026: "the point and click just works"; moments.md
  lines 1-5): the same for the forklift (`forklift_button_handler`, de/wc), the
  tunnel ride (`at_bw_handler`: a tap snaps to Glottis's line, ↑/↓ held), the
  crane (`ew.buttonHandler`: the nearest of the game's `ew.crane_points`, ←/→
  held and let go a point early; a tap on the crane ↓/↑), and the ship's engine
  (`engineButtonHandler`: one press a tap, by where the game's lever objects are
  drawn). `LinkHotspotActor` takes a third argument, live whatever the touchable
  flag (the forklift); linked actors' boxes are measured every frame. Also:
  `PrintDebug` prints with `--debugflags=scripts` again (channels are ids now),
  and a SMUSH movie with no Wave chunk gets a 22050 Hz silent track instead of
  asserting in the mixer (the end of the world, Year 3, crashed).
  Every other moment the game takes the controls (15 Nov 2026, moments.md lines
  6-24): `HotspotMan::momentEvent` / `momentUpdate`, by the handler installed:
  the wheelbarrow, the crawls, the conveyor chain and the ladders hold Up/Down
  until Manny is level with the tap along his way; Copal's computer, the ticket
  printer and the elevator's floors press the arrows one at a time (each held
  100 ms) then U or Enter (the computer's last row scrolls: replies 7-10); the
  roulette panel, vault wheel, broadaxe, rope, meadow, one-key scenes and the
  hand-over send their key for a tap on the thing. Button-up events reach the
  engine for the extinguisher: a press held is U held until the finger lifts
  (the app's hold, TouchLayer's 0.4 s); the vault's wheel turns while held too.
  From the proof playthrough (15 Nov 2026, the Grim repo's docs/proof.md): a tap
  on Manny is `HotspotMan::tapOnManny`, Manny as drawn this frame within his
  feet-to-head box, only his head at head height, and an outlined thing nearer
  the camera wins (the hole punch over his shoulder had opened the coat).
  Second batch (same day): a character or vehicle behind the camera is never
  found "as drawn" (its box is a mirror image: the Bone Wagon parked behind the
  tree pump's camera took the taps on the wheelbarrow); the moments' debug line
  gives Manny's feet on screen.
  The beaver dam (24 Dec 2026, the Grim repo's docs/proof.md, fixes 44-45): with
  the extinguisher in hand a tap on Manny puts it away (P; it was "use it on its
  own", a spray with no finger down to let U go, which never stopped); a spray
  the game started from a tap (on a beaver, the dam) is taken over by the next
  press, whose lift is U let go (a hold sprays on, a tap stops it; the press
  used to stop it at once, so a hold then sprayed nothing).
- `grim_mouse.patch` (11 Nov 2026, first draft): Grim Fandango played
  point-and-click, Tobias Pfaff's Grim Mouse (ResidualVM 2014,
  GPL-2.0-or-later) ported to engines/grim. Off unless the config says
  `grim_mouse=true` (the bridge's `extraSettings`, written into the ini's
  `[scummvm]` section; the app sets it for `Game.playControls == .mouse`) *and*
  `grim-mouse.lab` is in the bundle (`grim-mouse/README.md`); without both the
  engine is stock (the new opcodes do nothing, the extra script arguments are
  ignored). With it: `ResourceLoader` loads grim-mouse.lab instead of
  grim-patch.lab (its script patches carry the same fixes);
  `HotspotMan` (`hotspotman.cpp/.h`) hit-tests the pointer against the
  hand-drawn polygons and the game's registered objects and calls the mod's Lua
  (`mouse.lua`); `Cursor` (`cursor.cpp/.h`) draws the mod's cursors as engine
  bitmaps; `lua_v1_mouse.cpp` has the 11 opcodes the patched scripts call. In
  `grim.cpp`: pointer events go to HotspotMan (left = walk/use, two lefts
  within 500 ms = run, right = look, middle or a right click on Manny himself
  = the inventory key, Space = flash the hotspots), the cursor is drawn after
  the overlays and by Lua's `Display()` (the inventory screen), Grim Mouse's
  state is saved as an optional `HOTM` section (`SaveGame::hasSection`, so
  older saves still load). Smaller hooks, each gated on Grim Mouse: walking
  backwards (`SetActorWalkChore` 4th arg), `PutActorAt` without ending a walk,
  `WalkActorTo` 8th arg = only if a path exists, `GetImage(name, 1)` keeps a
  TGA's alpha, `Chore::fadeIn` starts a stopped chore, `WorldToScreen` uses the
  set's camera. The screen projection (`HotspotMan::worldToScreen/raycast`) is
  computed from the set's camera setup, not read from the renderer, so it is
  the same for OpenGL ES and TinyGL (Grim Mouse had it in the OpenGL renderers
  only); `blackbox` (the inventory's dimming) is implemented in all three
  renderers. Left out: the in-engine hotspot editor, the Android gestures,
  rotated cursors. `grim_mouse_names=true` labels the hotspot under the pointer
  (the emergency font, a stand-in); `grim_mouse_debug=true` outlines every
  hotspot. Proven on the simulator only so far (Manny's office: hover, walk,
  run, use the door, look, inventory, save/load).
- `base_main_engine_in_run.patch` (10 Nov 2026): `bool pt_engineInRun`, true
  only while `engine->run()` is on the stack in `runGame`. The host's queued jobs
  also run in the event purges just before and after `run()`, when `g_engine`
  exists but the game's state doesn't yet (or no longer): SCI crashed there in
  `canSaveGameStateCurrently` at launch, when the app's every-two-seconds "can it
  save?" landed early. The bridge's can-save, save, load and room reads now wait
  for it (`engineInPlay()` in `PTScummVM.mm`).
- `dreamweb_saves.patch` (9 Nov 2026): DreamWeb saves and loads during play
  through ScummVM's standard calls (its stubs returned success and did nothing).
  A save runs the game's own savePosition at once, in normal play (not watching
  a reel, not mid room change, not dead), named in the game's format so its own
  menu shows it; a load waits for the main loop's safe point between frames and
  finishes the way the game's own load menu does (doLoad). Also reports the real
  save file name (DREAMWEB.D03).
- `agos_saves.patch` (9 Nov 2026): Simon the Sorcerer 1 and 2 save and load
  during play through ScummVM's standard calls, so the app's Quicksave,
  autosaves, Rewind and Continue work there. It routes them through the
  original's own quick save (Ctrl/Alt+number), allowed where that was (not in
  conversations, cutscenes, the copy protection or Simon 2's map), with its
  message boxes turned into log lines (a hosted engine must never run a modal
  dialog). The Feeble Files (23 Nov 2026), which only ever saved from its
  Oracle: a save is allowed where the player could open the Oracle (pointer up,
  not waiting on a choice, no video, the game's bits 77/78 clear; Feeble stops
  walking first, as the Oracle stops him), and written as the Oracle writes one (the room's values put aside as
  its script 60 does), so the Oracle's Load reads it; a load ends by leaving the
  Oracle (its script 63), the way the Oracle's own Load ends. Loads also work in
  the Oracle, and from the title menu (its LOAD GAME, then the load once the
  Oracle is up: Continue). The Oracle's list shows every save, highest slot
  first (it used to stop at the first gap), and a new one goes after the
  highest, never over another.
- `gob_saves.patch` (29 Nov 2026): the six Coktel games save and load through
  ScummVM's standard calls (docs/gob-saves.md has each game's places and the
  reasons). The engine had none of it: every game saves from its own menu. A
  save runs the game's own save routines in its main script (`MENU.TOT`) at a
  moment the game's menu could open, into the slot and under the name the host
  gave; a load raises the game's own load request (the menu's own values while
  a screen is up; straight to the main script before that, the intro skipped),
  and the script reads the file itself. The files are the game's own
  (`<game>.sNN`), shared with its menu both ways. Gobliiins, which has only a
  code per level, saves the level and loads it the way a right code does (the
  level's start, with the energy the level was entered with); a load that
  stops a level from outside frees what the level loaded, as its own way out
  would (`_ptLeftLevel`, 1 Dec 2026: 1.5.0 leaked Scenery's sprite slots and
  aborted after a few). The game's own
  list gets a short form of a long host name (`ptMenuName`), and the screen's
  "hotspot answered" variable is put back after a save. Listing, deleting and `--save-slot` in the MetaEngine. Only
  the copies whose main script the places were read from (its size is
  checked); any other keeps "can't save during play".
- `gob_saves_refused_screens.patch` (23 Dec 2026, on gob_saves.patch's pt_saves.cpp): no save from outside on
  Bargon Attack's alcove (ALCOVE.TOT) and swim (NAGE.TOT), which load no walking map of their own and walk on the
  one the screen before left: a save there came back to a screen with none (walkthroughs/games/bargon/probe.md). A
  load is still taken there. `gob_map_no_waypoints.patch` (the same day, `Map::getWayPoint`): with no way points
  loaded it reads a zeroed one, as the original reads its table, where ScummVM asserted (a save made there before).
- `engine_host_signals.patch` (29 Nov 2026), `engines/engine.h/.cpp`: what a
  hosted engine tells its host. `PtHost::deferSave` / `deferredSaveDone` and
  `pt_deferredSave()` / `pt_deferredSaveFailed()`: a save accepted now and
  written at the engine's next safe moment (the Coktel games, between two
  frames of a screen's loop); the bridge waits for it as for SCUMM's
  (`pt::engine::saveLoadPending`) and reports one given up as failed.
  `PtHost::gameAsked` and `pt_gameAskedHandler`: see the next.
- `gui_saveload.cpp.patch` (29 Nov 2026): a game's own Save or Restore button
  that opens ScummVM's save chooser (Sierra's games, SCI and SCI32; Drascula;
  DreamWeb; The 7th Guest) asks the host instead, when the host has given a
  handler (`pt::engine::setGameAskedHandler`; iOS: `PTScummVM.gameAskedHandler`),
  and is told "cancelled": the game writes and reads nothing, and the app does
  its Quicksave or Quickload. Before, the suppressed chooser answered slot 1:
  a save over an autosave, a restore of one. Without a handler, as before.
- `log_ceiling.patch` (29 Nov 2026), both backends' `logMessage`: one game
  session writes at most 1 MB to `scummvm.log`, then one line saying so, then
  only errors (a runaway wrote 16 MB a second). Written on top of the ios7 and
  android patches of the same files.
- `ios7_audio_route.patch` (11 Dec 2026): the game's sound follows Bluetooth
  headphones (a player heard the game on the phone's speaker while everything
  else went to the headphones). The backend's one AudioQueue was built in the
  first session's `initBackend()` and ran for the life of the process, through
  the menus' ambient session, and nothing rebuilt it when the route changed.
  Now: hosted, `quit()` stops it and each session's `initBackend()` builds a
  new one (after the host has set and activated its playback session); a new
  or lost output (`AVAudioSessionRouteChangeNotification`, NewDeviceAvailable /
  OldDeviceUnavailable) or a media services reset queues
  `kInputAudioRouteChanged`, and the engine thread rebuilds the queue. Each
  route change is written to `scummvm.log` ("Audio route: …"). The route part
  is an upstream candidate (docs/upstream/README.md). The ios7 target now links
  AVFoundation (configure). Written on top of the ios7 patches and
  `log_ceiling.patch`.
- `ios7_host_draws.patch` (30 Dec 2026): `iOS7_hostDraws` (true, stock), the
  host's say over whether the game's picture is drawn. False (the bridge's
  `PTScummVM.drawsPicture`, set while a game is cast to a TV: docs/tv/POC.md,
  round 12), `iOSGraphicsManager::updateScreen` returns at once: no texture
  upload, no draw, no present, while the game runs on and its screen
  (`lockScreen`, which the cast and screenshots read) takes every frame. True
  again, the next frame redraws the whole screen (`_forceRedraw`; what changed
  meanwhile is still dirty in the textures). iOS backend only; hosted only.
  Written on top of the ios7 patches.
- `android_host_savefile.patch` (29 Nov 2026): `android_hostEnsureSavefileManager()`,
  the twin of iOS's: the save manager before the first game session, so a save
  listing then needs no refusal in the JNI shell (which calls it first; its
  refusal is gone, Twin, 29 Nov). Written on top of
  `android_android.cpp/.h.patch`.
- `android_screen_back.patch` (21 Dec 2026): `android_hostScreenBack()`. Android
  makes the play screen's surface again when the app comes back, and a paused
  engine never took it up (pollEvent's step does, and the host holds the engine
  inside its pause), so the pause menu sat over black until Resume. Called by the
  JNI shell while it holds the pause (pt_jni.cpp, suspendWhileAsked): on the
  engine's thread, a new surface is taken up (`resizeSurface`), the game's last
  picture drawn on it (`AndroidGraphicsManager::redrawPaused`: a 2D game's; a 3D
  engine draws its own), and the engine told `EVENT_SCREEN_CHANGED` at its next
  poll, as before. ScummVM.java's `surfaceChanged` now tells the native side under
  the surface lock, after the holder, so the engine never takes the change up in
  the gap and draws off the screen. Written on top of `android_android.cpp/.h.patch`,
  `android_host_savefile.patch`, `android_events.cpp.patch` and
  `android_ScummVM.java.patch`.
- `lure_adlib_volume.patch` (4 Dec 2026), Lure of the Temptress on AdLib: each
  sound resource's volume (80h neutral; the game's sound list has quiet and loud
  versions of some sounds, e.g. 2, 4, 8 and C8h) was applied only on the MT-32
  (to note velocity) and ignored on AdLib, so every sound played at one level.
  The original driver (Disk1.vga resource 0Ah, its AdLib part) keeps the volume
  per OPL channel and scales the output level of every operator with it after
  velocity, modulators included: `(level * volume) >> 7`, clipped to 3Fh, taking
  effect at the next volume write. `MidiDriver_ADLIB_Lure` now does the same
  (`setSoundVolume`, set by `MidiMusic` as a sound starts and when its volume
  changes). For upstream (docs/upstream/prs/lure-adlib-sound-volume.md).
- `tinsel_dw1_timbre_fallback.patch` (26 Dec 2026), Discworld on DOS: its music goes
  through Miles AdLib with the timbre file from the CD's DRIVERS folder (SAMPLE.AD,
  SAMPLE.OPL, FAT.OPL or MIDPAK.AD), and without one the engine stopped at start
  ("MILES-ADLIB: timbre file not found"). Our build has no FluidSynth, so `auto` picks
  AdLib and a copy without DRIVERS\ never started (a player's German copy). Now it warns
  and plays the music through the standard MIDI driver instead, ScummVM's own AdLib
  instruments for the General MIDI programs (as the Mac version always has), at half the
  music volume (`_volumeScale`): those instruments are louder than the Miles timbres, and
  half puts them level (a headless recording's RMS, music only: 1.12× the timbres' at full
  volume, 0.82× at our default 192; the Miles driver ignores the music volume). With a
  timbre file it plays as before. For upstream (docs/upstream/README.md, 21).
- `lure_npc_blocked_exit.patch` (5 Dec 2026): ScummVM's own fix d7fbcab406 (11 Oct
  2026, a day after v2026.4.0), backported as it is: an NPC blocked at an exit no
  longer piles up dispatch actions until the engine stops with "NPC character got
  an excessive number of pending actions" (bugs.scummvm.org #17095, met on loading
  an autosave, which is what Continue loads). Drop it when we move past 2026.4.0.
- `sci_kq7_pathing.patch` (12 Dec 2026): King's Quest VII leaves Rosella or Valanice a
  pixel or two outside the room's walkable area in many places (where a room's entrance
  walk ends: the lava bridge room, 2550, entered from the dragon's lair). AvoidPath drops
  a contained access polygon that doesn't hold the start point, so with the room's one
  walkable area gone the next walk was a straight line through rocks, lava and furniture
  (bugs.scummvm.org #9787, #15136, #17377). For KQ7 only: when no contained access
  polygon holds the start point and one is within 24 pixels, that one is kept and the
  start point moved onto it, as is done for barred polygons. A walk left straight
  (further than 24 pixels) is a warning in the log.
  docs/excellent/kq7.md.
- `sci_sq6_pathing.patch` (23 Dec 2026): Space Quest 6's shuttle bay entrance (room 440)
  has two alcoves whose walkable area narrows to a spike thinner than a pixel. A walk towards
  one asks AvoidPath for the nearest walkable point, and near a tip none of the four whole
  points round the nearest edge point is walkable: the fix-up failed ("Couldn't fixup end
  position") and the walk went straight to the click; from there the next walk failed the
  same way at its start and went straight up the wall (bugs.scummvm.org #11639, the one open
  SQ6 ticket). For SQ6 only, `find_free_point` looks up to three pixels round for the nearest
  walkable point before giving up. docs/excellent/sq6.md.
- `sci_sq6_restore_planes.patch` (23 Dec 2026): Space Quest 6's restore (SQ6::replay, script
  0) adds each plane in its list, then the screen items of each plane's casts. The text
  window's scroll bar is in the control panel's cast but on the text window's own plane,
  which comes later in the list once the window has been hidden and shown again in play, so
  a restore of such a save stopped with "kAddScreenItem: Plane ... not found for screen
  item" (a GMM save, the app's resume point: Continue stopped the game; no ScummVM ticket
  found, found by the walkthrough's run). For SQ6, a screen item whose plane is an object not
  yet added adds that plane first; the replay's own AddPlane then updates it.
  docs/excellent/sq6.md.
- `sci_sq6_street_walkers.patch` (24 Dec 2026): on Polysorbate LX's streets (rooms 320, 330,
  340) the passers-by, Blaine and Elmo stop when Roger comes near and set ignoreActors to 0 as
  they stop (their doit methods, script 222). One that stops with its base already over
  Roger's, as when it walks into him as he comes into the street, blocks every step he tries,
  and only walks on once he has moved away: no walk or exit answers again (the game locked;
  found by the walkthrough's run, coming into the street outside the implant shop; no ScummVM
  ticket found, and the scripts do the same in Sierra's own interpreter). A script patch
  leaves ignoreActors set as they stop: they still stop and stand, and Roger steps past.
  docs/excellent/sq6.md.
- `sci_kq7_videos.patch` (12 Dec 2026): the DOS 2.00b release (GOG's) plays King's Quest
  VII's opening and both endings as Robots 91, 911 and 912, a box a quarter of the
  screen, where the Windows release plays the same films as AVIs doubled by its Full
  Screen setting. With ScummVM's "Upscale videos" option on (its default), those three
  Robots are drawn at twice their size, 320 x 140 in the middle of the screen.
- `sci_kq7_randcycle.patch` (12 Dec 2026): a script patch (script 64941). King's Quest
  VII's RandCycle picks a random cel until it differs from the current one, unless the loop
  has exactly one cel; on a loop with no cels it asked kRandom(0, -1), always 0, forever. In
  the finale, as the Extra Life brings Edgar back, the Troll King's talker mouth is drawn
  from view 2214 loop 3, which has no cels, and the game hung for good (found by the
  walkthrough's run; no ScummVM ticket). The patch makes the loop run only for more than one
  cel. docs/excellent/kq7.md.
- `sci_kq7_system_rooms.patch` (13 Dec 2026): King's Quest VII's system rooms (below 1000:
  the logo, the title menu, the chapter cards, the death screen, the end film, the credits)
  leave the player in control, so a quicksave or the app's resume point could be written
  there, but such a save doesn't restore (a Continue into one made at the title menu, room 30,
  stopped with "Send to invalid selector 0x2f4 (screen_left)" in KQ7CD::replay; found by the
  1.6.9 sign-off). `canSaveGameStateCurrently` refuses saves there for KQ7, so the last good
  save stays the one Continue loads. docs/excellent/kq7.md.
- `sci_release_reads.patch`, `release_lookups.patch` (21 Dec 2026): our libraries play on
  where an official ScummVM release plays on; see "A development build's checks" below.
- `sci_qfg4_revenant.patch` (21 Dec 2026): Quest for Glory IV. A revenant's blow (room 810,
  script 830: headButt, attackHigh and attackLow, `doit`) reads temp 1, the stamina it costs,
  without having set it. The entry in SCI's own table of uninitialised reads fakes it as 0.
  1.8.0 and earlier stopped with THE GAME STOPPED in the forest as the first such blow landed.
- `sci_pq1_park_fade.patch` (21 Dec 2026): a script patch (script 46). Police Quest 1's drug
  bust in the park: `stopEm` fades the sting (sound 455, played once) and waits for the fade
  to cue it, but if the lines are left to time out 455 has ended by itself and nothing ever
  does: no control, for good. Not ScummVM's doing: Sierra's interpreter (SCIDHUV.EXE,
  disassembled) only writes the fade into the sound's node, processes nodes only while they
  play, and the scripts' Sound asks for no cue once its handle is gone. So `kDoSoundFade`
  stays as it is, and the script waits on its own six-second timer instead (the fade takes
  five and a half).
- `sci_audio32_fade_same_volume.patch` (23 Dec 2026): every SCI32 game. `Audio32::fadeChannel`
  ignored a fade to the volume a sample already has, as Sierra's interpreter did, so a script
  that fades with stop-after-fade and waits for the sound to end waited for good. Torin's
  Passage locked up as the vultures fly after the meat (room 20100, `fade: 0 10 9 1 self`)
  whenever the music volume was 0. A fade that stops its sound is now never ignored, as SSCI's
  MIDI fades never were (`kDoSoundFade`: the stop flag sat in the target's upper bit): it runs
  its length at the volume it has, then stops the sample, and the cue comes when a real fade's
  would. ScummVM's GK2-only workaround (a fade to 0 at 0 allowed) stays for fades that don't
  stop. MIDI fades (`kDoSoundFade`'s own path) already behaved so and are unchanged.
- The `toon_*.patch` files (13 Dec 2026), Toonstruck (Project Excellence,
  docs/excellent/toonstruck.md; our own patches, carried for good: ScummVM won't take them):
  - `toon_vent_hang.patch` (#13250): a click made while a scene animation script
    walks Drew (`sys_Cmd_Walk_Actor_To_Point` from a scene script's state) is held,
    with where it was made, and made once that walk ends. Before, it started an event
    script inside the walk, and the scene script, its walk over, undid what that script
    set up: Act 2's bathroom vent clicked while Drew walks in from the stairs left the
    game hung with the mouse hidden (the vent's script unfreezes scene script 9 to dress
    Drew as a fly; the walk-in, ending, froze it again).
  - `toon_flux_dance.patch` (#13544, #6867): `sys_Cmd_Play_Flux_Anim` with the talker
    flag (8) and no line being said takes the channel of the sound effect
    `sys_Cmd_Play_Sfx_Plus` started just before it (`ToonEngine::playSFX` now returns
    it), and `Character::update` sends the animation to its end once that sound stops,
    as a talking animation ends with its line. Flux's dance at the first cupboard looped
    for good, Flux busy (flags 1|4), which could leave the game unclickable.
  - `toon_idle_loops.patch` (#12929), written on top of `toon_flux_dance.patch`: an idle
    animation (flag 40h) plays its loop segment (`_flags6`..`_flags7`) one to three
    times (`randRange(1, 3)` in `updateIdle`) before running on to its end, instead of
    skipping it.
  - `toon_robot_maker.patch` (#16162): the Enigma book on Drew in scene 32 runs event
    script 107 (the Robot Maker's defeat) only while game flag 133 (set by that defeat)
    is clear; after it, Drew says the book's usual line.
  - `toon_subtitle_typo.patch` (#16153): "repsonsible" in the original English text is
    corrected to "responsible" as a text resource loads (same length, offsets kept).

### A development build's checks

ScummVM's `RELEASE_BUILD` (configure's `--enable-release`) turns off checks meant for its
developers. We don't define it: it also changes what headers the bridge compiles say
(`common/path.h`'s warnings, `kyra/script.h`'s own bounds check, which is *kinder* to a player
in a development build) and other things we don't want. Instead each check that could stop a
player's game is released by its own patch, unless `PT_STRICT` is defined. Only the walkthrough
rig defines it (`walkthroughs/rig/build.sh`), so a game's own bug still stops there and gets
its workaround. All of v2026.4.0's uses in what we build were read on 21 Dec 2026:

| Where | A development build | Ours |
|---|---|---|
| `engines/sci/engine/vm.cpp`, `read_var` | a script reading a temp it never set, not in the workarounds: `error()`, the game stops | 0 and a warning (`sci_release_reads.patch`) |
| `engines/sci/graphics/celobj32.cpp` | bounds asserts in SCI32's scalers and uncompressed reader | none (`sci_release_reads.patch`) |
| `common/hashmap.h`, `getVal` | a missing key: `error()` | the default value (`release_lookups.patch`) |
| `common/util.h`, `CLIP` | asserts the limits are in order | none (`release_lookups.patch`) |
| `common/hashmap.h`, after growing | asserts the count | left: fails only on damaged memory |
| `common/path.h/.cpp`, `gui_options.cpp`, `zlib.cpp`, `advancedDetector.cpp` | warnings and debug lines | left: nothing stops |
| `common/engine_data.cpp`, `commandLine.cpp`, `graphics/opengl/shader.cpp` | extra folders searched | left: a source tree's folders, never on a phone |
| `engines/kyra/script/script.h`, `kyra_v1.h` | a stack read past the end gives 0 | left: kinder than a release |
| `version.cpp`, `about.cpp` | version text | left |

Neither patched header changes a class's layout. ScummVM's plain `assert()`s are compiled into
its releases as they are into ours. A new ScummVM: grep `RELEASE_BUILD` again.

Every backend change is behind `bool iOS7_hosted` (declared in `ios7_common.h`,
set to `true` by `PTScummVM`), so the stock standalone ScummVM app is unaffected.
The one engine change is gated on the game and `copy_protection=false`.

| File | Change |
|---|---|
| `ios7_common.h` | host events `kInputHostQuit`, `kInputHostScreenshot`, `kInputHostKey` (keycode + ascii), `kInputHostRun`; `iOS7_hosted`, `iOS7_hostErrorHandler`, `iOS7_hostScreenshotHandler`, `iOS7_hostRunHandler`; `iOS7_hostEnsureSavefileManager()` |
| `ios7_app_delegate.h/.mm` | `+setHostView:`; `+iPhoneView` returns it instead of casting `UIApplication.delegate` |
| `ios7_video.h/.mm` | hosted: no on-screen buttons, no gesture recognizers, no `SoftKeyboard` (it grabs first responder whenever a hardware keyboard is around and resizes the view), safe-area insets forced to 0; `-makeEngineContextCurrent` |
| `ios7_osys_main.h/.cpp` | `kFeatureNoQuit` off when hosted (so `EVENT_QUIT` ends `scummvm_main()` instead of opening the launcher); `initBackend()` re-entrant for a second session; the savefile manager can be created before `initBackend()` (`hostEnsureSavefileManager`, for listing saves from the library); stdout/stderr redirected to `Documents/scummvm.log` only once per process |
| `ios7_osys_video.mm` | `fatalError()` reports through the host handler and parks the thread instead of `abort()`; no automatic portrait keyboard; orientation left to the host (the stock code walks the responder chain expecting a `UIViewController`, which crashes under SwiftUI); `hostSessionRestart()` rebinds the GL context to the new engine thread and clears the previous game's frame |
| `ios7_osys_events.cpp` | handles the four host events: `EVENT_QUIT`; paletted screen → RGBA callback; key down/up with an explicit ascii; `iOS7_hostRunHandler()` so the bridge can run save/load/list jobs on the engine thread |
| `engines/scumm/pt_state.h/.cpp` (new) | `PTScummProbe`: room, room name (index `RNAM` block, read through `instantiateScummFile()` so the Special and Remastered editions' `.pak` works too, 12 Nov 2026), room objects + actors with rects, inventory of `VAR_EGO`, verbs/sentence, last printed/spoken lines, cutscene flag, named vars, raw vars, object-name table of every room; `ptScummHosted()` flag; `saveLoadPending()` |
| `engines/scumm/scumm.h`, `string.cpp`, `module.mk` | `friend class ::PTScummProbe`; `printString()` feeds the text log; `pt_state.o` in the module |
| `engines/scumm/scumm.cpp` | hosted: no "Successfully saved game" `TimedMessageDialog` after a save; the save/load failure text and `displayMessage*` texts go to the host (`lastEngineMessage`) instead of a dialog |
| `gui/dialog.h/.cpp` | `GUI::g_hostSuppressModalDialogs`: `Dialog::runModal()` logs and returns 1 at once, so no engine can park its thread in a GUI loop the host cannot show or dismiss |
| `engines/scumm/saveload.cpp` | hosted: `canSaveGameStateCurrently()` is true whenever a room is up and the original save screen is not (cutscenes, dialogue, scripts that switched the menu off); F5/original GUI rules untouched |
| `ios7_osys_main.cpp` (addition) | `suspendLoop()` runs `iOS7_hostRunHandler()` for `kInputHostRun`, so host jobs (listings, state) work while the engine is paused |
| `engines/scumm/input.cpp` | MI2 DOS floppy only, `copy_protection=false`: while the boot sequence (script 130) runs the copy-protection scripts (128 "PRESS ENTER TO BEGIN LAME-O COPY PROTECTION", 136 recipe digits) and no real key is pending, feed one `1` key per frame. ScummVM already accepts any answer (`readVar` 490→518), so the game goes LucasArts logo → "Monkey Island 2 / Monkey 2 Lite" choice → intro on its own |

## Runtime notes

* The engine's filesystem is chrooted. The ios7 backend roots it at
  `Documents/` (OSystem_iOS7's ChRootFilesystemFactory and its save manager,
  built on `iOS7_getDocumentsDir()`); since 26 Nov 2026 the bridge moves the
  root to `PTScummVM.filesRoot` (the app's Application Support/PointyClicky)
  the first time it builds the OSystem, by replacing those two OSystem members
  with the same classes on the new root (`PTBuildSystem`; no patch, no rebuild).
  Debug builds also mount Documents read-only as `documents:` for the dev tools.
  The bridge converts the absolute `dataPath`/`savePath` it is given into chroot
  paths and starts with `scummvm --config=/scummvm.ini --savepath=/Games/Monkey
  Island 2/Saves -p /Games/Monkey Island 2/Game monkey2`,
  which creates a transient target named after the game id and boots straight
  into the game; the launcher never appears. `scummvm.ini` (in the root) is rewritten
  on every start (`touch_mode_*=direct`, `aspect_ratio=false`, `confirm_exit=false`,
  `autosave_period=300`, ...) and holds no game domains, so the target — and
  therefore the save file prefix (`monkey2.s01`, `simon1.001`, sky's own
  `SKY-VM.001`) — is always the bare game id.
* `Documents/scummvm.log` receives ScummVM's stdout/stderr when no debugger is
  attached (iOS7_main opens it there). Release builds then move it into the root,
  open (it keeps being written), so Documents stays empty; debug builds leave it. `NSLog` output (including the `-vmtest` lines) goes to the system
  log: `xcrun simctl spawn <udid> log show --last 5m --predicate 'process == "PointyClicky"'`.
* Pointer coordinates arrive in game pixels; the bridge maps them to window pixels
  with the backend's own game-to-window step (`WindowedGraphicsManager::convertVirtualToWindow`,
  through `pt::windowPoint`, pt_cursor.cpp, which Android's JNI shell calls too), so the backend's way back gives the very pixel we pointed at
  (at even scales a pixel's centre came back as the next one: SCI's edge exits, 1.8.3). Where the
  backend's picture isn't the game's size (King's Quest VI's 640 x 440 for 320 x 200), a game pixel
  becomes the first backend pixel that is its own (`pt::backendPixel`), never `v * backend / native`,
  which lands in the pixel before at a scale that isn't whole (the bottom row read as 198: KQ6's
  catacombs never left south, 29 Dec 2026); `-sync-test` holds every pixel of every size.
  The view must be framed at the game's aspect ratio (PlayView does this).
* Keys: `sendKey:ascii:` injects a key down and, 50 ms later, the key up.
  `PTScummVMKey` lists the `Common::KeyCode` values that matter (Escape 27,
  space 32, period 46, F1..F5 = 282..286 with ascii `Common::ASCII_F1` = 315..319);
  digits and letters use their ASCII code for both arguments. F5 opens SCUMM's
  original save screen, period skips a line of dialogue, Escape a cutscene.
* MI2 floppy's copy protection: stock ScummVM (any platform) shows "PRESS ENTER
  TO BEGIN LAME-O COPY PROTECTION", then the recipe, and only neutralises the
  answer check (`copy_protection=false`, registered by `Base::registerDefaults`
  inside `scummvm_main`, and spelled out in our ini). There is no boot param to
  skip the screens in the DOS version and skipping script 128 crashes script
  130 (it uses strings 128 creates), so `patches/input.cpp.patch` answers the
  prompts in-engine instead. The game's own difficulty choice is kept: tap the
  "Monkey Island 2" box (game px ≈ 23,64) or "Monkey 2 Lite" (≈ 23,128).
* Saves (`PTSaveInfo`, `listSaves:`, `canSaveNow:`, `saveToSlot:name:completion:`,
  `loadSlot:completion:`): requests are queued as a `kInputHostRun` event and run
  on the engine thread inside `pollEvent()`, the same depth ScummVM's Global Main
  Menu runs them from. SCUMM defers the real save/load to the next frame, so `ok`
  means "accepted". The app never writes slot 0 and switches
  ScummVM's own timed autosave off; its layout is autosaves 1–5, quicksaves
  6–10, kept moments 11+ (SaveFiles), whatever the engine reports.
  Thumbnails (SCUMM: 160×100) and dates come from `MetaEngine::querySaveMetaInfos`.
  With nothing running, `listSaves:` / `listSavesForGame:savePath:` load the
  static plugins, set `savepath`, ask the game's MetaEngine and tear the
  singletons down again like the end of `scummvm_main()` — serialised with the
  engine on one queue, so it can never overlap a session.
* Current room, every engine (`currentRoom:`): dispatches on the active
  target's `engineid` to `pt_room_<engine>()` from `rooms/` (SCUMM uses the
  probe). Feeds every game's journal, which room maps score.
* Game state (`PTGameState`, `captureState:`, `supportsState`; research hooks
  `captureRawVars:`, `dumpObjectTable:`): SCUMM only, read on the engine thread
  inside the same job queue as the saves. See `docs/spike-scumm-state.md`.
* Save semantics: `saveToSlot:`/`loadSlot:` complete once the engine has done
  the work (SCUMM: next frame), `listSaves:` waits for a pending save/load,
  `quicksaveToSlot:name:completion:` always accepts and completes when written.
  The job drain is not re-entrant; jobs queued while paused run in the backend's
  suspend loop. `lastEngineMessage` holds the text of the last dialog the engine
  wanted to show. Swift rule learnt the hard way: `ScummVMEngine.deinit` quits
  only a session it started (PlayView builds throwaway engines on re-render).
* Everything is fire-and-forget: the engine thread `dispatch_sync`s to the main
  thread on every `pollEvent`, so the main thread must never wait on the engine.
  That is why `captureScreenshot:` and the save calls are asynchronous. A paused
  engine (`pause:YES`) services queued jobs only after it resumes.
* One session at a time; a `startGame:` that arrives while the previous one is
  quitting is queued and runs when it has ended. A fatal engine error parks the
  engine thread for good (`error()` is NORETURN); the bridge reports `-2` and
  refuses further starts until the process is relaunched.
* `-play <id> -vmtest` (Debug builds) runs a scripted self-test from
  `ScummVMEngine` — skip, tick MI2's "Monkey Island 2" box, click, screenshot,
  save slot 1, list, load, pause, quit, list offline, second session. Add
  `-vmsoak` to stay in the game and list saves every minute (watches the
  autosave appear), or `-vmkeys 13,click:23:64` to send keycodes / clicks at
  9 s instead of the Escapes. `-vmtest -vmstate` logs `captureState:` every 3 s
  as JSON (`vmstate` lines + `Documents/vmstate-<id>.log`, object table in
  `Documents/<id>-objects.json`); `-vmtest -vmquick` runs the save/load matrix
  (cutscene, mid-sentence, normal play, the UI's quicksave sequence);
  `-vmtest -vmaudio speech|music` samples the mixer every second (`vmaudio:`
  lines), stops 5 s after the wanted sound type was first active and quits —
  the no-headphones proof that `monster.sof` speech / `Track*.fla` music decode.
