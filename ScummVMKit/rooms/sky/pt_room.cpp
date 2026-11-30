/* PointyClicky: read-only current-room probe for the sky engine.
 *
 * Beneath a Steel Sky: script variable SCREEN (Logic::_scriptVariables[SCREEN]).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "sky/sky.h"
#include "sky/logic.h"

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

extern "C" int pt_room_sky(void) {
	if (!ptEngineIs("sky"))
		return -1;
	return (int)(Sky::Logic::_scriptVariables[Sky::SCREEN] & 0x7fffffff);
}
