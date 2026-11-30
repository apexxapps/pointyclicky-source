// PTRunningEngine.h — the one test every bridge probe starts with: is the
// running engine in play (engine->run() on the stack, base_main_engine_in_run.patch)
// and is it this MetaEngine ("agos", "mohawk"...: each reader names its own)?
// Include after the engine headers. Engine thread only.

#pragma once

#include <cstring>

extern bool pt_engineInRun;

static inline bool pt_runningEngine(const char *name) {
    if (!g_engine || !pt_engineInRun || !g_engine->getMetaEngine()) return false;
    const char *running = g_engine->getMetaEngine()->getName();
    return running && strcmp(running, name) == 0;
}
