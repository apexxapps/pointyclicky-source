// PTGrimProbe.h — Grim Fandango's readings for the touch scheme, from the
// game's own Lua: whether Manny's coat is open and whether he holds something
// (see PTGrimProbe.cpp). Engine thread only.

#pragma once

struct PTGrimProbe {
    /// false when Grim isn't running. `coat`: Manny's coat (his inventory) is
    /// open. `holding`: something is in his hand.
    static bool controlState(bool &coat, bool &holding);
};
