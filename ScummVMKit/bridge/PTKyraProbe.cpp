// PTKyraProbe.cpp — the hint reader for Westwood's Kyrandia games. See PTKyraProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/kyra, copies from the tree the library was built
// from, ScummVM 2026.4.0; the only change to them is the room adapter's friend
// line in kyra_v2.h, which moves nothing) are compiled here with their members
// opened. `layoutHolds` checks what's read against the library's own code (the
// room adapter pt_room_kyra, which reads the scene, and KyraEngine_v1::
// queryGameFlag, which reads the flags), so a stale copy of the headers reads
// nothing rather than garbage. Reading never makes the engine do anything.
//
// Book Two, The Hand of Fate (KyraEngine_HoF, 12 Dec 2026: walkthroughs/games/
// kyra2/probe.md), is a branch of its own below Book One's: it shares the flags
// (KyraEngine_v1::_flagsTable) and the player's turn (`_isSaveAllowed`), not the
// rest: Zanthia is `_mainCharacter` (a struct, not a pointer) with twenty int16
// slots (`inventory`, -1 empty), the item in hand an int, the scene
// `_mainCharacter.sceneId`, items named from the game's own C_CODE text (string
// 54 + the item), and its own values (the chapter, the cauldron). Book Three,
// Malcolm's Revenge (KyraEngine_MR, 14 Dec 2026: walkthroughs/games/kyra3/
// probe.md), is a third branch on the same KyraEngine_v2 base: Malcolm's ten
// slots and the item in hand, the scene, the 800 flags, items named from the
// game's ITEMS text (its first word dropped, as the game shows it), and its own
// values (the chapter, Malcolm's mood, the score, his costume, his conversation
// set).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "kyra/kyra_v1.h"
#include "kyra/engine/kyra_lok.h"
#include "kyra/engine/kyra_hof.h"
#include "kyra/engine/kyra_mr.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTKyraProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_kyra(void);      // ScummVMKit/rooms/kyra: the library's own read of the scene

namespace {

using namespace Kyra;

const int kFlags = (int)sizeof(KyraEngine_v1::_flagsTable) * 8;     // 800
const uint8 kNoItem = 0xFF;             // an empty slot, as the game's own code tests it

/// The running Book One, or null (the kyra engine runs Book Two and Three,
/// Lands of Lore and Eye of the Beholder too).
KyraEngine_LoK *engine() {
	if (!pt_runningEngine("kyra")) return nullptr;
	KyraEngine_v1 *k = static_cast<KyraEngine_v1 *>(g_engine);
	return k->game() == GI_KYRA1 ? static_cast<KyraEngine_LoK *>(k) : nullptr;
}

/// The running game once its characters exist (the opening plays before
/// startup() makes them), or null.
KyraEngine_LoK *vm() {
	KyraEngine_LoK *e = engine();
	return e && e->_characterList && e->_currentCharacter ? e : nullptr;
}

/// The library's own reads agree with this file's: Brandon is the first
/// character, the scene is the room adapter's, and every flag is queryGameFlag's.
bool layoutHolds(KyraEngine_LoK *e) {
	static bool warned = false;
	int room = pt_room_kyra();
	bool ok = e->_currentCharacter == &e->_characterList[0]
		&& room == (e->_currentRoom >= 0xFFFF ? -1 : (int)e->_currentRoom);
	for (int n = 0; ok && n < kFlags; n++)
		ok = e->queryGameFlag(n) == ((e->_flagsTable[n >> 3] >> (n & 7)) & 1);
	if (!ok && !warned) {
		warned = true;
		warning("PTKyraProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)",
			room, (int)e->_currentRoom);
	}
	return ok;
}

KyraEngine_LoK *game() {
	KyraEngine_LoK *e = vm();
	return e && layoutHolds(e) ? e : nullptr;
}

// ---- Book Two: The Hand of Fate (KyraEngine_HoF) ----

const int kHoFItems = 176;              // 0-175, the C_CODE text's item names (string 54 + the item)
const int kHoFEndFlag = 493;            // the Hand beaten at the Wheels of Fate (GEARS.EMC), read live before the outro

/// The running Book Two, or null.
KyraEngine_HoF *engineHoF() {
	if (!pt_runningEngine("kyra")) return nullptr;
	KyraEngine_v1 *k = static_cast<KyraEngine_v1 *>(g_engine);
	return k->game() == GI_KYRA2 ? static_cast<KyraEngine_HoF *>(k) : nullptr;
}

/// Book Two once the game has started (the opening and its menu run before
/// startup() makes the scenes and the item list; the talk objects are freed
/// as the outro starts, just when the end's flag is read, so they're no test).
KyraEngine_HoF *vmHoF() {
	KyraEngine_HoF *e = engineHoF();
	return e && e->_sceneList && e->_itemList ? e : nullptr;
}

/// The library's own reads agree with this file's: the scene is the room
/// adapter's (KyraEngine_v2::_currentScene), Zanthia's is a scene of the
/// game's list, and every flag is queryGameFlag's.
bool layoutHoldsHoF(KyraEngine_HoF *e) {
	static bool warned = false;
	int room = pt_room_kyra();
	bool ok = room == (e->_currentScene >= 0xFFFF ? -1 : (int)e->_currentScene)
		&& (int)e->_mainCharacter.sceneId < e->_sceneListSize;
	for (int n = 0; ok && n < kFlags; n++)
		ok = e->queryGameFlag(n) == ((e->_flagsTable[n >> 3] >> (n & 7)) & 1);
	if (!ok && !warned) {
		warned = true;
		warning("PTKyraProbe: Book Two's layout isn't what this build expects; reading nothing (room %d/%d/%d)",
			room, (int)e->_currentScene, (int)e->_mainCharacter.sceneId);
	}
	return ok;
}

KyraEngine_HoF *gameHoF() {
	KyraEngine_HoF *e = vmHoF();
	return e && layoutHoldsHoF(e) ? e : nullptr;
}

/// The item's name as the game shows it (its C_CODE text, string 54 + the
/// item, as the cauldron's lines read it), or "".
std::string itemNameHoF(KyraEngine_HoF *e, int item) {
	if (!e->_cCodeBuffer || item < 0 || item >= kHoFItems) return "";
	return e->getTableString(item + 54, e->_cCodeBuffer, true).c_str();
}

bool captureHoF(KyraEngine_HoF *e, PTScummProbe::State &out) {
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = e->_mainCharacter.sceneId;   // the scene she's in (the rig's room; _currentScene once it has loaded)

	// What Zanthia carries: her twenty slots (the panel shows ten, its wheel
	// turns the rest in), then the item in her hand (what she picks up comes
	// to her hand first). The rig's reading (stateHoF), number for number.
	auto carry = [&](int item) {
		out.inventoryIds.push_back(item);
		out.inventory.push_back(itemNameHoF(e, item));
	};
	for (int i = 0; i < 20; i++)
		if ((int16)e->_mainCharacter.inventory[i] >= 0) carry(e->_mainCharacter.inventory[i]);
	if (e->_itemInHand >= 0) carry(e->_itemInHand);

	// The player's turn, as Book One's. Once the Hand is beaten (flag 493) the
	// outro plays and the game closes, never back to the player: it counts as
	// the player's, so the end's evidence (b493 = 1) is read.
	out.inCutscene = !e->_isSaveAllowed && !e->queryGameFlag(kHoFEndFlag);
	return true;
}

bool rawFlagsHoF(KyraEngine_HoF *e, std::vector<int> &vars, std::vector<unsigned char> &bits) {
	vars.clear();
	vars.push_back(e->_newChapterFile);                          // v0
	vars.push_back(e->_cauldronState);                           // v1
	bits.resize((size_t)kFlags);
	for (int n = 0; n < kFlags; n++) bits[(size_t)n] = (e->_flagsTable[n >> 3] >> (n & 7)) & 1;
	return true;
}

// ---- Book Three: Malcolm's Revenge (KyraEngine_MR) ----

const int kMRItems = 72;                // 0-71, the ITEMS text's names
const int kMREndFlag = 0;               // set by the finale; KyraEngine_MR::enterNewScene then plays the credits

/// The running Book Three, or null.
KyraEngine_MR *engineMR() {
	if (!pt_runningEngine("kyra")) return nullptr;
	KyraEngine_v1 *k = static_cast<KyraEngine_v1 *>(g_engine);
	return k->game() == GI_KYRA3 ? static_cast<KyraEngine_MR *>(k) : nullptr;
}

/// Book Three once the game has started (startup() makes the scenes and the
/// item list after the opening and its menu).
KyraEngine_MR *vmMR() {
	KyraEngine_MR *e = engineMR();
	return e && e->_sceneList && e->_itemList ? e : nullptr;
}

/// The library's own reads agree with this file's, as Book Two's.
bool layoutHoldsMR(KyraEngine_MR *e) {
	static bool warned = false;
	int room = pt_room_kyra();
	bool ok = room == (e->_currentScene >= 0xFFFF ? -1 : (int)e->_currentScene)
		&& (int)e->_mainCharacter.sceneId < e->_sceneListSize;
	for (int n = 0; ok && n < kFlags; n++)
		ok = e->queryGameFlag(n) == ((e->_flagsTable[n >> 3] >> (n & 7)) & 1);
	if (!ok && !warned) {
		warned = true;
		warning("PTKyraProbe: Book Three's layout isn't what this build expects; reading nothing (room %d/%d/%d)",
			room, (int)e->_currentScene, (int)e->_mainCharacter.sceneId);
	}
	return ok;
}

KyraEngine_MR *gameMR() {
	KyraEngine_MR *e = vmMR();
	return e && layoutHoldsMR(e) ? e : nullptr;
}

/// The item's name as the game shows it: its ITEMS text ("a nail") without
/// the first word, the next capitalised (KyraEngine_MR::updateItemCommand).
std::string itemNameMR(KyraEngine_MR *e, int item) {
	if (!e->_itemFile || item < 0 || item >= kMRItems) return "";
	std::string s = (const char *)e->getTableEntry(e->_itemFile, item);
	size_t sp = s.find(' ');
	if (sp != std::string::npos) s = s.substr(sp + 1);
	if (!s.empty()) s[0] = (char)toupper((unsigned char)s[0]);
	return s;
}

bool captureMR(KyraEngine_MR *e, PTScummProbe::State &out) {
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = e->_mainCharacter.sceneId;

	// What Malcolm carries: his ten slots (the panel at the foot of the screen),
	// then the item in his hand. The rig's reading (stateMR), number for number.
	auto carry = [&](int item) {
		out.inventoryIds.push_back(item);
		out.inventory.push_back(itemNameMR(e, item));
	};
	for (int i = 0; i < 10; i++)
		if ((int16)e->_mainCharacter.inventory[i] >= 0) carry(e->_mainCharacter.inventory[i]);
	if (e->_itemInHand >= 0) carry(e->_itemInHand);

	// The player's turn, as Book One's. Once the finale sets flag 0 the credits
	// play and the game closes: it counts as the player's, so the end is read.
	out.inCutscene = !e->_isSaveAllowed && !e->queryGameFlag(kMREndFlag);
	return true;
}

bool rawFlagsMR(KyraEngine_MR *e, std::vector<int> &vars, std::vector<unsigned char> &bits) {
	vars.clear();
	vars.push_back(e->_currentChapter);                          // v0
	vars.push_back(e->_malcolmsMood);                            // v1
	vars.push_back(e->_score);                                   // v2
	vars.push_back(e->_characterShapeFile);                      // v3
	vars.push_back(e->_mainCharacter.dlgIndex);                  // v4
	bits.resize((size_t)kFlags);
	for (int n = 0; n < kFlags; n++) bits[(size_t)n] = (e->_flagsTable[n >> 3] >> (n & 7)) & 1;
	return true;
}

} // namespace

bool PTKyraProbe::available() {
	// Asked once as the engine comes up, before the characters exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (engineMR()) {
		KyraEngine_MR *m = vmMR();
		return !m || layoutHoldsMR(m);
	}
	if (engineHoF()) {
		KyraEngine_HoF *h = vmHoF();
		return !h || layoutHoldsHoF(h);
	}
	if (!engine()) return false;
	KyraEngine_LoK *e = vm();
	return !e || layoutHolds(e);
}

bool PTKyraProbe::capture(PTScummProbe::State &out) {
	if (engineMR()) {
		KyraEngine_MR *m = gameMR();
		return m && captureMR(m, out);
	}
	if (engineHoF()) {
		KyraEngine_HoF *h = gameHoF();
		return h && captureHoF(h, out);
	}
	KyraEngine_LoK *e = game();
	if (!e) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_kyra();

	// What Brandon carries: his ten slots, then the item in his hand (what he
	// picks up goes to his hand first; a step's evidence is often read before
	// the player drops it into a slot). The rig's reading, number for number.
	auto carry = [&](int item) {
		out.inventoryIds.push_back(item);
		out.inventory.push_back(item < e->_itemList_Size && e->_itemList && e->_itemList[item] ? e->_itemList[item] : "");
	};
	for (int i = 0; i < 10; i++)
		if ((uint8)e->_currentCharacter->inventoryItems[i] != kNoItem) carry((uint8)e->_currentCharacter->inventoryItems[i]);
	if (e->_itemInHand >= 0 && e->_itemInHand != kNoItem) carry(e->_itemInHand);

	// The player's turn: the main loop is reading the input (set only while it
	// polls, so a script or a sequence reads as a cutscene). Once Malcolm is
	// beaten the ending plays outside the main loop and the game closes after
	// it, never back to the player: it counts as the player's, so the finale's
	// evidence (v15 = 1) is read.
	out.inCutscene = !e->_isSaveAllowed && !e->_endSequenceSkipFlag;
	return true;
}

bool PTKyraProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	if (engineMR()) {
		KyraEngine_MR *m = gameMR();
		return m && rawFlagsMR(m, vars, bits);
	}
	if (engineHoF()) {
		KyraEngine_HoF *h = gameHoF();
		return h && rawFlagsHoF(h, vars, bits);
	}
	KyraEngine_LoK *e = game();
	if (!e) return false;
	vars.clear();
	for (int8 v : e->_birthstoneGemTable) vars.push_back(v);     // v0-v3
	for (int8 v : e->_idolGemsTable) vars.push_back(v);          // v4-v6
	for (int8 v : e->_foyerItemTable) vars.push_back(v);         // v7-v9
	vars.push_back(e->_marbleVaseItem);                          // v10
	vars.push_back(e->_cauldronState);                           // v11
	for (int8 v : e->_crystalState) vars.push_back(v);           // v12-v13
	vars.push_back(e->_brandonStatusBit);                        // v14
	vars.push_back(e->_endSequenceSkipFlag);                     // v15
	bits.resize((size_t)kFlags);
	for (int n = 0; n < kFlags; n++) bits[(size_t)n] = (e->_flagsTable[n >> 3] >> (n & 7)) & 1;
	return true;
}
