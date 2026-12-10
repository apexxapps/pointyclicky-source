// PTGrimProbe.cpp — Grim Fandango: what the game's own Lua says about the
// controls. See PTGrimProbe.h. Read-only, engine thread only.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Weverything"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "engines/grim/grim.h"
#include "engines/grim/lua/lua.h"
#include "engines/grim/actor.h"
#include "engines/grim/hotspotman.h"
#pragma clang diagnostic pop

#include <cstring>
#include "PTGrimProbe.h"
#include "PTRunningEngine.h"

// Both answers are read inside a Lua block, from the event poll: where the
// engine itself calls system.buttonHandler.
bool PTGrimProbe::controlState(bool &coat, bool &holding) {
    if (!pt_runningEngine("grim") || !Grim::g_grim) return false;
    using namespace Grim;
    lua_beginblock();
    lua_Object system = lua_rawgetglobal("system");
    // Manny's coat is open (the PointyClicky Edition's inventory): the game's coat
    // handler is the one listening (Grim Mouse's name for it, or the original's).
    coat = false;
    if (lua_istable(system)) {
        lua_dostring("return (system.buttonHandler == suitInventoryButtonHandler2) or (system.buttonHandler == suitInventoryButtonHandler)");
        coat = !lua_isnil(lua_getresult(1));
    }
    // Something in Manny's hand (a tap on him uses it; a flick up puts it away).
    holding = false;
    if (lua_istable(system)) {
        lua_dostring("return system.currentActor and system.currentActor.is_holding");
        holding = !lua_isnil(lua_getresult(1));
    }
    lua_endblock();
    return true;
}

bool PTGrimProbe::lineUp() {
    if (!pt_runningEngine("grim") || !Grim::g_grim) return false;
    Grim::HotspotMan *hm = Grim::g_grim->getHotspotMan();
    // Grim Mouse's own reading of who has the controls: a cutscene, a talk, or the game's passive mode.
    return hm && hm->isDialog() && Grim::g_grim->areActorsTalking();
}

void PTGrimProbe::shutUpLine() {
    if (!pt_runningEngine("grim") || !Grim::g_grim) return;
    // A copy: shutUp leaves the list to the engine's next update, but never trust that.
    Common::List<Grim::Actor *> talking = Grim::g_grim->getTalkingActors();
    for (Grim::Actor *a : talking)
        if (a->isTalkingForeground()) a->shutUp();
}
