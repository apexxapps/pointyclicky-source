// PTToonProbe.cpp — the hint reader for Toonstruck. See PTToonProbe.h.
//
// The engine's headers (ScummVMKit/include/toon, copies from the tree the
// library was built from, ScummVM 2026.4.0 with the toon_*.patch fixes) are
// compiled here; everything read is public (ToonEngine's accessors, State's
// and Location's members, HotspotData::getData), so nothing is opened up.
// `layoutHolds` checks what's read against the library's own code (the room
// adapter pt_room_toon, which reads the place, and State::getGameFlag, which
// reads the flags), so a stale copy of the headers reads nothing rather than
// garbage. Reading never makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "toon/toon.h"
#include "toon/state.h"
#include "toon/hotspot.h"
#include "toon/movie.h"
#pragma clang diagnostic pop

#include "PTToonProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_toon(void);      // ScummVMKit/rooms/toon: the library's own read of the place

namespace {

using namespace Toon;

const int kPlaces = 256;                // State::_locations
const int kFlags = (int)sizeof(((State *)nullptr)->_gameFlag) * 8;     // 2048
const int kGlobals = (int)(sizeof(((State *)nullptr)->_gameGlobalData) / sizeof(int16));   // 256
const int kCredits = 256;               // place -1, the end (loadScene(-1) plays the credits), as the app knows it
                                        // (walkthroughs/engine/toon.py CREDITS_PLACE; the book carries 256)

/// The running Toonstruck once its state and characters exist (the producer's
/// film and the title menu run first), or null.
ToonEngine *vm() {
	if (!pt_runningEngine("toon")) return nullptr;
	ToonEngine *v = static_cast<ToonEngine *>(g_engine);
	return v->state() && v->getDrew() && v->getFlux() ? v : nullptr;
}

/// The library's own reads agree with this file's: the place is the room
/// adapter's, and every flag is State::getGameFlag's.
bool layoutHolds(ToonEngine *v) {
	static bool warned = false;
	State *s = v->state();
	int room = pt_room_toon();
	bool ok = room == (s->_inMenu || s->_currentScene < 0 ? -1 : (int)s->_currentScene)
		&& s->_numInventoryItems >= 0 && s->_numInventoryItems <= 35;
	for (int n = 0; ok && n < kFlags; n++)
		ok = (s->getGameFlag(n) != 0) == (((s->_gameFlag[n >> 3] >> (n & 7)) & 1) != 0);
	if (!ok && !warned) {
		warned = true;
		warning("PTToonProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)",
			room, (int)s->_currentScene);
	}
	return ok;
}

ToonEngine *game() {
	ToonEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

/// A hotspot's priority (word 7: what the game keeps of a hotspot from place to
/// place, storeRifFlags/restoreRifFlags): live in the place Drew is in, else as
/// its place was left. False when there's no such hotspot (a place never left).
bool rif(ToonEngine *v, int thing, int &value) {
	State *s = v->state();
	int place = thing / 1000, i = thing % 1000;
	if (thing < 0 || place >= kPlaces || i > 127) return false;
	Hotspots *h = v->getHotspots();
	if (place == s->_currentScene && h && i < h->getCount()) { value = h->get(i)->getData(7); return true; }
	if (i >= s->_locations[place]._numRifBoxes) return false;
	value = s->_locations[place]._rifBoxesFlags[i * 2 + 1];
	return true;
}

} // namespace

bool PTToonProbe::available() {
	// Asked once as the engine comes up, before the state exists: the engine is
	// enough then; once it exists, the layout must hold too.
	if (!pt_runningEngine("toon")) return false;
	ToonEngine *v = vm();
	return !v || layoutHolds(v);
}

bool PTToonProbe::capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted) {
	ToonEngine *v = game();
	if (!v) return false;
	State *s = v->state();
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	// (place -1 is also the place before the first one loads, the producer's film
	// and the title menu: the credits are -1 entered from a place, loadScene(-1))
	bool credits = !s->_inMenu && s->_currentScene == -1 && s->_lastVisitedScene >= 0;
	out.room = credits ? kCredits : pt_room_toon();
	if (out.room >= 0 && out.room < kPlaces) out.roomName = s->_locations[out.room]._name;

	// What Drew carries: the bag's slots (0 an empty one), then the item in his
	// hand (State::_mouseState, -1 none: most items picked up come to the hand
	// first). The rig's reading (toon_run.py's inventory), number for number.
	auto carry = [&](int item) { out.inventoryIds.push_back(item); out.inventory.push_back(""); };
	for (int i = 0; i < s->_numInventoryItems; i++)
		if (s->_inventory[i] > 0) carry(s->_inventory[i]);
	if (s->_mouseState > 0) carry(s->_mouseState);

	// The player's turn: the game's own save rule (no menu, inventory, talk or
	// cutaway, the pointer shown, no film) with no event script running. The
	// credits end the game (the main loop ends with them, never back to the
	// player): they count as the player's, so the end's evidence (the place) is read.
	out.inCutscene = !credits && (s->_inMenu || !v->canSaveGameStateCurrently() || v->getScriptRegionNested() != 0);

	for (const auto &w : wanted) {
		if (w.second != "rif" || w.first.size() < 2 || w.first[0] != 'o') continue;
		int value;
		if (rif(v, atoi(w.first.c_str() + 1), value)) out.vars.push_back({w.first, value});
	}
	return true;
}

bool PTToonProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	ToonEngine *v = game();
	if (!v) return false;
	State *s = v->state();
	vars.assign(s->_gameGlobalData, s->_gameGlobalData + kGlobals);
	bits.resize((size_t)kFlags);
	for (int n = 0; n < kFlags; n++) bits[(size_t)n] = (s->_gameFlag[n >> 3] >> (n & 7)) & 1;
	return true;
}
