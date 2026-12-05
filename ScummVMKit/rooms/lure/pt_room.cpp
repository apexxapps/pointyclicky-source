/* PointyClicky: read-only current-room probe for the lure engine.
 *
 * Lure of the Temptress: Room::roomNumber() of LureEngine::_room (1..; 999 is
 * the dummy number set while a room fades out).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "lure/lure.h"
#include "lure/room.h"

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

namespace Lure {
struct PtRoomProbe {
	static int room(const LureEngine *vm) { return vm->_room ? (int)vm->_room->roomNumber() : -1; }
};
} // End of namespace Lure

extern "C" int pt_room_lure(void) {
	if (!ptEngineIs("lure"))
		return -1;
	int room = Lure::PtRoomProbe::room(static_cast<Lure::LureEngine *>(g_engine));
	return (room > 0 && room != 999) ? room : -1;
}
