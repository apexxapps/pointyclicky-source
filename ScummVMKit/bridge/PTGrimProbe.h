// PTGrimProbe.h — Grim Fandango's readings for the touch scheme, from the
// game's own Lua: whether Manny's coat is open, whether he holds something and
// whether a line is being said that a tap skips (see PTGrimProbe.cpp). Engine thread only.

#pragma once

struct PTGrimProbe {
    /// false when Grim isn't running. `coat`: Manny's coat (his inventory) is
    /// open. `holding`: something is in his hand.
    static bool controlState(bool &coat, bool &holding);
    /// A line is being said in the foreground (GrimEngine::areActorsTalking)
    /// while the game holds the controls (Grim Mouse's HotspotMan::isDialog: a
    /// cutscene, a conversation, the passive mode). The game's '.' (SKLI) skips
    /// nothing in a talk on the simulator, so shutUpLine ends the line instead.
    /// A line while Manny can walk is not one (a tap stays a click; docs/SKIPLINE.md).
    static bool lineUp();
    /// Ends the foreground lines being said now, as the game's Lua ShutUpActor
    /// does (Actor::shutUp); the script waiting on the line goes on to the next.
    static void shutUpLine();
};
