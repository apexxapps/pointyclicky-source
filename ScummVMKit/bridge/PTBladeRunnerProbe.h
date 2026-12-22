// PTBladeRunnerProbe.h — the hint reader for Blade Runner (ScummVM's bladerunner engine).
//
// What PTScummProbe is for SCUMM and PTAgosProbe for Simon, read from the
// bridge without touching the engine's sources: the engine's own headers are
// compiled into PTBladeRunnerProbe.cpp (ScummVMKit/include/bladerunner,
// copied from the library's tree) and its members read directly, as the
// walkthrough rig does (walkthroughs/rig/src/pt_rig_bladerunner.h). What it
// reads is walkthroughs/games/bladerunner/probe.md. Engine thread only. No
// ScummVM types in this header.

#ifndef PT_BLADERUNNER_PROBE_H
#define PT_BLADERUNNER_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTBladeRunnerProbe {

/// Blade Runner is running (asked as the engine comes up, before its game
/// exists) and, once its game has started, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: room (the scene, kScene*), McCoy's
/// clues (Blade Runner's only inventory: names from the game's CLUES text,
/// numbers kClue*), whether the player is in control, and by name the chapter,
/// the set and `ended` (1 from the end of an ending through its credits).
bool capture(PTScummProbe::State &out);

/// What a Book's done_when names: the global variables (v<n>, `_gameVars`)
/// and the game flags (b<n>, `GameFlags::query`, 1 or 0).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

/// A line is being said in Actor_Says, which takes McCoy away: exactly when the
/// game's own Return skips it (docs/SKIPLINE.md).
bool lineUp();

}

#endif
