// PTGroovieProbe.cpp — the hint reader for The 7th Guest. See PTGroovieProbe.h.
//
// The engine's headers (ScummVMKit/include/groovie, copies from the tree the
// library was built from, ScummVM 2026.4.0 with our patches) are compiled here
// with their members opened. `layoutHolds` checks what's read against the
// library's own code (the room adapter pt_room_groovie reads the same two
// variables), so a stale copy of the headers reads nothing rather than garbage.
// Reading never makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "groovie/groovie.h"
#include "groovie/script.h"
#include "groovie/graphics.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTGroovieProbe.h"
#include "PTRunningEngine.h"

extern "C" int pt_room_groovie(void);      // ScummVMKit/rooms/groovie: the library's own read of the room

namespace {

using namespace Groovie;

const int kVars = 0x400;

/// The running game once its script exists, The 7th Guest only, or null.
GroovieEngine *vm() {
	if (!pt_runningEngine("groovie")) return nullptr;
	GroovieEngine *v = static_cast<GroovieEngine *>(g_engine);
	return v->_script && v->_graphicsMan && v->_script->_version == kGroovieT7G ? v : nullptr;
}

/// The library's own read of the room agrees with this file's view of the variables.
bool layoutHolds(GroovieEngine *v) {
	static bool warned = false;
	const byte *var = v->_script->_variables;
	int mine = (var[0x8C] == 0 && var[0x8D] == 0) ? -1 : (var[0x8C] << 8 | var[0x8D]);
	int room = pt_room_groovie();
	bool ok = room == mine;
	if (!ok && !warned) {
		warned = true;
		warning("PTGroovieProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d)", room, mine);
	}
	return ok;
}

GroovieEngine *game() {
	GroovieEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

} // namespace

bool PTGroovieProbe::available() {
	// Asked once as the engine comes up, before its script exists: the engine (a
	// 7th Guest by its game id) is enough then; once it exists, the layout must hold.
	if (!pt_runningEngine("groovie") || ConfMan.get("gameid") != "t7g") return false;
	GroovieEngine *v = vm();
	return !v || layoutHolds(v);
}

bool PTGroovieProbe::capture(PTScummProbe::State &out) {
	GroovieEngine *v = game();
	if (!v) return false;
	Script *s = v->_script;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_groovie();
	// The player's turn: the script waits in an input loop, no film, no fade (the rig's `input`).
	out.inCutscene = !(s->_inputLoopAddress != 0 && s->_videoFile == nullptr && !v->_graphicsMan->isFading());
	return true;
}

bool PTGroovieProbe::rawVars(std::vector<int> &vars) {
	GroovieEngine *v = game();
	if (!v) return false;
	vars.assign(v->_script->_variables, v->_script->_variables + kVars);
	return true;
}
