/* PointyClicky: read-only current-room probe for the groovie engine.
 *
 * Groovie (The 7th Guest, 11th Hour): the script's room variables: (var[0x8C] << 8) | var[0x8D] (11th Hour adds var[0x8E] as the low byte).
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "groovie/groovie.h"
#include "groovie/script.h"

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

namespace Groovie {
struct PtRoomProbe {
	static int room(const Script *script) {
		int a = script->_variables[0x8C];
		int b = script->_variables[0x8D];
		if (script->_version == kGroovieT11H) {
			int c = script->_variables[0x8E];
			if (a == 0 && b == 1 && c == 0)   // 11H: 8D is 1 at launch, before the first move
				return -1;
			return (a << 16) | (b << 8) | c;
		}
		if (a == 0 && b == 0)
			return -1;
		return (a << 8) | b;
	}
};
} // End of namespace Groovie

extern "C" int pt_room_groovie(void) {
	if (!ptEngineIs("groovie"))
		return -1;
	Groovie::GroovieEngine *vm = static_cast<Groovie::GroovieEngine *>(g_engine);
	if (!vm->_script)
		return -1;
	return Groovie::PtRoomProbe::room(vm->_script);
}
