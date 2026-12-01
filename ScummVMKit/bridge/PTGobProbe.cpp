// PTGobProbe.cpp — the hint reader for Coktel Vision's goblin games. See PTGobProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/gob, copies from the tree the library was built
// from, ScummVM 2026.4.0 with every ScummVMKit/patches/*.patch: gob_saves.patch
// adds members to the end of GobEngine and Game, which this file doesn't read)
// are compiled here with their members opened. `layoutHolds` checks what's read
// against the library's own code (GobEngine::getGameType, the room adapter
// pt_room_gob, which reads the running script's name, and the variable
// references Goblin::initVarPointers sets as a level loads), so a stale copy of
// the headers reads nothing rather than garbage. Reading never makes the engine
// do anything. The app's saves (gob_saves.patch, docs/gob-saves.md) are not
// touched: they keep a level only, so after a Continue a level's steps are
// read again from its start, as the game plays it again.
//
// Gobliins 2 and Goblins 3 (kGameTypeGob2, kGameTypeGob3) share the variables
// (v<n> by byte offset, rawVars as it is) and the room adapter, but not the
// rest: they are not games of levels (a script is a screen of a world, and the
// app's saves are the game's own), their goblins and things are Mult objects
// (Goblin_v2/v3 over Mult::_objects, not Goblin::_objects), what's carried is
// kept by the scripts in their variables, and the player's turn is another
// test. Each is a `capture` branch of its own once its walkthrough's probe.md
// says what it reads; until then `engine()` answers Gobliiins only.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/str.h"
#include "common/ustr.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "gob/gob.h"
#include "gob/game.h"
#include "gob/inter.h"
#include "gob/goblin.h"
#include "gob/map.h"
#include "gob/variables.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <cstring>
#include "PTGobProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_gob(void);       // ScummVMKit/rooms/gob: the library's own read of the running script

namespace {

using namespace Gob;

/// Gobliiins' levels in play order (the walkthrough's rooms 1-22): each level's
/// script and the number the scripts know it by (variable 3012), as INTER.TOT
/// loads them and each level's set-up names the next (walkthroughs/engine/
/// gob.py `_levels`, walkthrough.json's probe table `room<n>`).
const struct Level { const char *tot; int32 value; } kLevels[] = {
	{"avt003.tot", 100}, {"avt00.tot", 3},   {"avt002.tot", 0},  {"avt004.tot", 2},  {"avt005.tot", 4},
	{"avt001.tot", 5},   {"avt007.tot", 1},  {"avt006.tot", 7},  {"avt009.tot", 6},  {"avt008.tot", 9},
	{"avt010.tot", 10},  {"avt011.tot", 11}, {"avt012.tot", 12}, {"avt014.tot", 13}, {"avt015.tot", 14},
	{"avt016.tot", 15},  {"avt017.tot", 16}, {"avt018.tot", 17}, {"avt019.tot", 18}, {"avt020.tot", 19},
	{"avt021.tot", 20},  {"avt022.tot", 21},
};
const int kLevelCount = (int)(sizeof(kLevels) / sizeof(kLevels[0]));
const char *const kEnding = "final.tot";  // the ending after the last level (the walkthrough's room 23)

// The variables the reader names (byte offsets, as the walkthrough numbers them).
const uint32 kLevelVar = 3012;          // the level's number as the scripts know it
const uint32 kBusyVar = 236;            // a goblin's action under way (Goblin::_gobRetVarPtr)
const uint32 kActingOnVar = 1140;       // the thing a goblin acts on, while he does
const uint32 kPocketVar = 456;          // the pocket's object (Goblin::_itemInPocketVarPtr), as the scripts see it
const uint32 kNameShownVar = 1164;      // the pocket's object the pocket box names now...
const uint32 kNameVar = 1800;           // ...and its name (var8_1800, set by each level's switch on 456)
const uint32 kNameLength = 40;

/// The running Gobliiins, or null (the gob engine runs Coktel's other games too).
GobEngine *engine() {
	if (!pt_runningEngine("gob")) return nullptr;
	GobEngine *e = static_cast<GobEngine *>(g_engine);
	return e->getGameType() == kGameTypeGob1 ? e : nullptr;
}

/// The running game once its first script and its variables are up, or null.
GobEngine *vm() {
	GobEngine *e = engine();
	return e && e->_game && e->_inter && e->_inter->_variables && e->_inter->_variables->getSize() >= kNameVar + kNameLength
		&& !e->_game->_curTotFile.empty() ? e : nullptr;
}

/// The running script's name as the room adapter hashes it: lower case, ending ".tot".
Common::String scriptName(GobEngine *e) {
	Common::String name = e->_game->_curTotFile;
	name.toLowercase();
	if (!name.hasSuffix(".tot")) name += ".tot";
	return name;
}

/// ptRoomHash (ScummVMKit/rooms/gob): FNV-1a over the lowercased name, & 0x7fffffff.
int roomHash(const Common::String &name) {
	uint32 h = 2166136261u;
	for (uint i = 0; i < name.size(); i++) {
		byte c = (byte)name[i];
		if (c >= 'A' && c <= 'Z') c = (byte)(c + 32);
		h ^= c;
		h *= 16777619u;
	}
	return (int)(h & 0x7fffffffu);
}

/// The library's own reads agree with this file's: the game type is
/// getGameType's, the running script is the one pt_room_gob hashes, and once a
/// level has loaded its things, Goblin's references into the variables are the
/// ones initVarPointers set (the pocket's at 456, the last at 420), into these
/// variables.
bool layoutHolds(GobEngine *e) {
	static bool warned = false;
	int room = pt_room_gob();
	bool ok = e->_gameType == e->getGameType() && room == roomHash(scriptName(e));
	Goblin *g = e->_goblin;
	if (ok && g && g->_destItemMaxFrameVarPtr._vars)
		ok = g->_destItemMaxFrameVarPtr._vars == e->_inter->_variables && g->_destItemMaxFrameVarPtr._offset == 420
			&& g->_itemInPocketVarPtr._vars == e->_inter->_variables && g->_itemInPocketVarPtr._offset == 456
			&& g->_objCount >= 0 && g->_objCount <= 20 && g->_itemIndInPocket >= -1 && g->_itemIndInPocket < 20;
	if (!ok && !warned) {
		warned = true;
		warning("PTGobProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)",
			room, roomHash(scriptName(e)));
	}
	return ok;
}

GobEngine *game() {
	GobEngine *e = vm();
	return e && layoutHolds(e) ? e : nullptr;
}

int32 var(GobEngine *e, uint32 offset) {
	return offset + 4 <= e->_inter->_variables->getSize() ? (int32)e->_inter->_variables->readOff32(offset) : 0;
}

/// The level's own things are loaded: the walking map Goblin::loadObjects read
/// last is the running script's (each level's map shares its script's name,
/// AVT012.AVJ for AVT012.TOT). Until the level's set-up loads them, the goblins
/// and the pocket are the last level's.
bool thingsLoaded(GobEngine *e, const Common::String &script) {
	if (!e->_map || !e->_goblin || !e->_goblin->_destItemMaxFrameVarPtr._vars) return false;
	Common::String map(e->_map->_sourceFile, (uint32)strnlen(e->_map->_sourceFile, sizeof(e->_map->_sourceFile)));
	map.toLowercase();
	return !map.empty() && script == map + ".tot";
}

/// The level (1-22) whose script is running, or 0 (the intro, INTER.TOT between
/// levels, the ending).
int levelRunning(const Common::String &script) {
	for (int i = 0; i < kLevelCount; i++)
		if (script == kLevels[i].tot) return i + 1;
	return 0;
}

/// The pocket box's name for the item in the pocket, in the game's language
/// (DOS code page 850, the engine's own for its text): what the level last
/// named, while it's the item in the pocket now.
std::string pocketName(GobEngine *e) {
	const int32 pocket = var(e, kPocketVar);
	if (pocket != (int32)e->_goblin->_itemIndInPocket || var(e, kNameShownVar) != pocket) return "";
	char name[kNameLength + 1] = {};
	memcpy(name, e->_inter->_variables->getAddressOff8(kNameVar), kNameLength);
	return Common::String(name).decode(Common::kDos850).encode(Common::kUtf8).c_str();
}

} // namespace

bool PTGobProbe::available() {
	// Asked once as the engine comes up, before the first script runs: the
	// engine is enough then; once it runs, the layout must hold too.
	if (!engine()) return false;
	GobEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTGobProbe::capture(PTScummProbe::State &out) {
	GobEngine *e = game();
	if (!e) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_gob();

	// A level is read only while its own number is in v3012 and its own things
	// are loaded: a won level's code screen (still its script) already holds the
	// next level's number, typing a code under the level's LOAD writes the
	// code's there for a moment, and a level's script starts before its set-up
	// has loaded its things (the pocket is still the last level's).
	const Common::String script = scriptName(e);
	const int level = levelRunning(script);
	const bool inLevel = level > 0 && var(e, kLevelVar) == kLevels[level - 1].value && thingsLoaded(e, script);
	Goblin *g = e->_goblin;
	if (inLevel) {
		// What Dwayne carries: the thing in his pocket, numbered level * 100 + item.
		if (g->_itemIndInPocket != -1) {
			out.inventoryIds.push_back(level * 100 + g->_itemIdInPocket);
			out.inventory.push_back(pocketName(e));
		}
		// The level's things' objects' states, o<level * 100 + item> (-1 or 100 in
		// _itemToObject: the item has no object).
		for (int item = 0; item < 20; item++) {
			int16 index = g->_itemToObject[item];
			if (index < 0 || index >= g->_objCount || !g->_objects[index]) continue;
			out.vars.push_back({"o" + std::to_string(level * 100 + item), g->_objects[index]->state});
		}
	}

	// The player's turn: a level is up as itself and no goblin is acting. The
	// ending counts as the player's (it plays to the end with no input), so the
	// last step, the ending reached, ticks while it plays.
	const bool idle = var(e, kBusyVar) == 0 && var(e, kActingOnVar) == 0;
	out.inCutscene = !((inLevel && idle) || script == kEnding);
	return true;
}

bool PTGobProbe::rawVars(std::vector<int> &vars) {
	GobEngine *e = game();
	if (!e) return false;
	uint32 size = e->_inter->_variables->getSize();
	vars.assign(size, 0);
	for (uint32 n = 0; n + 4 <= size; n++) vars[n] = (int32)e->_inter->_variables->readOff32(n);
	return true;
}
