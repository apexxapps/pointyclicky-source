// PTCruiseProbe.h — the hint reader for Cruise for a Corpse (ScummVM's cruise engine).
// Android: shared C++ the JNI shell can build too; Twin adds it to android/engine/src/main/cpp/CMakeLists.txt (docs/revamp/held.md).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/cruise, copied from the tree the library is built from)
// are compiled into PTCruiseProbe.cpp and the game's globals read directly, as
// the walkthrough rig does (walkthroughs/rig/src/pt_rig_cruise.cpp). What it
// reads is what walkthroughs/games/cruise's steps test (the book's `probe`):
// the room, what Raoul carries and the overlays' own variables and objects'
// states. Engine thread only. No ScummVM types here.

#ifndef PT_CRUISE_PROBE_H
#define PT_CRUISE_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTCruiseProbe {

/// Cruise is running and, once SUPER (the overlay that is always loaded) is
/// up, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (SUPER's salle, the number
/// the game gives the room it changes to, as walkthroughs/engine/cruise.py
/// numbers rooms; -1 before play), what Raoul carries (every loaded overlay's
/// object, but a talk topic, whose state is below -1, as buildInventory lists
/// them: numbered overlay * 1000 + object, the overlays by their place in the
/// game's sorted list, cruise.py's numbers; named by the game), whether the
/// player has the turn (input on, no message waiting, no walk to a relation,
/// no menu or talk up), and every `wanted` value that can be read now, as a
/// named var under its own key. A wanted value is the book's store: "SUPER:10:w"
/// (a big-endian word of an overlay's own data), "SUPER:393:b" (a byte of it),
/// "S01#5" (an object's state); one whose overlay isn't loaded is left out.
bool capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted);

}

#endif
