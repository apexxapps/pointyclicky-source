// PTRunningEngine.h — the one test every bridge probe starts with: is the
// running engine in play (engine->run() on the stack, base_main_engine_in_run.patch, and not at the polls
// round ScummVM's splash, which come from inside its init)
// and is it this MetaEngine ("agos", "mohawk"...: each reader names its own)?
// Include after the engine headers. Engine thread only.

#pragma once

#include <cstring>

extern bool pt_engineInRun;
extern bool splash;   // ScummVM's own (engines/engine.cpp): its splash has been shown

/// The running engine is in play. Not at the polls round ScummVM's splash (the first game after a
/// launch): they come from inside the engine's own init, with half its parts still to make. Asked
/// there whether it could save, a Sierra game crashed on Android (21 Dec 2026).
static inline bool pt_engineInPlay() { return g_engine && pt_engineInRun && splash; }

static inline bool pt_runningEngine(const char *name) {
    if (!pt_engineInPlay() || !g_engine->getMetaEngine()) return false;
    const char *running = g_engine->getMetaEngine()->getName();
    return running && strcmp(running, name) == 0;
}
