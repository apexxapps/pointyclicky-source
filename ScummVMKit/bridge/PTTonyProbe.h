// PTTonyProbe.h — the hint reader for Tony Tough and the Night of Roasted Moths
// (ScummVM's tony engine; proved 24 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/tony, copied from the library's tree) are compiled into
// PTTonyProbe.cpp with their members opened, as the walkthrough rig reads them
// (walkthroughs/rig/src/pt_rig_tony.cpp). What it reads is
// walkthroughs/games/tony/probe.md: the location, the inventory and the MPAL
// variables. Engine thread only. No ScummVM types here.

#ifndef PT_TONY_PROBE_H
#define PT_TONY_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTTonyProbe {

/// Tony Tough is running and, once its parts exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (RMGfxEngine::_nCurLoc, as
/// pt_room_tony gives it; 106 the start menu's Easy / Hard), what Tony carries
/// (RMInventory::_inv[0 .. _nInv - 1] + 10000, the book's 10001-10100, named by
/// their icons), and whether the player has the turn (a location loaded and
/// taking input, no options screen, no action under way).
bool capture(PTScummProbe::State &out);

/// The MPAL global variables as `v<index>` (GLOBALS._lpmvVars[i]._dwVal; v5249,
/// VERSIONEFACILE, is 1 on the easy path, 0 on the hard).
bool rawVars(std::vector<int> &vars);

}

#endif
