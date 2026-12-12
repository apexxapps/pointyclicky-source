// PTCruiseProbe.cpp — the hint reader for Cruise for a Corpse. See PTCruiseProbe.h.
//
// The engine's globals are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/cruise, copies of the tree the library is built
// from, ScummVM 2026.4.0, unchanged: no patch touches the engine) are compiled
// here. `layoutHolds` checks what's read against the game's own data (SUPER's
// export table names `salle` at the offset read, and every loaded overlay is
// one of the game's), so a stale copy of the headers or another release of the
// game reads nothing rather than garbage. Reading never makes the engine do
// anything: getSingleObjectParam and getObjectName only read.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/endian.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "cruise/cruise.h"
#include "cruise/cruise_main.h"
#pragma clang diagnostic pop

#include "PTCruiseProbe.h"
#include "PTRunningEngine.h"

#include <cstdlib>
#include <cstring>

namespace {

using namespace Cruise;

// Every overlay of the game, sorted: an overlay's number is its place here + 1
// (walkthroughs/engine/cruise.py numbers things overlay * 1000 + object by it).
const char *const kOverlays[] = {
	"AUTO00", "BEBE1", "BIBLIO", "BRACAGE", "CONVERS", "DAF", "DAPHNEE", "DESIRE", "FAB", "FABIANI", "FIN", "FIN01",
	"FINBRAC", "GEN", "GENDEB", "GIFLE", "HECTOR", "HECTOR2", "I00", "I01", "I04", "I06", "I07", "INVENT", "JULIO", "LOGO",
	"MANOIR", "MISSEL", "POKER", "PROJ", "REB", "REBECCA", "ROS", "ROSE", "S01", "S02", "S03", "S04", "S06", "S07", "S08",
	"S09", "S10", "S103", "S11", "S113", "S12", "S129", "S131", "S132", "S133", "S16", "S17", "S18", "S19", "S20", "S21",
	"S22", "S23", "S24", "S25", "S26", "S27", "S29", "S30", "S31", "S32", "S33", "S33B", "S34", "S35", "S36", "S37",
	"SHIP", "SUPER", "SUZAN", "SUZAN2", "TESTA1", "TESTA2", "TITRE", "TOM", "XX2"};
const int kOverlayCount = (int)(sizeof(kOverlays) / sizeof(kOverlays[0]));
const int kSalle = 1125;        // SUPER's `salle` (its export table says so: layoutHolds)

int numberOf(const char *name) {
	for (int i = 0; i < kOverlayCount; i++)
		if (!scumm_stricmp(kOverlays[i], name)) return i + 1;
	return 0;
}

int loaded(const char *name) {
	for (int i = 1; i < numOfLoadedOverlay && i < 90; i++)
		if (overlayTable[i].alreadyLoaded && overlayTable[i].ovlData && !scumm_stricmp(overlayTable[i].overlayName, name)) return i;
	return -1;
}

/// A word (or byte) of an overlay's own data (data4), or false when it isn't there.
bool data4(int ovl, int off, bool byte, int &v) {
	ovlDataStruct *d = overlayTable[ovl].ovlData;
	if (!d || !d->data4Ptr || off < 0 || off + (byte ? 0 : 1) >= d->sizeOfData4) return false;
	v = byte ? d->data4Ptr[off] : (int)(int16)READ_BE_UINT16(d->data4Ptr + off);
	return true;
}

bool layoutHolds() {
	static bool warned = false;
	int s = loaded("SUPER");
	bool ok = s > 0;
	if (ok) {
		ovlDataStruct *d = overlayTable[s].ovlData;
		ok = false;
		for (int i = 0; d->arraySymbGlob && d->arrayNameSymbGlob && i < d->numSymbGlob; i++) {
			const exportEntryStruct &e = d->arraySymbGlob[i];
			if (!strcmp(d->arrayNameSymbGlob + e.offsetToName, "salle")) { ok = e.idx == kSalle && e.var4 == 1; break; }
		}
	}
	for (int i = 1; ok && i < numOfLoadedOverlay && i < 90; i++)
		if (overlayTable[i].alreadyLoaded && overlayTable[i].overlayName[0]) ok = numberOf(overlayTable[i].overlayName) > 0;
	if (!ok && s > 0 && !warned) {
		warned = true;
		warning("PTCruiseProbe: the game's layout isn't what this build expects; reading nothing");
	}
	return ok;
}

/// The running game once SUPER is up and reads as expected, or false.
bool game() {
	return pt_runningEngine("cruise") && layoutHolds();
}

/// A wanted value: "OVL:off:w", "OVL:off:b" or "OVL#idx".
bool readStore(const std::string &store, int &v) {
	size_t hash = store.find('#');
	if (hash != std::string::npos) {
		int o = loaded(store.substr(0, hash).c_str());
		if (o < 0) return false;
		int idx = atoi(store.c_str() + hash + 1);
		objDataStruct *ob = getObjectDataFromOverlay(o, idx);
		if (!ob || ob->_class == UNIQUE) return false;
		int16 st = 0;
		if (getSingleObjectParam(o, idx, 5, &st)) return false;
		v = st;
		return true;
	}
	size_t a = store.find(':'), b = store.rfind(':');
	if (a == std::string::npos || b == a) return false;
	int o = loaded(store.substr(0, a).c_str());
	return o > 0 && data4(o, atoi(store.c_str() + a + 1), store.compare(b + 1, std::string::npos, "b") == 0, v);
}

} // namespace

bool PTCruiseProbe::available() {
	if (!pt_runningEngine("cruise")) return false;
	return loaded("SUPER") < 0 || layoutHolds();
}

bool PTCruiseProbe::capture(PTScummProbe::State &out, const std::vector<std::pair<std::string, std::string> > &wanted) {
	if (!game()) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	int salle = -1;
	out.room = data4(loaded("SUPER"), kSalle, false, salle) && salle > 0 ? salle : -1;

	// What Raoul carries (buildInventory's list).
	for (int i = 1; i < numOfLoadedOverlay && i < 90; i++) {
		if (!overlayTable[i].alreadyLoaded || !overlayTable[i].ovlData || !overlayTable[i].ovlData->arrayObject) continue;
		ovlDataStruct *d = overlayTable[i].ovlData;
		int n = numberOf(overlayTable[i].overlayName);
		for (int j = 0; j < d->numObj; j++) {
			if (getObjectClass(i, j) == THEME) continue;
			int16 st = 0;
			getSingleObjectParam(i, j, 5, &st);
			if (st >= -1) continue;
			const char *name = d->arrayNameObj ? getObjectName(j, d->arrayNameObj) : "";
			out.inventoryIds.push_back(n * 1000 + j);
			out.inventory.push_back(name ? name : "");
		}
	}

	// The player's turn, as the walkthrough's runthrough reads it (cruise_run.py's control) less Raoul's walk.
	out.inCutscene = !userEnabled || userWait || autoTrack || menuTable[0] || menuTable[1] || linkedRelation
		|| dialogueEnabled || !displayOn || out.room < 0 || loaded("SHIP") > 0;

	for (const auto &w : wanted) {
		int v;
		if (readStore(w.second, v)) out.vars.push_back({w.first, v});
	}
	return true;
}
