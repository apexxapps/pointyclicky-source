/* PointyClicky: read-only current-room probe for the sword2 engine.
 *
 * Broken Sword 2: script variable LOCATION (Logic::readVar(LOCATION), as getLocationNum()).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "sword2/sword2.h"
#include "sword2/defs.h"
#include "sword2/header.h"
#include "sword2/logic.h"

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

extern "C" int pt_room_sword2(void) {
	if (!ptEngineIs("sword2"))
		return -1;
	Sword2::Sword2Engine *vm = static_cast<Sword2::Sword2Engine *>(g_engine);
	if (!vm->_logic || !vm->_logic->_scriptVars)
		return -1;
	// LOCATION is a global (unnamespaced) enum value in sword2/defs.h.
	uint32 loc = vm->_logic->readVar(LOCATION);
	if (loc == 0)
		return -1;
	return (int)(loc & 0x7fffffff);
}
