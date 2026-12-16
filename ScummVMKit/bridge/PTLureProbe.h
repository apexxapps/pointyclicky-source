// PTLureProbe.h — the hint reader for Lure of the Temptress (ScummVM's lure engine).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/lure, copied from the tree the library is built from)
// are compiled into PTLureProbe.cpp and the game's members read directly, as
// the walkthrough rig does (walkthroughs/rig/src/pt_rig_lure.cpp). What it reads
// is what walkthroughs/games/lure's steps test (the book's `probe`): the room,
// what Diermot carries and the game's value table. Engine thread only. No
// ScummVM types here.

#ifndef PT_LURE_PROBE_H
#define PT_LURE_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTLureProbe {

/// Lure is running (asked as the engine comes up, before the game exists)
/// and, once the game exists, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (Room::roomNumber, 1-..., as
/// pt_room_lure gives it; -1 while a room fades), what Diermot carries (every
/// hotspot whose room is his, 1000: numbered by hotspot id, the book's `holds`,
/// named by the game's own strings, in the inventory menu's order), and whether
/// the main loop has the player's turn (no animation, fight, talk, action under
/// way, room change pending or death dialog).
bool capture(PTScummProbe::State &out);

/// Why a save from outside the game (the app's autosave, quicksave or kept moment) must
/// wait now, or null if it may be made. The engine itself allows one whenever no animation
/// or fight runs (LureEngine::canSaveGameStateCurrently), which includes Diermot's death:
/// the death and the Restart/Restore screen (Game::_state's GS_RESTART, GS_CAUGHT,
/// GS_RESTORE; RestartRestoreDialog::show empties the active hotspot list), where a save
/// would keep a world with no Diermot and no characters in it, loading into the same death
/// or a game that can't go on (a player's report, 1.6.9). So: never while a death or
/// restart is under way, and never without Diermot among the active hotspots.
const char *saveRefused();

/// The value table as `v0`-`v89` (Resources::fieldList, the scripts' fields),
/// the groats carried as `v90`, and as `v91` the sequence of the walk-in exit
/// Diermot stands in (0 if none: room 49's 0x01ad is the finale), as
/// walkthroughs/engine/lure.py numbers them.
bool rawVars(std::vector<int> &vars);

/// A talk bubble the player may close now, as Room::checkInTalkDialog allows
/// it bar the pointer's place (drawn in full, the player saying it or being
/// spoken to), and no answer list waiting for a pick: (x, y) is the bubble's
/// middle, where a click closes it (Game::handleClick; docs/SKIPLINE.md).
bool closableBubble(int &x, int &y);

}

#endif
