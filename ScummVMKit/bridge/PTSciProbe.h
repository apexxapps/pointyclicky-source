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
///   g<n>@<i>&<mask> (from 1.7.0) a flag of a Flags object in global n: 1 while
///                   any of the mask's bits of element i of its `array`'s `data`
///                   (a kernel array) is set (Leisure Suit Larry 6's gameFlags,
///                   global 137: "g137@30&32768"). From 1.8.1 also SCI1.1's
///                   Flags, whose `array` is a pointer into the game's dynamic
///                   memory (EcoQuest II's flags of the region Adam is in,
///                   global 150: "g150@2&64")
/// Four keys say where the game keeps what every Sierra system script keeps in
/// the same place, for a game that doesn't: "inventory" (default "g9", the
/// inventory's list), "ego" (default "g0", the hero), "owner" (a global whose
/// value owns the hero's items, where the owner is a number and not the hero's
/// object: King's Quest VII's "g104"; or, from 1.7.0, the numbers themselves:
/// Leisure Suit Larry 6's "#-2", Leisure Suit Larry 5's "#23,#24", one per hero)
/// and "sets" (from 1.7.0, with two owner numbers: each hero has a list of
/// their own that the game numbers from 0, and the second's items are the
/// book's from this number: Leisure Suit Larry 5's "100", Patti's). An app
/// before 1.7.0 reads neither form: no item and no such flag, never a wrong one.
typedef PTStarkProbe::Wanted Wanted;

/// The state, in PTScummProbe's shape: the room (global 13, the room adapter's
/// number), what the hero carries (the inventory list's items whose `owner` is
/// the hero, numbered by their place in the list as the book's `holds` (with
/// "sets": both heroes' items, each numbered in its own hero's list), named
/// as the game's code names them), whether the player has control (User's
/// `controls` and `input`), and every `wanted` value that could be read, as a
/// named var under its own key ("b116").
bool capture(PTScummProbe::State &out, const Wanted &wanted);

/// Why the game now running must not be saved though ScummVM would allow it, or
/// null. EcoQuest II only: while its flag 7 is set, the game refuses its own Save
/// (Rain's handleEvent), and a save made then can come back broken: at the
/// shaman's painted patterns (room 390) without the patterns, and no way on. The
/// game sets it for its close-ups (the patterns, the drums, the map, the
/// E-corder) and its E-corder lesson, and clears it as each closes; and for the
/// menu after its credits, whose way on (a restart) clears every flag.
/// The flag's number is this game's own: another SCI game's flag 7 is something else.
const char *saveRefused();

/// Every global (v<n>) as a signed 16-bit number; 0 where the game keeps an
/// object or a pointer.
bool rawVars(std::vector<int> &vars);

}

#endif
