// PTMystProbe.h — the hint reader for Myst (ScummVM's mohawk engine, the original and the Masterpiece Edition).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/mohawk, copies from the 2026.4.0 tree) are compiled into
// PTMystProbe.cpp and its members read directly, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_myst.cpp). What it reads is
// walkthroughs/games/myst/probe.md: the card, the page in hand and MystGameState,
// numbered by PTMystFields.h (the rig's table too). Engine thread only. No ScummVM types here.

#ifndef PT_MYST_PROBE_H
#define PT_MYST_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTMystProbe {

/// Myst is running and, once its parts exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: room (stack * 100000 + card, as
/// pt_room_mohawk gives it; -1 in the opening, the menu and the credits), the
/// page in hand (HeldPage 1-13, as the book's `holds`, named as the walkthrough
/// names it: the game shows none), and whether the player has the pointer
/// (no script running and nothing blocking: MohawkEngine_Myst::isInteractive).
bool capture(PTScummProbe::State &out);

/// Every MystGameState field as `v<n>` (by PT_MYST_FIELDS: index n holds field n,
/// the numbers between them 0), and the pages in the books as `b<n>` (1-14, one
/// byte each, index n), as the book's done_when names them.
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

}

#endif
