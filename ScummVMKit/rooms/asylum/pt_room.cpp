/* PointyClicky: read-only current-room probe for the asylum engine.
 *
 * Sanitarium: the chapter (1..13) of the scene loaded, WorldStats::chapter of
 * AsylumEngine::scene()->worldstats(), read through the engine's public
 * accessors. Each chapter is one scrolling world (its own SCN.0xx pack), so a
 * chapter is the room.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet (no scene, the main menu, a film, the title). Called every
 * ~2 s from the engine thread; cheap, no writes. See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "asylum/asylum.h"
#include "asylum/views/scene.h"
#include "asylum/resources/worldstats.h"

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

extern "C" int pt_room_asylum(void) {
	if (!ptEngineIs("asylum"))
		return -1;
	Asylum::AsylumEngine *vm = static_cast<Asylum::AsylumEngine *>(g_engine);
	Asylum::Scene *scene = vm->scene();
	if (!scene || vm->getEventHandler() != (Asylum::EventHandler *)scene)
		return -1;
	Asylum::WorldStats *ws = scene->worldstats();
	if (!ws || ws->chapter < Asylum::kChapter1)
		return -1;
	return (int)ws->chapter;
}
