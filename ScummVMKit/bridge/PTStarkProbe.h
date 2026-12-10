// PTStarkProbe.h — the hint reader for The Longest Journey (ScummVM's stark engine).
//
// What PTScummProbe is for SCUMM and PTAgosProbe for Simon, read from the
// bridge without touching the engine's sources: the engine's own headers
// (ScummVMKit/include/engines/stark, copied from the library's tree) are
// compiled into PTStarkProbe.cpp and its objects read directly, as the
// walkthrough rig does (walkthroughs/rig/src/pt_rig_stark.h). What it reads is
// walkthroughs/games/tlj/probe.md. Engine thread only. No ScummVM types here.

#ifndef PT_STARK_PROBE_H
#define PT_STARK_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTStarkProbe {

/// The Longest Journey is running and the engine reads as this build expects.
bool available();

/// Where April is, as the walkthrough numbers rooms: level * 100 + location
/// (April's Room, level 18 location 0, is 1800). -1 in the main menu, a video
/// or the diary, when there's no current location.
int room();

/// A value the Book names, by its key and its archive's key in the engine's
/// state store (the book's `probe` table): `v<id>` a Knowledge's value,
/// `o<id>` an Item's or a Script's enabled state (1/0), where id is
/// archive * 100000 + the record's place in the archive's tree. Read from the
/// loaded tree when the archive is loaded, else from the saved state.
typedef std::vector<std::pair<std::string, std::string> > Wanted;

/// The state, in PTScummProbe's shape: room (above), the location's name,
/// the inventory switched on (names and InventoryItem indices), the lines
/// spoken lately, whether the player has the pointer, and every `wanted`
/// value that could be read, as a named var under its own key ("v89900002").
bool capture(PTScummProbe::State &out, const Wanted &wanted);

/// A line is being said (a Speech plays, as GameInterface::skipCurrentSpeeches
/// finds them) on the game screen while the game isn't interactive and no
/// modal box is up: exactly when the game's Escape (SKIP) stops the line and
/// nothing else (docs/SKIPLINE.md).
bool lineUp();

}

#endif
