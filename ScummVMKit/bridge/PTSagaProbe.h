// PTSagaProbe.h — the hint reader for Inherit the Earth: Quest for the Orb
// (ScummVM's saga engine; proved 15 Dec 2026).
//
// Read from the bridge without touching the engine's sources: its headers
// (ScummVMKit/include/saga, copied from the library's tree) are compiled into
// PTSagaProbe.cpp with their members opened, as the walkthrough rig reads them
// (walkthroughs/rig/src/pt_rig_saga.cpp). What it reads is
// walkthroughs/games/ite/probe.md: the scene, the inventory, the scripts' common
// buffer (every flag and variable, what a save keeps) and the objects' pictures
// and places. Engine thread only. No ScummVM types here.

#ifndef PT_SAGA_PROBE_H
#define PT_SAGA_PROBE_H

#include <string>
#include <utility>
#include <vector>
#include "engines/scumm/pt_state.h"     // PTScummProbe::State: the one shape every reader fills

namespace PTSagaProbe {

/// Inherit the Earth is running and, once its parts exist, reads as this build expects.
bool available();

/// The state, in PTScummProbe's shape: the room (the scene, Scene::currentSceneNumber,
/// as pt_room_saga gives it; -1 in the opening), what Rif carries (Interface::_inventory,
/// the game's object ids, 16384 up; named by the game's own strings), whether the player
/// has the turn (the game's own save rule, canSaveGameStateCurrently, with the interface
/// taking input and no one speaking), and every `wanted` value with store "object" (the
/// book's probe table) as a named var under its own key: `o<id>` the picture the object
/// shows (ObjectData::_spriteListResourceId), `w<id>` the scene it is in (-1 carried).
bool capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted);

/// The scripts' common buffer (Script::_commonBuffer, 1024 bytes): `v<n>` the
/// little-endian word at byte n, `b<n>` bit n & 7 of byte n >> 3 (opGetFlag, opGetInt).
bool rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits);

}

#endif
