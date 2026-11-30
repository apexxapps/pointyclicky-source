/* PointyClicky (Point & Tap) state probe for the SCUMM engine.
 *
 * A read-only view of "what the game knows about where the player is", for
 * the host's hint system: room, objects on screen, inventory, the verb line,
 * the last lines spoken or printed. Everything here must be called on the
 * engine thread (the host runs it from inside pollEvent(), between frames).
 * The header deliberately depends on nothing from ScummVM so the host can
 * include it without the rest of engines/scumm.
 */

#ifndef SCUMM_PT_STATE_H
#define SCUMM_PT_STATE_H

#include <string>
#include <vector>
#include <utility>

namespace Scumm {
class ScummEngine;
}

class PTScummProbe {
public:
	struct Object {
		int id;                 // SCUMM object number (actors use their actor number)
		std::string name;       // as the game names it; may be empty
		bool hasRect;
		int x, y, w, h;         // game pixels
		int state;              // object state (image/state number); actors: 0
		bool isActor;
	};

	struct State {
		std::string gameId;                     // _game.gameid: which game this state belongs to
		int room;                               // _currentRoom
		std::string roomName;                   // from the index file's RNAM block (v5/v6), else ""
		std::vector<Object> objects;            // room objects (all local object slots) + visible actors
		std::vector<std::string> inventory;     // names of the objects owned by VAR_EGO
		std::vector<int> inventoryIds;          // their object numbers, same order
		std::vector<std::string> recentText;    // last lines spoken/printed, oldest first
		std::string sentence;                   // the verb line as drawn, "" if none
		std::vector<std::string> verbs;         // every visible verb's text (dialogue choices too)
		bool inCutscene;                        // cutscene stack not empty
		std::vector<std::pair<std::string, int> > vars;   // named engine variables (see pt_state.cpp)
	};

	/// True when the running engine is a SCUMM engine (g_engine is set and ours).
	static bool available();
	/// Fills `out`; false when no SCUMM engine runs. Engine thread only.
	static bool capture(State &out);
	/// Just the verb line (State::sentence), for the host's hover feedback:
	/// none of the rest is built. False when no SCUMM game is running.
	static bool sentence(std::string &out);
	/// All global script variables (_scummVars[0.._numVariables)). Engine thread only.
	static bool rawVars(std::vector<int> &out);
	/// Every bit variable (one byte each, 0 or 1) and every global object's
	/// state and owner (one byte each, indexed by object number). Engine thread only.
	static bool rawFlags(std::vector<unsigned char> &bits, std::vector<unsigned char> &states, std::vector<unsigned char> &owners);
	// A string resource's bytes (Fate of Atlantis keeps its Indy Quotient awards in
	// string 30: one char per achievement id, 100 = not yet, 100 + points = awarded).
	static bool rawString(int number, std::vector<unsigned char> &out);
	/// Every actor in use, in any room, as JSON: number, room, x, y, costume,
	/// moving, visible, facing, frame. What the walkthrough lab needs to time
	/// a step around a character who walks about (LeChuck's chase). Engine thread only.
	static std::string actorsJSON();
	/// The scripts running now, as JSON: number, where (global, room, local,
	/// inventory, flobject), status, frozen. How the walkthrough rig knows the end
	/// credits are playing (a game's credits are a script). Engine thread only.
	static std::string scriptsJSON();

	// The walkthrough lab: set game state directly, to stand in for a puzzle
	// the lab doesn't play. Queued like act/gotoRoom and run at the top of the
	// frame, when no script is mid-flight.
	static bool setVar(int var, int value);
	static bool setBit(int bit, int value);
	static bool setObjectState(int obj, int state);
	static bool setObjectOwner(int obj, int owner);
	static bool giveObject(int obj, int room);       // exactly as the game's pickupObject does it

	// Driving the game from the host (the book runner): a sentence exactly as a
	// click would queue it, a dialogue choice / verb press, and a room jump the
	// way the debugger's "room" command does it. All run on the engine thread.
	static bool act(int verb, int objectA, int objectB);
	static bool pressVerb(int verbid);
	static bool gotoRoom(int room);
	static bool hasVerb(int object, int verb);       // the object's script answers this verb
	static int sentencesPending();                   // queued sentences not yet run (-1: no engine)
	static void runHostRequests(Scumm::ScummEngine *vm);   // called by scummLoop() each frame (friend access)
	static void checkScriptCode(Scumm::ScummEngine *vm, const char *when);   // stop (and name) any running script whose code is gone
	/// Every object name of every room (loads each room resource briefly) as
	/// JSON; "" when not available. Engine thread only, and slow (a second or two).
	static std::string objectTableJSON();

	/// Called by ScummEngine::printString (patched) with the undecoded message.
	static void recordText(Scumm::ScummEngine *vm, int slot, const unsigned char *msg);

	enum { kRecentTextLines = 8 };

	/// Host mode: saving is allowed at any moment (cutscenes, dialogue) and the
	/// engine shows no "Successfully saved" dialog; the host gives feedback.
	static void setHosted(bool hosted);
	/// act() puts the player on the object's walk spot first (on by default,
	/// for the app's lab, which jumps between rooms). The forge rig turns it off.
	static void setActTeleport(bool on);
	/// True while a requested save/load has not been performed yet (SCUMM
	/// defers it to the next frame); false when no SCUMM engine runs.
	static bool saveLoadPending();
	/// The text of the last message the engine wanted to show in a dialog
	/// (save/load failure, missing disk, ...) and clears it; "" if none.
	static std::string takeLastMessage();

private:
	// Helpers that need the friend access (ScummEngine's members are protected).
	static std::string decoded(Scumm::ScummEngine *vm, const unsigned char *msg);
	static std::string objectName(Scumm::ScummEngine *vm, int obj);
	/// The verbs as drawn (into `verbs`, if given) and the sentence line among them.
	static std::string verbLine(Scumm::ScummEngine *vm, std::vector<std::string> *verbs);
	static void loadRoomNames(Scumm::ScummEngine *vm);
	static std::string roomName(Scumm::ScummEngine *vm, int room);
};

#endif
