// PTLastExpressProbe.h — the hint reader for The Last Express (ScummVM's lastexpress engine; 28 Dec 2026).
// Android: the same file, compiled by android/engine's CMake.
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/lastexpress, copied from the library's tree) are compiled into
// PTLastExpressProbe.cpp with their members opened, as DreamWeb's are. What it reads is
// ScummVMKit/README.md's "The Last Express's hint reader" (and the walkthrough's probe.md
// once it exists). Engine thread only. No ScummVM types here.

#ifndef PT_LASTEXPRESS_PROBE_H
#define PT_LASTEXPRESS_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTLastExpressProbe {

/// The Last Express is running and, once a game is under way, the engine reads as this
/// build expects.
bool available();

/// The state, in PTScummProbe's shape, once a game is under way (none before the first
/// egg is opened):
/// - the room: where Cath is on the train, `car * 100 + location * 10 + compartment`, as
///   pt_room_lastexpress gives it (ScummVMKit/rooms/README.md); -1 while the egg is open,
///   at boot or mid-game (the egg's map is a scene of its own, off the train: car 0,
///   `roomName` CLOCK01), so a hint asked there reads the vars, not the room;
/// - `roomName`: the view's own scene file (the node's `sceneFilename`, e.g. "CAR3Z"),
///   which names one view, finer than the room;
/// - what Cath carries (every item he has, `inventoryIds` the game's item numbers 1-31,
///   `inventory` their names where the engine names them, else "");
/// - whether the player has the turn: the train in front (the game's own test, its mouse
///   handler is the navigation's) with no film, fight or egg in front;
/// - named vars: `chapter` (the game's part, 1-5), `time` (the game clock in ticks, 900 a
///   minute: 1037700 is 7:13 pm, the start), `clock` (that time as hhmm, 24-hour), `day`
///   (0 the first evening, 1 the next and so on), `jacket` (1 the original, 2 the green),
///   `node` (the view, the node index), `car`, `position`, `location` (Cath's own),
///   `closeUp` (1 in a close-up), `item` (the item in his hand, the one drawn beside his portrait, 0 none), `egg` (which of
///   the six save files is playing, 0 blue .. 5 gold), `savePoint` / `lastSavePoint`
///   (where the game stands in that file and how far it goes: less than the last after a
///   rewind), `grace` (1 while a rewind can still be undone: the game hasn't yet cut the
///   rewound-over future), `menu` (1 the egg is open), `fight`, `film`, `ended` (THE END:
///   the final sequence, film 191, has played);
/// - every `wanted` value with store "door" as `d<n>` (door n's status, Door::status as the game
///   keeps it: 1 and 3 refuse Cath) and with store "char" as `c<n>` (character n's car *
///   100 + location * 10 + compartment, as Cath's room is numbered).
bool capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted);

/// The game's 128 globals as `v<n>` (kGlobalJacket 1 .. kGlobalTatianaScheduledToVisitCath 63,
/// kGlobalChapter 11); every film seen as `b<n>` (the engine's _doneNIS, one per event: THE END is
/// `b191`, kEventFinalSequence, set as the final sequence ends, before the credits and the egg);
/// each item's place as `o<n>` (Item::floating: where it lies, 0 nowhere) and whether Cath has it
/// as `w<n>` (Item::haveIt). Once a game is under way, behind the egg or a film too.
bool raw(std::vector<int> &vars, std::vector<unsigned char> &bits,
         std::vector<unsigned char> &states, std::vector<unsigned char> &owners);

}

#endif
