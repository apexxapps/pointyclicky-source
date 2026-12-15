// PTSciProbe.h — the hint reader for Sierra's SCI games (ScummVM's sci engine:
// SCI1 to SCI32; proved on Gabriel Knight: Sins of the Fathers, 30 Nov 2026).
//
// What PTScummProbe is for SCUMM, read from the bridge without touching the
// engine's sources: the engine's own headers (ScummVMKit/include/sci, copied
// from the library's tree) are compiled into PTSciProbe.cpp and the game's
// state read directly, as the walkthrough rig does
// (walkthroughs/rig/src/pt_rig_sci.cpp). What it reads is
// walkthroughs/games/gk1/probe.md: an SCI game keeps its story in its globals
// (script 0's locals), the inventory's items and, here and there, a script's
// own locals. Engine thread only. No ScummVM types here.
//
// One reader for every SCI game: what differs from game to game is data, in
// the game's book (its `probe` table, `Wanted` below), never code here.

#ifndef PT_SCI_PROBE_H
#define PT_SCI_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills
#include "PTStarkProbe.h"               // Wanted: the book's values by name, the one type the readers table passes

namespace PTSciProbe {

/// An SCI game is running and, once its globals exist, the engine reads as
/// this build expects.
bool available();

/// What the game's book asks for by name (its `probe` table: key -> where the
/// game keeps it). A value is
///   g<n>            global n, as a signed 16-bit number
///   g<n>&<mask>     1 while any of the mask's bits of global n is set, else 0
///                   (a flag: the games keep them as bits of a run of globals,
///                   each game from its own global and in its own bit order;
///                   Gabriel Knight's flag 116 is "g134&2048")
///   l<k>.<n>        script k's local n, likewise (and l<k>.<n>&<mask>); not
///                   given while the script isn't loaded
/// Three keys say where the game keeps what every Sierra system script keeps in
/// the same place, for a game that doesn't: "inventory" (default "g9", the
/// inventory's list), "ego" (default "g0", the hero) and "owner" (a global whose
/// value owns the hero's items, where the owner is a number and not the hero's
/// object: King's Quest VII's "g104").
typedef PTStarkProbe::Wanted Wanted;

/// The state, in PTScummProbe's shape: the room (global 13, the room adapter's
/// number), what the hero carries (the inventory list's items whose `owner` is
/// the hero, numbered by their place in the list as the book's `holds`, named
/// as the game's code names them), whether the player has control (User's
/// `controls` and `input`), and every `wanted` value that could be read, as a
/// named var under its own key ("b116").
bool capture(PTScummProbe::State &out, const Wanted &wanted);

/// Every global (v<n>) as a signed 16-bit number; 0 where the game keeps an
/// object or a pointer.
bool rawVars(std::vector<int> &vars);

}

#endif
