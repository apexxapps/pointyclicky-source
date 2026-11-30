/* PointyClicky: read-only current-room probe for the sword1 engine.
 *
 * Broken Sword 1: script variable SCREEN (Logic::_scriptVars[SCREEN]).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "sword1/sword1.h"
#include "sword1/logic.h"
#include "sword1/sworddefs.h"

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

extern "C" int pt_room_sword1(void) {
	if (!ptEngineIs("sword1"))
		return -1;
	return (int)(Sword1::Logic::_scriptVars[Sword1::SCREEN] & 0x7fffffff);
}
