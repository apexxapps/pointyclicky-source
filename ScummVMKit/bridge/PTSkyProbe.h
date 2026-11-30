// PTSkyProbe.h — the hint reader for Beneath a Steel Sky (ScummVM's sky engine).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/sky, copies from the 2026.4.0 tree) are compiled into
// PTSkyProbe.cpp and its members read directly, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_sky.h). What it reads is
// walkthroughs/games/sky/probe.md: the game keeps its story in one static
// array, Logic::_scriptVariables (838). Engine thread only. No ScummVM types here.

#ifndef PT_SKY_PROBE_H
#define PT_SKY_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTSkyProbe {

/// Beneath a Steel Sky is running and, once its parts exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: room (script variable SCREEN; -1 before
/// the intro is over), what Foster carries (his pockets o0-o29, Var[69-98], and
/// LINC-space's finds k/a/g, Var[512-601], by compact id as the book's `holds`,
/// named as the game names them), the things the pointer can find on this
/// screen (the mouse list: names and boxes), and whether the player has the pointer.
bool capture(PTScummProbe::State &out);

/// Every script variable (v<n>, 0-837), as the book's done_when names them.
bool rawVars(std::vector<int> &vars);

}

#endif
