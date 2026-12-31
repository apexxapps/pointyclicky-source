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

/// Any thread. Game pixel `v` of `native` -> the backend's pixel for it, its screen `backend` pixels
/// across (King's Quest VI on Windows: a 320 x 200 game on a 640 x 440 screen): the first of the
/// backend's pixels whose own game pixel is `v`, as the game turns it back (rounding down: SCI's
/// y * 5 / 11). Never v * backend / native, which rounds down too and so, wherever the scale isn't
/// whole, lands in the pixel before's: the bottom row 199 sent as 437 was read as 198, never a room's
/// south edge (189 in the room's own rows), and King's Quest VI's catacombs could never be left south
/// (a player's report, 29 Dec 2026). The same at a whole scale (2x: 2v). `-sync-test` holds it for
/// every pixel of the sizes we play.
int backendPixel(int v, int native, int backend);

} // namespace pt
