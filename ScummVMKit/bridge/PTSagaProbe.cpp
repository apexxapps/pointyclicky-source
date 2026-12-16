// PTSagaProbe.cpp — the hint reader for Inherit the Earth. See PTSagaProbe.h.
//
// The engine's headers (ScummVMKit/include/saga, copies from the tree the
// library was built from, ScummVM 2026.4.0, unchanged) are compiled here with
// their members opened (the inventory and the common buffer are the Interface's
// and the Script's own). `layoutHolds` checks what's read against the library's
// own code (the room adapter pt_room_saga, which reads the scene, and
// Actor::validObjId for every object), so a stale copy of the headers reads
// nothing rather than garbage. Reading never makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "saga/saga.h"
#include "saga/scene.h"
#include "saga/interface.h"
#include "saga/actor.h"
#include "saga/script.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTSagaProbe.h"
#include "PTRunningEngine.h"

#include <cstdlib>

extern "C" int pt_room_saga(void);      // ScummVMKit/rooms/saga: the library's own read of the scene

namespace {

using namespace Saga;

/// The running game once its parts exist (the opening's credits play first), or null.
SagaEngine *vm() {
	if (!pt_runningEngine("saga")) return nullptr;
	SagaEngine *v = static_cast<SagaEngine *>(g_engine);
	return v->_scene && v->_interface && v->_actor && v->_script && v->_actor->_protagonist ? v : nullptr;
}

/// The library's own reads agree with this file's: the scene is the room
/// adapter's, the inventory holds objects only, the common buffer is its size.
bool layoutHolds(SagaEngine *v) {
	static bool warned = false;
	Scene *sc = v->_scene;
	Interface *in = v->_interface;
	int room = pt_room_saga();
	int scene = sc->isInIntro() ? -1 : sc->currentSceneNumber();
	bool ok = room == ((scene <= 0 || scene > 999) ? -1 : scene)
		&& in->_inventoryCount >= 0 && (uint)in->_inventoryCount <= in->_inventory.size()
		&& v->_script->_commonBuffer.size() == COMMON_BUFFER_SIZE;
	for (int i = 0; ok && i < in->_inventoryCount; i++)
		ok = v->_actor->validObjId(in->_inventory[i]);
	if (!ok && !warned) {
		warned = true;
		warning("PTSagaProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)", room, scene);
	}
	return ok;
}

SagaEngine *game() {
	SagaEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

} // namespace

bool PTSagaProbe::available() {
	// Asked once as the engine comes up, before its parts exist: the engine is
	// enough then; once they exist, the layout must hold too.
	if (!pt_runningEngine("saga")) return false;
	SagaEngine *v = vm();
	return !v || layoutHolds(v);
}

bool PTSagaProbe::capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted) {
	SagaEngine *v = game();
	if (!v) return false;
	Interface *in = v->_interface;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_saga();

	// What Rif carries: the inventory's objects, in its order, by the game's ids,
	// named as the game names them (the rig's reading, saga_run.py's inventory).
	for (int i = 0; i < in->_inventoryCount; i++) {
		uint16 id = in->_inventory[i];
		const char *name = v->getObjectName(id);
		out.inventoryIds.push_back(id);
		out.inventory.push_back(name ? name : "");
	}

	// The player's turn: the game's own save rule (the main panel, out of the
	// opening) with the interface taking input and no one speaking.
	out.inCutscene = !v->canSaveGameStateCurrently() || !in->isActive() || v->_actor->isSpeaking();

	for (const auto &w : wanted) {
		if (w.second != "object" || w.first.size() < 2 || (w.first[0] != 'o' && w.first[0] != 'w')) continue;
		uint16 id = (uint16)atoi(w.first.c_str() + 1);
		if (!v->_actor->validObjId(id)) continue;
		ObjectData *o = v->_actor->getObj(id);
		out.vars.push_back({w.first, w.first[0] == 'o' ? (int)o->_spriteListResourceId : (int)o->_sceneNumber});
	}
	return true;
}

bool PTSagaProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	SagaEngine *v = game();
	if (!v) return false;
	const ByteArray &c = v->_script->_commonBuffer;
	vars.assign(c.size(), 0);
	for (uint n = 0; n + 1 < c.size(); n++) vars[n] = (int)(int16)READ_LE_UINT16(&c[n]);
	bits.resize(c.size() * 8);
	for (uint n = 0; n < bits.size(); n++) bits[n] = (c[n >> 3] >> (n & 7)) & 1;
	return true;
}
