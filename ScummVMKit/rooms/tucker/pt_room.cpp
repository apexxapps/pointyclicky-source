/* PointyClicky: read-only current-room probe for the tucker engine.
 *
 * Bud Tucker in Double Trouble: TuckerEngine::_location (enum Location, 1..).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "tucker/tucker.h"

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

namespace Tucker {
struct PtRoomProbe {
	static int location(const TuckerEngine *vm) { return (int)vm->_location; }
};
} // End of namespace Tucker

extern "C" int pt_room_tucker(void) {
	if (!ptEngineIs("tucker"))
		return -1;
	int loc = Tucker::PtRoomProbe::location(static_cast<Tucker::TuckerEngine *>(g_engine));
	return loc > 0 ? loc : -1;
}
