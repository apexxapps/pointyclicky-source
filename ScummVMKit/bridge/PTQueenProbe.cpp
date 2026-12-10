// PTQueenProbe.cpp — the hint reader for Flight of the Amazon Queen. See PTQueenProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/queen, copies from the tree the library was
// built from, ScummVM 2026.4.0 with no patch to them) are compiled here with
// their members opened. `layoutHolds` checks what's read against the
// library's own code (Logic::gameState, Logic::findInventoryItem and the room
// adapter pt_room_queen, all compiled into the library), so a stale copy of
// the headers reads nothing rather than garbage. Reading never makes the
// engine do anything: the rig's three hooks (rig/patches/queen.patch) are the
// rig's only; the player's turn here is the state they sit beside.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/str.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "queen/queen.h"
#include "queen/logic.h"
#include "queen/command.h"
#include "queen/display.h"
#include "queen/grid.h"
#include "queen/input.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <string>
#include "PTQueenProbe.h"

#include "PTRunningEngine.h"

extern "C" int pt_room_queen(void);     // ScummVMKit/rooms/queen: the library's own read of the room

namespace {

using namespace Queen;

/// The running Flight of the Amazon Queen engine, or null.
QueenEngine *engine() {
	if (!pt_runningEngine("queen")) return nullptr;
	return static_cast<QueenEngine *>(g_engine);
}

/// The running game once its parts exist (the engine is up before them), or null.
QueenEngine *vm() {
	QueenEngine *e = engine();
	return e && e->_logic && e->_grid && e->_display && e->_input && e->_command && e->_logic->_itemData && e->_logic->_objectData && e->_logic->_roomData ? e : nullptr;
}

/// The library's own reads agree with this file's: the game-state values, the
/// four pockets on the panel and the room.
bool layoutHolds(QueenEngine *e) {
	static bool warned = false;
	Logic *L = e->_logic;
	int room = L->_currentRoom;
	bool ok = (room > 0 ? room : -1) == pt_room_queen() && L->_numItems > 0 && L->_numObjects > 0;
	for (int i = 0; ok && i < Logic::GAME_STATE_COUNT; i += 30) ok = L->gameState(i) == L->_gameState[i];
	for (int i = 0; ok && i < 4; i++) ok = L->findInventoryItem(i) == (uint16)L->_inventoryItem[i];
	if (!ok && !warned) {
		warned = true;
		warning("PTQueenProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)", room, pt_room_queen());
	}
	return ok;
}

/// A name as the game shows it: the data ends a few with its own marks
/// ("comedy breasts^_"), which the sentence line never prints.
std::string shown(const char *name) {
	std::string s = name ? name : "";
	while (!s.empty() && (s.back() == '^' || s.back() == '_' || s.back() == ' ')) s.pop_back();
	return s;
}

} // namespace

bool PTQueenProbe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	QueenEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTQueenProbe::capture(PTScummProbe::State &out) {
	QueenEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	Logic *L = e->_logic;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	int room = L->_currentRoom;
	out.room = room > 0 ? room : -1;

	// Every item carried (ItemData.name > 0), in item-number order.
	for (int n = 1; n <= L->_numItems; n++) {
		const ItemData &it = L->_itemData[n];
		if (it.name <= 0) continue;
		out.inventory.push_back(shown(L->objectName(it.name)));
		out.inventoryIds.push_back(n);
	}

	// The room's things shown: zone k is object roomData + k, its box as Grid
	// tests a click (room coordinates; the view's left edge is the scroll).
	if (room > 0 && room <= L->_numRooms) {
		uint16 base = L->_roomData[room];
		int max = e->_grid->_objMax[room];
		for (int k = 1; k <= max && k < Grid::MAX_ZONES_NUMBER; k++) {
			int n = base + k;
			if (n > L->_numObjects) break;
			const ObjectData &od = L->_objectData[n];
			const Grid::ZoneSlot &z = e->_grid->_zones[GS_ROOM][k];
			if (od.name <= 0 || !z.valid) continue;
			PTScummProbe::Object o;
			o.id = n;
			o.name = shown(L->objectName(od.name));
			o.hasRect = true;
			o.x = z.box.x1; o.y = z.box.y1;
			o.w = z.box.x2 - z.box.x1; o.h = z.box.y2 - z.box.y1;
			o.state = od.state;
			o.isActor = false;
			out.objects.push_back(o);
		}
	}
	out.sentence = e->_command->_cmdText->_command;

	// The player's turn as the walkthrough's runthrough counts it (queen_run.py
	// `control`): no cutaway on and Joe not walking, talking or carrying out a command.
	out.inCutscene = e->_input->cutawayRunning() || L->joeWalk() != JWM_NORMAL;
	out.vars.push_back({"cameraX", e->_display->horizontalScroll() + 160});
	return true;
}

bool PTQueenProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &shown) {
	QueenEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	Logic *L = e->_logic;
	vars.assign(L->_gameState, L->_gameState + Logic::GAME_STATE_COUNT);
	shown.assign(L->_numObjects + 1, 0);
	for (int n = 1; n <= L->_numObjects; n++) shown[n] = L->_objectData[n].name > 0 ? 1 : 0;
	return true;
}

bool PTQueenProbe::speaking() {
	QueenEngine *e = vm();
	return e && layoutHolds(e) && e->_logic->joeWalk() == JWM_SPEAK;
}
