// pt_cursor.cpp — the game's cursor kept off the screen (pt_cursor.h).
//
// Whether the game wants its cursor is CursorMan's (isVisible), and only the game writes it: we
// never call CursorMan.showMouse, nor lock it, which loses whatever the game asks meanwhile. We
// hide at the backend, under CursorMan. A game that shows its cursor again shows it there too
// (SCUMM says so every frame), so while it's to stay hidden we take it off again at every event
// poll: an event source that never has an event. Games poll before they draw, so it isn't seen.
// (Grim Fandango and The Longest Journey draw their cursors themselves: nothing here reaches them.)
// The event manager, and its dispatcher with it, outlives a session (the backends' hosted initBackend
// keeps it), so the source is taken off as each session ends (pt::cursorSessionEnded): a game quit with
// its cursor hidden never starts the next one with it off.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#include "common/events.h"
#include "common/system.h"
#include "backends/modular-backend.h"
#include "backends/graphics/windowed.h"
#include "graphics/cursorman.h"
#include "pt_cursor.h"

// CursorMan's instance lives in the engine library (DECLARE_SINGLETON): declared here, never defined.
// (Not `extern template class`: that also keeps instance() from being made here, and the library has none to link.)
template<> Graphics::CursorManager *Common::Singleton<Graphics::CursorManager>::_singleton;

namespace {

/// OSystem::showMouse is CursorMan's alone (protected): named through a class of its family.
struct Backend : OSystem {
    using OSystem::showMouse;
    static void show(bool shown) { (g_system->*(&Backend::showMouse))(shown); }
};

struct CursorOff : Common::EventSource {
    bool pollEvent(Common::Event &) override { Backend::show(false); return false; }
} g_cursorOff;

/// The backend's step from a game pixel to a window pixel (WindowedGraphicsManager's, protected).
struct WindowAccess : WindowedGraphicsManager {
    static bool toWindow(const WindowedGraphicsManager &g, int x, int y, int nativeW, int nativeH, Common::Point &out) {
        const DisplayArea &a = g.*(&WindowAccess::_activeArea);
        if (a.width <= 0 || a.height <= 0 || a.drawRect.isEmpty() || nativeW <= 0 || nativeH <= 0) return false;
        // Our pixels are the game's (the catalogue's size); should the backend's differ, in proportion
        // (pt::backendPixel: the first of the backend's pixels that are ours).
        const int vx = pt::backendPixel(x, nativeW, a.width);
        const int vy = pt::backendPixel(y, nativeH, a.height);
        out = (g.*(&WindowAccess::convertVirtualToWindow))(vx, vy);
        return true;
    }
};

} // namespace

void pt::engine::setCursorHidden(bool hidden) {
    Common::EventDispatcher *polls = g_system->getEventManager()->getEventDispatcher();
    polls->unregisterSource(&g_cursorOff);       // nothing if it isn't there
    if (hidden) polls->registerSource(&g_cursorOff, false);
    Backend::show(!hidden && CursorMan.isVisible());
}

void pt::cursorSessionEnded() {
    if (!g_system || !g_system->getEventManager()) return;
    g_system->getEventManager()->getEventDispatcher()->unregisterSource(&g_cursorOff);
}

int pt::backendPixel(int v, int native, int backend) {
    if (native <= 0 || backend == native) return v;
    return (v * backend + native - 1) / native;
}

bool pt::windowPoint(int x, int y, int nativeW, int nativeH, int &wx, int &wy) {
    auto *modular = dynamic_cast<ModularGraphicsBackend *>(g_system);
    auto *windowed = modular ? dynamic_cast<WindowedGraphicsManager *>(modular->getGraphicsManager()) : nullptr;
    Common::Point p;
    if (!windowed || !WindowAccess::toWindow(*windowed, x, y, nativeW, nativeH, p)) return false;
    wx = p.x; wy = p.y;
    return true;
}
