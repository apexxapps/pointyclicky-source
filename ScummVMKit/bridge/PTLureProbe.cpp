// PTLureProbe.cpp — the hint reader for Lure of the Temptress. See PTLureProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/lure, copies from the tree the library is built
// from, ScummVM 2026.4.0; the only change to them is the room adapter's friend
// line in lure.h, which moves nothing; lure_adlib_volume.patch's sound.h isn't
// included) are compiled here with their members opened. `layoutHolds` checks
// what's read against the library's own code (the room adapter pt_room_lure,
// Room::getReference, Resources::getReference and getHotspot, and
// ValueTableData::getField for every field), so a stale copy of the headers
// reads nothing rather than garbage. Reading never makes the engine do
// anything: the only call with a side of its own is StringData::getString
// (the items' names), which the inventory menu itself calls the same way.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "lure/lure.h"
#include "lure/game.h"
#include "lure/room.h"
#include "lure/res.h"
#include "lure/hotspots.h"
#include "lure/fights.h"
#include "lure/strings.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTLureProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_lure(void);      // ScummVMKit/rooms/lure: the library's own read of the room

namespace {

using namespace Lure;

const int kFields = NUM_VALUE_FIELDS;   // 90; the groats follow as v90

/// The running Lure engine, or null.
LureEngine *engine() {
	if (!pt_runningEngine("lure")) return nullptr;
	return static_cast<LureEngine *>(g_engine);
}

/// The running game once its parts exist (the engine is up, and the opening
/// plays, before Game is made), or null.
LureEngine *vm() {
	LureEngine *e = engine();
	return e && e->_room && e->_resources && e->_strings && e->_fights && Game::isCreated() ? e : nullptr;
}

/// The library's own reads agree with this file's: the room is the room
/// adapter's, the engine's parts are the singletons the game uses, the first
/// hotspot is the one getHotspot finds by its id, and every field is getField's.
bool layoutHolds(LureEngine *e) {
	static bool warned = false;
	Resources &res = *e->_resources;
	int raw = e->_room->_roomNumber;
	int room = pt_room_lure();
	bool ok = &Room::getReference() == e->_room && &Resources::getReference() == e->_resources
		&& room == ((raw > 0 && raw != 999) ? raw : -1);
	if (ok && !res._hotspotData.empty()) {
		HotspotData *first = res._hotspotData.begin()->get();
		ok = res.getHotspot(first->hotspotId) == first;
	}
	for (int n = 0; ok && n < kFields; n++)
		ok = res._fieldList.getField((uint16)n) == res._fieldList._fieldList[n];
	if (!ok && !warned) {
		warned = true;
		warning("PTLureProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)", room, raw);
	}
	return ok;
}

LureEngine *game() {
	LureEngine *e = vm();
	return e && layoutHolds(e) ? e : nullptr;
}

} // namespace

bool PTLureProbe::available() {
	// Asked once as the engine comes up, before the game exists: the engine is
	// enough then; once it exists, the layout must hold too.
	if (!engine()) return false;
	LureEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTLureProbe::capture(PTScummProbe::State &out) {
	LureEngine *e = game();
	if (!e) return false;
	Resources &res = *e->_resources;
	Room &room = *e->_room;
	ValueTableData &fields = res._fieldList;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_lure();

	// What Diermot carries: every hotspot whose room is his, in the order the
	// inventory menu lists them (Menu::getInventorySelection), named as it names them.
	for (HotspotDataList::iterator i = res._hotspotData.begin(); i != res._hotspotData.end(); ++i) {
		HotspotData *h = i->get();
		if (h->roomNumber != PLAYER_ID) continue;
		char name[MAX_DESC_SIZE];
		name[0] = 0;
		if (h->nameId) e->_strings->getString(h->nameId, name);
		out.inventoryIds.push_back(h->hotspotId);
		out.inventory.push_back(name);
	}

	// The player's turn, as the walkthrough's runthrough reads it (lure_run.py's
	// control), less what only the rig sees (a popup menu, an info dialog, a
	// wait for a press) and Diermot walking: no animation sequence (the engine's
	// own save rule), no fight, the pointer the game's own (no action or
	// sequence holding it), no talk, no room change pending, no death or restore
	// dialog, and a room up.
	Hotspot *player = res.getActiveHotspot(PLAYER_ID);
	out.inCutscene = !e->_saveLoadAllowed || e->_fights->isFighting()
		|| room._cursorState != CS_NONE || res._talkState != TALK_NONE || room._talkDialog
		|| fields.getField((uint16)NEW_ROOM_NUMBER) || fields.getField((uint16)OLD_ROOM_NUMBER)
		|| (Game::getReference()._state & (GS_RESTART | GS_CAUGHT | GS_RESTORE))
		|| out.room < 0 || (player && player->roomNumber() != room._roomNumber);
	out.vars.push_back({"groats", (int)fields._numGroats});
	return true;
}

const char *PTLureProbe::saveRefused() {
	LureEngine *e = game();
	if (!e) return nullptr;
	if (Game::getReference()._state & (GS_RESTART | GS_CAUGHT | GS_RESTORE)) return "Diermot's death or a restart is under way";
	if (!e->_resources->getActiveHotspot(PLAYER_ID)) return "Diermot isn't among the active hotspots";
	return nullptr;
}

bool PTLureProbe::rawVars(std::vector<int> &vars) {
	LureEngine *e = game();
	if (!e) return false;
	ValueTableData &fields = e->_resources->_fieldList;
	vars.assign(fields._fieldList, fields._fieldList + kFields);     // v0-v89
	vars.push_back(fields._numGroats);                              // v90
	// v91: the sequence of the walk-in exit Diermot stands in, 0 if none. Such a sequence runs the
	// moment he steps in (Support::checkRoomChange), so it is the one running. The drawbridge's
	// west exit (room 49, s0x01ad) is endgameSequence: the finale plays inside that one call, in
	// room 49, and then the game quits, so nothing else the game holds tells THE END apart
	// (walkthroughs/games/lure, its `end`).
	int seq = 0;
	Hotspot *player = e->_resources->getActiveHotspot(PLAYER_ID);
	RoomData *room = player ? e->_resources->getRoom(player->roomNumber()) : nullptr;
	if (room) {
		int16 x = player->x() + (player->widthCopy() >> 1);
		int16 y = player->y() + player->heightCopy() - (player->yCorrection() >> 1);
		RoomExitData *exit = room->exits.checkExits(x, y);
		if (exit && exit->sequenceOffset != 0xffff) seq = exit->sequenceOffset;
	}
	vars.push_back(seq);                                            // v91
	return true;
}

bool PTLureProbe::closableBubble(int &x, int &y) {
	LureEngine *e = game();
	if (!e) return false;
	Room &room = *e->_room;
	Resources &res = *e->_resources;
	TalkDialog *bubble = room._talkDialog;
	// Room::checkInTalkDialog, without its last test (the pointer inside the bubble).
	if (!bubble || bubble->isBuilding() || res.getTalkState() == TALK_SELECT) return false;
	uint16 talker = res.getTalkingCharacter();
	if (talker == NOONE_ID || talker == 0) return false;
	if (talker != PLAYER_ID) {
		HotspotData *who = res.getHotspot(talker);
		if (!who || who->talkDestCharacterId != PLAYER_ID) return false;
	}
	x = room._talkDialogX + bubble->surface().width() / 2;
	y = room._talkDialogY + bubble->surface().height() / 2;
	return true;
}
