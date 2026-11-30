// PTSword2Probe.cpp — the hint reader for Broken Sword II. See PTSword2Probe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/sword2, copies from the tree the library was
// built from, ScummVM 2026.4.0 with no patch to them) are compiled here with
// their members opened. A translation unit of its own, like sword1's. The
// story is resource 1, the global variables (Logic::_scriptVars: every flag
// and counter, the location, what George and Nico carry), so most of what's
// read needs no layout at all; `layoutHolds` checks the members that do
// against the library's own code (Mouse::getMouseMode, Screen::getFadeStatus,
// Sword2Engine::canSaveGameStateCurrently), so a stale copy of the headers
// reads nothing rather than garbage. Reading never makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/savefile.h"
#include "common/str.h"
#include "common/system.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "sword2/sword2.h"
#include "sword2/defs.h"
#include "sword2/header.h"
#include "sword2/logic.h"
#include "sword2/mouse.h"
#include "sword2/resman.h"
#include "sword2/screen.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <string>
#include <zlib.h>
#include "PTSword2Probe.h"

#include "PTRunningEngine.h"

namespace {

using namespace Sword2;

const int kVars = 1345;          // resource 1: 5424 bytes, its 44-byte header and 1345 uint32s
const int kEnd = 831;            // 3 once Certain Death is clicked: the game is won (the last step's evidence)
const int kSaveVars = 256;       // in a save, unzipped: variable n at 256 + 4 n (probe.md)

/// The running Broken Sword II engine, or null.
Sword2Engine *engine() {
	if (!pt_runningEngine("sword2")) return nullptr;
	return static_cast<Sword2Engine *>(g_engine);
}

/// The running game once its parts exist (the engine is up before them; the
/// variables are resource 1, opened in Sword2Engine::run), or null.
Sword2Engine *vm() {
	Sword2Engine *e = engine();
	return e && e->_logic && e->_logic->_scriptVars && e->_mouse && e->_screen && e->_resman ? e : nullptr;
}

/// The library's getMouseMode and getFadeStatus read the members this file
/// reads; its canSaveGameStateCurrently reads DEAD from the array this file
/// reads, and the mouse and screen members, the way this file does.
bool layoutHolds(Sword2Engine *e) {
	static bool warned = false;
	Mouse *m = e->_mouse;
	bool canSave = !e->_logic->readVar(DEAD) && !m->_mouseStatus && m->_mouseMode != MOUSE_system_menu && !e->_screen->_fadeStatus;
	bool ok = m->getMouseMode() == (int)m->_mouseMode
		&& e->_screen->getFadeStatus() == e->_screen->_fadeStatus
		&& e->canSaveGameStateCurrently() == canSave;
	if (!ok && !warned) {
		warned = true;
		warning("PTSword2Probe: the engine's layout isn't what this build expects; reading nothing (mode %d/%d fade %d/%d save %d/%d)",
			m->getMouseMode(), (int)m->_mouseMode, (int)e->_screen->getFadeStatus(), (int)e->_screen->_fadeStatus,
			(int)e->canSaveGameStateCurrently(), (int)canSave);
	}
	return ok;
}

/// What the pockets hold, as menu_master (resource 44, script 0) builds the bar:
/// `if (v<var>) fnAddMenuObject(<icon>)`, or `== <equals>` where it tests a value.
/// George's list and Nico's; an item is held while any of its entries holds
/// (the Mayan stone is v322 == 1 for George, == 2 for Nico), as the walkthrough
/// reads it (walkthroughs/engine/sword2.py, is_held). Names as the walkthrough
/// gives them (game.json item_names), else the designers'.
struct Item { int icon; int var; int equals; const char *name; };
const Item kItems[] = {
	{48, 84, 0, "dog biscuits"},
	{49, 44, 0, "blade"},
	{51, 87, 0, "boat hook"},
	{58, 488, 0, "cross"},
	{59, 395, 0, "cylinder"},
	{60, 93, 0, "dart"},
	{66, 47, 0, "fetish"},
	{67, 490, 0, "fish"},
	{68, 285, 0, "cone"},
	{68, 91, 0, "cone"},
	{72, 190, 0, "worm"},
	{74, 493, 0, "inner tube"},
	{77, 495, 0, "key"},   // Nico
	{78, 223, 0, "label"},
	{80, 96, 0, "lipstick"},
	{82, 439, 0, "manacles"},
	{83, 496, 0, "marker"},
	{84, 441, 0, "masking tape"},
	{87, 302, 0, "mirror"},
	{92, 498, 0, "noose"},
	{93, 51, 0, "note"},
	{99, 500, 0, "plans"},
	{100, 53, 0, "pot"},
	{104, 406, 0, "rope"},
	{108, 326, 0, "small brass key"},
	{110, 103, 0, "bank statement"},
	{112, 322, 1, "Mayan stone"},
	{112, 322, 2, "Mayan stone"},   // Nico
	{113, 449, 0, "stone2"},   // Nico
	{114, 494, 0, "jaguar stone"},   // Nico
	{116, 507, 0, "panties"},
	{117, 505, 0, "theodolite"},
	{125, 89, 0, "bottle"},
	{127, 484, 0, "bun"},
	{128, 998, 0, "card"},   // Nico
	{129, 499, 0, "penny"},   // Nico
	{130, 489, 0, "dagger"},   // Nico
	{131, 94, 0, "flask"},
	{132, 491, 0, "hair clip"},   // Nico
	{133, 492, 0, "handbag"},   // Nico
	{134, 100, 0, "newspaper cutting"},
	{135, 823, 0, "pancake with syrup"},
	{136, 502, 0, "reed"},
	{137, 503, 0, "blowpipe"},
	{871, 121, 0, "coal"},
	{1372, 459, 0, "detonator"},
	{1507, 486, 0, "chocolate bar"},   // Nico
	{1508, 487, 0, "collar"},
	{1509, 483, 0, "binoclar"},   // Nico
	{1510, 497, 0, "net"},
	{1511, 501, 0, "quill"},
	{1512, 504, 0, "root"},
	{1513, 506, 0, "vine"},
	{2014, 1221, 0, "pancake"},
	{2015, 1222, 0, "syrup"},
	{2026, 1032, 0, "underpants"},   // Nico
	{2186, 764, 0, "reflecto"},
	{2426, 812, 0, "house key"},
	{2594, 880, 0, "ball"},
	{2888, 675, 0, "conch"},
	{2889, 932, 0, "net with the marker"},
	{2946, 1029, 0, "torch"},
	{3179, 1028, 0, "sunglasses"},   // Nico
	{3201, 914, 0, "ammunition belt"},   // Nico
	{3317, 347, 0, "fuel cylinder"},   // Nico
	{3384, 1154, 0, "feathers"},
};

/// The end, kept: after the credits fnResetGlobals wipes every variable and sets
/// DEAD (the restart screen). Taken while v831 is 3; reported instead of the
/// wiped ones until a game is loaded or started (DEAD clear, a location in play).
struct End { const void *engine = nullptr; std::vector<uint32> vars; };
End &end() { static End e; return e; }

/// The variables to report: the live ones, or the end's once the game has wiped them.
const uint32 *storyVars(Sword2Engine *e, bool &won) {
	const uint32 *live = (const uint32 *)e->_logic->_scriptVars;      // little-endian, as the engine's own READ_LE_UINT32
	End &k = end();
	if (k.engine != e) { k.engine = e; k.vars.clear(); }
	if (live[kEnd] == 3) {
		k.vars.assign(live, live + kVars);
		won = true;
		return live;
	}
	uint32 loc = live[LOCATION] & 0x7fffffff;
	if (!k.vars.empty() && (live[DEAD] || loc == 0 || loc >= 128)) {
		won = true;
		return k.vars.data();
	}
	k.vars.clear();
	won = false;
	return live;
}

bool held(const uint32 *v, const Item &it) {
	return it.equals ? v[it.var] == (uint32)it.equals : v[it.var] != 0;
}

/// The head of a save the conversation test reads: up to and including IN_SUBJECT.
const size_t kSaveHead = kSaveVars + 4 * (IN_SUBJECT + 1);

/// A save, unzipped, made inside a conversation: IN_SUBJECT (the subjects being
/// added for fnChoose) set. Its subject list isn't in the save, so the loaded
/// conversation opens resources by garbage ids.
bool midConversation(const byte *head, size_t n) {
	size_t at = kSaveVars + 4 * IN_SUBJECT;
	return n >= at + 4 && READ_LE_UINT32(head + at) != 0;
}

} // namespace

bool PTSword2Probe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	Sword2Engine *e = vm();
	return !e || layoutHolds(e);
}

bool PTSword2Probe::capture(PTScummProbe::State &out) {
	Sword2Engine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	bool won = false;
	const uint32 *v = storyVars(e, won);
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	// LOCATION: the screen manager's number (3 Oubier's study ...); 0 before the
	// game starts (the opening video), 128-132 the title screens: not in play.
	int loc = (int)(v[LOCATION] & 0x7fffffff);
	out.room = loc > 0 && loc < 128 ? loc : -1;

	// The pockets, in icon order (an item with two entries once).
	for (const Item &it : kItems) {
		if (!held(v, it) || (!out.inventoryIds.empty() && out.inventoryIds.back() == it.icon)) continue;
		out.inventory.push_back(it.name);
		out.inventoryIds.push_back(it.icon);
	}

	// The player's turn as the walkthrough's runthrough counts it: the human on
	// (fnAddHuman), no video, no conversation, nobody dead. The end is the game
	// won: the player's again, so the last step (v831 = 3) is ticked as it comes.
	Mouse *m = e->_mouse;
	out.inCutscene = !won && (m->_mouseStatus || e->_logic->_moviePlayer || m->_choosing || v[DEAD]);
	out.vars.push_back({"player", (int)v[PLAYER_ID]});     // 8 George, 90 Nico
	out.vars.push_back({"held", (int)v[OBJECT_HELD]});
	return true;
}

bool PTSword2Probe::rawVars(std::vector<int> &vars) {
	Sword2Engine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	bool won = false;
	const uint32 *v = storyVars(e, won);
	vars.assign(v, v + kVars);
	return true;
}

bool PTSword2Probe::inConversation() {
	Sword2Engine *e = vm();
	return e && (e->_mouse->_choosing || e->_logic->readVar(IN_SUBJECT) != 0);
}

bool PTSword2Probe::slotLoads(int slot) {
	Sword2Engine *e = vm();
	if (!e) return true;
	// Through the engine's own save manager: its paths are inside the app's chroot.
	Common::InSaveFile *f = g_system->getSavefileManager()->openForLoading(e->getSaveStateName(slot));
	if (!f) return true;
	byte head[kSaveHead];
	size_t n = f->read(head, sizeof(head));
	delete f;
	return !midConversation(head, n);
}

bool PTSword2Probe::saveFileLoads(const char *path) {
	gzFile f = gzopen(path, "rb");                 // (reads a file that isn't zipped as it is)
	if (!f) return true;
	byte head[kSaveHead];
	int n = gzread(f, head, sizeof(head));
	gzclose(f);
	return n <= 0 || !midConversation(head, (size_t)n);
}
