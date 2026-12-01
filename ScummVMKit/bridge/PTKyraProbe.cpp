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
// Book Two and Three (KyraEngine_v2: KyraEngine_HoF, KyraEngine_MR) share the
// flags (KyraEngine_v1::_flagsTable) and the engine's checks, not the rest:
// the hero is `_mainCharacter` (a struct, not a pointer) with twenty int16
// slots (`inventory`, 0xFFFF empty), the item in hand an int, the scene
// `_currentScene`, items named from the game's own text files (no static
// table), and each game's own tables (Hand of Fate's cauldron and chapter, Malcolm's
// score and its flags). Each is a `capture` branch of its own when its walkthrough
// is written; until then `engine()` answers Book One only.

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

} // namespace

bool PTKyraProbe::available() {
	// Asked once as the engine comes up, before the characters exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	KyraEngine_LoK *e = vm();
	return !e || layoutHolds(e);
}

bool PTKyraProbe::capture(PTScummProbe::State &out) {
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
