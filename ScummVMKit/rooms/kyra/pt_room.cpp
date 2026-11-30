/* PointyClicky: read-only current-room probe for the kyra engine.
 *
 * Kyra 1: KyraEngine_LoK::getScene(); Kyra 2/3: KyraEngine_v2::_currentScene. LoL/EoB: -1.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "kyra/kyra_v1.h"
#include "kyra/engine/kyra_lok.h"
#include "kyra/engine/kyra_v2.h"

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

namespace Kyra {
struct PtRoomProbe {
	static int scene(const KyraEngine_v2 *vm) { return vm->_currentScene; }
};
} // End of namespace Kyra

extern "C" int pt_room_kyra(void) {
	if (!ptEngineIs("kyra"))
		return -1;
	Kyra::KyraEngine_v1 *vm = static_cast<Kyra::KyraEngine_v1 *>(g_engine);
	int scene;
	switch (vm->game()) {
	case Kyra::GI_KYRA1:
		scene = static_cast<Kyra::KyraEngine_LoK *>(vm)->getScene();
		break;
	case Kyra::GI_KYRA2:
	case Kyra::GI_KYRA3:
		scene = Kyra::PtRoomProbe::scene(static_cast<Kyra::KyraEngine_v2 *>(vm));
		break;
	default:
		return -1;
	}
	if (scene < 0 || scene >= 0xFFFF)
		return -1;
	return scene;
}
