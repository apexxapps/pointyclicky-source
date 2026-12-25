// PTGroovieProbe.h — the hint reader for The 7th Guest (ScummVM's groovie engine;
// proved 24 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/groovie, copied from the library's tree) are compiled into
// PTGroovieProbe.cpp with their members opened, as the walkthrough rig reads them
// (walkthroughs/rig/src/pt_rig_groovie.cpp). The whole game is the script's 1024
// byte variables (a save is those and nothing else); the walkthrough's probe table
// names them `v<n>` (walkthroughs/engine/groovie.py). The 11th Hour, the same
// engine, is not read. Engine thread only. No ScummVM types here.

#ifndef PT_GROOVIE_PROBE_H
#define PT_GROOVIE_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTGroovieProbe {

/// The 7th Guest is running and, once its script exists, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (v140 * 256 + v141, as
/// pt_room_groovie gives it; -1 before the first move), nothing carried (the
/// game holds no items), and whether the player has the turn (the script waits in
/// an input loop, no film playing, no fade).
bool capture(PTScummProbe::State &out);

/// The script's 1024 variables as `v<n>` (Script::_variables: a puzzle's own
/// variable is 49 once solved, v231 ... v251).
bool rawVars(std::vector<int> &vars);

}

#endif
