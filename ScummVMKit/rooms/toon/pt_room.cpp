/* PointyClicky: read-only current-room probe for the toon engine.
 *
 * Toonstruck: State::_currentScene of ToonEngine::state() (the scene number,
 * 0..; -1 before a scene loads), read through the engine's public state().
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet (no state, the main menu). Called every ~2 s from the engine
 * thread; cheap, no writes. See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "toon/toon.h"
#include "toon/state.h"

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

extern "C" int pt_room_toon(void) {
	if (!ptEngineIs("toon"))
		return -1;
	Toon::State *state = static_cast<Toon::ToonEngine *>(g_engine)->state();
	if (!state || state->_inMenu)
		return -1;
	return state->_currentScene >= 0 ? (int)state->_currentScene : -1;
}
