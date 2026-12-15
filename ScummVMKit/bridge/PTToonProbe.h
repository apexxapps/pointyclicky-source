// PTToonProbe.h — the hint reader for Toonstruck (ScummVM's toon engine; proved
// 14 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/toon, copied from the library's tree) are compiled into
// PTToonProbe.cpp and the game's state read through the engine's own public
// accessors, as the walkthrough rig reads it (walkthroughs/rig/src/pt_rig_toon.cpp).
// What it reads is walkthroughs/games/toon/probe.md: everything is in one object,
// Toon::State. Engine thread only. No ScummVM types here.

#ifndef PT_TOON_PROBE_H
#define PT_TOON_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTToonProbe {

/// Toonstruck is running and, once its state and characters exist, the engine
/// reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the place, 0-255, as pt_room_toon
/// gives it; the credits, place -1 entered from a place, which end the game, as
/// 256, so the app's journal, which records rooms 0 and up, sees them; -1 before
/// the first place loads stays -1), what Drew carries (the bag's
/// slots, then the item in hand: most items come to the hand first), by the game's
/// item numbers (1-119; the inventory shows pictures only, so no names), whether
/// the player has the turn (the game's own save rule, canSaveGameStateCurrently,
/// with no event script running; the credits counted as the player's, so the last
/// step ticks while they play), and every `wanted` value with store "rif" (the
/// book's probe table) as a named var under its own key: `o<place * 1000 + index>`,
/// that hotspot's priority (word 7), live in the place Drew is in, else as the
/// place was left (State::_locations[place]._rifBoxesFlags[2 * index + 1]).
bool capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted);

/// The game's 256 globals as `v<n>` (State::_gameGlobalData) and its 2048 flags
/// as `b<n>` (0 or 1, flag n as State::getGameFlag reads it).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

}

#endif
