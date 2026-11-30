// PTSword1Probe.h — the hint reader for Broken Sword: The Shadow of the Templars
// (ScummVM's sword1 engine).
//
// What PTScummProbe is for SCUMM, read from the bridge without touching the
// engine's sources: the engine's own headers (ScummVMKit/include/sword1,
// copied from the library's tree) are compiled into PTSword1Probe.cpp and its
// members read directly, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_sword1.cpp). What it reads is
// walkthroughs/games/sword1/probe.md: the game keeps its whole story in one
// static array, Logic::_scriptVars. Engine thread only. No ScummVM types here.

#ifndef PT_SWORD1_PROBE_H
#define PT_SWORD1_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTSword1Probe {

/// Broken Sword 1 is running (asked as the engine comes up, before its parts
/// exist) and, once they exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: room (script variable SCREEN, 909),
/// George's pockets (item n while variable POCKET_1 + n - 1 is set; named as
/// the walkthrough names them, numbered 1-52 as the book's `holds`), and whether
/// the player has the pointer.
bool capture(PTScummProbe::State &out);

/// Every script variable (v<n>, 0-1178), as the book's done_when names them.
bool rawVars(std::vector<int> &vars);

}

#endif
