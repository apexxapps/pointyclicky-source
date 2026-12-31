# Current-room probes

One small file per ScummVM engine, `rooms/<engine>/pt_room.cpp`, each defining

    extern "C" int pt_room_<engine>(void);

It returns the room / scene / location the player is in now, as a non-negative
int, or `-1` when no game of that engine is running or the value means nothing
yet (title, menu, intro, null pointers). Read-only and cheap: the app calls it
every ~2 s from the engine thread to count the rooms a player has stood in.
SCUMM already has its own probe (`engines/scumm/pt_state.cpp`) and isn't here.

Every probe first checks `g_engine->getMetaEngine()->getName()` matches its
engine id before casting `g_engine` (no RTTI, so no `dynamic_cast`).

Install into a ScummVM tree with `rooms/apply.sh <scummvm dir>` (copies the
file, adds `MODULE_OBJS += pt_room.o` before `include $(srcdir)/rules.mk` in
the engine's `module.mk` (rules.mk snapshots `MODULE_OBJS` when it is
included, so appending at the end of the file would not build it), and
`git apply`s `header.diff` where there is one; safe to run twice).

## Room ids known by name: `ptRoomHash`

Where an engine names rooms instead of numbering them, the probe returns
`ptRoomHash(name)`: FNV-1a 32-bit over the name's bytes, with ASCII `A`-`Z`
lowercased (no other byte changes), then `& 0x7fffffff`. The offline room-map
tool must compute the same:

```python
def pt_room_hash(name: bytes) -> int:
    h = 0x811c9dc5
    for b in name:
        if 65 <= b <= 90:
            b += 32
        h = ((h ^ b) * 0x01000193) & 0xffffffff
    return h & 0x7fffffff
```

## Header changes

Nine engines keep the value in a private/protected member with no public
getter. For those, `header.diff` adds one line to the class:
`friend struct PtRoomProbe;` and `pt_room.cpp` defines
`<EngineNamespace>::PtRoomProbe` with a static read-only accessor. Engines:
agos, kyra, dreamweb, lastexpress, cryomni3d, vcruise (two classes: the engine
and `Runtime`), tucker, mtropolis, groovie. All nine diffs pass
`git apply --check` against the 2026.4.0 tree.

## Per engine

Paths are under `engines/` in ScummVM 2026.4.0.

| Engine | Number means | Source | Kind | Caveats |
|---|---|---|---|---|
| sci (+ SCI32) | Room script number | `EngineState::currentRoomNumber()` (global var 13, `kGlobalVarNewRoomNo`), sci/engine/state.cpp:184; via `g_sci->getEngineState()` | numeric | Title/intro and menus are ordinary rooms in SCI, so they count. Var 13 is the "new room" var; it equals the current room once the room is entered. |
| gob | Current TOT file | `Game::_curTotFile`, gob/game.h:163 | hash of the lowercased name, forced to end in `.tot` (e.g. `gob01.tot`) | Sub-TOTs called with `totSub` (menus, inventory, mini-scenes) briefly replace it, so those count as rooms too. One TOT may hold several screens. |
| agos | Item id of the room the player item is in | `_currentPlayer->parent` (what `me()->parent` / `derefItem` use), agos/agos.h:432, agos/items.cpp:211 | numeric | Same for Simon 1/2, Feeble Files, Elvira, Waxworks, PN. `_superRoomNumber` is Elvira 2 / Waxworks only (script_e2.cpp), not Feeble, so it isn't used. Needs header.diff. |
| kyra | Scene id | Kyra 1: `KyraEngine_LoK::getScene()` (kyra/engine/kyra_lok.h:120); Kyra 2/3: `KyraEngine_v2::_currentScene` (kyra/engine/kyra_v2.h:178) | numeric | Lands of Lore / Eye of the Beholder return -1. Scene numbers are global within a game, not per chapter. 0xFFFF -> -1. Needs header.diff (v2). |
| tinsel | Scene file name | `GetSceneHandle()` (tinsel/scene.cpp:504) >> `SCNHANDLE_SHIFT`, then `Handle::GetSceneName()` (tinsel/handle.cpp:647), as the debugger's `scene` command does | hash of the lowercased name | The DW1 title scene returns -1; DW2's menu scene, if it is a real scene, counts. Name hash so the id survives the index differing between versions. |
| sky | Script var SCREEN | `Logic::_scriptVariables[SCREEN]` (static), sky/logic.h:152, SCREEN = 1 at sky/logic.h:34 | numeric | Static array: holds its last value until the next game starts. |
| sword1 | Script var SCREEN | `Logic::_scriptVars[SCREEN]` (static), sword1/logic.h:70, SCREEN at sword1/sworddefs.h:1316 | numeric | As sky. |
| sword2 | Script var LOCATION | `Logic::readVar(LOCATION)` (= `getLocationNum()`, sword2/logic.cpp:281), LOCATION = 62 at sword2/defs.h:124 | numeric | 0 -> -1. Not the screen resource id. |
| queen | Room number | `Logic::currentRoom()`, queen/logic.h:67 | numeric | Intro/cutscene rooms are real rooms and count. 0 -> -1. |
| drascula | `chapter * 1000 + room` | `currentChapter` (drascula/drascula.h:483) and `_roomNumber` (drascula/drascula.h:433) | numeric, combined | Combined because room numbers recur across the six chapters. Negative rooms (cutscenes set -1/-2) -> -1. |
| dreamweb | Location | `_vars._location` (GameVars, dreamweb/structs.h:341; member at dreamweb/dreamweb.h:169) | numeric | 255 -> -1. `_realLocation` also exists and differs during some scripted moments. Needs header.diff. |
| mohawk | `stack * 100000 + card id` | Myst: `getCard()->getId()` (mohawk/myst.h:143) and `_stack->getStackId()` (mohawk/myst_scripts.h:85). Riven: `getStack()->getId()`, `getCard()->getId()` (mohawk/riven.h:162) | numeric, combined | Cards are views, so this counts views, not rooms; a room map must group cards. Intro, menu, credits, demo and Making-of stacks -> -1. Riven only if `ENABLE_RIVEN`. Other Mohawk games -> -1. |
| cruise | Walk-mask file name (one per room) | `currentCtpName`, cruise/vars.h:240 (set in cruise/ctp.cpp:309) | hash of the lowercased name (e.g. `x.ctp`) | Close-ups that keep the room's walk mask don't count as new rooms. Empty -> -1. |
| tucker | Location | `TuckerEngine::_location` (enum Location), tucker/tucker.h:817 | numeric | 0 (`kLocationNone`) -> -1. Needs header.diff. |
| saga | Scene number (IHNM: `chapter * 1000 + scene`) | `Scene::currentSceneNumber()` / `currentChapterNumber()`, saga/scene.h:278 | numeric | -1 while `isInIntro()`. IHNM combines chapter because each chapter loads its own scene table. |
| tony | Location | `RMGfxEngine::getCurrentLocation()`, tony/gfxengine.h:117 | numeric | Returns 0 before the first location loads (can't be told apart from a location 0; `_bLocationLoaded` is private). |
| bladerunner | Scene id | `Scene::getSceneId()` (bladerunner/scene.h:82; `_scene` is public) | numeric | Scene ids are global across the five acts. -1 before the first scene. |
| grim | Set file name | `GrimEngine::getCurrSet()->getName()` (grim/grim.h:134, grim/set.h:77) | hash of the lowercased name (e.g. `mo.set`) | Grim Fandango only is built (monkey4 off). |
| stark | Retired 15 Nov 2026: the bridge's currentRoom reads `PTStarkProbe::room()` (level * 100 + location, as the walkthrough numbers rooms), and apply.sh now takes this adapter out of the tree (it was `level * 256 + location`) | `StarkServices::instance().global->getCurrent()` level and location `getIndex()` (stark/services/global.h:54, stark/resources/object.h:154) | numeric, combined | Location indices repeat between levels. |
| groovie | Script room variables | `Script::_variables[0x8C]`, `[0x8D]` (and `[0x8E]` for 11th Hour); the same vars `canDirectSave()` checks, groovie/script.cpp:630 | numeric: `(v8C << 8) \| v8D`, 11H `(v8C << 16) \| (v8D << 8) \| v8E` | All zero (11H: 0,1,0) = not in a room yet -> -1. Puzzles run as sub-scripts; their save/restore of variables (0x107..0x286) doesn't touch these, so a puzzle should read as the room it's in (not verified in play). Needs header.diff. |
| asylum | Chapter (1..13) | `Scene::worldstats()->chapter` of `AsylumEngine::scene()` (asylum/resources/worldstats.h:78) | numeric | Each chapter is one scrolling world (its SCN pack), so the room is the chapter. -1 unless the scene is the event handler (menu, films, title). |
| lastexpress | Where Cath is on the train: `car * 100 + location * 10 + compartment` | Cath's `Character::characterPosition` (`LastExpressEngine::_characters`, lastexpress/lastexpress.h; what `LogicManager::inComp` and `checkLoc` read), the compartment from `LogicManager::_doorPositions` (lastexpress/game/logic.h) | numeric, combined | car 1..9 (`kCarBaggageRear`..`kCarVestibule`), location 0 corridor or open car, 1 in a compartment, 2 outside its window; compartment 1..8 (A..H in the red car) only off the corridor. The corridor's position runs along the car as he walks, so it is left out: a walk up the corridor is one room. -1 before a game is under way and while the egg is open (its map is a scene off the train, car 0). Needs header.diff. Back 28 Dec 2026 (it was the active node's car * 100 + location, 1 Dec, never merged). |

## Not found / unsure

- Gob has no room number at all; the TOT name is the best handle.
- Last Express has no room-sized unit; the value is car + inside/outside.
- Myst/Riven card ids are views, not rooms.
- Tony's location 0 before loading can't be told from a real location 0.
- Nothing here was run in a game: every file passes a syntax-only compile
  against the 2026.4.0 tree (with the header diffs applied); the values above
  come from reading the engines.
