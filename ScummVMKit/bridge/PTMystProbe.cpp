// PTMystProbe.cpp — the hint reader for Myst. See PTMystProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/mohawk, copies from the tree the library was
// built from, ScummVM 2026.4.0 with no patch to them) are compiled here; every
// member read is public. `layoutHolds` checks what's read against the
// library's own code (pt_room_mohawk, the room adapter, which gives the
// room, and the stack's getVar(106), which answers MystGameState's ending), so a stale copy of the
// headers reads nothing rather than garbage. Reading never makes the engine
// do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "mohawk/mohawk.h"
#include "mohawk/detection.h"
#include "mohawk/myst.h"
#include "mohawk/myst_card.h"
#include "mohawk/myst_scripts.h"
#include "mohawk/myst_state.h"
#pragma clang diagnostic pop

#include "PTMystProbe.h"
#include "PTMystFields.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_mohawk(void);     // ScummVMKit/rooms/mohawk: the library's own read of the room

namespace {

using namespace Mohawk;

/// The running Myst engine (mohawk runs Riven and others too), or null.
MohawkEngine_Myst *engine() {
	if (!pt_runningEngine("mohawk")) return nullptr;
	MohawkEngine *m = static_cast<MohawkEngine *>(g_engine);
	return m->getGameType() == GType_MYST ? static_cast<MohawkEngine_Myst *>(m) : nullptr;
}

/// The running game once its parts exist (the engine is up before them), or null.
MohawkEngine_Myst *vm() {
	MohawkEngine_Myst *e = engine();
	return e && e->_gameState && e->_stack && e->getCard() ? e : nullptr;
}

/// The room as the library's room adapter gives it (pt_room_mohawk: stack * 100000 + card, -1 in the
/// opening, the menu, the credits and the demos).
int roomOf() { return pt_room_mohawk(); }

/// The library's own reads agree with this file's: the room (where it is a place) and the ending (getVar 106).
bool layoutHolds(MohawkEngine_Myst *e) {
	static bool warned = false;
	MystGameState::Globals &g = e->_gameState->_globals;
	int room = roomOf(), mine = (int)e->_stack->getStackId() * 100000 + (int)e->getCard()->getId();
	bool ok = (room < 0 || room == mine) && (int)g.heldPage >= 0 && (int)g.heldPage <= kWhitePage
	          && e->_stack->getVar(106) == (uint16)g.ending;
	if (!ok && !warned) {
		warned = true;
		warning("PTMystProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)", mine, room);
	}
	return ok;
}

} // namespace

bool PTMystProbe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	MohawkEngine_Myst *e = vm();
	return !e || layoutHolds(e);
}

bool PTMystProbe::capture(PTScummProbe::State &out) {
	MohawkEngine_Myst *e = vm();
	if (!e || !layoutHolds(e)) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = roomOf();
	int held = (int)e->_gameState->_globals.heldPage;
	for (const auto &p : PT_MYST_PAGES) {
		if (p.n != held) continue;
		out.inventory.push_back(p.name);
		out.inventoryIds.push_back(held);
	}
	out.inCutscene = !e->isInteractive();
	return true;
}

bool PTMystProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	MohawkEngine_Myst *e = vm();
	if (!e || !layoutHolds(e)) return false;
	int top = 0;
	for (const PTMystField &f : PT_MYST_FIELDS) top = f.n > top ? f.n : top;
	vars.assign(top + 1, 0);
	for (const PTMystField &f : PT_MYST_FIELDS) vars[f.n] = (int)ptMystReadField(e->_gameState, f);
	bits.assign(PT_MYST_BOOK_BITS + 1, 0);
	for (int n = 1; n <= PT_MYST_BOOK_BITS; n++) {
		uint16 *w; int bit;
		if (ptMystBookBit(e->_gameState, n, w, bit)) bits[n] = (*w >> bit) & 1;
	}
	return true;
}
