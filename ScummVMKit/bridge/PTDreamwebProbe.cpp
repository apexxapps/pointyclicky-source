// PTDreamwebProbe.cpp — the hint reader for DreamWeb. See PTDreamwebProbe.h.
//
// The engine's headers (ScummVMKit/include/dreamweb, copies from the tree the
// library was built from, ScummVM 2026.4.0 with our patches) are compiled here
// with their members opened. `layoutHolds` checks what's read against the
// library's own code (the room adapter pt_room_dreamweb, and the save's own
// serializer, syncGameVars, for the variables), so a stale copy of the headers
// reads nothing rather than garbage. Reading never makes the engine do anything:
// a set object's first state, for a room file the change list hasn't touched,
// comes from the room file on disk (read once a game, kept).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/file.h"
#include "common/memstream.h"
#include "common/serializer.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "dreamweb/dreamweb.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include "PTDreamwebProbe.h"
#include "PTRunningEngine.h"

#include <cstdlib>
#include <map>

extern "C" int pt_room_dreamweb(void);      // ScummVMKit/rooms/dreamweb: the library's own read of the location

namespace DreamWeb {
void syncGameVars(Common::Serializer &s, GameVars &vars);     // (saveload.cpp: the save's order of the variables)
}

namespace {

using namespace DreamWeb;

const int kVarsSize = 68;                                        // syncGameVars' bytes
const int kWords[] = {10, 12, 14, 16, 19, 21, 23, 27, 29};       // its two-byte fields (_exFramePos ... _endOfHoldReel)
const int kThingBase = 100000;                                   // the walkthrough's thing numbers (engine/dreamweb.py)

DreamWebEngine *vm() {
	return pt_runningEngine("dreamweb") ? static_cast<DreamWebEngine *>(g_engine) : nullptr;
}

/// The saved variables as the save writes them.
bool saved(DreamWebEngine *v, std::vector<uint8> &out) {
	Common::MemoryWriteStreamDynamic ws(DisposeAfterUse::YES);
	Common::Serializer s(nullptr, &ws);
	syncGameVars(s, v->_vars);
	out.assign(ws.getData(), ws.getData() + ws.size());
	return (int)out.size() == kVarsSize;
}

/// The library's own reads agree with this file's: the location is the room
/// adapter's, the save's variables are the size and order this file numbers.
bool layoutHolds(DreamWebEngine *v) {
	static bool warned = false;
	std::vector<uint8> b;
	int room = pt_room_dreamweb();
	bool ok = saved(v, b) && b[8] == v->_vars._location && room == (v->_vars._location == 255 ? -1 : v->_vars._location)
		&& READ_LE_UINT16(&b[14]) == v->_vars._card1Money && b[67] == v->_vars._shakeCounter;
	if (!ok && !warned) {
		warned = true;
		warning("PTDreamwebProbe: the engine's layout isn't what this build expects; reading nothing (room %d)", room);
	}
	return ok;
}

DreamWebEngine *game() {
	DreamWebEngine *v = vm();
	return v && layoutHolds(v) ? v : nullptr;
}

/// A room file's set objects as the file has them (mapad[0] of each of 128;
/// an entry past the segment's end is 255, one cut short is read as zeroes,
/// engine/dreamweb.py's way). Read once per room file per game.
const std::vector<uint8> &setsOfFile(DreamWebEngine *v, int real) {
	static const Engine *forEngine = nullptr;
	static std::map<int, std::vector<uint8> > cache;
	if (forEngine != v) { cache.clear(); forEngine = v; }
	auto it = cache.find(real);
	if (it != cache.end()) return it->second;
	std::vector<uint8> &out = cache[real];
	out.assign(128, 255);
	if (real < 0 || real > 60 || strncmp(g_roomData[real].name, "DREAMWEB.", 9) != 0) return out;
	Common::File f;
	if (!f.open(v->modifyFileName(g_roomData[real].name))) return out;
	FileHeader h;
	if (f.read(&h, sizeof(h)) != sizeof(h)) return out;
	uint32 at = sizeof(FileHeader) + h.len(0) + h.len(1) + h.len(2), len = h.len(3);
	std::vector<uint8> seg(len);
	if (!f.seek(at) || f.read(seg.data(), len) != len) return out;
	for (uint32 i = 0; i < 128 && i * 64 < len; i++)
		out[i] = i * 64 + 58 < len ? seg[i * 64 + 58] : 0;
	return out;
}

/// o<thing>: a person talked to, or a set object shown (1) or gone (0); -1 for a thing this reader doesn't know.
int thing(DreamWebEngine *v, long t) {
	int real = (int)((t - kThingBase) / 1000), n = (int)((t - kThingBase) % 1000);
	if (t < kThingBase || n < 0) return -1;
	if (n >= 300) return n - 300 < (int)kNumReelRoutines ? ((v->_reelRoutines[n - 300].b7 & 128) ? 1 : 0) : -1;
	if (n >= 128) return -1;                      // (a free object, 200 up: the book reads none)
	for (uint i = 0; i < kNumChanges && v->_listOfChanges[i].index != 0xff; i++) {
		const Change &c = v->_listOfChanges[i];
		if (c.location == real && c.index == n && c.type == 0) return c.value == 255 ? 0 : 1;
	}
	return setsOfFile(v, real)[(size_t)n] == 0 ? 1 : 0;
}

std::string nameOf(const char *s) {
	std::string t;
	for (int i = 0; s && s[i] && s[i] != ':' && i < 60; i++) t += s[i];
	return t;
}

} // namespace

bool PTDreamwebProbe::available() {
	DreamWebEngine *v = vm();
	return v && layoutHolds(v);
}

bool PTDreamwebProbe::capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted) {
	DreamWebEngine *v = game();
	if (!v) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	out.room = pt_room_dreamweb();

	// What Ryan carries: the extra objects held (mapad[0] == 4), in _exData's order,
	// as the rig's state lists them.
	for (uint i = 0; i < kNumexobjects; i++) {
		const DynObject &e = v->_exData[i];
		if (e.mapad[0] != 4) continue;
		out.inventoryIds.push_back(kThingBase + e.initialLocation * 1000 + 200 + e.index);
		out.inventory.push_back(i < v->_exText._size && v->_exText._text ? nameOf(v->_exText.getString(i)) : "");
	}

	// The player's turn: no film being watched, no location on its way.
	out.inCutscene = v->_vars._watchingTime != 0 || v->_newLocation != 255;

	for (const auto &w : wanted) {
		if (w.second != "object" || w.first.size() < 2 || w.first[0] != 'o') continue;
		int val = thing(v, atol(w.first.c_str() + 1));
		if (val >= 0) out.vars.push_back({w.first, val});
	}
	return true;
}

bool PTDreamwebProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	DreamWebEngine *v = game();
	std::vector<uint8> b;
	if (!v || !saved(v, b)) return false;
	vars.assign(b.begin(), b.end());
	for (int n : kWords) vars[(size_t)n] = READ_LE_UINT16(&b[(size_t)n]);
	bits.assign(v->_roomsCanGo, v->_roomsCanGo + 16);
	return true;
}
