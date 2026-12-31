// pt_host.h — the bridge's portable core: PTScummVM's logic in plain C++17, for
// every platform's shell (Android: android/engine/src/main/cpp/pt_jni.cpp; iOS:
// PTScummVM.mm). Both shells use pt::engine (every engine-thread read and write)
// and the start's words; pt::Host (the session and its job queue) is Android's
// only so far: iOS's is still PTScummVM.mm's own (docs/revamp/held.md).
//
// Two halves, as in PTScummVM.mm:
//  - the session (pt::Host): main thread only. The arguments and the ini of a
//    start, the queued start while one winds down, pause, quit, held keys, the
//    engine-thread job queue. The platform does the rest through pt::Platform.
//  - the engine-thread reads and writes (pt::engine): saves (the save rule, the
//    request, the settled wait), loads, listings, detection, the readers table,
//    the room adapters, the look as a finger lifts (Grim's controls, a line being
//    said), the screenshot, the mixer.
// Strings that come from a game are its own 8-bit text (Latin-1 never fails);
// the shells convert them.

#pragma once

#include <cstdint>
#include <functional>
#include <map>
#include <mutex>
#include <optional>
#include <string>
#include <vector>

namespace pt {

// MARK: - What the shells get back (plain structs)

struct Save {
    int slot = 0;
    std::string name;
    int year = 0, month = 0, day = 0, hour = 0, minute = 0;   // year 0: no date
    double playTime = 0;                      // seconds
    std::vector<uint8_t> thumbnail;           // RGBA, empty if none
    int thumbWidth = 0, thumbHeight = 0;
    bool isAutosave = false;
};

struct Object {
    int id = 0;
    std::string name;
    bool hasRect = false;
    int x = 0, y = 0, w = 0, h = 0;
    int state = 0;
    bool isActor = false;
};

struct State {
    std::string gameId;
    int room = -1;
    std::string roomName;
    std::vector<Object> objects;
    std::vector<std::string> inventory;
    std::vector<int> inventoryIds;
    std::vector<std::string> recentText;
    std::string sentence;
    std::vector<std::string> verbs;
    bool inCutscene = false;
    std::vector<std::pair<std::string, int>> vars;
    // captureFullState only:
    std::optional<std::vector<int>> rawVars;
    std::optional<std::vector<uint8_t>> bits, objectStates, owners, stringBytes;
};

using Detected = std::map<std::string, std::string>;   // engine, game, extra, platform, language, description, target, options

struct Image { std::vector<uint8_t> rgba; int width = 0, height = 0; };

// MARK: - The platform under the session

/// What a shell does for pt::Host. Every method is called on the main thread.
struct Platform {
    virtual ~Platform() = default;
    /// Runs `fn` on the main thread later (from any thread).
    virtual void toMain(std::function<void()> fn) = 0;
    /// Runs `fn` on the main thread after `ms` milliseconds.
    virtual void toMainAfter(int ms, std::function<void()> fn) = 0;
    /// The engine thread should call Host::runJobs() at its next poll (iOS: kInputHostRun).
    virtual void wakeEngine() = 0;
    /// Starts scummvm_main(args) on the engine thread once a surface is ready;
    /// the shell calls Host::sessionEnded(code) on the main thread when it returns.
    virtual void launch(const std::vector<std::string> &args) = 0;
    /// Input to the backend's own queue (window pixels: the shell maps game pixels).
    virtual void pointer(int x, int y) = 0;
    virtual void mouseButton(bool right, bool down) = 0;
    /// A key press and its release 50 ms later (iOS: kInputHostKey).
    virtual void keyPress(int keycode, int ascii) = 0;
    virtual void quitEvent() = 0;
    /// Engine and audio suspended; host jobs keep running.
    virtual void suspend(bool paused) = 0;
    /// The engine thread when nothing runs (listings, detection), serial with sessions.
    virtual void runIdle(std::function<void()> fn) = 0;
    virtual void log(const std::string &line) = 0;
};

// MARK: - The session (main thread)

/// One per process (ScummVM is built around globals).
class Host {
public:
    using Job = std::function<void(bool alive)>;

    explicit Host(Platform &platform);

    /// The engine's whole filesystem: every host path goes in relative to it.
    void setRoot(const std::string &root) { _root = root; }
    const std::string &root() const { return _root; }
    /// iOS's backend sees the files through a chroot at the root; Android's sees
    /// real paths (false: paths go in whole, still only from inside the root).
    bool chrooted = true;
    /// A host path as the engine sees it ("/Games/Steel Sky/Game" under a chroot), or nullopt outside the root.
    std::optional<std::string> chrootPath(const std::string &absolute) const;

    // For the next start, cleared after use (PTScummVM.h).
    std::vector<std::string> extraArgs;
    std::map<std::string, std::string> extraSettings;
    std::string mt32Path, bootSaveFile;
    std::map<std::string, std::string> bookValues;

    /// PTScummVM's startGame:. `completion` gets the exit code on the main thread.
    void startGame(const std::string &gameId, const std::string &dataPath, const std::string &savePath,
                   int loadSlot, std::function<void(int)> completion);
    /// What a session's end says besides scummvm_main()'s own code: -2 a fatal error,
    /// kNoGame no game ScummVM recognises at the game's path (its launcher, never shown, would have opened).
    static constexpr int kNoGame = -3;
    /// The shell, on the main thread, when scummvm_main() returned (or -2 for a fatal error).
    void sessionEnded(int code);
    void fatal(const std::string &message);

    bool isRunning() const { return _running; }
    bool paused() const { return _paused; }
    const std::string &gameId() const { return _gameId; }
    const std::string &wantedGameId() const { return _wanted; }

    // Input (game pixels are the shell's: it maps them before calling pointer()).
    /// `modifiers`: Common::KeyState's flags held with it (KBD_CTRL 1, KBD_ALT 2, KBD_SHIFT 4): a game's own
    /// shortcut (GameShortcut: Leisure Suit Larry's Alt+X). The type box sends none.
    void key(int keycode, int ascii, bool down, int modifiers = 0);
    void releaseAllKeys();
    void pause(bool paused);
    void quit();
    /// The session's state in one line, for the log (a start that waits, a boot that never came up).
    std::string describe() const;

    // The engine-thread queue.
    /// `job` runs on the engine thread at its next poll, or gets alive=false (main thread) if the session ends first.
    void runOnEngine(Job job);
    /// The same, once no save or load is pending (SCUMM performs them a frame late).
    void runOnEngineWhenSettled(Job job);
    /// Engine thread: everything queued so far (the backend's poll calls this).
    void runJobs();

    // Features: what this session's engine can do, known once it is in play (featuresKnown). Each start
    // sets them back; the probe asks until the engine is in play, however long the session lasts.
    bool featuresKnown = false;
    bool supportsSaves = false, supportsState = false;
    int maximumSaveSlot = 0;                  // MetaEngine::getMaximumSaveSlot, less its own last slot (features; 0: no slots)
    std::string lastEngineMessage;
    /// Debug builds' silent dev launches (the app's DevArgs.muted; set before a start): the
    /// mixer is muted the moment the engine is in play (the features probe's news, engine::muteAll),
    /// over the ini's `mute=true` for an engine that never reads it. iOS's PTScummVM.muteWhenUp.
    bool muteWhenUp = false;

    /// The game's own Save (true) or Restore (false) button was used
    /// (engine::setGameAskedHandler): `answer` runs on the main thread, and the
    /// shell does the app's quick save or quick load. Empty (the default): the
    /// engine isn't told the host answers, and does what it did before.
    void setGameAsked(std::function<void(bool save)> answer);

    // Saves (completions on the main thread).
    void listSaves(std::function<void(std::vector<Save>)> done);
    void listSavesForGame(const std::string &gameId, const std::string &savePath, std::function<void(std::vector<Save>)> done);
    void detectGamesIn(const std::vector<std::string> &folders, std::function<void(std::vector<std::vector<Detected>>)> done);
    void canSaveNow(std::function<void(bool)> done);
    void saveToSlot(int slot, const std::string &name, std::function<void(bool)> done);
    /// The same, with the save's picture: the game screen at its own resolution (engine::screenshot),
    /// read on the engine thread as the save is asked for, so it shows the moment the save holds;
    /// nullopt when the save wasn't written or the screen couldn't be read (the save goes ahead
    /// without it). iOS's PTScummVM saveToSlot:name:pictured: keeps its own (its shell's queue).
    void saveToSlotPictured(int slot, const std::string &name, std::function<void(bool, std::optional<Image>)> done);
    void quicksaveToSlot(int slot, const std::string &name, std::function<void(bool)> done);
    void loadSlot(int slot, bool force, std::function<void(bool)> done);

    // State.
    void captureState(bool full, int stringNumber, std::function<void(std::optional<State>)> done);
    void captureSentence(std::function<void(std::optional<std::string>)> done);
    void currentRoom(std::function<void(int)> done);
    /// engine::touchState's bits, looked at once on the engine thread.
    void touchState(std::function<void(int)> done);
    /// The running engine's own skip-line input (engine::lineSkip), asked again
    /// as it is sent; nothing when no line is up by then.
    void skipLine();
    void captureScreenshot(std::function<void(std::optional<Image>)> done);

    // Driving and the lab (SCUMM).
    void act(int verb, int a, int b);
    void pressVerb(int verb);
    void gotoRoom(int room);
    void sentencesPending(std::function<void(int)> done);
    void captureString(int number, std::function<void(std::optional<std::vector<uint8_t>>)> done);
    void captureActors(std::function<void(std::optional<std::string>)> done);
    void captureRawVars(std::function<void(std::optional<std::vector<int>>)> done);
    void dumpObjectTable(std::function<void(std::optional<std::string>)> done);
    void setVar(int v, int value);
    void setBit(int bit, int value);
    void setObjectState(int obj, int state);
    void setObjectOwner(int obj, int owner);
    void giveObject(int obj, int room);

    Platform &platform() { return _p; }

private:
    void probeEngineFeatures(unsigned session);
    void completeWhenSettled(std::function<void(bool)> done, int savedSlot);
    bool noteEngineMessage();   // true if the engine had said something
    void failPendingJobs();

    Platform &_p;
    std::string _root;
    bool _running = false, _paused = false, _quitSent = false, _broken = false;
    unsigned _session = 0;               // counts starts: what a session's own probe goes by
    std::string _gameId, _wanted, _savePath;
    std::function<void(int)> _completion;
    std::function<void()> _queuedStart;
    std::map<int, int> _heldKeys;
    mutable std::mutex _jobsLock;
    std::vector<Job> _jobs;
    std::vector<Job> _nextJobs;          // asked for while a start waits on the last session's end: the next game's (main thread)
};

// MARK: - The engine's warnings, kept (any thread)

/// ScummVM's warning() lines, brought into the app's log (26 Dec 2026: a problem report's log
/// should answer most questions by itself). Each shell hears them through Common::setLogWatcher and
/// asks here first, so a game warning on every frame can't push the rest of the log out: each kind of
/// warning (its text with the numbers taken out) is kept at most `perKind` times a session, and at most
/// `perSession` in all. Debug lines are never asked about (the shells pass only warnings). `reset` starts
/// a session's count afresh and answers what the last one heard and didn't keep ("" when nothing).
class WarningGate {
public:
    static constexpr int perKind = 3, perSession = 40;
    /// The line to keep ("engine warning: …"), or "" when this one goes unkept.
    std::string pass(const char *message);
    std::string reset();
private:
    std::mutex _lock;
    std::map<std::string, int> _kinds;
    int _kept = 0, _dropped = 0;
};
WarningGate &warnings();

// MARK: - The engine thread's reads and writes (engine thread only)

namespace engine {

/// engine->run() is on the stack (base_main_engine_in_run.patch), past ScummVM's splash (PTRunningEngine.h):
/// saving, loading, room reads and a pause wait for it. Before its run ScummVM purges the queued events,
/// and the splash is shown from inside the first game's init, with nothing yet made for a pause to pause
/// (Lure crashed at both, 21 Dec 2026).
bool inPlay();
/// Whether a poll now is one the engine can be paused at: = inPlay, for now (a seam of its own, so the
/// rule can part from inPlay's without the shells changing). Both shells take a pause at the first poll
/// where this holds.
bool canPause();
/// The one answer to "can the game save right now?"; false says why.
bool saveAllowed(std::string &why);
/// A save's name as an engine keeps it: printable ASCII only (pt_host.cpp says why).
std::string plainName(const std::string &name);
/// Requests the save (its name made plainName); true if the engine accepted it.
bool requestSave(int slot, const std::string &desc, std::string &log);
/// A save or load the engine has accepted is still to be performed: SCUMM does
/// both on its next frame, and an engine may write a save at its next safe
/// moment (engine_host_signals.patch; the Coktel games, between two frames of a
/// screen's own loop). The shells wait for it (runOnEngineWhenSettled).
bool saveLoadPending();
/// After a fatal error (error() parks the engine thread for good, its game half-run): every sound
/// channel paused, so the game's music and effects stop with it rather than play on under the
/// app's menus. The mixer's own thread keeps calling; it mixes nothing. Takes the mixer's lock:
/// never call it on the main thread (the thread that stopped may hold it).
void silence();
/// The save of `slot` is on disk (the engine's name, or its MetaEngine's), and
/// the engine didn't give up a save it had put off.
bool saveWritten(int slot, std::string &name);
/// A game's own Save or Restore button that would open ScummVM's save chooser
/// (which a hosted engine never shows) calls `handler` instead, on the engine
/// thread (save: 1 its Save, 0 its Restore), and goes back to the game having
/// written and read nothing: the host does its own quick save or quick load.
/// nullptr: no answer, the engine does what it did before (the suppressed
/// chooser answers slot 1). Sierra's games, Drascula, DreamWeb, The 7th Guest.
void setGameAskedHandler(void (*handler)(int save));
std::string takeEngineMessage();
/// supports saves, max slot, supports state; false until the engine is in play (the shells' probes ask again).
bool features(bool &saves, int &maxSlot, bool &state);
bool supportsSavesNow();
/// Subtitles on or off while a game runs (Setup's and the in-game Settings'
/// Subtitles; 6 Dec 2026): ScummVM's own setting, then the engine told
/// at once (syncSoundSettings), so the next line shows it. Speech stays as the
/// mixer has it (setVolumes).
void setSubtitles(bool on);
/// The sound mixer (the in-game Settings and Setup's While you play; 13 Dec 2026):
/// music, speech and effects in ScummVM's own 0-256, set in ConfMan and on the mixer, then the
/// engine told (syncSoundSettings) so its own players follow. Speech at 0 mutes it (speech_mute):
/// the player's words then show (the app sends Subtitles on with it). The same at a game's start
/// (the ini's music_volume, speech_volume, sfx_volume). Returns what the engine and its mixer
/// now hold, for the log.
std::string setVolumes(int music, int speech, int sfx);
/// The mixer as ConfMan and the engine's mixer hold it now (engine thread), for the log.
std::string soundReport();
std::vector<Save> listRunning(bool &supports);
/// No session: loads the plugins, asks the game's MetaEngine, tears them down (as scummvm_main does).
std::vector<Save> listOffline(const std::string &gameId, const std::string &savePath, bool &supports, std::string &log);
std::vector<std::vector<Detected>> detect(const std::vector<std::string> &chrootFolders);
/// The first reader that reads the running game; false if none.
bool capture(State &st, const std::map<std::string, std::string> &bookValues, bool full, int stringNumber);
bool stateAvailable();
bool sentence(std::string &line);
int room();
/// The one look the touch layer takes as a finger lifts (TouchLayer). Bits:
/// Grim's coat is open, something is in Manny's hand (PTGrimProbe), a line is
/// being said that the player can't act through (lineSkip has what skips it).
enum TouchBits { kTouchCoat = 1 << 0, kTouchHolding = 1 << 1, kTouchTalking = 1 << 2 };
int touchState();
/// What skips the line being said now, as the engine's own player would
/// (docs/SKIPLINE.md): a key, sent through the backend so a key-mapper action
/// sees it; a mouse button the engine reads raw (AGOS's right button where the
/// pointer is, Lure's left click inside the talk bubble); or, where no input of
/// the game's skips one line (Grim), the engine's own shut-up for the line, as
/// the game's Lua calls it. nullopt when no line is up or the player has
/// control (a tap stays a click). One row per engine, in pt_host.cpp.
struct LineSkip {
    enum Input { kKey, kLeftButton, kRightButton, kShutUp } input = kKey;
    int keycode = 0, ascii = 0;                     // kKey
    int x = -1, y = -1;                             // a button's game pixel; -1: where the pointer is
    static LineSkip key(int keycode, int ascii) { LineSkip s; s.keycode = keycode; s.ascii = ascii; return s; }
    static LineSkip button(Input b, int x = -1, int y = -1) { LineSkip s; s.input = b; s.x = x; s.y = y; return s; }
};
std::optional<LineSkip> lineSkip();
/// Does a LineSkip that happens on the engine thread (a button, down and up at
/// once into the event manager with the pointer left where it was; a shut-up).
/// False for a key, which the shell sends through the backend.
bool skipOnEngine(const LineSkip &skip);
bool screenshot(Image &img);
/// Broken Sword II: a save made inside a conversation crashes the game when loaded.
bool sword2SaveFileLoads(const std::string &file);
bool sword2SlotLoads(int slot);
bool loadAllowed(bool force);
/// The mixer (any thread; false / "no mixer" without a running engine).
bool speechPlaying();
bool musicPlaying();
std::string mixerStatus();
/// Mutes every sound type (the dev launches' silence); true when all four then read muted.
bool muteAll();

} // namespace engine

// MARK: - The start's words (pure; tested by both shells)

/// The ini of a start, rewritten every time so our keys win (PTScummVM.mm's startGame:).
std::string iniText(const std::string &dataChroot, bool mt32, const std::map<std::string, std::string> &extra);
/// Both files of one MT-32 machine among `names` (any case).
bool hasRomPair(const std::vector<std::string> &names);
/// Quest for Glory's heroes travel from one game to the next: a game's import screen lists
/// only the earlier games' character files in its own save folder (engines/sci/engine/file.cpp,
/// DirSeeker::firstFile: `qfg1vga-*` and the like, 1 KB or less), and each game has a folder
/// of its own. So before such a game starts, every earlier game's hero file in the sibling game
/// folders (`savePath`/../../<any game>/<Saves>) is copied into `savePath`: where it isn't yet,
/// or the original is newer and different (the copy here is never newer kept over it). The
/// original stays where its game wrote it. The ids the game imports from (none for others):
std::vector<std::string> heroSources(const std::string &bareId);
/// The copying; returns the names copied (for the log). Called by both shells' startGame.
std::vector<std::string> carryHeroes(const std::string &bareId, const std::string &savePath);
/// Where a SCUMM game keeps its flags (ScummEngine::readVar): version 3 and below as bits of the
/// variables, flag n bit n & 15 of Var[n >> 4], except Indy 3 on FM Towns and Loom on PC Engine,
/// which have a flag table of their own. The reader gives the flags from wherever the game keeps
/// them, so a book's b<n> means the same in every edition (Indy 3: GOG's DOS copy and FM Towns).
bool flagsInVariables(const std::string &gameId, int version, const std::string &platform);

} // namespace pt
