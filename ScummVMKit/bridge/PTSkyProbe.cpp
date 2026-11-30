// PTSkyProbe.cpp — the hint reader for Beneath a Steel Sky. See PTSkyProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/sky, copies from the tree the library was built
// from, ScummVM 2026.4.0 with no patch to them) are compiled here with their
// members opened. The story is one static array, Logic::_scriptVariables (838
// uint32s: every flag, counter, the room and the pockets), so most of what's
// read needs no layout at all; `layoutHolds` checks the few members that do:
// the Logic the engine made holds the engine's own Control and Mouse (the
// members between line up), so a stale copy of the headers reads nothing
// rather than garbage. Reading never makes the engine do anything (the rig's
// speech hooks are the rig's only).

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
#include "sky/sky.h"
#include "sky/logic.h"
#include "sky/control.h"
#include "sky/compact.h"
#include "sky/struc.h"
#include "sky/skydefs.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <algorithm>
#include <string>
#include "PTSkyProbe.h"

#include "PTRunningEngine.h"

namespace {

using namespace Sky;

/// Foster's pockets, o0-o29 (the list from Var[FIRST_ICON] / 4 = 69), and
/// LINC-space's finds and icons, k0-k29, a0-a29, g0-g29 (one list per card):
/// a step's `holds: [n]` is n in any of them (walkthroughs/games/sky/probe.md).
const int kPockets = 69, kPocketsEnd = 99;
const int kLinc = 512, kLincEnd = 602;

/// The ending's screen (the last step's `visited_room`; the credits follow): the game won.
const int kEndScreen = 85;

/// Foster's compact.
const uint32 kFoster = 3;

/// The names the game shows (each thing's cursorText), by text number,
/// decoded from sky.dsk by the walkthrough reader (walkthroughs/engine/sky.py:
/// every compact's cursorText). The engine would decode them by loading text
/// into its own buffer; a table reads nothing.
struct Text { unsigned n; const char *name; };
const Text kTexts[] = {
	{1, "Foster"}, {3, "Joey"}, {4, "Man"}, {5, "Metal bar"}, {6, "Circuit board"}, {8, "Wrench"},
	{9, "ID Card"}, {10, "Dark glasses"}, {16, "I had to INSPECT it."}, {49, "Cable"}, {50, "Slot"},
	{51, "Terminal"}, {52, "Sign"}, {53, "Guard"}, {54, "Woman"}, {56, "Interface"}, {57, "Monitor"},
	{59, "Robot"}, {60, "Window"}, {65, "Button"}, {66, "Light bulb"}, {67, "Switch"}, {68, "LINC card"},
	{137, "Putty"}, {138, "Scanner"}, {139, "Elevator door"}, {163, "Magazine"}, {173, "Video cassette"},
	{180, "Secateurs"}, {181, "Door"}, {182, "Console"}, {189, "Ticket"}, {191, "Anchor"}, {193, "Cat food"},
	{195, "Cat"}, {198, "Dog biscuits"}, {200, "Glass"}, {201, "Wooden lid"}, {320, "Grappling hook"},
	{466, "Junk"}, {4146, "Press"}, {4147, "Stairs"}, {4148, "Door"}, {4151, "Notice"}, {4176, "Sign"},
	{4186, "Display panel"}, {4196, "Notice"}, {4197, "Postcard"}, {4198, "Lathe"}, {4200, "Screen"},
	{4214, "Laser"}, {4218, "Camera"}, {4219, "Lock"}, {4220, "Corpse"}, {4221, "Furnace"}, {4295, "Rung"},
	{4426, "Transporter"}, {4546, "Junk"}, {8251, "Notice"}, {8252, "Wreckage"}, {8254, "Locker"},
	{8255, "Cogs"}, {8371, "Console"}, {8372, "Gangway"}, {8373, "WD40"},
	{8377, "It might be OLD, but my coat is COOL!"}, {8380, "Key"}, {8381, "Sensors"}, {8382, "Fuse box"},
	{8394, "Control panel"}, {8908, "Chair"}, {9218, "Window"}, {9259, "Reactor core"}, {9282, "Robot chassis"},
	{9288, "Screen"}, {9290, "Rusty old machine"}, {9295, "Huge metal door"}, {12659, "Shrub"},
	{12665, "Armchair"}, {12668, "Machine"}, {12669, "Bookcase"}, {12677, "VCR"}, {12680, "Painting"},
	{12694, "Burke"}, {12703, "Locker"}, {12731, "Bed"}, {12734, "Pillow"}, {12738, "Aquarium"},
	{12741, "Poster"}, {12744, "Picture"}, {12746, "Certificate"}, {12749, "Cabinet"}, {12752, "Chair"},
	{12755, "Sculpture"}, {12757, "Container"}, {12763, "Wreckage"}, {12767, "Mural"}, {12769, "Globe"},
	{12772, "Pigeon holes"}, {12775, "Statue"}, {12778, "Chart"}, {12783, "Projector"}, {12784, "Leaflet"},
	{12785, "Plant"}, {12797, "Gas cylinder"}, {12798, "Helmet"}, {12799, "Scanner"}, {16457, "Boy"},
	{16552, "Socket"}, {16604, "Rope"}, {16605, "Plank"}, {16607, "Bricks"}, {16614, "Dog"}, {16615, "Doorman"},
	{16616, "Gardener"}, {16619, "Barman"}, {16620, "Statue"}, {16623, "Button"}, {16624, "Plant"},
	{16640, "Lock"}, {16646, "Rusty machine"}, {16647, "Map"}, {16648, "Brickwork"}, {16649, "Jukebox"},
	{16651, "Metal plate"}, {16653, "Band"}, {16659, "Packing case"}, {16660, "Box"}, {16661, "Grill"},
	{16677, "Sign"}, {16678, "VCR"}, {16679, "Sofa"}, {16681, "Locker"}, {16682, "Cabinet"}, {16683, "Trolley"},
	{16689, "Body"}, {16723, "Dummies"}, {16950, "Head"}, {17178, "Dog bowl"}, {17379, "Rack"},
	{17382, "Narrow passage"}, {17383, "Rubble"}, {17386, "Poster"}, {17438, "Hole"}, {20501, "Vein"},
	{20502, "Swelling"}, {20506, "Plaster"}, {20509, "Brick"}, {20511, "Grill"}, {20512, "Sensor device"},
	{20527, "Robot"}, {20534, "Cover"}, {20535, "Control unit"}, {20549, "Re-charging unit"},
	{20551, "Controls"}, {20567, "Tap"}, {20568, "Tank"}, {20569, "Cylindrical tank"},
	{20570, "Locking mechanism"}, {20571, "Hand panel"}, {20573, "Pipe support"}, {20574, "Spout"},
	{20575, "Orifice"}, {20577, "Spillage"}, {20629, "Huge tank"}, {20630, "Corpse"}, {20639, "Tongs"},
	{20654, "Monitors"}, {20682, "Pit"}, {20691, "Android"}, {20692, "Cabinet"}, {20695, "Computer"},
	{20828, "Rungs"}, {20892, "Knot"}, {20938, "Chair"}, {20939, "Overmann"}, {24577, "INFO"},
	{24578, "DISCONNECT"}, {24579, "OPEN"}, {24580, "PASSWORD"}, {24581, "DECRYPT"}, {24582, "DECOMPRESS"},
	{24583, "PHOENIX"}, {24584, "Carpet bag"}, {24585, "Magnifying glass"}, {24586, "Birthday surprise"},
	{24587, "Eyeball"}, {24588, "Crusader"}, {24589, "OSCILLATOR"}, {24591, "VIRUS"}, {24592, "Tuning fork"},
	{24593, "COMPRESSED DATA"}, {24594, "Bust"}, {24596, "Book"}, {24598, "Ball"}, {24599, "CHARON"},
	{24600, "BLIND"}, {24602, "PLAYBACK"}, {24603, "Password"}, {24604, "Crystal"}, {24605, "Helix"},
	{24607, "Well"}, {24629, "DOCUMENT"}, {24689, "DIVINE WRATH"}, {28673, "Exit"}, {28675, "Cupboard Door"},
	{28676, "Sandwich"}, {28677, "Wrench"}, {28685, "Lever"}, {28687, "Buttons"}, {28691, "Elevator"},
	{28692, "Hole"}, {28699, "Monitors"}, {28708, "Slot"}, {28709, "Stairway"}, {28710, "Security Officer"},
	{28717, "Elevator"}, {28752, "Restore game"}, {28756, "Panel"}, {28765, "Quit"}, {28766, "Restart"},
};

const char *textName(unsigned n) {
	for (const Text &t : kTexts) if (t.n == n) return t.name;
	return "";
}

/// The running Beneath a Steel Sky engine, or null.
SkyEngine *engine() {
	if (!pt_runningEngine("sky")) return nullptr;
	return static_cast<SkyEngine *>(g_engine);
}

/// The running game once its parts exist (the engine is up before them), or null.
SkyEngine *vm() {
	SkyEngine *e = engine();
	return e && e->_skyLogic && e->_skyControl && e->_skyMouse && e->_skyCompact && SkyEngine::_systemVars ? e : nullptr;
}

/// Compact `id`, bounds-checked as the engine's own lists are laid out, or null.
Compact *cpt(SkyEngine *e, uint32 id) {
	SkyCompact *c = e->_skyCompact;
	if (id == 0 || id == 0xFFFF || (id >> 12) >= c->_numDataLists || (id & 0xFFF) >= c->_dataListLen[id >> 12]) return nullptr;
	return c->_compacts[id >> 12][id & 0xFFF];
}

/// The Logic the engine made was handed the engine's own Control, Mouse and
/// compacts (SkyEngine::init: useControlInstance, the constructor's), and the
/// library's own lookup finds Foster where this file does.
bool layoutHolds(SkyEngine *e) {
	static bool warned = false;
	bool ok = e->_skyLogic->_skyControl == e->_skyControl && e->_skyLogic->_skyMouse == e->_skyMouse
		&& e->_skyLogic->_skyCompact == e->_skyCompact && e->_skyCompact->fetchCpt(kFoster) == cpt(e, kFoster);
	if (!ok && !warned) {
		warned = true;
		warning("PTSkyProbe: the engine's layout isn't what this build expects; reading nothing");
	}
	return ok;
}

} // namespace

bool PTSkyProbe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	SkyEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTSkyProbe::capture(PTScummProbe::State &out) {
	SkyEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	const uint32 *v = Logic::_scriptVariables;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	// SCREEN: the screen Foster is on (0-96; 101 a LINC terminal, 102 the screen
	// a death leaves). The intro plays on screens of its own: no room until it's over.
	bool pastIntro = SkyEngine::_systemVars->pastIntro;
	int screen = (int)(v[SCREEN] & 0x7fffffff);
	out.room = pastIntro ? screen : -1;

	// What Foster carries, pockets first, in list order.
	// LINC-space's lists hold its programs from the start (INFO, OPEN on every
	// card), so a name is listed once. (A compact the table doesn't name still
	// counts for `holds`; it just has no name.)
	for (int i : {kPockets, kLinc}) {
		for (int end = i == kPockets ? kPocketsEnd : kLincEnd; i < end; i++) {
			if (!v[i]) continue;
			out.inventoryIds.push_back((int)v[i]);
			Compact *c = cpt(e, v[i]);
			std::string name = c ? textName(c->cursorText) : "";
			if (!name.empty() && std::find(out.inventory.begin(), out.inventory.end(), name) == out.inventory.end())
				out.inventory.push_back(name);
		}
	}

	// The things the pointer can find on this screen, in the order the engine
	// tries them (Mouse::pointerEngine walks the mouse list, chained by 0xFFFF):
	// their boxes in screen pixels (the rooms don't scroll).
	uint32 list = v[MOUSE_LIST_NO];
	for (int guard = 0; guard < 20 && list; guard++) {
		const uint16 *ids = (const uint16 *)cpt(e, list);
		if (!ids) break;
		uint32 next = 0;
		for (int k = 0; k < 400; k++) {
			uint16 id = ids[k];
			if (id == 0) break;
			if (id == 0xFFFF) { next = ids[k + 1]; break; }
			Compact *c = cpt(e, id);
			if (!c || c->screen != v[SCREEN] || !(c->status & 16) || !c->cursorText) continue;
			PTScummProbe::Object o;
			o.id = id;
			o.name = textName(c->cursorText);
			o.hasRect = true;
			o.x = (int)c->xcood + (int16)c->mouseRelX - TOP_LEFT_X;
			o.y = (int)c->ycood + (int16)c->mouseRelY - TOP_LEFT_Y;
			o.w = c->mouseSizeX; o.h = c->mouseSizeY;
			o.state = 0;
			o.isActor = false;
			out.objects.push_back(o);
		}
		list = next;
	}

	// The player's turn as the walkthrough's runthrough counts it (sky_run.py
	// `control`): the pointer on and live (MOUSE_STATUS bits 2 and 4), not
	// stopped, no control panel. The ending's screen counts as the player's
	// (it is all cutscene), so the last step, reaching it, ticks as it plays.
	bool panel = e->_skyControl->isControlPanelOpen();
	bool turn = (v[MOUSE_STATUS] & 6) == 6 && !v[MOUSE_STOP] && !panel;
	out.inCutscene = !pastIntro || (!turn && screen != kEndScreen);
	out.vars.push_back({"held", (int)v[OBJECT_HELD]});
	return true;
}

bool PTSkyProbe::rawVars(std::vector<int> &vars) {
	SkyEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	vars.assign(Logic::_scriptVariables, Logic::_scriptVariables + NUM_SKY_SCRIPTVARS);
	return true;
}
