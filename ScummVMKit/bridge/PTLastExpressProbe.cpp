// PTLastExpressProbe.cpp — the hint reader for The Last Express. See PTLastExpressProbe.h.
//
// The engine's headers (ScummVMKit/include/lastexpress, copies from the tree the
// library was built from, ScummVM 2026.4.0 with the room adapter's header.diff) are
// compiled here with their members opened, as DreamWeb's are: the game's state
// (LogicManager's globals, films, items and doors; the engine's characters, its save
// file and grace period) has no public accessors. `layoutHolds` checks what's read
// against the library's own code (the room adapter pt_room_lastexpress, which reads
// Cath's position), so a stale copy of the headers reads nothing rather than garbage.
// Reading never makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "lastexpress/lastexpress.h"
#include "lastexpress/game/logic.h"
#include "lastexpress/game/events.h"
#include "lastexpress/game/nis.h"
#include "lastexpress/menu/menu.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTLastExpressProbe.h"
#include "PTRunningEngine.h"

#include <cstdlib>

extern "C" int pt_room_lastexpress(void);    // ScummVMKit/rooms/lastexpress: the library's own read of Cath's place

namespace {

using namespace LastExpress;

const int kItems = 32;          // LogicManager::_items (memory.cpp: 32 Items)
const int kDoors = 128;         // LogicManager::_doors
const int kFilms = 512;         // LogicManager::_doneNIS (512 bytes)
const int kCharacters = 40;     // Characters::characters
const int kTicksMinute = 900, kTicksHour = 54000, kTicksDay = 1296000;   // menu/clock.cpp's arithmetic

/// The items the engine names (shared.h's InventoryItem); the rest it numbers only.
const char *itemName(int item) {
	switch (item) {
	case kItemMatchBox: return "match box";
	case kItemTelegram: return "telegram";
	case kItemPassengerList: return "passenger list";
	case kItemScarf: return "scarf";
	case kItemParchemin: return "parchment";
	case kItemMatch: return "match";
	case kItemWhistle: return "whistle";
	case kItemBeetle: return "beetle";
	case kItemKey: return "key";
	case kItemBomb: return "bomb";
	case kItemFirebird: return "firebird";
	case kItemBriefcase: return "briefcase";
	case kItemCorpse: return "corpse";
	case kItemGreenJacket: return "green jacket";
	case kItemPaper: return "paper";
	case kItemArticle: return "article";
	default: return "";
	}
}

/// The running game once one is under way (a game file opened, the train laid out), or null.
/// Behind the egg or a film the train is still there: THE END is read with the egg open.
LastExpressEngine *vm() {
	if (!pt_runningEngine("lastexpress")) return nullptr;
	LastExpressEngine *v = static_cast<LastExpressEngine *>(g_engine);
	LogicManager *l = v->getLogicManager();
	if (!l || !l->_trainData || !l->_globals || !l->_doneNIS || !l->_items || !l->_doors || !v->_characters)
		return nullptr;
	if (l->_activeNode <= 0 || l->_activeNode >= l->_numberOfScenes || v->_currentGameFileColorId < 0)
		return nullptr;
	int chapter = l->_globals[kGlobalChapter];
	// The clock has started (a new game sets 1037700, the demo 2241000; 0 is no game). No upper
	// bound: the final sequence's film runs the clock on past 4941000, its save points' last, and
	// THE END is read after it.
	return chapter >= 1 && chapter <= 5 && l->_gameTime >= 1037700 ? v : nullptr;
}

/// Cath's place, numbered as the room adapter numbers it.
int placeOf(LastExpressEngine *v, int character) {
	const Position &p = v->_characters->characters[character].characterPosition;
	if (p.car == kCarNone || p.car > kCarVestibule || p.location > 9) return -1;
	int compartment = 0;
	if (p.location != 0)
		for (int i = 0; i < 8; i++)
			if (p.position == v->getLogicManager()->_doorPositions[i]) compartment = i + 1;
	return (int)p.car * 100 + (int)p.location * 10 + compartment;
}

/// The library's own read agrees with this file's (the room adapter's number is Cath's place as
/// read here), so the layout is the one this build expects.
bool layoutHolds(LastExpressEngine *v) {
	static bool warned = false;
	int room = pt_room_lastexpress();
	bool held = room == placeOf(v, kCharacterCath);
	if (!held && !warned) {
		warned = true;
		warning("PTLastExpressProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)",
			room, placeOf(v, kCharacterCath));
	}
	return held;
}

LastExpressEngine *game() {
	LastExpressEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

/// The train is in front: the navigation's mouse handler (the engine's own test, engineEventHandler)
/// with no film, fight or egg over it.
bool trainInFront(LastExpressEngine *v) {
	MessageManager *m = v->getMessageManager();
	NISManager *n = v->getNISManager();
	Menu *menu = v->getMenu();
	return m && m->getEventHandle(1) == &LastExpressEngine::nodeStepMouseWrapper
		&& v->_navigationEngineIsRunning && !v->_fight
		&& !(n && (n->_flags & kNisFlagPlaying)) && !(menu && menu->isShowingMenu());
}

} // namespace

bool PTLastExpressProbe::available() {
	// Asked once as the engine comes up, before a game is under way: the engine is enough
	// then; once one is, the layout must hold too.
	if (!pt_runningEngine("lastexpress")) return false;
	LastExpressEngine *v = vm();
	return !v || layoutHolds(v);
}

bool PTLastExpressProbe::capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted) {
	LastExpressEngine *v = game();
	if (!v) return false;
	LogicManager *l = v->getLogicManager();
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_lastexpress();
	out.roomName = l->_trainData[l->_activeNode].sceneFilename;

	for (int i = 1; i < kItems; i++) {
		if (l->_items[i].haveIt != 1) continue;
		out.inventoryIds.push_back(i);
		out.inventory.push_back(itemName(i));
	}

	bool front = trainInFront(v);
	out.inCutscene = !front;

	const Position &cath = v->_characters->characters[kCharacterCath].characterPosition;
	int32 time = l->_gameTime;
	NISManager *n = v->getNISManager();
	Menu *menu = v->getMenu();
	out.vars = {
		{"chapter", l->_globals[kGlobalChapter]},
		{"time", (int)time},
		{"clock", (int)(time % kTicksDay / kTicksHour * 100 + time % kTicksHour / kTicksMinute)},
		{"day", (int)(time / kTicksDay)},
		{"jacket", l->_globals[kGlobalJacket]},
		{"node", (int)l->_activeNode},
		{"car", (int)cath.car},
		{"position", (int)cath.position},
		{"location", (int)cath.location},
		{"closeUp", l->_closeUp ? 1 : 0},
		{"item", (int)l->_activeItem},
		{"egg", (int)v->_currentGameFileColorId},
		{"savePoint", (int)v->_currentSavePoint},
		{"lastSavePoint", (int)v->_lastSavePointIdInFile},
		{"grace", v->_gracePeriodTimer > 0 ? 1 : 0},
		{"menu", menu && menu->isShowingMenu() ? 1 : 0},
		{"fight", v->_fight ? 1 : 0},
		{"film", n && (n->_flags & kNisFlagPlaying) ? 1 : 0},
		{"ended", l->_doneNIS[kEventFinalSequence] ? 1 : 0},
	};

	for (const auto &w : wanted) {
		if (w.first.size() < 2) continue;
		int id = atoi(w.first.c_str() + 1);
		if (w.second == "door" && w.first[0] == 'd' && id >= 0 && id < kDoors)
			out.vars.push_back({w.first, (int)l->_doors[id].status});
		else if (w.second == "char" && w.first[0] == 'c' && id >= 0 && id < kCharacters)
			out.vars.push_back({w.first, placeOf(v, id)});
	}
	return true;
}

bool PTLastExpressProbe::raw(std::vector<int> &vars, std::vector<unsigned char> &bits,
                             std::vector<unsigned char> &states, std::vector<unsigned char> &owners) {
	LastExpressEngine *v = game();
	if (!v) return false;
	LogicManager *l = v->getLogicManager();
	vars.assign(l->_globals, l->_globals + kGlobalCount);
	bits.resize((size_t)kFilms);
	for (int i = 0; i < kFilms; i++) bits[(size_t)i] = l->_doneNIS[i] ? 1 : 0;
	states.resize((size_t)kItems);
	owners.resize((size_t)kItems);
	for (int i = 0; i < kItems; i++) {
		states[(size_t)i] = (unsigned char)l->_items[i].floating;
		owners[(size_t)i] = l->_items[i].haveIt == 1 ? 1 : 0;
	}
	return true;
}
