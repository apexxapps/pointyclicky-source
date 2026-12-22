// pt_cursor.h — the game's cursor kept off the screen, for both shells (PTScummVM.mm, pt_jni.cpp).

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
