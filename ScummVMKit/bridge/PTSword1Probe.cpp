// PTSword1Probe.cpp — the hint reader for Broken Sword 1. See PTSword1Probe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/sword1, copies from the tree the library was
// built from, ScummVM 2026.4.0 with no patch to them) are compiled here with
// their members opened. A translation unit of its own: sword1's macros (UP,
// DOWN, LEFT, RIGHT) clash with other engines'. The story is one static array,
// Logic::_scriptVars (1179 uint32s: every flag, counter, the room and the
// pockets), so most of what's read needs no layout at all; `layoutHolds`
// checks the few members that do against the library's own code
// (SwordEngine::mouseIsActive, Control::isPanelShown), so a stale copy of the
// headers reads nothing rather than garbage. Reading never makes the engine do
// anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/str.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "sword1/sword1.h"
#include "sword1/logic.h"
#include "sword1/objectman.h"
#include "sword1/control.h"
#include "sword1/sworddefs.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <string>
#include "PTSword1Probe.h"

#include "PTRunningEngine.h"

namespace {

using namespace Sword1;

/// The running Broken Sword 1 engine, or null.
SwordEngine *engine() {
	if (!pt_runningEngine("sword1")) return nullptr;
	return static_cast<SwordEngine *>(g_engine);
}

/// The running game once its parts exist (the engine is up before them), or null.
SwordEngine *vm() {
	SwordEngine *e = engine();
	return e && e->_logic && e->_objectMan && e->_menu && e->_control ? e : nullptr;
}

/// The library's mouseIsActive reads MOUSE_STATUS from the array this file
/// reads, and its isPanelShown the member this file reads; the Logic the
/// engine made holds the engine's own ObjectMan (the members between line up).
bool layoutHolds(SwordEngine *e) {
	static bool warned = false;
	bool ok = e->mouseIsActive() == ((Logic::_scriptVars[MOUSE_STATUS] & 1) != 0)
		&& e->_control->isPanelShown() == e->_control->_panelShown
		&& e->_logic->_objMan == e->_objectMan;
	if (!ok && !warned) {
		warned = true;
		warning("PTSword1Probe: the engine's layout isn't what this build expects; reading nothing (mouse %d/%u panel %d/%d)",
			(int)e->mouseIsActive(), Logic::_scriptVars[MOUSE_STATUS], (int)e->_control->isPanelShown(), (int)e->_control->_panelShown);
	}
	return ok;
}

/// The items' names, numbered as the pockets (1-52): the designers' own
/// (Menu::_objectDefs in staticres.cpp, "// 3 BEER_TOWEL"), as the walkthrough
/// names them ("beer towel"). The game shows no names, only what George says
/// of each, so these are the words the book and NudgeAI use.
const char *const kItemNames[TOTAL_pockets + 1] = {
	"", "newspaper", "hazel wand", "beer towel", "hotel key", "ball", "statuette", "red nose",
	"polished chalice", "dollar bill", "photo", "flashlight", "fuse wire", "gem", "statuette paint",
	"stick", "excav key", "lab pass", "lifting keys", "manuscript", "match book", "suit material",
	"stick towel", "plaster", "pressure gauge", "railway ticket", "buzzer", "rosso card", "toilet key",
	"soap", "stone key", "chalice", "tissue", "toilet brush", "toilet chain", "towel", "tripod", "lens",
	"mirror", "towel cut", "bible", "tissue charred", "false key", "painted key", "keyring", "soap imp",
	"soap plas", "cog 1", "cog 2", "handle", "coin", "biro", "pipe"
};

} // namespace

bool PTSword1Probe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	SwordEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTSword1Probe::capture(PTScummProbe::State &out) {
	SwordEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	const uint32 *v = Logic::_scriptVars;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	// SCREEN: the section George is in, 1-99; 0 before the game starts (the opening video).
	int screen = (int)(v[SCREEN] & 0x7fffffff);
	out.room = screen > 0 ? screen : -1;

	// George's pockets, in item-number order, as the top bar lays them out.
	for (int n = 1; n <= TOTAL_pockets; n++) {
		if (!v[POCKET_1 + n - 1]) continue;
		out.inventory.push_back(kItemNames[n]);
		out.inventoryIds.push_back(n);
	}

	// The player's turn as the walkthrough's runthrough counts it: a human
	// pointer (MOUSE_STATUS bit 1) and no control panel. The end panel
	// (CP_THEEND) is the game won: the player's again, so the last step
	// (FINALE_OPTION_FLAG 4) is ticked as it comes up.
	bool panel = e->_control->_panelShown;
	bool won = panel && SwordEngine::_systemVars.controlPanelMode == CP_THEEND;
	out.inCutscene = !won && (panel || !(v[MOUSE_STATUS] & 1));
	out.vars.push_back({"paris", (int)v[PARIS_FLAG]});
	out.vars.push_back({"held", (int)v[OBJECT_HELD]});
	return true;
}

bool PTSword1Probe::rawVars(std::vector<int> &vars) {
	SwordEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	vars.assign(Logic::_scriptVars, Logic::_scriptVars + NUM_SCRIPT_VARS);
	return true;
}
