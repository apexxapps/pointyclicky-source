// PTDreamwebProbe.h — the hint reader for DreamWeb (ScummVM's dreamweb engine;
// proved 24 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/dreamweb, copied from the library's tree) are compiled into
// PTDreamwebProbe.cpp with their members opened, as the walkthrough rig reads them
// (walkthroughs/rig/src/pt_rig_dreamweb.cpp). What it reads is the walkthrough's
// probe table (walkthroughs/engine/dreamweb.py, probe_key / probe_item / probe_room;
// the runner's value() is the same reading). Engine thread only. No ScummVM types here.

#ifndef PT_DREAMWEB_PROBE_H
#define PT_DREAMWEB_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTDreamwebProbe {

/// DreamWeb is running and reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (GameVars::_location, as
/// pt_room_dreamweb gives it), what Ryan carries (the extra objects with
/// mapad[0] == 4, in _exData's order, numbered 100000 + initialLocation * 1000 +
/// 200 + index, named by the game's own text), whether the player has the turn
/// (no film being watched, no location coming), and every `wanted` value with
/// store "object" (the book's probe table) as a named var under its own key,
/// `o<100000 + room file * 1000 + n>`: n 300 up a person (its reel routine n - 300,
/// 1 once talked to: bit 7 of b7), n under 200 a set object of that room file
/// (1 shown, 0 gone: the change list's word on it, else the room file's own).
bool capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted);

/// The saved variables as `v<offset>`, in the save's order (syncGameVars: each
/// byte at its offset, a two-byte field's little-endian word at its first byte),
/// and the travel map's places as `b<n>` (DreamWebEngine::_roomsCanGo[0..15]).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

}

#endif
