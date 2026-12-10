// PTQueenProbe.h — the hint reader for Flight of the Amazon Queen (ScummVM's queen engine).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/queen, copies from the 2026.4.0 tree) are compiled into
// PTQueenProbe.cpp and its members read directly, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_queen.h). What it reads is
// walkthroughs/games/queen/probe.md: everything a step names lives in
// Queen::Logic. Engine thread only. No ScummVM types here.

#ifndef PT_QUEEN_PROBE_H
#define PT_QUEEN_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTQueenProbe {

/// Flight of the Amazon Queen is running and, once its parts exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: room (Logic::currentRoom), every item
/// Joe carries (item n while its name is positive, numbered as the book's
/// `holds`, named as the game names it), the room's things shown (their zones'
/// boxes, room coordinates; `cameraX` says where the view is), the sentence
/// line, and whether the player has the pointer.
bool capture(PTScummProbe::State &out);

/// The game-state values (v<n>, 0-210) and every object's "shown" (o<n>: 1
/// while its name is positive, 0 hidden or gone; one byte per object number,
/// as the book's done_when names them).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &shown);

/// A line is being said (Talk::speak): Joe's walk mode is SPEAK from the line's
/// start until the talk or the command that said it ends (docs/SKIPLINE.md).
bool speaking();

}

#endif
