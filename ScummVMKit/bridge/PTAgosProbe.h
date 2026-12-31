// PTAgosProbe.h — the hint reader for AGOS (Simon the Sorcerer 1 and 2, The Feeble Files).
//
// What PTScummProbe is for SCUMM, read from the bridge without touching the
// engine's sources: the AGOS engine's own headers are compiled into
// PTAgosProbe.cpp (ScummVMKit/include/agos, copied from the library's patched
// tree) and its members read directly, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_agos.h). Everything here runs on the engine
// thread (a host job, between two frames). No ScummVM types in this header.

#ifndef PT_AGOS_PROBE_H
#define PT_AGOS_PROBE_H

#include <string>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the same shape for both readers

namespace PTAgosProbe {

/// A Simon 1, Simon 2 or Feeble Files game is running and the engine reads as this build
/// expects (a layout check against the library's own accessors, once per game).
bool available();

/// The state, in PTScummProbe's shape: room (the player item's parent),
/// the room's things on screen, the pockets (names and item numbers), the
/// last lines printed, the verb line, and whether the player is in control
/// (the pointer shown). False when `available()` isn't.
bool capture(PTScummProbe::State &out);

/// Just the verb line ("Look at Dye"), for the -vmsentence check (and Android's hover tick until its Twin).
bool sentence(std::string &out);

/// What a Book's done_when names: Var[] by number (v<n>); the bit flags as
/// the walkthrough reader numbers them (b0-255 the first array, b256-511 the
/// second, SET_BIT2); every item's state (o<n>) and parent (w<n>), by item
/// number, a byte each (255 for anything outside 0-255).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits,
              std::vector<unsigned char> &states, std::vector<unsigned char> &owners);

/// Simon 1, Simon 2 or The Feeble Files waits for a line of speech to end
/// (waitForSync(200)), where the right button skips it (skipSpeech), as the
/// engine allows it: always in Feeble, unless bit flag 14 is set in Simon 1 and 2
/// (docs/SKIPLINE.md).
bool speechWait();

}

#endif
