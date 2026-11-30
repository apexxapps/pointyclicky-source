/* PointyClicky: read-only current-room probe for the bladerunner engine.
 *
 * Blade Runner: the scene id (Scene::getSceneId(), bladerunner/scene.h:82;
 * BladeRunnerEngine::_scene is public), global across the game's five acts.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "bladerunner/bladerunner.h"
#include "bladerunner/scene.h"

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

extern "C" int pt_room_bladerunner(void) {
	if (!ptEngineIs("bladerunner"))
		return -1;
	BladeRunner::BladeRunnerEngine *vm = static_cast<BladeRunner::BladeRunnerEngine *>(g_engine);
	if (!vm->_scene)
		return -1;
	int scene = vm->_scene->getSceneId();
	return scene >= 0 ? scene : -1;
}
