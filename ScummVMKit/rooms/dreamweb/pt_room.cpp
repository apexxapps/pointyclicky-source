/* PointyClicky: read-only current-room probe for the dreamweb engine.
 *
 * DreamWeb: _vars._location (saved game variable).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "dreamweb/dreamweb.h"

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

namespace DreamWeb {
struct PtRoomProbe {
	static int location(const DreamWebEngine *vm) { return vm->_vars._location; }
};
} // End of namespace DreamWeb

extern "C" int pt_room_dreamweb(void) {
	if (!ptEngineIs("dreamweb"))
		return -1;
	int loc = DreamWeb::PtRoomProbe::location(static_cast<DreamWeb::DreamWebEngine *>(g_engine));
	return loc == 255 ? -1 : loc;
}
