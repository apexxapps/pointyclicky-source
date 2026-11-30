// PTDiscworldProbe.cpp — the hint reader for Discworld and Discworld II. See PTDiscworldProbe.h.
//
// The engine's headers (ScummVMKit/include/tinsel, copies from the tree the
// library was built from: ScummVM 2026.4.0 with tinsel_host_save.patch, which
// touches tinsel.h) are compiled here for TinselEngine's layout; everything
// else is the engine's own public calls: GetGlobal (pcode.cpp), GetSceneHandle
// (scene.cpp), ControlIsOn (events.cpp), Dialogs::inventoryPos. A translation
// unit of its own, like sword1's and sword2's (tinsel's headers clash with the
// other engines' macros). `layoutHolds` checks the members it reads against the
// library's own code (pt_room_tinsel, compiled into the library, and
// TinselEngine::canSaveGameStateCurrently), so a stale copy of the headers
// reads nothing rather than garbage. Reading never makes the engine do anything.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/str.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "tinsel/tinsel.h"
#include "tinsel/bmv.h"
#include "tinsel/cursor.h"
#include "tinsel/dialogs.h"
#include "tinsel/handle.h"
#pragma clang diagnostic pop

#include <string>
#include "PTDiscworldProbe.h"

#include "PTRunningEngine.h"

namespace Tinsel {
SCNHANDLE GetSceneHandle();     // scene.cpp
int GetGlobalCount();           // pcode.cpp
int32 GetGlobal(int g);
bool ControlIsOn();             // events.cpp
bool SaveRestoreIdle();         // saveload.cpp (tinsel_host_save.patch)
}

extern "C" int pt_room_tinsel(void);    // ScummVMKit/rooms/tinsel: ptRoomHash of the scene's file name

namespace {

using namespace Tinsel;

const int kAct = 281;           // Discworld's act (1-4); 5 once the custard tart's sunset plays: the game is won

/// Discworld's inventory objects that can be carried (objects.scn, as walkthroughs/engine/tinsel.py
/// reads it: 188-325 and the Pouch, 502; the conversation window's subjects, 327 on, aren't
/// carried). Named as the game names them when the pointer is on them.
struct Item { int id; const char *name; };
const Item kItems1[] = {
	{188, "Appointment Book"}, {189, "Appointment Book"}, {190, "Banana"}, {191, "Belt"}, {192, "Birthmark"},
	{193, "Blindfold"}, {194, "Bloomers"}, {195, "Bloomers"}, {196, "Bone"}, {197, "Bone"}, {198, "Book"},
	{199, "Bra"}, {200, "Broom"}, {201, "Broom Handle"}, {202, "Brush"}, {204, "Brush"}, {205, "Brush"},
	{206, "Bubble Bath"}, {207, "Butterfly"}, {208, "Butterfly Net"}, {209, "Butterfly Net"}, {210, "Cap"},
	{211, "Carpet"}, {212, "Coconut"}, {213, "Coins"}, {214, "Corn"}, {215, "Cornflour"}, {216, "Crank"},
	{217, "Custard Book"}, {218, "Custard Tart"}, {219, "Dinosaur"}, {220, "Doll"}, {221, "Donkey"},
	{222, "Donut"}, {223, "Dragon Book"}, {224, "Dragon Breath"}, {225, "Drumstick"}, {226, "Egg"}, {227, "Egg"},
	{228, "Eye of Offler"}, {229, "Feather"}, {230, "Fertiliser"}, {231, "Fireworks"}, {232, "Firecrackers"},
	{233, "Firecrackers"}, {234, "Frog"}, {235, "Frying Pan"}, {236, "Garbage Can"}, {238, "Glass"},
	{239, "Gold Banana"}, {240, "Hair Roller"}, {241, "Handshake"}, {242, "Hat"}, {243, "Hat"}, {244, "Imp"},
	{245, "Imp"}, {246, "Impstamatic"}, {247, "Impstamatic"}, {248, "Ink Blot"}, {249, "Ink Blot"}, {251, "Keg"},
	{252, "Key"}, {253, "Knife"}, {254, "Ladder"}, {255, "Lantern"}, {256, "Leash"}, {257, "Leeches"},
	{258, "M16"}, {260, "M16"}, {261, "Mallet"}, {262, "Matches"}, {263, "Mirror"}, {264, "Moustache"},
	{265, "Ladder"}, {266, "Nail"}, {267, "Note"}, {268, "Octopus"}, {269, "Coconut"}, {270, "Paper Bag"},
	{271, "Paper Bag"}, {272, "Parrot"}, {273, "Pass"}, {274, "Pickpocket"}, {275, "Picture"}, {276, "Picture"},
	{277, "Picture"}, {278, "Picture"}, {279, "Picture"}, {280, "Pot"}, {281, "Pot"}, {282, "Pot"}, {283, "Pot"},
	{284, "Pouch"}, {285, "Pouch"}, {286, "Prunes"}, {287, "Rat"}, {288, "Robe"}, {289, "Rosette"},
	{290, "Rubber Belt"}, {291, "Scissors"}, {292, "Screwdriver"}, {293, "Sheet"}, {294, "Skeleton Key"},
	{295, "Snake"}, {296, "Snake"}, {297, "Snake"}, {298, "Snake"}, {299, "Soot"}, {300, "Soot"},
	{301, "Spatula"}, {302, "Spell"}, {303, "Staff"}, {304, "Starch"}, {305, "String"}, {306, "Sword"},
	{307, "Sword"}, {308, "Tankard"}, {309, "Tankard"}, {310, "Tankard"}, {311, "Tankard"}, {312, "Tankard"},
	{313, "Tankard"}, {314, "Tomato"}, {315, "Tooth"}, {316, "Treasure"}, {317, "Treasure"}, {318, "Treasure"},
	{319, "Treasure"}, {320, "Trowel"}, {321, "Truth Potion"}, {322, "Whistle"}, {323, "Worm"}, {324, "Worm"},
	{325, "Worm"}, {502, "Pouch"},
};

/// Discworld II's (tinsel.py's items(): every inventory object the code ever puts in an
/// inventory, 197 the Ring and 65582 on; the conversation window's subjects, 65537-65581,
/// aren't carried). Named as the game names them when the pointer is on them.
const Item kItems2[] = {
	{197, "Ring"}, {65582, "Key"}, {65584, "Answer"}, {65585, "Rite of AshkEnte"}, {65586, "Babe"},
	{65587, "Fishing Rod"}, {65588, "Band"}, {65589, "Bandages"}, {65590, "Wooden Arm"},
	{65591, "Bandaged Wooden Arm"}, {65592, "Boomerang"}, {65593, "Beeswax"}, {65594, "Dribbly Beeswax"},
	{65595, "Bellows"}, {65596, "Stick"}, {65597, "Rope"}, {65598, "Boomerang"}, {65599, "Brick"},
	{65600, "Haunted Brick"}, {65601, "Brochure"}, {65602, "Candy Rock"}, {65603, "Scissors"},
	{65604, "Canteen"}, {65605, "Bladders"}, {65606, "Bladders"}, {65607, "Canteen"}, {65608, "Chilli"},
	{65609, "Pot"}, {65610, "Honey Pot"}, {65611, "Hooter"}, {65612, "Horse Suit"}, {65613, "Horse Suit"},
	{65614, "Glue"}, {65615, "Hooter"}, {65616, "Unicorn Suit"}, {65617, "Unicorn Suit"}, {65618, "Cork"},
	{65619, "Corn"}, {65620, "Tankard"}, {65621, "Corn"}, {65622, "Teeth"}, {65623, "Knife"}, {65624, "Hoops"},
	{65625, "Mallet"}, {65626, "Mallets"}, {65627, "Mallets"}, {65628, "Curtain"}, {65629, "Ink Well"},
	{65630, "Beeswax"}, {65631, "Rope"}, {65632, "String"}, {65633, "Candle"}, {65634, "Matches"},
	{65635, "Lit Candle"}, {65636, "Certificate"}, {65637, "Hour-glass"}, {65638, "Sugar Pot"},
	{65639, "Honey Pot"}, {65640, "Fishing Rod"}, {65641, "Tooth"}, {65642, "Dribbly Candles"},
	{65643, "Rooster"}, {65644, "Rooster"}, {65645, "Ectoplasm"}, {65646, "Bunny"}, {65647, "Pyjamas"},
	{65648, "Bunny"}, {65649, "Reel"}, {65650, "Reel"}, {65651, "Sugar"}, {65652, "Mouse"},
	{65653, "Genie Bottle"}, {65654, "Boots"}, {65655, "Genie Bottle"}, {65656, "Vile Smell"},
	{65657, "Glitter Dust"}, {65658, "Surfboard"}, {65659, "Surfboard"}, {65660, "Shark"},
	{65661, "Stuffed Fish"}, {65662, "Librarian"}, {65663, "Suffrajester"}, {65664, "Ice"}, {65665, "Imp"},
	{65666, "Camera"}, {65667, "Camera"}, {65668, "Incense"}, {65669, "Incense"}, {65670, "Ironing Board"},
	{65671, "Saw"}, {65672, "Jingle"}, {65673, "Ladder"}, {65674, "Book"}, {65675, "Tablet"}, {65676, "Magnet"},
	{65677, "Weight"}, {65678, "Pyramid"}, {65679, "Wire"}, {65680, "Ten Ton Weight"}, {65681, "Key"},
	{65682, "Rag"}, {65683, "Burning Rag"}, {65684, "Mirror"}, {65685, "Mirror"}, {65686, "Money Pouch"},
	{65687, "Mousie!!!"}, {65688, "Test tube"}, {65689, "Teeth"}, {65690, "Sticker"}, {65691, "Petticoat"},
	{65692, "Pick"}, {65693, "Picnic Basket"}, {65694, "Picnic Basket"}, {65695, "Picnic Basket"},
	{65696, "Ant Souls"}, {65697, "Plans"}, {65698, "Film"}, {65699, "Film"}, {65700, "Reaper"},
	{65702, "Robe"}, {65703, "Rotten Arm"}, {65704, "Rotten Arm"}, {65705, "Scythe"}, {65706, "Toy Cart"},
	{65707, "Film"}, {65708, "Snow Storms"}, {65709, "Stake"}, {65710, "Flamingo"}, {65711, "Test tube"},
	{65712, "Wading Bird"}, {65713, "Broom"},
};

/// What differs between the two games (walkthroughs/games/dw/probe.md, dw2/probe.md).
struct Layout {
	const char *gameId;
	int version;                // TinselVersion
	int globals;                // GetGlobalCount(): the scene file's globals chunk (dw2: GDATA's)
	const Item *items;
	size_t itemCount;
	int endVar, endValue;       // the game is won: its closing scenes count as the player's
};
const Layout kLayouts[] = {
	{"dw",  1, 388, kItems1, sizeof(kItems1) / sizeof(kItems1[0]), kAct, 5},  // the custard tart's sunset
	{"dw2", 2, 536, kItems2, sizeof(kItems2) / sizeof(kItems2[0]), 463, 1},  // "Sometime later." after the tower
};

/// The running game's layout (Discworld or Discworld II), or null.
const Layout *layout() {
	if (!pt_runningEngine("tinsel")) return nullptr;
	Common::String id = ConfMan.get("gameid");
	for (const Layout &l : kLayouts)
		if (id == l.gameId) return &l;
	return nullptr;
}

/// The running game once its parts exist (the engine is up before them; the
/// globals once the master script has been read), its layout in `l`, or null.
TinselEngine *vm(const Layout *&l) {
	l = layout();
	TinselEngine *e = l ? static_cast<TinselEngine *>(g_engine) : nullptr;
	if (!e || _vm != e || e->getVersion() != l->version) return nullptr;
	return e->_handle && e->_dialogs && e->_cursor && e->_bmv && GetGlobalCount() == l->globals ? e : nullptr;
}

/// FNV-1a over the lowercased name, & 0x7fffffff: rooms/tinsel's ptRoomHash.
int roomHash(const char *s) {
	if (!s || !*s) return -1;
	uint32 h = 2166136261u;
	for (; *s; ++s) {
		byte c = (byte)*s;
		if (c >= 'A' && c <= 'Z') c = (byte)(c + 32);
		h ^= c;
		h *= 16777619u;
	}
	return (int)(h & 0x7fffffffu);
}

/// The scene's place in INDEX (SCNHANDLE_SHIFT: 23, Discworld II's 25), or -1: none yet, or
/// Discworld's title screen (not a place you've been; Discworld II's title is a scene like
/// any other to the room adapter, so it is here too).
int sceneIndex(TinselEngine *e) {
	SCNHANDLE scene = GetSceneHandle();
	if (scene == 0 || (TinselVersion <= 1 && scene == e->_handle->GetDw1TitleSceneHandle())) return -1;
	int index = (int)(scene >> SCNHANDLE_SHIFT);
	return index > 0 && index < e->_handle->GetSceneCount() ? index : -1;
}

/// The library's own room probe reads the scene through _handle, and its
/// canSaveGameStateCurrently reads _cursor, _bmv and _dialogs, the way this
/// file does: the same answers, or this build's headers aren't the library's.
bool layoutHolds(TinselEngine *e) {
	static bool warned = false;
	int index = sceneIndex(e);
	int hash = index > 0 ? roomHash(e->_handle->GetSceneName(index).c_str()) : -1;
	bool canSave = e->_cursor->isCursorShown() && ControlIsOn() && !e->_bmv->MoviePlaying()
		&& !e->_dialogs->inventoryActive() && !e->_dialogs->menuActive() && SaveRestoreIdle();
	int libHash = pt_room_tinsel();
	bool libSave = static_cast<Engine *>(e)->canSaveGameStateCurrently(nullptr);     // (public on Engine)
	bool ok = hash == libHash && canSave == libSave;
	if (!ok && !warned) {
		warned = true;
		warning("PTDiscworldProbe: the engine's layout isn't what this build expects; reading nothing (room %d/%d save %d/%d)",
			hash, libHash, (int)canSave, (int)libSave);
	}
	return ok;
}

} // namespace

bool PTDiscworldProbe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	const Layout *l;
	TinselEngine *e = vm(l);
	if (!l) return false;
	return !e || layoutHolds(e);
}

bool PTDiscworldProbe::capture(PTScummProbe::State &out) {
	const Layout *l;
	TinselEngine *e = vm(l);
	if (!e || !layoutHolds(e)) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	// The room as the app has always known Discworld's: the hash of the scene's file
	// name, the room adapter's (rooms/tinsel), so journals and the published room maps
	// (content/maps/dw.json, dw2.json) keep their ids. The book carries the same numbers (books.py
	// maps the walkthrough's scene numbers through its probe table); the scene's place in
	// INDEX, the walkthrough's number, goes along as "scene".
	int scene = sceneIndex(e);
	out.room = scene > 0 ? roomHash(e->_handle->GetSceneName(scene).c_str()) : -1;

	// What's carried: the Luggage's inventory, Rincewind's, or in hand (what's
	// picked up comes straight into his hand and stays there until put away).
	// The conversation window's subjects are inventory objects too, but not carried.
	Dialogs *d = e->_dialogs;
	for (size_t i = 0; i < l->itemCount; i++) {
		const Item &it = l->items[i];
		if (d->inventoryPos(it.id) == INV_NOICON) continue;
		out.inventory.push_back(it.name);
		out.inventoryIds.push_back(it.id);
	}

	// The player's turn as the walkthrough's runthrough counts it: control on,
	// the pointer shown, no video, no menu (a conversation waiting for a click is
	// the player's). The end (Discworld: v281 = 5, the sunset after the custard tart;
	// Discworld II: v463 = 1, "Sometime later." after the tower) counts as the
	// player's too, so the last step ticks while the closing scenes play; the
	// restart after the credits sets it back, and the journal keeps what it ticked
	// (a done step is never taken back).
	bool won = GetGlobal(l->endVar) == l->endValue;
	bool turn = ControlIsOn() && e->_cursor->isCursorShown() && !e->_bmv->MoviePlaying() && !d->menuActive();
	out.inCutscene = !won && !turn;
	out.vars.push_back({"scene", scene});
	if (l->version == 1) out.vars.push_back({"act", (int)GetGlobal(kAct)});
	out.vars.push_back({"held", d->whichItemHeld()});
	out.vars.push_back({"talking", d->isConvWindow() ? 1 : 0});
	return true;
}

bool PTDiscworldProbe::rawVars(std::vector<int> &vars) {
	const Layout *l;
	TinselEngine *e = vm(l);
	if (!e || !layoutHolds(e)) return false;
	vars.resize(l->globals);
	for (int i = 0; i < l->globals; i++) vars[i] = (int)GetGlobal(i);
	return true;
}
