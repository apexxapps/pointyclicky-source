// PTSciProbe.cpp — the hint reader for Sierra's SCI games. See PTSciProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/sci, copies from the tree the library was built
// from, ScummVM 2026.4.0 with no patch to them) are compiled here with their
// members opened. ENABLE_SCI32 is defined as build-lib.sh's engines.mk defines
// it (sci32 is in ScummVMKit/engines.sh): it changes the engine's layout.
// `layoutHolds` checks what's read against the library's own code (the room
// adapter pt_room_sci, EngineState::initGlobals's script 0, the Kernel's own
// SegManager), so a stale copy of the headers reads nothing rather than
// garbage. Reading never makes the engine do anything: no kernel call, no
// send; every address is checked before the engine's lookups are asked, since
// theirs end the game on a bad one. The rig's hooks (rig/patches/sci.patch) are
// the rig's only.
//
// The generations, as far as this file is concerned: the globals are script
// 0's locals in every one; an object's properties are found by selector name
// through the engine's own lookupSelector (SCI0's in-script tables, SCI1.1's
// heap, SCI3's own layout); lists are the kernel's in every one. So nothing
// here asks which SCI is running. What does differ is the games: where each
// keeps its flags (the book's `probe` table says, flag by flag) and User's
// property for typing or clicking (`canInput` to SCI1, `input` from SCI1.1).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

// engines.mk: DEFINES += -DENABLE_SCI32 (build-lib.sh enables sci32).
#ifndef ENABLE_SCI32
#define ENABLE_SCI32
#endif

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/str.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "sci/sci.h"
#include "sci/engine/state.h"
#include "sci/engine/vm.h"
#include "sci/engine/kernel.h"
#include "sci/engine/selector.h"
#include "sci/engine/seg_manager.h"
#include "sci/engine/segment.h"
#include "sci/engine/script.h"
#include "sci/engine/object.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <algorithm>
#include <cstdlib>
#include <string>
#include "PTSciProbe.h"

#include "PTRunningEngine.h"

extern "C" int pt_room_sci(void);       // ScummVMKit/rooms/sci: the library's own read of the room

namespace {

using namespace Sci;

/// The running SCI engine, or null.
SciEngine *engine() {
	if (!pt_runningEngine("sci")) return nullptr;
	return g_sci;
}

/// The running game once its globals exist (the engine is up before script 0
/// is loaded), or null.
SciEngine *vm() {
	SciEngine *e = engine();
	if (!e || !e->getEngineState() || !e->getKernel()) return nullptr;
	EngineState *s = e->getEngineState();
	return s->_segMan && s->variables[VAR_GLOBAL] && s->variablesMax[VAR_GLOBAL] > kGlobalVarNewRoomNo ? e : nullptr;
}

/// The library's own reads agree with this file's: the Kernel was made with
/// the state's SegManager, the globals are script 0's locals (initGlobals) and
/// the room adapter's room is global 13.
bool layoutHolds(SciEngine *e) {
	static bool warned = false;
	EngineState *s = e->getEngineState();
	Script *zero = s->_segMan->getScriptIfLoaded(s->_segMan->getScriptSegment(0));
	bool ok = e->getKernel()->_segMan == s->_segMan
		&& zero && zero->getLocalsBegin() == s->variables[VAR_GLOBAL] && (int)zero->getLocalsCount() == s->variablesMax[VAR_GLOBAL]
		&& pt_room_sci() == (int)s->variables[VAR_GLOBAL][kGlobalVarNewRoomNo].toUint16();
	if (!ok && !warned) {
		warned = true;
		warning("PTSciProbe: the engine's layout isn't what this build expects; reading nothing (script 0 %d, globals %d, room %d)",
			zero ? (int)zero->getLocalsCount() : -1, s->variablesMax[VAR_GLOBAL], pt_room_sci());
	}
	return ok;
}

struct Game {
	EngineState *s;
	SegManager *seg;
	Kernel *kernel;

	reg_t global(int i) const {
		return i >= 0 && i < s->variablesMax[VAR_GLOBAL] ? s->variables[VAR_GLOBAL][i] : NULL_REG;
	}

	bool isObject(reg_t r) const { return r.getSegment() && seg->isObject(r); }

	/// An object's property by its selector's name; false when it has none.
	bool property(reg_t obj, const char *name, reg_t &out) const {
		if (!isObject(obj)) return false;
		int id = kernel->findSelector(name);
		if (id < 0) return false;
		ObjVarRef ref;
		if (lookupSelector(seg, obj, id, &ref, nullptr) != kSelectorVariable) return false;
		reg_t *p = ref.getPointer(seg);
		if (!p) return false;
		out = *p;
		return true;
	}

	/// A property that is a number; `otherwise` when the object hasn't got it.
	int number(reg_t obj, const char *name, int otherwise) const {
		reg_t r;
		return property(obj, name, r) && r.isNumber() ? r.toSint16() : otherwise;
	}

	/// A collection's members (a Collect's `elements`, a kernel list), in order.
	std::vector<reg_t> members(reg_t collection) const {
		std::vector<reg_t> out;
		reg_t el;
		if (!property(collection, "elements", el) || seg->getSegmentType(el.getSegment()) != SEG_TYPE_LISTS) return out;
		ListTable *lists = (ListTable *)seg->getSegmentObj(el.getSegment());
		if (!lists || !lists->isValidEntry(el.getOffset())) return out;
		reg_t n = (*lists)[el.getOffset()].first;
		for (int guard = 0; !n.isNull() && guard < 2000; guard++) {
			if (seg->getSegmentType(n.getSegment()) != SEG_TYPE_NODES) break;
			Node *node = seg->lookupNode(n, false);
			if (!node) break;
			out.push_back(node->value);
			n = node->succ;
		}
		return out;
	}

	/// A script's locals, or null while it isn't loaded.
	reg_t *locals(int script, int &count) const {
		Script *scr = seg->getScriptIfLoaded(seg->getScriptSegment(script));
		count = scr ? (int)scr->getLocalsCount() : 0;
		return scr ? scr->getLocalsBegin() : nullptr;
	}

	/// Element i of a Flags object's words; false when anything on the way isn't
	/// what it should be. The game's own test: says where its `array` leads:
	/// - SCI2 (Leisure Suit Larry 6's gameFlags): an IntArray, whose `data` is a
	///   kernel array of 16-bit words;
	/// - SCI1.1 (EcoQuest II's flags of the region Adam is in): the game's dynamic
	///   memory itself (kernel Memory), word i at `array` + 2i as Memory's peek
	///   reads it, up to the object's `size` in flags.
	bool flagWord(reg_t flags, long i, reg_t &out) const {
		reg_t arr, data;
		if (i < 0 || !property(flags, "array", arr) || !arr.getSegment()) return false;
		if (seg->getSegmentType(arr.getSegment()) == SEG_TYPE_DYNMEM) {
			const DynMem *mem = (const DynMem *)seg->getSegmentObj(arr.getSegment());
			if (!mem || !mem->_buf || i >= (number(flags, "size", 0) + 15) / 16) return false;
			uint32 at = arr.getOffset() + 2 * (uint32)i;
			if (at + 2 > mem->_size) return false;
			out = make_reg(0, g_sci->isBE() ? READ_BE_UINT16(mem->_buf + at) : READ_LE_UINT16(mem->_buf + at));
			return true;
		}
		if (!property(arr, "data", data)) return false;
		if (!data.getSegment() || seg->getSegmentType(data.getSegment()) != SEG_TYPE_ARRAY) return false;
		ArrayTable *arrays = (ArrayTable *)seg->getSegmentObj(data.getSegment());
		if (!arrays || !arrays->isValidEntry(data.getOffset())) return false;
		const SciArray &a = (*arrays)[data.getOffset()];
		if (i >= (long)a._size || !a._data || (a._type != kArrayTypeInt16 && a._type != kArrayTypeID)) return false;
		out = ((const reg_t *)a._data)[i];
		return true;
	}

	/// A `Wanted` value ("g134&2048", "l710.0", "g137@30&32768", "g150@2&64"): false when it
	/// can't be read (not written that way, out of range, a script not loaded,
	/// not a number).
	bool read(const std::string &spec, int &out) const {
		if (spec.size() < 2 || (spec[0] != 'g' && spec[0] != 'l')) return false;
		const char *p = spec.c_str() + 1;
		char *end = nullptr;
		long a = strtol(p, &end, 10);
		if (end == p || a < 0) return false;
		reg_t r;
		if (spec[0] == 'g') {
			if (a >= s->variablesMax[VAR_GLOBAL]) return false;
			r = s->variables[VAR_GLOBAL][a];
			if (*end == '@') {
				// (a word of the Flags object the global holds: "g137@30&32768")
				p = end + 1;
				long i = strtol(p, &end, 10);
				if (end == p || *end != '&' || !flagWord(r, i, r)) return false;
			}
		} else {
			if (*end != '.') return false;
			p = end + 1;
			long n = strtol(p, &end, 10);
			int count = 0;
			reg_t *l = locals((int)a, count);
			if (end == p || !l || n < 0 || n >= count) return false;
			r = l[n];
		}
		if (!r.isNumber()) return false;
		if (*end == '&') {
			p = end + 1;
			long mask = strtol(p, &end, 10);
			if (end == p || *end) return false;
			out = (r.toUint16() & (uint16)mask) ? 1 : 0;
			return true;
		}
		if (*end) return false;
		out = r.toSint16();
		return true;
	}
};

bool game(Game &g) {
	SciEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	g.s = e->getEngineState();
	g.seg = g.s->_segMan;
	g.kernel = e->getKernel();
	return true;
}

/// The numbers of a "#<n>[,#<m>]" (the book's "owner" where items are owned by
/// numbers of their own: Leisure Suit Larry 6's "#-2", Leisure Suit Larry 5's
/// "#23,#24", one per hero); empty for any other form.
std::vector<int> ownerNumbers(const PTSciProbe::Wanted &wanted) {
	std::vector<int> out;
	for (const auto &kv : wanted) {
		if (kv.first != "owner" || kv.second.empty() || kv.second[0] != '#') continue;
		for (const char *p = kv.second.c_str(); *p == '#'; ) {
			char *end = nullptr;
			long n = strtol(p + 1, &end, 10);
			if (end == p + 1 || n == 0) return std::vector<int>();
			out.push_back((int)n);
			if (*end == ',') p = end + 1; else if (*end) return std::vector<int>(); else break;
		}
	}
	return out;
}

/// A key's whole value as a number ("sets": "100"), else `otherwise`.
int numberNamed(const PTSciProbe::Wanted &wanted, const char *key, int otherwise) {
	for (const auto &kv : wanted) {
		if (kv.first != key || kv.second.empty()) continue;
		char *end = nullptr;
		long n = strtol(kv.second.c_str(), &end, 10);
		return *end ? otherwise : (int)n;
	}
	return otherwise;
}

/// Global n of a "g<n>" (the book's "inventory" and "ego"), else `otherwise`.
int globalNamed(const PTSciProbe::Wanted &wanted, const char *key, int otherwise) {
	for (const auto &kv : wanted)
		if (kv.first == key && kv.second.size() > 1 && kv.second[0] == 'g') return atoi(kv.second.c_str() + 1);
	return otherwise;
}

/// An item's owner, when it is one of `owners` (a plain number): its place there, else -1.
int ownerIndex(const Game &g, reg_t item, const std::vector<int> &owners) {
	reg_t owner;
	if (!g.property(item, "owner", owner) || !owner.isNumber()) return -1;
	for (size_t k = 0; k < owners.size(); k++)
		if (owner.toSint16() == owners[k]) return (int)k;
	return -1;
}

/// What's carried where an item is owned by a number of its own while carried
/// (the book's "owner": "#-2", "#23,#24"): the inventory list's items owned by
/// one of them, numbered by their place in the list.
///
/// With two numbers and "sets" (Leisure Suit Larry 5: Larry's 23 and Patti's 24,
/// the second's items the book's from 100), each hero has a list of their own,
/// numbered from 0 by the game, and the inventory holds only the hero now
/// playing's (invCode's doit adds one list or the other); the other hero's items
/// stay where both are made, in the inventory's own script, owned as ever. So:
/// the list is its hero's numbering, and the script's other items, in the
/// script's order (the order the game adds them in), are the other hero's. Whose
/// list it is, the owners say: an item of the list owned by one hero, or else an
/// item of the other list owned by the other. Owned by nobody, nothing is carried.
void carriedByNumber(const Game &g, const std::vector<reg_t> &list, const std::vector<int> &owners, int sets, PTScummProbe::State &out) {
	auto take = [&](reg_t item, int id) {
		out.inventory.push_back(g.seg->getObjectName(item));
		out.inventoryIds.push_back(id);
	};
	if (owners.size() != 2 || sets <= 0) {
		for (size_t i = 0; i < list.size(); i++)
			if (ownerIndex(g, list[i], owners) >= 0) take(list[i], (int)i);
		return;
	}
	// The other list: the objects of the inventory's script that own an `owner`,
	// in the script's order, but those of the list.
	std::vector<reg_t> other;
	SegmentId home = 0;
	for (reg_t r : list) {
		reg_t o;
		if (g.property(r, "owner", o)) { home = r.getSegment(); break; }
	}
	Script *scr = home ? g.seg->getScriptIfLoaded(home) : nullptr;
	if (scr) {
		std::vector<uint32> at;
		for (const auto &kv : scr->getObjectMap())
			if (!kv._value.isClass() && !kv._value.isFreed()) at.push_back(kv._key);
		std::sort(at.begin(), at.end());
		for (uint32 offset : at) {
			reg_t r = make_reg32(home, offset);
			reg_t o;
			if (std::find(list.begin(), list.end(), r) == list.end() && g.property(r, "owner", o)) other.push_back(r);
		}
	}
	int listHero = -1;
	for (reg_t r : list)
		if ((listHero = ownerIndex(g, r, owners)) >= 0) break;
	if (listHero < 0)
		for (reg_t r : other) {
			int k = ownerIndex(g, r, owners);
			if (k >= 0) { listHero = 1 - k; break; }
		}
	if (listHero < 0) return;
	for (size_t i = 0; i < list.size(); i++)
		if (ownerIndex(g, list[i], owners) >= 0) take(list[i], listHero * sets + (int)i);
	for (size_t i = 0; i < other.size(); i++)
		if (ownerIndex(g, other[i], owners) >= 0) take(other[i], (1 - listHero) * sets + (int)i);
}

} // namespace

bool PTSciProbe::available() {
	// Asked once as the engine comes up, before the game's globals exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	SciEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTSciProbe::capture(PTScummProbe::State &out, const Wanted &wanted) {
	Game g;
	if (!game(g)) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_sci();

	// What the hero carries: the inventory's items, numbered by their place in
	// its list (the game's own item numbers: `(gEgo get: 3)`), whose owner is the hero.
	// (The book's "owner": a game whose items are owned by a number in a global,
	// the hero now playing, not by the hero's object: King's Quest VII's global
	// 104, -4 Valanice and -3 Rosella. Or, from 1.7.0, by numbers of their own:
	// carriedByNumber.)
	std::vector<int> owners = ownerNumbers(wanted);
	int ownerGlobal = globalNamed(wanted, "owner", -1);
	reg_t ego = ownerGlobal >= 0 ? g.global(ownerGlobal) : g.global(globalNamed(wanted, "ego", kGlobalVarEgo));
	if (!owners.empty()) {
		carriedByNumber(g, g.members(g.global(globalNamed(wanted, "inventory", 9))), owners, numberNamed(wanted, "sets", 0), out);
	} else if (ego.getSegment() || (ownerGlobal >= 0 && ego.isNumber() && ego.toSint16() != 0)) {
		std::vector<reg_t> items = g.members(g.global(globalNamed(wanted, "inventory", 9)));
		for (size_t i = 0; i < items.size(); i++) {
			reg_t owner;
			if (!g.property(items[i], "owner", owner) || owner != ego) continue;
			out.inventory.push_back(g.seg->getObjectName(items[i]));
			out.inventoryIds.push_back((int)i);
		}
	}

	// The player's turn: User (global 80) takes the hero's moves and the
	// player's clicks or typing; a game's handsOff turns both off. A game with
	// no such User is read as always the player's. Gabriel Knight 2's handsOn
	// never sets controls (it has no walking hero): only its input says, as
	// ScummVM's own GuestAdditions::userHasControl reads it.
	reg_t user = g.global(kGlobalVarUser);
	int controls = vm()->getGameId() == GID_GK2 ? 1 : g.number(user, "controls", 1);
	int input = g.number(user, "input", g.number(user, "canInput", 1));
	out.inCutscene = !(controls && input);

	// The book's values, each under its own key.
	for (const auto &kv : wanted) {
		int v;
		if (kv.first != "inventory" && kv.first != "ego" && kv.first != "owner" && kv.first != "sets" && g.read(kv.second, v)) out.vars.push_back({kv.first, v});
	}
	return true;
}

const char *PTSciProbe::saveRefused() {
	SciEngine *e = vm();
	if (!e || e->getGameId() != GID_ECOQUEST2) return nullptr;
	Game g;
	// Flag 7 of the flags the game keeps from global 110, the highest bit first (script 0's proc0_2).
	if (!game(g) || !(g.global(110).toUint16() & (0x8000 >> 7))) return nullptr;
	return "EcoQuest II has its own Save switched off";
}

bool PTSciProbe::rawVars(std::vector<int> &vars) {
	Game g;
	if (!game(g)) return false;
	int n = g.s->variablesMax[VAR_GLOBAL];
	vars.resize((size_t)n);
	for (int i = 0; i < n; i++) {
		reg_t r = g.s->variables[VAR_GLOBAL][i];
		vars[(size_t)i] = r.isNumber() ? r.toSint16() : 0;
	}
	return true;
}
