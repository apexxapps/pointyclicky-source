/* PointyClicky: read-only current-room probe for the drascula engine.
 *
 * Drascula: currentChapter * 1000 + _roomNumber (rooms are reused across chapters).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "drascula/drascula.h"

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

extern "C" int pt_room_drascula(void) {
	if (!ptEngineIs("drascula"))
		return -1;
	Drascula::DrasculaEngine *vm = static_cast<Drascula::DrasculaEngine *>(g_engine);
	int chapter = vm->currentChapter;
	int room = vm->_roomNumber;
	if (chapter < 1 || chapter > 99 || room < 0 || room > 999)
		return -1;
	return chapter * 1000 + room;
}
