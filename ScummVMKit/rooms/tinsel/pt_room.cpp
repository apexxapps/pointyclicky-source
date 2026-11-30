/* PointyClicky: read-only current-room probe for the tinsel engine.
 *
 * Tinsel: the current scene's file name from the handle table (Handle::GetSceneName(GetSceneHandle() >> SCNHANDLE_SHIFT)), as ptRoomHash.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "tinsel/tinsel.h"
#include "tinsel/handle.h"
#include "tinsel/scene.h"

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

// ptRoomHash: the stable 31-bit id of a room known by name.
// FNV-1a 32-bit over the name's bytes with ASCII 'A'..'Z' lowercased
// (no other bytes change), then & 0x7fffffff. Empty name -> -1.
// The offline tools compute the same in Python:
//   h = 0x811c9dc5
//   for b in name_bytes: b = b + 32 if 65 <= b <= 90 else b; h = ((h ^ b) * 0x01000193) & 0xffffffff
//   return h & 0x7fffffff
int ptRoomHash(const char *s) {
	if (!s || !*s)
		return -1;
	uint32 h = 2166136261u;
	for (; *s; ++s) {
		byte c = (byte)*s;
		if (c >= 'A' && c <= 'Z')
			c = (byte)(c + 32);
		h ^= c;
		h *= 16777619u;
	}
	return (int)(h & 0x7fffffffu);
}

} // End of anonymous namespace

namespace Tinsel {
extern SCNHANDLE GetSceneHandle();
} // End of namespace Tinsel

extern "C" int pt_room_tinsel(void) {
	if (!ptEngineIs("tinsel"))
		return -1;
	using namespace Tinsel;
	if (!_vm || !_vm->_handle)
		return -1;
	SCNHANDLE scene = GetSceneHandle();
	if (scene == 0)
		return -1;
	// The DW1 title / menu scene isn't a place you've been.
	if (TinselVersion <= 1 && scene == _vm->_handle->GetDw1TitleSceneHandle())
		return -1;
	int index = (int)(scene >> SCNHANDLE_SHIFT);
	if (index <= 0 || index >= _vm->_handle->GetSceneCount())
		return -1;
	Common::String name = _vm->_handle->GetSceneName(index);
	return ptRoomHash(name.c_str());
}
