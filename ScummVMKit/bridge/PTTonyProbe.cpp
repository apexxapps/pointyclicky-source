// PTTonyProbe.cpp — the hint reader for Tony Tough. See PTTonyProbe.h.
//
// The engine's headers (ScummVMKit/include/tony, copies from the tree the
// library was built from, ScummVM 2026.4.0 with our patches) are compiled here
// with their members opened. `layoutHolds` checks what's read against the
// library's own code (the room adapter pt_room_tony, which reads the location
// by the engine's own accessor), so a stale copy of the headers reads nothing
// rather than garbage. Reading never makes the engine do anything (the
// variables' block is locked and unlocked as the engine's own reads do).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "tony/tony.h"
#include "tony/gfxengine.h"
#include "tony/inventory.h"
#include "tony/globals.h"
#include "tony/mpal/mpal.h"
#include "tony/mpal/mpaldll.h"
#include "tony/mpal/memory.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTTonyProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_tony(void);      // ScummVMKit/rooms/tony: the library's own read of the location

namespace {

using namespace Tony;

const int kItemBase = 10000;            // the book's item numbers (walkthroughs/engine/tony.py)

/// The running game once its parts exist (the variables come with the MPAL file), or null.
TonyEngine *vm() {
	if (!pt_runningEngine("tony")) return nullptr;
	TonyEngine *v = static_cast<TonyEngine *>(g_engine);
	return v == g_vm && v->getEngine() && v->_globals._hVars && v->_globals._nVars > 0 ? v : nullptr;
}

/// The library's own reads agree with this file's: the location is the room
/// adapter's, the inventory holds items the inventory knows.
bool layoutHolds(TonyEngine *v) {
	static bool warned = false;
	RMGfxEngine *e = v->getEngine();
	RMInventory &inv = e->_inv;
	int room = pt_room_tony();
	bool ok = room == (e->_nCurLoc >= 0 ? e->_nCurLoc : -1) && inv._nInv >= 0 && inv._nInv <= 256;
	for (int i = 0; ok && i < inv._nInv; i++)
		ok = inv._inv[i] >= 0 && inv._inv[i] <= inv._nItems;     // (_items holds _nItems + 1: 0 .. 78, the notebook 78)
	if (!ok && !warned) {
		warned = true;
		warning("PTTonyProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)", room, e->_nCurLoc);
	}
	return ok;
}

TonyEngine *game() {
	TonyEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

} // namespace

bool PTTonyProbe::available() {
	// Asked once as the engine comes up, before its parts exist: the engine is
	// enough then; once they exist, the layout must hold too.
	if (!pt_runningEngine("tony")) return false;
	TonyEngine *v = vm();
	return !v || layoutHolds(v);
}

bool PTTonyProbe::capture(PTScummProbe::State &out) {
	TonyEngine *v = game();
	if (!v) return false;
	RMGfxEngine *e = v->getEngine();
	RMInventory &inv = e->_inv;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_tony();

	// What Tony carries, in the inventory's order, named by each item's icon.
	for (int i = 0; i < inv._nInv; i++) {
		out.inventoryIds.push_back(inv._inv[i] + kItemBase);
		out.inventory.push_back(inv._items ? inv._items[inv._inv[i]]._icon._name.c_str() : "");
	}

	// The player's turn: a location up and taking input, no options screen, no action under way (the rig's own).
	out.inCutscene = !e->_bLocationLoaded || !e->_bInput || e->_bOption || v->_globals._bExecutingAction;
	return true;
}

bool PTTonyProbe::rawVars(std::vector<int> &vars) {
	TonyEngine *v = game();
	if (!v) return false;
	Globals &g = v->_globals;
	MPAL::LpMpalVar vs = (MPAL::LpMpalVar)MPAL::globalLock(g._hVars);
	if (!vs) return false;
	vars.resize(g._nVars);
	for (int i = 0; i < g._nVars; i++) vars[(size_t)i] = (int)(int32)vs[i]._dwVal;
	MPAL::globalUnlock(g._hVars);
	return true;
}
