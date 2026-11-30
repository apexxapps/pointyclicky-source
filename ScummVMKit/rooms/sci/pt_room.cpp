/* PointyClicky: read-only current-room probe for the sci engine.
 *
 * SCI / SCI32: the room script number (global var 13, kGlobalVarNewRoomNo), via EngineState::currentRoomNumber().
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "sci/sci.h"
#include "sci/engine/state.h"
#include "sci/engine/vm.h"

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

extern "C" int pt_room_sci(void) {
	if (!ptEngineIs("sci"))
		return -1;
	Sci::SciEngine *sci = Sci::g_sci;
	if (!sci)
		return -1;
	Sci::EngineState *s = sci->getEngineState();
	if (!s || !s->variables[Sci::VAR_GLOBAL] || s->variablesMax[Sci::VAR_GLOBAL] <= Sci::kGlobalVarNewRoomNo)
		return -1;
	return (int)s->currentRoomNumber();
}
