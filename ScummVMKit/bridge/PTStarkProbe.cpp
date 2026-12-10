// PTStarkProbe.cpp — the hint reader for The Longest Journey. See PTStarkProbe.h.
//
// The engine's objects are read directly, the walkthrough rig's way (its
// valueOf and stateJSON, walkthroughs/rig/src/pt_rig_stark.h): the headers in
// ScummVMKit/include/engines/stark are copies from the tree the library was
// built from (ScummVM 2026.4.0, no patch to them), compiled here with their
// members opened. Reading never makes the engine do anything. `layoutHolds`
// checks the members this file reads against the library's own code before
// anything is read, so a stale copy of the headers reads nothing.
//
// The game is a forest of resource trees, one per archive: Global, each level
// and each location. A value's id is its archive's code (Global 0, a level
// L * 100 + 99, a location L * 100 + l) times 100000 plus its place in the
// archive's tree walked in pre-order (the root is 0). That place is also its
// record in the state the engine keeps for an archive that isn't loaded
// (StateProvider: one self-sized record per resource, in the same order).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "common/scummsys.h"
#include "common/config-manager.h"
#include "common/endian.h"
#include "common/str.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#define private public
#define protected public
#include "engines/stark/services/services.h"
#include "engines/stark/services/global.h"
#include "engines/stark/services/resourceprovider.h"
#include "engines/stark/services/stateprovider.h"
#include "engines/stark/services/userinterface.h"
#include "engines/stark/resources/object.h"
#include "engines/stark/resources/level.h"
#include "engines/stark/resources/location.h"
#include "engines/stark/resources/item.h"
#include "engines/stark/resources/knowledge.h"
#include "engines/stark/resources/knowledgeset.h"
#include "engines/stark/resources/script.h"
#include "engines/stark/resources/speech.h"
#include "engines/stark/ui/screen.h"
#include "engines/stark/ui/world/gamescreen.h"
#include "engines/stark/ui/world/dialogpanel.h"
#include "engines/stark/ui/dialogbox.h"
#undef private
#undef protected
#pragma clang diagnostic pop

#include <cstdlib>
#include <cstring>
#include <deque>
#include "PTStarkProbe.h"

#include "PTRunningEngine.h"

namespace {

using namespace Stark;

bool running() {
	return pt_runningEngine("stark") && StarkGlobal && StarkResourceProvider && StarkUserInterface;
}

/// The location April is in, or null (the main menu, before a game, a location change half done).
Current *current() {
	Current *c = StarkGlobal->getCurrent();
	return c && c->getLevel() && c->getLocation() ? c : nullptr;
}

/// The library's ResourceProvider::getLevel finds the current level by the
/// index this file reads, and UserInterface::isInteractive returns the member
/// this file reads: the layout is the library's.
bool layoutHolds() {
	static bool warned = false;
	bool ok = StarkUserInterface->isInteractive() == StarkUserInterface->_interactive;
	if (ok) {
		if (Current *c = current())
			ok = StarkResourceProvider->getLevel(c->getLevel()->getIndex()) == c->getLevel()
				&& StarkResourceProvider->getLocation(c->getLevel()->getIndex(), c->getLocation()->getIndex()) == c->getLocation();
	}
	if (!ok && !warned) {
		warned = true;
		warning("PTStarkProbe: the engine's layout isn't what this build expects; reading nothing");
	}
	return ok;
}

// MARK: Values by id

Resources::Object *nth(Resources::Object *node, int &left) {
	if (left == 0) return node;
	left--;
	for (uint i = 0; i < node->_children.size(); i++)
		if (Resources::Object *o = nth(node->_children[i], left)) return o;
	return nullptr;
}

/// The loaded tree of an archive, or null when it isn't loaded now.
Resources::Object *loadedRoot(int code) {
	if (!StarkGlobal->getLevel()) return nullptr;
	if (code == 0) return StarkGlobal->getLevel();
	int level = code / 100, loc = code % 100;
	if (loc == 99) return StarkResourceProvider->getLevel(level);
	return StarkResourceProvider->getLocation(level, loc);
}

/// A value: a knowledge's (its integer, or 1/0), an item's or a script's enabled
/// state. From the loaded resource, else from the state store's record under
/// `store`. False when neither has it.
bool valueOf(long id, const Common::String &store, int &out) {
	if (id < 0) return false;
	int code = (int)(id / 100000), want = (int)(id % 100000);
	if (Resources::Object *root = loadedRoot(code)) {
		int left = want;
		Resources::Object *r = nth(root, left);
		if (!r) return false;
		switch (r->getType().get()) {
		case Resources::Type::kKnowledge: {
			Resources::Knowledge *k = (Resources::Knowledge *)r;
			byte sub = r->getSubType();
			if (sub == Resources::Knowledge::kInteger || sub == Resources::Knowledge::kInteger2) out = k->getIntegerValue();
			else if (sub == Resources::Knowledge::kReference) out = 0;
			else out = k->getBooleanValue() ? 1 : 0;
			return true;
		}
		case Resources::Type::kItem: out = ((Resources::Item *)r)->_enabled ? 1 : 0; return true;
		case Resources::Type::kScript: out = ((Resources::Script *)r)->_enabled ? 1 : 0; return true;
		default: return false;
		}
	}
	StateProvider *sp = StarkServices::instance().stateProvider;
	if (!sp || store.empty() || !sp->_stateStore.contains(store)) return false;
	StateProvider::ResourceTreeState *st = sp->_stateStore[store];
	if (!st || !st->_data) return false;
	const byte *d = st->_data;
	uint32 size = st->_size, at = 0;
	for (int i = 0; at + 6 <= size; i++) {
		byte type = d[at], sub = d[at + 1];
		uint32 len = READ_LE_UINT32(d + at + 2);
		if (at + 6 + len > size) return false;
		if (i == want) {
			if (len < 4) return false;
			if (type == Resources::Type::kKnowledge && sub != Resources::Knowledge::kInteger && sub != Resources::Knowledge::kInteger2) {
				if (len < 8) return false;
				out = READ_LE_UINT32(d + at + 10) ? 1 : 0;           // the boolean, after the integer
			} else if (type == Resources::Type::kKnowledge) {
				out = (int32)READ_LE_UINT32(d + at + 6);
			} else {
				out = READ_LE_UINT32(d + at + 6) ? 1 : 0;           // an item's or a script's enabled
			}
			return true;
		}
		at += 6 + len;
	}
	return false;
}

/// The name the game shows for an inventory item: its hotspot's, the PAT
/// table's ("Toy monkey" for the item called "Toy ape"), as the walkthrough
/// reader names it (walkthroughs/engine/stark.py), so a step's needs match.
std::string shownName(Resources::Item *item) {
	for (uint i = 0; i < item->_children.size(); i++) {
		Resources::Object *c = item->_children[i];
		if (c->getType() != Resources::Type::kPATTable) continue;
		Common::String title = c->getName();
		Common::String lower = title; lower.toLowercase(); lower.trim();
		if (!lower.hasPrefix("default") && !lower.empty()) return title.c_str();
		break;
	}
	return item->getName().c_str();
}

// MARK: What's said

std::deque<std::string> &said() { static std::deque<std::string> lines; return lines; }

/// The line the dialog panel plays now, noted once (read every two seconds:
/// a short line can pass unseen, which costs the journal nothing it needs).
void noteSpeech() {
	static Resources::Speech *last = nullptr;
	UserInterface *ui = StarkUserInterface;
	DialogPanel *p = ui->_gameScreen ? ui->_gameScreen->_dialogPanel : nullptr;
	Resources::Speech *s = p ? p->_currentSpeech : nullptr;
	if (!s || s == last) return;
	last = s;
	Common::String phrase = s->getPhrase();
	if (phrase.empty()) return;
	said().push_back(phrase.c_str());
	while (said().size() > PTScummProbe::kRecentTextLines) said().pop_front();
}

} // namespace

bool PTStarkProbe::available() {
	// Asked once as the engine comes up, maybe before its services exist: the engine is enough then.
	if (!pt_runningEngine("stark")) return false;
	return !running() || layoutHolds();
}

int PTStarkProbe::room() {
	if (!running() || !layoutHolds()) return -1;
	Current *c = current();
	return c ? c->getLevel()->getIndex() * 100 + c->getLocation()->getIndex() : -1;
}

bool PTStarkProbe::capture(PTScummProbe::State &out, const Wanted &wanted) {
	if (!running() || !layoutHolds()) return false;
	out = PTScummProbe::State();
	out.gameId = ConfMan.get("gameid").c_str();
	UserInterface *ui = StarkUserInterface;
	Current *c = current();
	bool game = c && ui->_currentScreen && ui->_currentScreen->getName() == Screen::kScreenGame;
	out.room = c ? c->getLevel()->getIndex() * 100 + c->getLocation()->getIndex() : -1;
	if (c) out.roomName = c->getLocation()->getName().c_str();

	// The inventory: Global's InventoryItems switched on, by their index, named
	// as the game shows them. The first four are the interface's own (None,
	// Hand, Eye, Mouth: InventoryWindow::setSelectedInventoryItem), not things held.
	if (StarkGlobal->getLevel()) {
		if (Resources::KnowledgeSet *inv = StarkGlobal->getInventory()) {
			Common::Array<Resources::Item *> items = inv->listChildren<Resources::Item>(Resources::Item::kItemInventory);
			for (uint i = 0; i < items.size(); i++) {
				if (!items[i]->_enabled || items[i]->getIndex() < 4) continue;
				out.inventory.push_back(shownName(items[i]));
				out.inventoryIds.push_back(items[i]->getIndex());
			}
		}
		out.vars.push_back({"chapter", StarkGlobal->getCurrentChapter()});
	}

	if (game) noteSpeech();
	out.recentText.assign(said().begin(), said().end());
	// The player has the pointer: the game screen, interactive, no location change under way.
	bool control = game && ui->_interactive && !StarkResourceProvider->hasLocationChangeRequest();
	out.inCutscene = !control;

	for (const auto &w : wanted) {
		if (w.first.size() < 2) continue;
		int v = 0;
		if (valueOf(atol(w.first.c_str() + 1), Common::String(w.second.c_str()), v)) out.vars.push_back({w.first, v});
	}
	return true;
}

bool PTStarkProbe::lineUp() {
	if (!running() || !layoutHolds()) return false;
	UserInterface *ui = StarkUserInterface;
	Current *c = current();
	if (!c || !ui->_currentScreen || ui->_currentScreen->getName() != Screen::kScreenGame) return false;
	if (ui->_interactive || (ui->_modalDialog && ui->_modalDialog->isVisible())) return false;
	// GameInterface::skipCurrentSpeeches's own list: Global's level, the level and the location.
	Resources::Object *roots[] = { StarkGlobal->getLevel(), c->getLevel(), c->getLocation() };
	for (Resources::Object *root : roots) {
		if (!root) continue;
		Common::Array<Resources::Speech *> speeches = root->listChildrenRecursive<Resources::Speech>();
		for (uint i = 0; i < speeches.size(); i++)
			if (speeches[i]->isPlaying()) return true;
	}
	return false;
}
