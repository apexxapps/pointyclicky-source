/* PointyClicky: read-only current-room probe for the cruise engine.
 *
 * Cruise for a Corpse: the current walk-mask file name (currentCtpName, one per room), as ptRoomHash.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "cruise/cruise.h"
#include "cruise/vars.h"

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

extern "C" int pt_room_cruise(void) {
	if (!ptEngineIs("cruise"))
		return -1;
	char name[sizeof(Cruise::currentCtpName) + 1];
	uint i = 0;
	for (; i < sizeof(Cruise::currentCtpName) && Cruise::currentCtpName[i]; ++i)
		name[i] = Cruise::currentCtpName[i];
	name[i] = 0;
	return ptRoomHash(name);
}
