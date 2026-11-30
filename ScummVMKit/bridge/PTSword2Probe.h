// PTSword2Probe.h — the hint reader for Broken Sword II: The Smoking Mirror
// (ScummVM's sword2 engine).
//
// Built as PTSword1Probe is, from the bridge without touching the engine's
// sources: the engine's own headers (ScummVMKit/include/sword2, copied from the
// library's tree) are compiled into PTSword2Probe.cpp and its members read
// directly, as the walkthrough rig does (walkthroughs/rig/src/pt_rig_sword2.cpp).
// What it reads is walkthroughs/games/sword2/probe.md: the game keeps its whole
// story in its 1345 global variables (resource 1, Logic::_scriptVars).
// Engine thread only, except saveFileLoads. No ScummVM types here.

#ifndef PT_SWORD2_PROBE_H
#define PT_SWORD2_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTSword2Probe {

/// Broken Sword II is running (asked as the engine comes up, before its parts
/// exist) and, once they exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: room (global LOCATION, 62), what's in
/// the pockets (menu_master's list: item n while its variable is set, numbered
/// by its menu icon as the book's `holds`, named as the walkthrough names
/// them), and whether the player has the pointer. Once the end is seen
/// (v831 = 3) the game wipes every variable after the credits; the reader keeps
/// reporting the end until a game is loaded or started.
bool capture(PTScummProbe::State &out);

/// Every global variable (v<n>, 0-1344), as the book's done_when names them.
bool rawVars(std::vector<int> &vars);

/// Broken Sword II is inside a conversation (its subjects being laid out or on
/// the bar). A save made then loads into a crash (the subjects aren't saved:
/// openResource asserts on a bad id), so the bridge never saves then, whatever
/// the engine says.
bool inConversation();

/// Whether save `slot` of the running Broken Sword II would load (engine thread):
/// false only for a save made inside a conversation. Any other engine: true.
bool slotLoads(int slot);

/// The same for a save file on disk, before the engine is up (Continue at boot).
/// Any thread. A file that can't be read: true (the engine will say).
bool saveFileLoads(const char *path);

}

#endif
