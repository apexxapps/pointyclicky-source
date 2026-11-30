/* PointyClicky: read-only current-room probe for the saga engine.
 *
 * SAGA: ITE: Scene::currentSceneNumber(); IHNM: chapter * 1000 + scene. -1 during the intro.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "saga/saga.h"
#include "saga/scene.h"
#include "saga/detection.h"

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

extern "C" int pt_room_saga(void) {
	if (!ptEngineIs("saga"))
		return -1;
	Saga::SagaEngine *vm = static_cast<Saga::SagaEngine *>(g_engine);
	Saga::Scene *scene = vm->_scene;
	if (!scene || scene->isInIntro())
		return -1;
	int n = scene->currentSceneNumber();
	if (n <= 0 || n > 999)
		return -1;
	if (vm->getGameId() == Saga::GID_IHNM) {
		int chapter = scene->currentChapterNumber();
		if (chapter < 0 || chapter > 99)
			return -1;
		return chapter * 1000 + n;
	}
	return n;
}
