// PTGobProbe.h — the hint reader for Coktel Vision's goblin games (ScummVM's
// gob engine; Gobliiins proved 1 Dec 2026, Gobliins 2 and Goblins 3 12 Dec 2026, Woodruff 14 Dec 2026,
// Bargon Attack and Lost in Time 23 Dec 2026).
// Android: shared C++ (already in the JNI shell's CMakeLists.txt); Twin signs Gobliins 2, Goblins 3, Woodruff, Bargon Attack and Lost in Time off (docs/revamp/held.md).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/gob, copied from the patched tree the library is built
// from) are compiled into PTGobProbe.cpp and the game's members read directly,
// as the walkthrough rig does (walkthroughs/rig/src/pt_rig_gob.cpp). What it
// reads is walkthroughs/games/gob1/probe.md for Gobliiins: the level (the room,
// as pt_room_gob gives it), the scripts' variables by byte offset, the level's
// objects' states and the thing in Dwayne's pocket; and for Gobliins 2 what its
// walkthrough's probe table names (walkthroughs/engine/gob2.py): the screen,
// the world's items carried, the variables; and for Goblins 3
// walkthroughs/games/gob3/probe.md: the screen, the screen's items carried,
// the variables; and for Woodruff walkthroughs/games/woodruff/probe.md: the
// screen, the items carried, the variables; and for Bargon Attack
// walkthroughs/games/bargon/probe.md and for Lost in Time walkthroughs/engine/lit.py:
// the same three. Engine thread only. No ScummVM types here.
//
// Gobliiins (kGameTypeGob1), Gobliins 2 (kGameTypeGob2), Goblins 3
// (kGameTypeGob3), Woodruff (kGameTypeWoodruff), Bargon Attack (kGameTypeBargon)
// and Lost in Time (kGameTypeLostInTime), a branch each in the .cpp
// (ScummVMKit/README.md says what differs).

#ifndef PT_GOB_PROBE_H
#define PT_GOB_PROBE_H

#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTGobProbe {

/// One of the six goblin games is running and, once its first script is up, the
/// engine reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the running script, as
/// pt_room_gob hashes it: a level is one script), what Dwayne carries (his
/// pocket, numbered as the walkthrough numbers things, level * 100 + item, and
/// named as the level names it in the pocket box, in the game's language), the
/// states of the level's objects as named vars `o<level * 100 + item>`, and
/// whether the player has control: a level's script is up, the level number
/// the scripts keep (v3012) is that level's (not the next one's, as it is on
/// the code screen a won level shows), its things are loaded (the walking map
/// is the level's own: until then the pocket is the last level's), and no
/// goblin's action is under way
/// (v236, v1140). The ending (FINAL.TOT) counts as the player's, so the last
/// step, the ending reached, can tick while it plays.
///
/// Gobliins 2: the room is the screen (GOBnn.TOT, as pt_room_gob hashes it,
/// the book's room_hash; while MENU.TOT runs, the screen it names in
/// var8_14936); what's carried is the screen's world's items, numbered
/// world * 100 + index as the walkthrough numbers them, an item's byte
/// (var8_3172 + 40 * index + 39) at 1 or Fingus or Winkle holding it
/// (v6804, v6820), named by the world's names in the variables ("BOTTLE"
/// said "Bottle"); the player has the turn while a screen's script waits at
/// its hotspots and no screen change is asked for (v240); the ending counts
/// as the player's.
///
/// Goblins 3: the room is the screen (EMAPnnnn.TOT, FINAL.TOT, as
/// pt_room_gob hashes it; while MENU.TOT runs, the screen it names in
/// var8_2320); what's carried is the screen's items whose byte
/// (var8_29672 + 40 * k + 39) is 1 or that the first goblin holds (v244),
/// numbered as the walkthrough numbers them (the screen an item was first
/// listed in * 100 + k) and named by the screen's list ("GOLF CLUB" said
/// "Golf club"); the player has the turn while a screen's script waits at its
/// hotspots, the screen isn't being left (b3670) and neither goblin acts
/// (v240, v4072); the ending counts as the player's.
///
/// Woodruff: the room is the screen (EMAP20nn.TOT, as pt_room_gob hashes it;
/// while MENU.TOT runs, the screen it names in var8_356); what's carried is
/// every item whose byte (var8_20336 + 40 * k + 39) is 1 or that Woodruff
/// holds (v244), numbered 100 + k and named by its record ("MAGNETIC CARD"
/// said "Magnetic card"); the player has the turn while a screen's script
/// waits at its hotspots, the screen isn't being left (b3466) and Woodruff
/// doesn't act (v240); the ending (EMAP2035) counts as the player's.
///
/// Bargon Attack: the room is the screen (as pt_room_gob hashes it; while
/// MENU.TOT runs, the last screen read); what's carried is every item whose
/// byte (var8_1180 + 40 * k + 39) is 1 or that Bob holds (v312), numbered
/// 100 + k and named by its record ("SHOOT PRG" said "Shoot PRG"); the player
/// has the turn while a screen's script waits at its hotspots, the screen
/// isn't ending (v240) and no line waits for a click; the ending (FIN.TOT)
/// counts as the player's.
///
/// Lost in Time: the room is the screen (EMAMnnnn.TOT, as pt_room_gob hashes
/// it; while MENU.TOT runs, the screen it names in var8_4532); what's carried
/// is the part's (byte 13433) items whose byte (var8_5784 + 40 * k + 39) is 1
/// or that Doralice holds (v244), numbered part * 100 + k and named by record
/// k - 1; the player has the turn while a screen's script waits at its
/// hotspots, the screen isn't being left (b13366) and no click is handled
/// (v240); the ending (EMAM1042) counts as the player's.
bool capture(PTScummProbe::State &out);

/// Every script variable as `v<n>`: element n of `vars` is the 32-bit variable
/// at byte offset n (degob's var32_n, the numbering the walkthrough and the
/// app's saves use), and as `b<n>` element n of `bytes` is the byte there
/// (var8_n: Gobliins 2's and Goblins 3's scripts keep flags as bytes), for every n the
/// variables reach.
bool rawVars(std::vector<int> &vars, std::vector<unsigned char> &bytes);

}

#endif
