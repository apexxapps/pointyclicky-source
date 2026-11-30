/* PointyClicky: read-only current-room probe for the agos engine.
 *
 * AGOS: the item id of the room the player item is in (_currentPlayer->parent).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "agos/agos.h"
#include "agos/intern.h"

namespace {

// True when the running engine's id is `id` (the caller checks this too;
// this keeps a stray call from casting g_engine to the wrong class).
bool ptEngineIs(const char *id) {
	if (!g_engine || !g_engine->getMetaEngine())
		return false;
	const char *name = g_engine->getMetaEngine()->getName();
	if (!name)
		return false;
	while (*id && *name == *id) {
		++id;
		++name;
	}
	return *id == 0 && *name == 0;
}

} // End of anonymous namespace

namespace AGOS {
struct PtRoomProbe {
	static int room(const AGOSEngine *vm) {
		const Item *player = vm->_currentPlayer;
		if (!player || player->parent == 0)
			return -1;
		return (int)player->parent;
	}
};
} // End of namespace AGOS

extern "C" int pt_room_agos(void) {
	if (!ptEngineIs("agos"))
		return -1;
	return AGOS::PtRoomProbe::room(static_cast<AGOS::AGOSEngine *>(g_engine));
}
