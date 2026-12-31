/* PointyClicky: read-only current-room probe for the lastexpress engine.
 *
 * The Last Express: where Cath (Robert Cath, the player) is on the train,
 * from his own position (Character::characterPosition of kCharacterCath, what
 * the game's logic asks with inComp, checkLoc and the like), as
 *
 *     car * 100 + location * 10 + compartment
 *
 * car 1..9 (the cars, kCarBaggageRear .. kCarVestibule), location 0 in the
 * corridor or a car's open space, 1 inside a compartment, 2 outside its window,
 * and compartment 1..8 when the position is one of the eight compartment
 * doors' (LogicManager::_doorPositions: 1-8 in the green car, A-H in the red),
 * else 0. So Cath's own compartment, A in the green car, is 311 and the green
 * car's corridor 300. The corridor's position runs along the car as he walks,
 * so it is left out: a walk up the corridor is one room.
 *
 * Returns -1 when no game of this engine is running or no game is under way
 * (the boot, the menu before a game is opened, the demo's start). Called every
 * ~2 s from the engine thread; cheap, no writes. See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "lastexpress/lastexpress.h"
#include "lastexpress/game/logic.h"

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

namespace LastExpress {
struct PtRoomProbe {
	static int room(LastExpressEngine *vm, const LogicManager *logic) {
		if (!logic->_trainData || !logic->_globals || !vm->_characters)
			return -1;
		if (logic->_activeNode <= 0 || logic->_activeNode >= logic->_numberOfScenes)
			return -1;
		const Position &pos = vm->_characters->characters[kCharacterCath].characterPosition;
		if (pos.car == kCarNone || pos.car > kCarVestibule || pos.location > 9)
			return -1;
		int compartment = 0;
		for (int i = 0; i < 8; i++)
			if (pos.position == logic->_doorPositions[i])
				compartment = i + 1;
		if (pos.location == 0)
			compartment = 0;
		return (int)pos.car * 100 + (int)pos.location * 10 + compartment;
	}
};
} // End of namespace LastExpress

extern "C" int pt_room_lastexpress(void) {
	if (!ptEngineIs("lastexpress"))
		return -1;
	LastExpress::LastExpressEngine *vm = static_cast<LastExpress::LastExpressEngine *>(g_engine);
	LastExpress::LogicManager *logic = vm->getLogicManager();
	if (!logic)
		return -1;
	return LastExpress::PtRoomProbe::room(vm, logic);
}
