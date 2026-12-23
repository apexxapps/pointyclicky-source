// pt_cursor.h — the game's cursor kept off the screen, and where a game pixel is in the window, for both
// shells (PTScummVM.mm, pt_jni.cpp).

#pragma once

namespace pt::engine {

/// Engine thread, a game in play. True: the game's cursor isn't drawn (fight mode; a mouse off the
/// picture). False: it's as the game itself has it, which may well be hidden (a cutscene).
void setCursorHidden(bool hidden);

} // namespace pt::engine

namespace pt {

/// Main thread, once a session is over (scummvm_main returned, or the engine thread parked by a fatal
/// error): nothing of its hiding carries into the next game. Both shells' session end calls it
/// (pt::Host::sessionEnded; iOS: PTScummVM sessionEndedWithCode:).
void cursorSessionEnded();

} // namespace pt

namespace pt {

/// Main thread. Game pixel (x, y) of a game `nativeW` x `nativeH` -> the window pixel the backend's
/// pointer events carry, by the backend's own rule (WindowedGraphicsManager::convertVirtualToWindow),
/// the exact inverse of the one it turns them back into game pixels by: the game gets the very pixel
/// we name. Worked out from the view's size instead (a pixel's centre), it came back as the next pixel
/// wherever a game pixel was an even number of screen pixels: x 0 was 1, and a Sierra room's left
/// exit was never reached (23 Dec 2026). False (and `wx`, `wy` untouched) until the backend has a
/// picture to place pixels in.
bool windowPoint(int x, int y, int nativeW, int nativeH, int &wx, int &wy);

} // namespace pt
