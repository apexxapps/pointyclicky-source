// PTBladeRunnerProbe.cpp — the hint reader for Blade Runner. See PTBladeRunnerProbe.h.
//
// The engine's members are read directly, the walkthrough rig's way: its
// headers (ScummVMKit/include/bladerunner, copies from the tree the
// library was built from, ScummVM 2026.4.0 with no patch to them) are compiled
// here with their members opened. Every member named is public in ScummVM's
// headers already except the control counter; reading never makes the engine
// do anything. `layoutHolds` checks the game's own counts (GAMEINFO.DAT: 288
// clues, 800 flags, 100 variables, of which the scripts name 730 and 55) through
// those members before anything is read, so a stale copy of the headers reads
// nothing rather than garbage.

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
#include "bladerunner/bladerunner.h"
#include "bladerunner/scene.h"
#include "bladerunner/actor.h"
#include "bladerunner/actor_clues.h"
#include "bladerunner/game_flags.h"
#include "bladerunner/game_info.h"
#include "bladerunner/mouse.h"
#include "bladerunner/crimes_database.h"
#include "bladerunner/settings.h"
#include "bladerunner/ui/kia.h"
#include "bladerunner/game_constants.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <cstring>
#include "PTBladeRunnerProbe.h"

#include "PTRunningEngine.h"

namespace {

using namespace BladeRunner;

/// The running Blade Runner engine, or null.
BladeRunnerEngine *engine() {
	if (!pt_runningEngine("bladerunner")) return nullptr;
	return static_cast<BladeRunnerEngine *>(g_engine);
}

/// The running Blade Runner once its game exists (the engine is up before its parts are), or null.
BladeRunnerEngine *vm() {
	BladeRunnerEngine *e = engine();
	if (!e || !e->_scene || !e->_gameInfo || !e->_gameFlags || !e->_gameVars || !e->_actors[kActorMcCoy] || !e->_actors[kActorMcCoy]->_clues)
		return nullptr;
	return e;
}

/// The game's own counts (GAMEINFO.DAT), read through the members this file
/// reads, and the library's playerHasControl against the counter it reads.
bool layoutHolds(BladeRunnerEngine *e) {
	static bool warned = false;
	bool ok = e->_gameInfo->getClueCount() == 288 && e->_gameInfo->getFlagCount() >= 730 && e->_gameInfo->getFlagCount() <= 4096
		&& e->_gameInfo->getGlobalVarCount() >= 55 && e->_gameInfo->getGlobalVarCount() <= 4096
		&& e->playerHasControl() == (e->_playerLosesControlCounter == 0);
	if (!ok && !warned) {
		warned = true;
		warning("PTBladeRunnerProbe: the engine's layout isn't what this build expects; reading nothing (clues %u flags %u vars %u control %d/%d)",
			e->_gameInfo->getClueCount(), e->_gameInfo->getFlagCount(), e->_gameInfo->getGlobalVarCount(),
			(int)e->playerHasControl(), e->_playerLosesControlCounter);
	}
	return ok;
}

} // namespace

bool PTBladeRunnerProbe::available() {
	// Asked once as the engine comes up, before the game's parts exist: the
	// engine is enough then; once they exist, the layout must hold too.
	if (!engine()) return false;
	BladeRunnerEngine *e = vm();
	return !e || layoutHolds(e);
}

bool PTBladeRunnerProbe::capture(PTScummProbe::State &out) {
	BladeRunnerEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	int scene = e->_scene->getSceneId();
	out.room = scene >= 0 ? scene : -1;

	// McCoy's clues, in the KIA's numbering, named as the KIA names them.
	ActorClues *clues = e->_actors[kActorMcCoy]->_clues;
	int count = (int)e->_gameInfo->getClueCount();
	for (int c = 0; c < count; c++) {
		if (!clues->isAcquired(c)) continue;
		const char *name = e->_crimesDatabase ? e->_crimesDatabase->getClueText(c) : nullptr;
		out.inventory.push_back(name ? name : "");
		out.inventoryIds.push_back(c);
	}

	// In control as the walkthrough rig counts it: the game has handed McCoy over,
	// the pointer is live and no video plays. Never on the KIA's own load page (`_forceOpen`:
	// McCoy died, or the credits are over): the game that was is behind it, and none is played
	// until a save or a new game is picked.
	bool control = e->_gameIsRunning && e->playerHasControl() && !e->_vqaIsPlaying
		&& !(e->_mouse && e->_mouse->isDisabled()) && !(e->_kia && e->_kia->_forceOpen);
	out.inCutscene = !control;
	out.vars.push_back({"chapter", e->_settings ? e->_settings->getChapter() : 0});
	out.vars.push_back({"set", e->_scene->getSetId()});
	// The story is over: ScriptBase::Game_Over, which every ending runs after its last outtake
	// and nothing else does (a death opens the KIA's load page), sets it, and it holds through
	// the credits until the engine starts afresh. No save keeps it.
	out.vars.push_back({"ended", e->_gameOver ? 1 : 0});
	return true;
}

bool PTBladeRunnerProbe::rawFlags(std::vector<int> &vars, std::vector<unsigned char> &bits) {
	BladeRunnerEngine *e = vm();
	if (!e || !layoutHolds(e)) return false;
	int nv = (int)e->_gameInfo->getGlobalVarCount(), nf = (int)e->_gameInfo->getFlagCount();
	vars.assign(e->_gameVars, e->_gameVars + nv);
	bits.clear();
	for (int f = 0; f < nf; f++) bits.push_back(e->_gameFlags->query(f) ? 1 : 0);
	return true;
}

bool PTBladeRunnerProbe::lineUp() {
	BladeRunnerEngine *e = vm();
	// The engine's own test for Return (handleCustomEventStart): true only inside
	// Actor_Says's loop, whose gameTick polls the events, which is where this is read.
	// Never while the dialogue menu waits for a pick, nor for ambient lines.
	return e && layoutHolds(e) && e->_actorIsSpeaking && !e->_vqaIsPlaying;
}
