// PTGobProbe.h — the hint reader for Coktel Vision's goblin games (ScummVM's
// gob engine; Gobliiins proved 1 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/gob, copied from the patched tree the library is built
// from) are compiled into PTGobProbe.cpp and the game's members read directly,
// as the walkthrough rig does (walkthroughs/rig/src/pt_rig_gob.cpp). What it
// reads is walkthroughs/games/gob1/probe.md: the level (the room, as
// pt_room_gob gives it), the scripts' variables by byte offset, the level's
// objects' states and the thing in Dwayne's pocket. Engine thread only. No
// ScummVM types here.
//
// Gobliiins only for now (kGameTypeGob1). Gobliins 2 and Goblins 3 run on
// other goblin and map classes with another layout and keep what's carried in
// their variables; each is a branch of its own in the .cpp once its
// walkthrough says what it needs (ScummVMKit/README.md says what differs).

#ifndef PT_GOB_PROBE_H
#define PT_GOB_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTGobProbe {

/// Gobliiins is running and, once its first script is up, the engine reads as
/// this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the running script, as
/// pt_room_gob hashes it: a level is one script), what Dwayne carries (his
/// pocket, numbered as the walkthrough numbers things, level * 100 + item, and
/// named as the level names it in the pocket box, in the game's language), the
/// states of the level's objects as named vars `o<level * 100 + item>`, and
/// whether the player has control: a level's script is up, the level number
/// the scripts keep (v3012) is that level's (not the next one's, as it is on
/// the code screen a won level shows), its things are loaded (the walking map
/// is the level's own: until then the pocket is the last level's), and no
/// goblin's action is under way
/// (v236, v1140). The ending (FINAL.TOT) counts as the player's, so the last
/// step, the ending reached, can tick while it plays.
bool capture(PTScummProbe::State &out);

/// Every script variable as `v<n>`: element n is the 32-bit variable at byte
/// offset n (degob's var32_n, the numbering the walkthrough and the app's saves
/// use), for every n the variables reach.
bool rawVars(std::vector<int> &vars);

}

#endif
