// PTAgosProbe.cpp — the hint reader for AGOS (Simon the Sorcerer 1 and 2, The Feeble Files).
// See PTAgosProbe.h. The engine's members are read directly (the walkthrough
// rig's way, walkthroughs/rig/src/pt_rig_agos.h): its headers are compiled here
// with their members opened, so the engine's sources stay as they are.
//
// The class layout must match the library's: the headers in
// ScummVMKit/include/agos are copies from the patched tree the library was
// built from, ENABLE_AGOS2 is defined as build-lib.sh's engines.mk defines it,
// and `layoutHolds` compares a few members against the library's own
// accessors before anything is read (a mismatch reads nothing, never garbage).
//
// Reading never makes the engine do anything: strings come straight from the
// tables already in memory (getStringPtrByID would recycle the two buffers the
// engine itself hands out, and loads a text file for a string out of range:
// the rig's 65535 crash). The one write is the text hook below, which wraps
// the opcodes that print, notes what they printed, and runs the original.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

// ScummVM's headers are its own: their warnings are not this file's.
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"

// Everything agos.h pulls in, first, with the access keywords as they are.
#include "common/scummsys.h"
#include "common/system.h"
#include "common/config-manager.h"
#include "common/array.h"
#include "common/error.h"
#include "common/hashmap.h"
#include "common/keyboard.h"
#include "common/random.h"
#include "common/rect.h"
#include "common/stack.h"
#include "common/util.h"
#include "common/str.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "engines/advancedDetector.h"
#include "audio/mixer.h"
#include "backends/keymapper/action.h"
#include "backends/keymapper/keymapper.h"
#include "graphics/surface.h"

#include <deque>
#include <string>
#include <vector>
#include <cstring>

// engines.mk: DEFINES += -DENABLE_AGOS2 (build-lib.sh enables agos2 for Simon 2).
#ifndef ENABLE_AGOS2
#define ENABLE_AGOS2
#endif
#define private public
#define protected public
#include "agos/agos.h"
#include "agos/intern.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTAgosProbe.h"

// base/main.cpp (base_main_engine_in_run.patch): the game's state exists only
// while engine->run() is on the stack.
#include "PTRunningEngine.h"

namespace {

using namespace AGOS;

// MARK: The engine

/// The running Simon 1 or 2 or The Feeble Files, or null.
AGOSEngine *simon() {
	if (!pt_runningEngine("agos")) return nullptr;
	AGOSEngine *e = static_cast<AGOSEngine *>(g_engine);
	int type = e->getGameType();
	return (type == GType_SIMON1 || type == GType_SIMON2 || type == GType_FF) ? e : nullptr;
}

bool feeble(AGOSEngine *e) { return e->getGameType() == GType_FF; }

/// The members this file reads sit where the library's own code finds them:
/// me() is _currentPlayer, readVariable(n) is _variableArray[n], findBox(id)
/// is in _hitAreas. Checked on every read (they are a few loads each);
/// false also while the game isn't set up yet (no player).
bool layoutHolds(AGOSEngine *e) {
	if (!e->_currentPlayer || !e->_itemArrayPtr || !e->_variableArray || e->_numVars < 2) return false;
	static bool warned = false;
	bool ok = e->me() == e->_currentPlayer
		&& (int16)e->readVariable(1) == e->_variableArray[1];
	if (ok) {
		for (uint i = 0; i < ARRAYSIZE(e->_hitAreas); i++) {
			HitArea *ha = &e->_hitAreas[i];
			if (!(ha->flags & kBFBoxInUse) || !ha->id) continue;
			HitArea *lib = e->findBox(ha->id);
			ok = lib >= e->_hitAreas && lib < e->_hitAreas + ARRAYSIZE(e->_hitAreas) && lib->id == ha->id;
			break;
		}
	}
	if (!ok && !warned) {
		warned = true;
		warning("PTAgosProbe: the engine's layout isn't what this build expects; reading nothing");
	}
	return ok;
}

Item *item(AGOSEngine *e, uint n) {
	return n < e->_itemArraySize ? e->_itemArrayPtr[n] : nullptr;
}

int itemNumber(AGOSEngine *e, Item *it) {
	for (uint i = 0; it && i < e->_itemArraySize; i++)
		if (e->_itemArrayPtr[i] == it) return (int)i;
	return -1;
}

/// A string already in memory: a global one, or a local one from the text
/// file loaded now. Never anything that would make the engine load or copy.
const char *text(AGOSEngine *e, uint id) {
	if (id == 0 || id == 0xFFFF || id == 0xFFFD) return nullptr;
	if (id >= 0x8000) {
		if (id < e->_stringIdLocalMin || id >= e->_stringIdLocalMax || !e->_localStringtable) return nullptr;
		return (const char *)e->_localStringtable[id - e->_stringIdLocalMin];
	}
	if (id >= e->_stringTabNum || !e->_stringTabPtr) return nullptr;
	return (const char *)e->_stringTabPtr[id];
}

std::string itemName(AGOSEngine *e, Item *it) {
	if (!it) return "";
	// findChildOfType, without its derefItem (which stops the game on a bad number).
	for (int pass = 0; pass < 2 && it; pass++) {
		Item *master = nullptr;
		for (Child *c = it->children; c; c = c->next) {
			if (c->type == kObjectType) {
				const char *p = text(e, ((SubObject *)c)->objectName);
				return p ? p : "";
			}
			if (c->type == 255) master = item(e, ((SubInherit *)c)->inMaster);
		}
		it = master;
	}
	return "";
}

// MARK: What the game prints

std::deque<std::string> &printed() { static std::deque<std::string> lines; return lines; }

void note(AGOSEngine *e, uint id) {
	const char *p = text(e, id);
	if (!p || !*p) return;
	std::string s(p);
	while (!s.empty() && (s.back() == ' ' || s.back() == '\n' || s.back() == '\r')) s.pop_back();
	// Nothing without a letter: a talk's menu prints each line's number on its own.
	bool words = false;
	for (char c : s) if (isalpha((unsigned char)c)) { words = true; break; }
	if (!words) return;
	printed().push_back(s);
	while (printed().size() > PTScummProbe::kRecentTextLines) printed().pop_front();
}

/// Wrappers for the opcodes that print (the same numbers in Simon 1 and 2):
/// each reads its arguments without consuming them, runs the original, then
/// notes the text (the original has made sure it's in memory by then).
template <class E>
struct TextHook : E {
	typedef void (E::*Proc)();
	static Proc *original() { static Proc procs[256]; return procs; }

	void speech() {         // 162: a line spoken (sprite, colour, string)
		const byte *at = this->_codePtr;
		this->getVarOrByte(); this->getVarOrByte(); uint id = this->getNextStringID();
		this->_codePtr = at;
		(this->*original()[162])();
		note(this, id);
	}
	void longText() {       // 179: a description or a reply (sprite, colour, long text slot)
		const byte *at = this->_codePtr;
		this->getVarOrByte(); this->getVarOrByte(); uint slot = this->getVarOrByte();
		this->_codePtr = at;
		uint id = slot < 40 ? this->_longText[slot] : 0;
		(this->*original()[179])();
		note(this, id);
	}
	void itemText() {       // 177: an item's description (sprite, colour, item)
		const byte *at = this->_codePtr;
		this->getVarOrByte(); this->getVarOrByte(); Item *it = this->getNextItemPtr();
		this->_codePtr = at;
		uint id = 0;
		for (Child *c = it ? it->children : nullptr; c; c = c->next)
			if (c->type == kObjectType) {
				SubObject *so = (SubObject *)c;
				if (so->objectFlags & kOFText) id = so->objectFlagValue[0];
				break;
			}
		(this->*original()[177])();
		note(this, id);
	}
	void message() {        // 63, 64: a string into the current window
		const byte *at = this->_codePtr;
		uint id = this->getNextStringID();
		this->_codePtr = at;
		(this->*original()[this->_opcode])();
		note(this, id);
	}
	void windowLong() {     // 70: a long text slot into the window (Simon 2's dialogue lines)
		const byte *at = this->_codePtr;
		uint slot = this->getVarOrByte();
		this->_codePtr = at;
		uint id = slot < 40 ? this->_longText[slot] : 0;
		(this->*original()[70])();
		note(this, id);
	}
};

/// Puts the wrappers into the game's opcode table, once per game (a new
/// session's engine points at the engine's own table again).
template <class E, class Entry>
void hookText(E *e, const Entry *&opcodes) {
	static Entry table[256];
	if (!opcodes || opcodes == table) return;
	typedef TextHook<E> H;
	int n = e->_numOpcodes < 256 ? e->_numOpcodes : 256;
	if (n <= 179) return;
	for (int i = 0; i < n; i++) { table[i] = opcodes[i]; H::original()[i] = opcodes[i].proc; }
	table[162].proc = static_cast<typename H::Proc>(&H::speech);
	table[179].proc = static_cast<typename H::Proc>(&H::longText);
	table[177].proc = static_cast<typename H::Proc>(&H::itemText);
	table[63].proc = static_cast<typename H::Proc>(&H::message);
	table[64].proc = static_cast<typename H::Proc>(&H::message);
	table[70].proc = static_cast<typename H::Proc>(&H::windowLong);
	printed().clear();
	opcodes = table;
}

void hook(AGOSEngine *e) {
	if (feeble(e)) {
		// The Feeble Files prints with the same opcode numbers (162, 177, 179, 63, 64, 70: a talk's lines).
		AGOSEngine_Feeble *f = static_cast<AGOSEngine_Feeble *>(e);
		hookText(f, f->_opcodesFeeble);
	} else if (e->getGameType() == GType_SIMON2) {
		AGOSEngine_Simon2 *s = static_cast<AGOSEngine_Simon2 *>(e);
		hookText(s, s->_opcodesSimon2);
	} else {
		AGOSEngine_Simon1 *s = static_cast<AGOSEngine_Simon1 *>(e);
		hookText(s, s->_opcodesSimon1);
	}
}

// MARK: The verb line

const char *const kVerbs[] = { "Walk to", "Look at", "Open", "Move", "Consume", "Pick up", "Close", "Use", "Talk to", "Remove", "Wear", "Give" };
// The Feeble Files: the pointer is the verb (AGOSEngine_Feeble::setVerb), 5 a thing held for the Double Action.
const char *const kFeebleVerbs[] = { "Walk to", "Look at", "Pick up", "Use", "Use", "Use" };
const unsigned char kSimon2Verbs[9] = { 0, 1, 5, 11, 8, 7, 10, 3, 2 };   // verb.cpp's convertVerbID

std::string verbLine(AGOSEngine *e) {
	HitArea *on = e->_lastNameOn;
	if (!on || !(on->flags & kBFBoxInUse)) return "";
	std::string thing;
	if (on->flags & kBFTextBox) {
		uint n = on->flags / 256;
		if (n < 40) { const char *p = text(e, e->_shortText[n]); if (p) thing = p; }
	} else {
		thing = itemName(e, on->itemPtr);
	}
	if (thing.empty()) return "";
	if (feeble(e)) {
		uint c = e->_mouseCursor;
		return std::string(c < ARRAYSIZE(kFeebleVerbs) ? kFeebleVerbs[c] : kFeebleVerbs[0]) + " " + thing;
	}
	uint v = e->_verbHitArea >= 101 ? e->_verbHitArea - 101 : 0;
	if (e->getGameType() == GType_SIMON2) v = v < 9 ? kSimon2Verbs[v] : 0;
	return std::string(v < ARRAYSIZE(kVerbs) ? kVerbs[v] : kVerbs[0]) + " " + thing;
}

} // namespace

// MARK: - The reader

bool PTAgosProbe::available() {
	AGOSEngine *e = simon();
	return e && layoutHolds(e);
}

bool PTAgosProbe::capture(PTScummProbe::State &out) {
	AGOSEngine *e = simon();
	if (!e || !layoutHolds(e)) return false;
	hook(e);
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	Item *me = e->_currentPlayer;
	Item *room = item(e, me->parent);
	out.room = me->parent ? (int)me->parent : -1;
	out.roomName = itemName(e, room);

	// The pockets: the player's children, in the game's order.
	int guard = 0;
	for (Item *it = item(e, me->child); it && guard < 256; it = item(e, it->next), guard++) {
		out.inventory.push_back(itemName(e, it));
		out.inventoryIds.push_back(itemNumber(e, it));
	}

	// The room's things: hit areas in the picture (above the interface at
	// y 134), named by the room (a text box) or by the item. Simon 2's rooms
	// scroll: their boxes are in room coordinates, eight pixels a step. The
	// Feeble Files has no interface below the picture (640 x 480, scrolling both
	// ways in pixels); its pockets are in the Oracle, read from the player's
	// children like everyone's, and the Oracle's own boxes (Bit 99) aren't the room.
	const bool ff = feeble(e);
	int scroll = e->getGameType() == GType_SIMON2 ? e->_scrollX * 8 : ff ? e->_scrollX : 0;
	int scrollY = ff ? e->_scrollY : 0;
	const bool oracle = ff && e->getBitFlag(99);
	for (uint i = 0; i < ARRAYSIZE(e->_hitAreas); i++) {
		HitArea *ha = &e->_hitAreas[i];
		if (!(ha->flags & kBFBoxInUse) || (ha->flags & kBFBoxDead)) continue;
		if (ff ? (oracle || ha->id == 0 || (ha->flags & kBFHyperBox) || (ha->id >= 50 && ha->id < 58)) : ha->y >= 134) continue;
		PTScummProbe::Object o = {};
		if (ha->flags & kBFTextBox) {
			uint n = ha->flags / 256;
			const char *p = n < 40 ? text(e, e->_shortText[n]) : nullptr;
			if (!p) continue;
			o.name = p;
			o.id = 1000 + ha->id;            // a room's text box has no item number
		} else if (ha->itemPtr) {
			if (ha->itemPtr->parent && item(e, ha->itemPtr->parent) == me) continue;
			o.name = itemName(e, ha->itemPtr);
			o.id = itemNumber(e, ha->itemPtr);
			o.state = ha->itemPtr->state;
		}
		if (o.name.empty()) continue;
		o.hasRect = true;
		o.x = (int)ha->x - scroll; o.y = (int)ha->y - scrollY; o.w = ha->width; o.h = ha->height;
		out.objects.push_back(o);
	}

	out.recentText.assign(printed().begin(), printed().end());
	out.sentence = verbLine(e);
	// Not in control while the game hides the pointer: cutscenes, someone
	// speaking, a walk the game takes (what the runthrough waits on).
	out.inCutscene = e->_mouseHideCount != 0;
	out.vars.push_back({"mouseHidden", (int)e->_mouseHideCount});
	out.vars.push_back({"videoLockOut", (int)e->_videoLockOut});
	out.vars.push_back({"scrollX", (int)e->_scrollX});
	out.vars.push_back({"verb", (int)e->_verbHitArea});
	out.vars.push_back({"mouseX", (int)e->_mouse.x});
	out.vars.push_back({"mouseY", (int)e->_mouse.y});
	return true;
}

bool PTAgosProbe::sentence(std::string &out) {
	AGOSEngine *e = simon();
	if (!e || !layoutHolds(e)) return false;
	out = verbLine(e);
	return true;
}

bool PTAgosProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits,
                           std::vector<unsigned char> &states, std::vector<unsigned char> &owners) {
	AGOSEngine *e = simon();
	if (!e || !layoutHolds(e)) return false;
	vars.assign(e->_variableArray, e->_variableArray + e->_numVars);
	bits.clear(); states.clear(); owners.clear();
	for (uint b = 0; b < 256; b++) bits.push_back((e->_bitArray[b / 16] >> (b & 15)) & 1);
	for (uint b = 0; b < 256; b++) bits.push_back((e->_bitArrayTwo[b / 16] >> (b & 15)) & 1);
	// The Feeble Files' third bit array (B3_SET): b512-b767, as the walkthrough's reader numbers them.
	if (feeble(e))
		for (uint b = 0; b < 256; b++) bits.push_back((e->_bitArrayThree[b / 16] >> (b & 15)) & 1);
	auto byte = [](int v) { return (unsigned char)(v >= 0 && v <= 255 ? v : 255); };
	for (uint i = 0; i < e->_itemArraySize; i++) {
		Item *it = e->_itemArrayPtr[i];
		states.push_back(it ? byte(it->state) : 0);
		owners.push_back(it ? byte(it->parent) : 0);
	}
	return true;
}

bool PTAgosProbe::speechWait() {
	if (!pt_runningEngine("agos")) return false;
	AGOSEngine *e = static_cast<AGOSEngine *>(g_engine);
	int type = e->getGameType();
	if (type != GType_SIMON1 && type != GType_SIMON2 && type != GType_FF) return false;
	if (!layoutHolds(e)) return false;
	// waitForSync's own test for the right button (script.cpp).
	return e->_vgaWaitFor == 200 && (type == GType_FF || !e->getBitFlag(14));
}
