// PTGobProbe.cpp — the hint reader for Coktel Vision's goblin games. See PTGobProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/gob, copies from the tree the library was built
// from, ScummVM 2026.4.0 with every ScummVMKit/patches/*.patch: gob_saves.patch
// adds members to the end of GobEngine and Game, of which this file reads one,
// GobEngine::_ptEvalWait, for the screen games' turn; Bargon Attack's also reads
// Hotspots' list, hotspots.h)
// are compiled here with their members opened. `layoutHolds` checks what's read
// against the library's own code (GobEngine::getGameType, the room adapter
// pt_room_gob, which reads the running script's name, and the variable
// references Goblin::initVarPointers sets as a level loads), so a stale copy of
// the headers reads nothing rather than garbage. Reading never makes the engine
// do anything. The app's saves (gob_saves.patch, docs/gob-saves.md) are not
// touched: Gobliiins' keep a level only, so after a Continue a level's steps
// are read again from its start, as the game plays it again (Gobliins 2's are
// the game's own, its variables, so a Continue reads on where it was; so are
// Goblins 3's).
//
// Gobliins 2 (kGameTypeGob2) is a `capture` branch of its own (captureGob2):
// it shares the variables (v<n> by byte offset, b<n> the byte there) and the
// room adapter, but it is not a game of levels: one main script (MENU.TOT)
// calls each screen (GOBnn.TOT) as a sub-script, what's carried is kept by the
// scripts in their variables (walkthroughs/engine/gob2.py), and the player's
// turn is the runthrough's (gob2_run.py `control`): the screen's script waits
// at its hotspots (gob_saves.patch's _ptEvalWait, a member of the patched
// GobEngine copy here) with no screen change asked for.
//
// Goblins 3 (kGameTypeGob3) is the third branch (captureGob3), built like
// Gobliins 2 (MENU.TOT calls each EMAPnnnn.TOT screen) with its own variables
// and its own numbering of items: what walkthroughs/games/gob3/probe.md says
// to read (walkthroughs/engine/gob3.py, gob3_run.py `control` and `carried`).
//
// Woodruff (kGameTypeWoodruff) is the fourth (captureWoodruff), built like Goblins 3 (MENU.TOT calls each
// EMAP20nn.TOT screen): walkthroughs/games/woodruff/probe.md (walkthroughs/engine/woodruff.py, woodruff_run.py
// `control`, `free` and `carried`).
//
// Bargon Attack (kGameTypeBargon) is the fifth (captureBargon), built like Gobliins 2 (MENU.TOT calls each screen):
// walkthroughs/games/bargon/probe.md (walkthroughs/engine/bargon.py, bargon_run.py `control`, `pause`, `carried`).
//
// Lost in Time (kGameTypeLostInTime) is the sixth (captureLit), built like Woodruff (MENU.TOT calls each EMAMnnnn.TOT
// screen): walkthroughs/engine/lit.py and lit_run.py (`state`, `control`, `carried`).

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
#include "gob/hotspots.h"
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

// Gobliins 2 (walkthroughs/engine/gob2.py; the byte offsets its walkthrough numbers).
const uint32 kG2Items = 3172;           // var8_3172: the world's items, 40 bytes each (the name, then byte 39: carried)
const uint32 kG2ItemSize = 40;
const uint32 kG2Held[] = {6804, 6820};  // what Fingus and Winkle hold (an item's index; -1 nothing)
const uint32 kG2Leaving = 240;          // var32_240: a screen change asked for
const uint32 kG2Screen = 14936;         // var8_14936: the screen MENU.TOT shows ("GOB01")
const int kG2Final = 23;                // FINAL.TOT, the ending (GOB00.TOT is room 100)
/// Each world's items, MONDEn.CAT's count (worlds 1-7), and each room's world (gob2.py's world_of, from
/// the screens' ways out and the var32_5412 crossings: rooms 1-3 and 100 world 1 ... 21-23 world 7).
const int kG2WorldItems[] = {0, 14, 26, 15, 12, 15, 17, 10};
int g2WorldOf(int room) {
	if (room == 100) return 1;
	static const int upTo[] = {0, 3, 8, 11, 13, 16, 20, 23};   // the last room of each world
	for (int w = 1; w <= 7; w++)
		if (room >= 1 && room <= upTo[w]) return w;
	return 0;
}

// Goblins 3 (walkthroughs/engine/gob3.py and games/gob3/probe.md; the byte offsets its walkthrough numbers).
const uint32 kG3Items = 29672;          // var8_29672: the screen's items, 40 bytes each (index k's name in record k - 1,
const uint32 kG3ItemSize = 40;          // ...its byte 39 in record k: in the inventory)
const uint32 kG3NameLength = 36;
const uint32 kG3Held = 244;             // var32_244: what the first goblin holds (an item's index; -1 nothing)
const uint32 kG3Acting[] = {240, 4072}; // var32_240, var32_4072: the thing each goblin acts on (0: nothing)
const uint32 kG3Leaving = 3670;         // byte 3670: the screen is being left
const uint32 kG3Screen = 2320;          // var8_2320: the screen MENU.TOT shows ("EMAP1005")
const int kG3Final = 120;               // FINAL.TOT, the ending
// Woodruff (walkthroughs/engine/woodruff.py and games/woodruff/probe.md; the byte offsets its walkthrough numbers).
const uint32 kWItems = 20336;           // var8_20336: the items, 40 bytes each (the name, then byte 39: carried)
const uint32 kWItemSize = 40;
const uint32 kWNameLength = 36;
const int kWItemCount = 120;            // MENU.TOT's lists: an item's id is 100 + its index
const uint32 kWHeld = 244;              // var32_244: what Woodruff holds (an item's index; -1 nothing)
const uint32 kWActing = 240;            // var32_240: the thing he acts on (0: nothing)
const uint32 kWLeaving = 3466;          // byte 3466: the screen is being left
const uint32 kWScreen = 356;            // var8_356: the screen MENU.TOT shows ("EMAP2017")
const int kWFinal = 35;                 // EMAP2035, the ending
// Bargon Attack (walkthroughs/engine/bargon.py and games/bargon/probe.md; the byte offsets its walkthrough numbers).
const uint32 kBItems = 1180;            // var8_1180: the items, 40 bytes each (the name, then byte 39: carried)
const uint32 kBItemSize = 40;
const int kBItemCount = 40;             // TRADUC.CAT's list: an item's id is 100 + its index
const uint32 kBHeld = 312;              // var32_312: what Bob holds (an item's index; -1 nothing)
const uint32 kBLeaving = 240;           // var32_240: the screen is ending
const char *const kBFinal = "fin.tot";  // FIN, the ending (room 40)
// Lost in Time (walkthroughs/engine/lit.py; the byte offsets its walkthrough numbers).
const uint32 kLItems = 5784;            // var8_5784: the part's items, 40 bytes each (index k's name in record k - 1,
const uint32 kLItemSize = 40;           // ...its byte 39 in record k: carried)
const uint32 kLNameLength = 36;
const int kLItemCount = 60;
const uint32 kLPart = 13433;            // byte 13433: which part's items (1 the manor, 2 the Briscarde, 3 the island)
const uint32 kLHeld = 244;              // var32_244: what Doralice holds (an item's index; -1 nothing)
const uint32 kLActing = 240;            // var32_240: the thing clicked, while its handler runs
const uint32 kLLeaving = 13366;         // byte 13366: the screen is being left
const uint32 kLScreen = 4532;           // var8_4532: the next screen's name ("EMAM1017"; "END" at the ending)
const int kLFinal = 42;                 // EMAM1042, the bridge and the ending
const int kLPanel = 110;                // EMAM1110, the one film played with the pointer (the Briscarde's small box)

/// Each screen's items: for index k, the screen (room) an item's id is numbered from, id = that * 100 + k; 0, no
/// item at k. An item keeps its id across the screens the inventory carries over to (the coin on the ship is the
/// coin at the idol, 101). This is gob3.py's Game.item_id, printed from the game's own lists (TOT.STK).
const struct G3Screen { int16 room; int16 first[52]; } kG3Screens[] = {
	{1, {0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1}},
	{2, {0, 1, 1, 1, 1, 1, 2, 1, 1, 1, 1, 1, 1}},
	{3, {0, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3}},
	{4, {0, 1, 1, 1, 1, 4, 4, 1, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4}},
	{5, {0, 1, 1, 1, 1, 4, 4, 1, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4}},
	{6, {0, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 6, 6}},
	{7, {0, 1, 1, 7, 1, 4, 7, 1, 4, 7, 7, 7, 7, 7, 7, 4, 7, 7, 7, 7, 7, 7}},
	{8, {0, 1, 1, 7, 1, 4, 7, 1, 4, 7, 8, 8, 7, 8, 7, 4, 7, 7, 7, 7, 7, 7}},
	{9, {0, 1, 0, 7, 0, 4, 0, 0, 0, 7, 9, 9, 7, 0, 7, 4, 0, 7, 7, 9, 7, 7, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 0, 0, 9}},
	{10, {0, 1, 1, 10, 1, 4, 7, 1, 10, 10, 10, 10, 10, 10, 10, 10, 10}},
	{11, {0, 1, 1, 10, 1, 4, 7, 1, 11, 10, 11, 10, 10, 11, 11, 10, 10, 11, 0, 0, 0, 7}},
	{12, {0, 12, 12}},
	{13, {0, 1, 13, 13, 13, 13, 7, 1, 13, 10, 13, 13, 13, 13, 11, 10, 13, 0, 0, 0, 0, 7}},
	{14, {0, 1, 13, 13, 13, 13, 7, 1, 13, 10, 13, 13, 13, 13, 11, 10, 13, 0, 0, 0, 0, 7}},
	{15, {0, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 15, 0, 0, 0, 0, 0, 0, 0, 15}},
	{16, {0, 1, 13, 16, 16, 16, 7, 16, 16, 16, 16, 13, 16, 16, 11, 10, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16, 16}},
	{17, {0, 1, 13, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 0, 17}},
	{18, {0, 1, 13, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 17, 18, 18, 0, 18}},
	{19, {0, 1, 13, 17, 17, 19, 19, 19, 19, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 19, 16, 16, 16, 16, 16, 16}},
	{108, {0, 1, 1, 7, 1, 4, 7, 1, 4, 7, 8, 8, 7, 8, 7, 4, 7, 7, 7, 7, 7, 7}},
	{111, {0, 1, 1, 10, 1, 111, 7, 1, 11, 10, 111, 10, 10, 111, 11, 10, 10, 111, 111, 0, 0, 7}},
	{115, {0, 15, 15, 15, 115, 15, 15, 15, 115, 15, 15, 115, 15, 15, 15, 15, 15, 15, 15, 15, 0, 0, 0, 0, 0, 0, 0, 15}}
};

/// The running Gobliiins, Gobliins 2, Goblins 3, Woodruff, Bargon Attack or Lost in Time, or null (the gob engine runs
/// Coktel's other games too).
GobEngine *engine() {
	if (!pt_runningEngine("gob")) return nullptr;
	GobEngine *e = static_cast<GobEngine *>(g_engine);
	const GameType type = e->getGameType();
	return type == kGameTypeGob1 || type == kGameTypeGob2 || type == kGameTypeGob3 || type == kGameTypeWoodruff
		|| type == kGameTypeBargon || type == kGameTypeLostInTime ? e : nullptr;
}

bool isGob2(GobEngine *e) { return e->getGameType() == kGameTypeGob2; }
bool isGob3(GobEngine *e) { return e->getGameType() == kGameTypeGob3; }
bool isWoodruff(GobEngine *e) { return e->getGameType() == kGameTypeWoodruff; }
bool isBargon(GobEngine *e) { return e->getGameType() == kGameTypeBargon; }
bool isLit(GobEngine *e) { return e->getGameType() == kGameTypeLostInTime; }

/// The running game once its first script and its variables are up, or null.
GobEngine *vm() {
	GobEngine *e = engine();
	const uint32 need = !e ? 0 : isGob2(e) ? kG2Screen + kG2ItemSize : isGob3(e) ? kG3Screen + 8
		: isWoodruff(e) ? kWItems + kWItemSize * kWItemCount : isBargon(e) ? kBItems + kBItemSize * kBItemCount
		: isLit(e) ? kLPart + 1 : kNameVar + kNameLength;
	return e && e->_game && e->_inter && e->_inter->_variables && e->_inter->_variables->getSize() >= need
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
/// getGameType's, the running script is the one pt_room_gob hashes, and (in
/// Gobliiins) once a level has loaded its things, Goblin's references into the
/// variables are the ones initVarPointers set (the pocket's at 456, the last at
/// 420), into these variables.
bool layoutHolds(GobEngine *e) {
	static bool warned = false;
	int room = pt_room_gob();
	bool ok = e->_gameType == e->getGameType() && room == roomHash(scriptName(e));
	Goblin *g = e->_goblin;
	if (ok && e->getGameType() == kGameTypeGob1 && g && g->_destItemMaxFrameVarPtr._vars)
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

/// A string of the variables (DOS code page 850, the engine's own for its text) as UTF-8.
std::string varString(GobEngine *e, uint32 offset, uint32 length) {
	if (offset + length > e->_inter->_variables->getSize()) return "";
	char text[64] = {};
	memcpy(text, e->_inter->_variables->getAddressOff8(offset), length < 63 ? length : 63);
	return Common::String(text).decode(Common::kDos850).encode(Common::kUtf8).c_str();
}

/// A name of the game's, in capitals ("BOTTLE"), said as the walkthrough says it ("Bottle"); any other as it is.
std::string spoken(std::string name) {
	for (char c : name) if (c >= 'a' && c <= 'z') return name;
	for (size_t k = 1; k < name.size(); k++) if (name[k] >= 'A' && name[k] <= 'Z') name[k] = (char)(name[k] + 32);
	return name;
}

/// Gobliins 2's room for a script's name: GOBnn.TOT room n (GOB00 100), FINAL.TOT 23; 0 for any other (MENU.TOT).
int g2Room(Common::String name) {
	name.toLowercase();
	if (name.hasSuffix(".tot")) name = Common::String(name.c_str(), name.size() - 4);
	if (name == "final") return kG2Final;
	if (name.size() == 5 && name.hasPrefix("gob") && name[3] >= '0' && name[3] <= '9' && name[4] >= '0' && name[4] <= '9') {
		int n = (name[3] - '0') * 10 + (name[4] - '0');
		return n ? n : 100;
	}
	return 0;
}

/// Gobliins 2: the room is the screen whose script runs (as pt_room_gob hashes it, the book's room_hash), or,
/// while MENU.TOT runs (the menu, the inventory, a load), the screen it names in var8_14936: the last one shown
/// or the next. What's carried is the screen's world's items (world * 100 + index, named by the world's own
/// names in the variables, the game's language): an item's byte 39 set, or Fingus or Winkle holding it.
bool captureGob2(GobEngine *e, PTScummProbe::State &out) {
	const Common::String script = scriptName(e);
	int room = g2Room(script);
	Common::String shown = script;
	if (!room) {
		shown = Common::String(varString(e, kG2Screen, 8).c_str());
		room = g2Room(shown);
		shown.toLowercase();
		shown += ".tot";
	}
	out.room = room ? roomHash(shown) : -1;
	const int world = g2WorldOf(room);
	for (int i = 0; world && i < kG2WorldItems[world]; i++) {
		const uint32 at = kG2Items + kG2ItemSize * i;
		const bool carried = e->_inter->_variables->readOff8(at + kG2ItemSize - 1) == 1
			|| var(e, kG2Held[0]) == i || var(e, kG2Held[1]) == i;
		if (!carried) continue;
		out.inventoryIds.push_back(world * 100 + i);
		out.inventory.push_back(spoken(varString(e, at, kG2ItemSize - 1)));
	}
	// The player's turn: a screen's script waits at its hotspots and no screen change is asked for. The
	// ending counts as the player's, so the last step can tick while it plays.
	const int running = g2Room(script);
	out.inCutscene = !((running && e->_ptEvalWait && var(e, kG2Leaving) == 0) || running == kG2Final);
	return true;
}

/// Goblins 3's room for a script's name: EMAP10nn.TOT room nn (EMAP1000, the ship, 1), EMAPBBnn.TOT 100 + nn,
/// FINAL.TOT 120; 0 for any other (MENU.TOT, the interludes, the intro).
int g3Room(Common::String name) {
	name.toLowercase();
	if (name.hasSuffix(".tot")) name = Common::String(name.c_str(), name.size() - 4);
	if (name == "final") return kG3Final;
	if (name.size() != 8 || !name.hasPrefix("emap") || name[6] < '0' || name[6] > '9' || name[7] < '0' || name[7] > '9') return 0;
	const int n = (name[6] - '0') * 10 + (name[7] - '0');
	if (name[4] == '1' && name[5] == '0') return n ? n : 1;
	if (name[4] == 'b' && name[5] == 'b') return 100 + n;
	return 0;
}

/// The byte at an offset of the variables (0 past their end).
byte varByte(GobEngine *e, uint32 offset) {
	return offset < e->_inter->_variables->getSize() ? e->_inter->_variables->readOff8(offset) : 0;
}

/// Goblins 3: the room is the screen whose script runs (as pt_room_gob hashes it, the book's room_hash), or,
/// while MENU.TOT runs (the inventory, the menus, the saves), the screen it names in var8_2320. What's carried is
/// the screen's items whose byte 39 is set (the inventory) or that the first goblin holds (v244), numbered by
/// kG3Screens and named by the screen's own list in the variables (the game's language).
bool captureGob3(GobEngine *e, PTScummProbe::State &out) {
	const Common::String script = scriptName(e);
	const int running = g3Room(script);
	int room = running;
	Common::String shown = script;
	if (!room && script == "menu.tot") {
		shown = Common::String(varString(e, kG3Screen, 8).c_str());
		room = g3Room(shown);
		shown.toLowercase();
		shown += ".tot";
	}
	out.room = room ? roomHash(shown) : -1;
	const G3Screen *screen = nullptr;
	for (const G3Screen &s : kG3Screens)
		if (s.room == room) screen = &s;
	for (int k = 1; screen && k < 52; k++) {
		if (!screen->first[k]) continue;
		if (varByte(e, kG3Items + kG3ItemSize * k + kG3ItemSize - 1) != 1 && var(e, kG3Held) != k) continue;
		out.inventoryIds.push_back(screen->first[k] * 100 + k);
		out.inventory.push_back(spoken(varString(e, kG3Items + kG3ItemSize * (k - 1), kG3NameLength)));
	}
	// The player's turn: a screen's script waits at its hotspots, the screen isn't being left and neither goblin
	// is acting. The ending counts as the player's, so the last step can tick while it plays.
	const bool idle = varByte(e, kG3Leaving) == 0 && var(e, kG3Acting[0]) == 0 && var(e, kG3Acting[1]) == 0;
	out.inCutscene = !((running && running != kG3Final && e->_ptEvalWait && idle) || running == kG3Final);
	return true;
}

/// Woodruff's room for a script's name: EMAP20nn.TOT room nn (1-44; 35 the ending, 44 the transportozon's map);
/// 0 for any other (MENU.TOT, the intro).
int wRoom(Common::String name) {
	name.toLowercase();
	if (name.hasSuffix(".tot")) name = Common::String(name.c_str(), name.size() - 4);
	if (name.size() != 8 || !name.hasPrefix("emap20") || name[6] < '0' || name[6] > '9' || name[7] < '0' || name[7] > '9') return 0;
	return (name[6] - '0') * 10 + (name[7] - '0');
}

/// Woodruff: the room is the screen whose script runs (as pt_room_gob hashes it, the book's room_hash), or, while
/// MENU.TOT runs, the screen it names in var8_356. What's carried is every item whose byte 39 is set (in the
/// inventory, a box's contents too) or that Woodruff holds (v244), numbered 100 + its index and named by its own
/// record in the variables ("MAGNETIC CARD" said "Magnetic card").
bool captureWoodruff(GobEngine *e, PTScummProbe::State &out) {
	const Common::String script = scriptName(e);
	const int running = wRoom(script);
	int room = running;
	Common::String shown = script;
	if (!room && script == "menu.tot") {
		shown = Common::String(varString(e, kWScreen, 8).c_str());
		room = wRoom(shown);
		shown.toLowercase();
		shown += ".tot";
	}
	out.room = room ? roomHash(shown) : -1;
	for (int k = 0; room && k < kWItemCount; k++) {
		if (varByte(e, kWItems + kWItemSize * k + kWItemSize - 1) != 1 && var(e, kWHeld) != k) continue;
		out.inventoryIds.push_back(100 + k);
		out.inventory.push_back(spoken(varString(e, kWItems + kWItemSize * k, kWNameLength)));
	}
	// The player's turn: a screen's script waits at its hotspots, the screen isn't being left and Woodruff isn't
	// acting. The ending counts as the player's, so the last step can tick while it plays.
	const bool idle = varByte(e, kWLeaving) == 0 && var(e, kWActing) == 0;
	out.inCutscene = !((running && running != kWFinal && e->_ptEvalWait && idle) || running == kWFinal);
	return true;
}

/// A Bargon Attack item's name as the walkthrough says it (bargon.py `nice`): the record's capitals in sentence case,
/// PRG (a program) and F (francs) kept ("NONO'S KEY" said "Nono's key", "200 F" as it is).
std::string bargonName(const std::string &name) {
	std::string out, word;
	bool first = true;
	auto flush = [&]() {
		if (word.empty()) return;
		if (word != "PRG" && word != "F") {
			for (size_t k = 0; k < word.size(); k++)
				if (word[k] >= 'A' && word[k] <= 'Z' && (k > 0 || !first)) word[k] = (char)(word[k] + 32);
		}
		out += (out.empty() ? "" : " ") + word;
		word.clear();
		first = false;
	};
	for (char c : name) {
		if (c == ' ') flush();
		else word += c;
	}
	flush();
	return out;
}

/// Bargon Attack: a line waiting for a click to go on (bargon_run.py `pause`): the script's live hotspots cover the
/// whole screen (or a pixel) and nothing else.
bool bargonPause(GobEngine *e) {
	Hotspots *h = e->_game->_hotspots;
	bool whole = false;
	for (int i = 0; h && h->_hotspots && i < Hotspots::kHotspotCount && !h->_hotspots[i].isEnd(); i++) {
		const Hotspots::Hotspot &sp = h->_hotspots[i];
		if (!sp.isFilledEnabled()) continue;
		const int left = (int16)sp.left, top = (int16)sp.top, right = (int16)sp.right, bottom = (int16)sp.bottom;
		const bool all = left <= 0 && top <= 0 && right >= 319 && bottom >= 199;
		if (!all && (right - left) * (bottom - top) > 25) return false;
		whole = whole || all;
	}
	return whole;
}

/// Bargon Attack: the room is the screen whose script runs (as pt_room_gob hashes it, the book's room_hash: ECRAN0.TOT
/// room 1 ... FIN.TOT 40, GAMEOVER.TOT 41), or, while MENU.TOT runs between two screens (the inventory, a load), the
/// last screen read. What's carried is every item whose byte 39 is set (in the inventory, or in the wallet or the arm
/// unit) or that Bob holds (v312), numbered 100 + its index and named by its record ("SHOOT PRG" said "Shoot PRG").
bool captureBargon(GobEngine *e, PTScummProbe::State &out) {
	static GobEngine *seenBy = nullptr;
	static int lastScreen = -1;
	if (seenBy != e) { seenBy = e; lastScreen = -1; }
	const Common::String script = scriptName(e);
	const bool screen = script != "menu.tot";
	if (screen) lastScreen = roomHash(script);
	out.room = lastScreen;
	for (int k = 0; lastScreen != -1 && k < kBItemCount; k++) {
		const uint32 at = kBItems + kBItemSize * k;
		if (varByte(e, at + kBItemSize - 1) != 1 && var(e, kBHeld) != k) continue;
		out.inventoryIds.push_back(100 + k);
		out.inventory.push_back(bargonName(varString(e, at, kBItemSize - 1)));
	}
	// The player's turn: a screen's script waits at its hotspots, the screen isn't ending and no line waits for a
	// click. The ending counts as the player's, so the last step can tick while it plays.
	out.inCutscene = !((screen && e->_ptEvalWait && var(e, kBLeaving) == 0 && !bargonPause(e)) || script == kBFinal);
	return true;
}

/// Lost in Time's room for a script's name: EMAM10nn.TOT room nn (17 the hold, where a new game starts; 42 the bridge
/// and the ending), EMAM11nn.TOT 100 + nn (the films); 0 for any other (MENU.TOT, the intro). The gate, EMAM1000, is
/// room 0 to the walkthrough: here it is 1000, never 0.
int litRoom(Common::String name) {
	name.toLowercase();
	if (name.hasSuffix(".tot")) name = Common::String(name.c_str(), name.size() - 4);
	if (name.size() != 8 || !name.hasPrefix("emam1") || (name[5] != '0' && name[5] != '1')
		|| name[6] < '0' || name[6] > '9' || name[7] < '0' || name[7] > '9') return 0;
	const int n = (name[6] - '0') * 10 + (name[7] - '0') + (name[5] == '1' ? 100 : 0);
	return n ? n : 1000;
}

/// Lost in Time: the room is the screen whose script runs (as pt_room_gob hashes it, the book's room_hash), or, while
/// MENU.TOT runs, the screen it names in var8_4532. What's carried is the part's items (byte 13433) whose byte 39 is set
/// or that Doralice holds (v244), numbered part * 100 + index as the walkthrough numbers them, and named by the record
/// before theirs ("MATCH BOX" said "Match box").
bool captureLit(GobEngine *e, PTScummProbe::State &out) {
	const Common::String script = scriptName(e);
	const int running = litRoom(script);
	int room = running;
	Common::String shown = script;
	if (!room && script == "menu.tot") {
		shown = Common::String(varString(e, kLScreen, 8).c_str());
		room = litRoom(shown);
		shown.toLowercase();
		shown += ".tot";
	}
	out.room = room ? roomHash(shown) : -1;
	const int part = varByte(e, kLPart);
	for (int k = 1; room && part >= 1 && part <= 3 && k < kLItemCount; k++) {
		if (varByte(e, kLItems + kLItemSize * k + kLItemSize - 1) != 1 && var(e, kLHeld) != k) continue;
		out.inventoryIds.push_back(part * 100 + k);
		out.inventory.push_back(spoken(varString(e, kLItems + kLItemSize * (k - 1), kLNameLength)));
	}
	// The player's turn: a screen's script (or the one film played with the pointer) waits at its hotspots, the
	// screen isn't being left and no click is being handled. The ending counts as the player's, so the last step can
	// tick while it plays.
	const bool idle = varByte(e, kLLeaving) == 0 && var(e, kLActing) == 0;
	const bool place = running && (running < 100 || running == kLPanel || running == 1000);
	out.inCutscene = !((place && e->_ptEvalWait && idle) || running == kLFinal);
	return true;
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
	if (isGob2(e)) return captureGob2(e, out);
	if (isGob3(e)) return captureGob3(e, out);
	if (isWoodruff(e)) return captureWoodruff(e, out);
	if (isBargon(e)) return captureBargon(e, out);
	if (isLit(e)) return captureLit(e, out);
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

bool PTGobProbe::rawVars(std::vector<int> &vars, std::vector<unsigned char> &bytes) {
	GobEngine *e = game();
	if (!e) return false;
	uint32 size = e->_inter->_variables->getSize();
	vars.assign(size, 0);
	bytes.assign(size, 0);
	for (uint32 n = 0; n < size; n++) {
		if (n + 4 <= size) vars[n] = (int32)e->_inter->_variables->readOff32(n);
		bytes[n] = e->_inter->_variables->readOff8(n);
	}
	return true;
}
