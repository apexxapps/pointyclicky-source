// PTAsylumProbe.cpp — the hint reader for Sanitarium. See PTAsylumProbe.h.
//
// The engine's headers (ScummVMKit/include/asylum, copies from the tree the
// library was built from, ScummVM 2026.4.0 with asylum_tap_walk.patch) are
// compiled here; everything read is public (AsylumEngine's accessors and
// isGameFlagSet, Scene's, WorldStats', Actor's and Object's members), so
// nothing is opened up. `layoutHolds` checks what's read against the library's
// own code (the room adapter pt_room_asylum, which reads the chapter), so a
// stale copy of the headers reads nothing rather than garbage. Reading never
// makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "asylum/asylum.h"
#include "asylum/views/scene.h"
#include "asylum/resources/data.h"
#include "asylum/resources/actor.h"
#include "asylum/resources/object.h"
#include "asylum/resources/worldstats.h"
#include "asylum/system/cursor.h"
#pragma clang diagnostic pop

#include "PTAsylumProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_asylum(void);    // ScummVMKit/rooms/asylum: the library's own read of the chapter

namespace {

using namespace Asylum;

const int kFlags = 130 * 32;            // AsylumEngine::_gameFlags (uint32[130])
const int kItems = 8;                   // Inventory::_items

/// The running Sanitarium once a chapter is loaded, or null. The scene may be behind
/// the menu or a film (the finale sets its flag, then plays film 46 and opens the menu
/// with the credits: THE END is read there, 27 Dec 2026).
AsylumEngine *vm() {
	if (!pt_runningEngine("asylum")) return nullptr;
	AsylumEngine *v = static_cast<AsylumEngine *>(g_engine);
	Scene *scene = v->scene();
	if (!scene) return nullptr;
	WorldStats *ws = scene->worldstats();
	return ws && ws->chapter >= kChapter1 && ws->chapter <= kChapter13 && scene->getActor() ? v : nullptr;
}

/// The scene is the handler in front (not the menu, a film or a puzzle).
bool inFront(AsylumEngine *v) { return v->getEventHandler() == (EventHandler *)v->scene(); }

/// The library's own read agrees with this file's: the chapter is the room adapter's,
/// and the chapter's lists are no longer than the game allows. The adapter reads only
/// with the scene in front, so behind the menu or a film the last check stands.
bool layoutHolds(AsylumEngine *v) {
	static bool warned = false, held = false;
	if (!inFront(v)) return held;
	WorldStats *ws = v->scene()->worldstats();
	int room = pt_room_asylum();
	held = room == (int)ws->chapter && ws->objects.size() <= 400 && ws->actors.size() <= 50;
	if (!held && !warned) {
		warned = true;
		warning("PTAsylumProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)",
			room, (int)ws->chapter);
	}
	return held;
}

AsylumEngine *game() {
	AsylumEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

} // namespace

bool PTAsylumProbe::available() {
	// Asked once as the engine comes up, before a chapter exists: the engine is
	// enough then; once one exists, the layout must hold too.
	if (!pt_runningEngine("asylum")) return false;
	AsylumEngine *v = vm();
	return !v || !inFront(v) || layoutHolds(v);
}

bool PTAsylumProbe::capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted) {
	AsylumEngine *v = game();
	if (!v) return false;
	Scene *scene = v->scene();
	WorldStats *ws = scene->worldstats();
	Actor *player = scene->getActor();
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	// The chapter with the scene in front; -1 behind the menu or a film, as the room adapter says.
	bool front = inFront(v);
	out.room = front ? (int)ws->chapter : -1;

	// What the player character carries: the ring's items (0 an empty place), numbered
	// within the chapter, so `chapter * 100 + item` names one across the game.
	for (int i = 0; i < kItems; i++) {
		uint32 item = player->inventory[(uint)i];
		if (item == 0) continue;
		out.inventoryIds.push_back((int)ws->chapter * 100 + (int)item);
		out.inventory.push_back("");
	}

	// Who the player is playing (SharedData's player index: the chapter's actor list), so a
	// book can tell chapter 9's three apart (HintMatcher's `ego`; the ring read is that one's).
	out.vars.push_back({"ego", (int)v->data()->getPlayerIndex()});

	// The player's turn: the game's own save rule (the scene in front, no line being
	// said), the pointer shown, and the player character not held by a script.
	out.inCutscene = !front || !v->canSaveGameStateCurrently() || v->cursor()->isHidden()
		|| player->getStatus() == kActorStatusDisabled;

	for (const auto &w : wanted) {
		if (w.second != "obj" || w.first.size() < 2 || w.first[0] != 'o') continue;
		int id = atoi(w.first.c_str() + 1);
		for (uint32 i = 0; i < ws->objects.size(); i++)
			if (ws->objects[i]->getId() == id) { out.vars.push_back({w.first, (int)ws->objects[i]->flags}); break; }
	}
	return true;
}

bool PTAsylumProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	AsylumEngine *v = game();
	if (!v) return false;
	WorldStats *ws = v->scene()->worldstats();
	vars.clear();
	for (uint32 i = 0; i < ws->objects.size(); i++) vars.push_back((int)ws->objects[i]->flags);
	bits.resize((size_t)kFlags);
	for (int n = 0; n < kFlags; n++) bits[(size_t)n] = v->isGameFlagSet((GameFlag)n) ? 1 : 0;
	return true;
}
