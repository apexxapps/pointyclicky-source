// PTAsylumProbe.h — the hint reader for Sanitarium (ScummVM's asylum engine; 27 Dec 2026).
// Android: the same file, compiled by android/engine's CMake.
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/asylum, copied from the library's tree) are compiled into
// PTAsylumProbe.cpp and the game's state read through the engine's own public
// accessors. What it reads is ScummVMKit/README.md's "Sanitarium's hint reader" (and the
// walkthrough's probe.md once it exists). Engine thread
// only. No ScummVM types here.

#ifndef PT_ASYLUM_PROBE_H
#define PT_ASYLUM_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTAsylumProbe {

/// Sanitarium is running and, once its scene exists, the engine reads as this
/// build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the chapter, 1-13, as
/// pt_room_asylum gives it; -1 with the menu or a film in front of a chapter loaded,
/// never the player's turn then; no reading at all before a chapter loads),
/// what the player character carries (the inventory ring's items, as
/// `chapter * 100 + item`: a chapter's items are numbered from 1 in each
/// chapter, and only spoken, so no names), whether the player has the turn (the
/// game's own save rule, canSaveGameStateCurrently, with the pointer shown and
/// the player character not held by a script), `ego` (who the player is playing: the
/// player's actor index, which chapter 9 switches between three), and every `wanted` value with store
/// "obj" (the book's probe table) as a named var under its own key: `o<id>`, the
/// flags of the chapter's object with that id (bit 0: shown), absent in other chapters.
bool capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted);

/// The game's 4160 flags as `b<n>` (0 or 1, flag n as AsylumEngine::isGameFlagSet
/// reads it), and the chapter's objects' flags as `v<index>`, once a chapter is loaded,
/// the menu or a film in front included (THE END, flag 901, is set just before the
/// finale's film and the menu's credits).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

}

#endif
