// PTDiscworldProbe.h — the hint reader for Discworld and Discworld II (ScummVM's
// tinsel engine, Tinsel 1 and 2; each by its own layout: gameid, version, its
// number of globals, its items and its end).
//
// Built as PTSword2Probe is, from the bridge without touching the engine's
// sources: the engine's own headers (ScummVMKit/include/tinsel, copied from the
// library's tree) are compiled into PTDiscworldProbe.cpp, and what it reads it
// reads through the engine's own public calls, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_tinsel.cpp). What it reads is
// walkthroughs/games/dw/probe.md and dw2/probe.md: the game keeps its story in its
// Glitter globals (388; Discworld II's 536), the two inventories and the item in
// hand, and the scene.
// Engine thread only. No ScummVM types here.

#ifndef PT_DISCWORLD_PROBE_H
#define PT_DISCWORLD_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTDiscworldProbe {

/// Discworld or Discworld II is running (asked as the engine comes up, before its
/// parts exist) and, once they exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the hash of the scene's file
/// name, as the room adapter rooms/tinsel gives it, so journals and the room map
/// keep their ids; -1 on the title; the walkthrough's scene number in vars["scene"]),
/// what's carried (inventory object n while Dialogs::inventoryPos(n) isn't
/// INV_NOICON: the Luggage's, Rincewind's or in hand, named as the game names
/// them), and whether the player has the pointer. The end (Discworld's v281 = 5,
/// Discworld II's v463 = 1) counts as the player's, so the last step ticks while
/// the closing scenes play.
bool capture(PTScummProbe::State &out);

/// Every Glitter global (v<n>, 0-387; Discworld II 0-535), as the book's done_when names them.
bool rawVars(std::vector<int> &vars);

}

#endif
