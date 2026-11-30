/* PointyClicky: read-only current-room probe for the mohawk engine.
 *
 * Mohawk: Myst: stack * 100000 + card id; Riven (if ENABLE_RIVEN): stack * 100000 + card id. Other Mohawk games: -1.
 *
 * Returns -1 when no game of this engine is running or the value isn't
 * meaningful yet. Called every ~2 s from the engine thread; cheap, no writes.
 * See ScummVMKit/rooms/README.md.
 */

#include "engines/engine.h"
#include "engines/metaengine.h"
#include "mohawk/mohawk.h"
#include "mohawk/detection.h"

#ifdef ENABLE_MYST
#include "mohawk/myst.h"
#include "mohawk/myst_card.h"
#include "mohawk/myst_scripts.h"
#endif
#ifdef ENABLE_RIVEN
#include "mohawk/riven.h"
#include "mohawk/riven_card.h"
#include "mohawk/riven_stack.h"
#endif

namespace {

// True when the running engine's id is `id` (the caller checks this too;
// this keeps a stray call from casting g_engine to the wrong class).
bool ptEngineIs(const char *id) {
	if (!g_engine || !g_engine->getMetaEngine())
		return false;
	const char *name = g_engine->getMetaEngine()->getName();
	if (!name)
		return false;
	while (*id && *name == *id) {
		++id;
		++name;
	}
	return *id == 0 && *name == 0;
}

} // End of anonymous namespace

extern "C" int pt_room_mohawk(void) {
	if (!ptEngineIs("mohawk"))
		return -1;
	Mohawk::MohawkEngine *vm = static_cast<Mohawk::MohawkEngine *>(g_engine);
	switch (vm->getGameType()) {
#ifdef ENABLE_MYST
	case Mohawk::GType_MYST: {
		Mohawk::MohawkEngine_Myst *myst = static_cast<Mohawk::MohawkEngine_Myst *>(vm);
		Mohawk::MystCard *card = myst->getCard();
		if (!card || !myst->_stack)
			return -1;
		Mohawk::MystStack stack = myst->_stack->getStackId();
		// Intro, main menu, credits and demo stacks aren't places.
		if (stack == Mohawk::kIntroStack || stack == Mohawk::kMenuStack || stack == Mohawk::kCreditsStack
		        || stack == Mohawk::kDemoStack || stack == Mohawk::kDemoSlidesStack || stack == Mohawk::kDemoPreviewStack
		        || stack == Mohawk::kMakingOfStack)
			return -1;
		return (int)stack * 100000 + (int)card->getId();
	}
#endif
#ifdef ENABLE_RIVEN
	case Mohawk::GType_RIVEN: {
		Mohawk::MohawkEngine_Riven *riven = static_cast<Mohawk::MohawkEngine_Riven *>(vm);
		Mohawk::RivenStack *stack = riven->getStack();
		Mohawk::RivenCard *card = riven->getCard();
		if (!stack || !card)
			return -1;
		return (int)stack->getId() * 100000 + (int)card->getId();
	}
#endif
	default:
		return -1;
	}
}
