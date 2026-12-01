// PTKyraProbe.h — the hint reader for Westwood's Kyrandia games (ScummVM's kyra
// engine; The Legend of Kyrandia, Book One, proved 1 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/kyra, copied from the library's tree) are compiled into
// PTKyraProbe.cpp and the game's members read directly, as the walkthrough rig
// does (walkthroughs/rig/src/pt_rig_kyra.cpp). What it reads is
// walkthroughs/games/kyra1/probe.md: the scene, Brandon's ten slots and the item
// in his hand, the game's 800 flags and its own tables. Engine thread only. No
// ScummVM types here.
//
// Book One only for now (KyraEngine_LoK). Book Two (Hand of Fate) and Three
// (Malcolm's Revenge) run on KyraEngine_v2 with another layout; each is a
// branch of its own in the .cpp once its walkthrough says what it needs
// (ScummVMKit/README.md says what differs). Lands of Lore and Eye of the
// Beholder, on the same engine, are not adventures we read.

#ifndef PT_KYRA_PROBE_H
#define PT_KYRA_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTKyraProbe {

/// A Kyrandia game this reader knows is running and, once its characters exist,
/// the engine reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the scene, 0-245, as
/// pt_room_kyra gives it), what Brandon carries (his ten inventory slots and
/// the item in his hand: Kyrandia puts what he picks up in his hand first),
/// numbered by the game's own item numbers (0-105, the book's `holds`) and
/// named by its own item table, and whether the player has control (the
/// game's main loop is reading the input: `_isSaveAllowed`, as the app's save
/// rule reads it), the ending counted as the player's (Malcolm beaten, so the
/// last step can tick while it plays).
bool capture(PTScummProbe::State &out);

/// The game's own tables as `v<n>`, numbered as walkthroughs/engine/kyra.py's
/// TABLES numbers them (v0-v3 the birthstones, v4-v6 the idol's gems, v7-v9
/// the foyer's cushions, v10 the marble vase, v11 the cauldron, v12-v13 the
/// crystals, v14 Brandon's state, v15 Malcolm beaten), and the 800 flags as
/// `b<n>` (0 or 1, flag n as queryGameFlag reads it).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

}

#endif
