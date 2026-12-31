// PTScummVM.h — the whole of ScummVM behind one small Objective-C object.
//
// Swift sees only this header (it is the bridging header). The engine runs on
// its own thread; every method here is fire-and-forget and safe to call from
// the main thread, and every completion block runs on the main thread.
// Pointer coordinates are GAME pixels (0..nativeSize-1).

#import <UIKit/UIKit.h>
// Not ScummVM: the installers' decoders (LZMA, zlib), here because Swift takes one bridging header.
#import "../../PointyClicky/Vendor/Decode/PCDecode.h"
#import "PTCast.h"   // DEBUG only: the TV proof of concept (docs/tv/POC.md)

NS_ASSUME_NONNULL_BEGIN

typedef NS_ENUM(NSInteger, PTScummVMButton) {
    PTScummVMButtonLeft = 0,
    PTScummVMButtonRight = 1,
};

/// Common::KeyCode values for `sendKey:ascii:` (the ascii argument is the same
/// number for the first three and `PTScummVMAsciiF1 + n` for F1..F5).
typedef NS_ENUM(NSInteger, PTScummVMKey) {
    PTScummVMKeyEscape = 27,
    PTScummVMKeySpace = 32,
    PTScummVMKeyPeriod = 46,
    PTScummVMKeyF1 = 282,     // F2 = 283 ... F5 = 286
    PTScummVMKeyF5 = 286,
    PTScummVMAsciiF1 = 315,   // Common::ASCII_F1; F5 = 319
};

/// One saved game as the engine's MetaEngine describes it.
@interface PTSaveInfo : NSObject
@property (readonly) int slot;
@property (readonly, copy) NSString *name;             // description
@property (readonly) NSDate *_Nullable date;           // save date/time if the engine records it
@property (readonly) NSTimeInterval playTime;          // seconds, 0 if unknown
@property (readonly) UIImage *_Nullable thumbnail;     // engine thumbnail if available
@property (readonly) BOOL isAutosave;
@end

/// One object (or actor) of the current room, as the engine sees it.
@interface PTGameObject : NSObject
@property (readonly) int id;                      // SCUMM object number; actors use their actor number
@property (readonly, copy) NSString *name;        // as the game names it, may be empty
@property (readonly) CGRect rect;                 // in game pixels, CGRectNull if unknown
@property (readonly) int state;                   // object state (actors: 0)
@property (readonly) BOOL isActor;
@end

/// What the running game knows about where the player is (see docs/spike-scumm-state.md).
@interface PTGameState : NSObject
@property (readonly) int room;                    // engine room/scene number, -1 if unknown
@property (readonly, copy) NSString *roomName;    // if the engine has one, else ""
@property (readonly, copy) NSArray<PTGameObject *> *objects;   // objects currently in the room (room object slots + visible actors)
@property (readonly, copy) NSArray<NSString *> *inventory;     // item names the player carries
@property (readonly, copy) NSArray<NSNumber *> *inventoryIds;  // their object numbers, same order
@property (readonly, copy) NSArray<NSString *> *recentText;    // last ~8 lines drawn/spoken ("Name: text" for speech), oldest first
@property (readonly, copy) NSString *sentence;    // the verb line ("Use monkey with pump"), "" if none
@property (readonly, copy) NSArray<NSString *> *verbs;         // every visible verb / dialogue choice, "text [verbid@x,y]"
@property (readonly) BOOL inCutscene;
@property (readonly, copy) NSDictionary<NSString *, NSNumber *> *vars;  // named engine vars (room, ego, egoX/Y, cameraX, haveMsg, userPut, ... see the doc)
// Filled by captureFullState only (nil otherwise): the same frame as the rest.
@property (readonly, copy, nullable) NSArray<NSNumber *> *rawVars;   // every global variable, by number
@property (readonly, copy, nullable) NSData *bits;                    // every bit variable, one byte each
@property (readonly, copy, nullable) NSData *objectStates;            // every global object's state
@property (readonly, copy, nullable) NSData *owners;                  // and owner
@property (readonly, copy, nullable) NSData *stringBytes;             // the string resource asked for
@end

/// What the touch layer looks at as a finger lifts (touchState:; pt::engine::TouchBits).
typedef NS_OPTIONS(NSInteger, PTTouchState) {
    PTTouchStateCoat = 1 << 0,      // Grim: Manny's coat (his inventory) is open
    PTTouchStateHolding = 1 << 1,   // Grim: Manny holds something (a flick up puts it away)
    PTTouchStateTalking = 1 << 2,   // a line is being said and the player can't act (skipLine skips it)
};

/// startGame:'s exit code when ScummVM recognised no `gameId` in `dataPath` (pt::Host::kNoGame).
static const int PTScummVMNoGame = -3;

@interface PTScummVM : NSObject

/// One engine per process (ScummVM is built around globals).
@property (class, readonly, nonatomic) PTScummVM *shared;

/// The folder the engine sees as its whole filesystem (the app's
/// Application Support/PointyClicky, Paths): every path handed over below
/// must be inside it. Set once at launch, before the engine is first used;
/// unset, it is Documents, as ScummVM's ios7 backend has it.
@property (class, copy, nonatomic, nullable) NSString *filesRoot;

/// Where the bridge's own lines go (the app's AppLog, which says them to the system log
/// and keeps them for a problem report). Unset, they go to NSLog alone. Called on any thread.
@property (class, copy, nullable) void (^logSink)(NSString *line);

/// Where a SCUMM game keeps its flags (pt::flagsInVariables): YES when as bits of the
/// variables. The reader follows it; here for `-sync-test` to hold it.
+ (BOOL)flagsInVariablesForGame:(NSString *)gameId version:(int)version platform:(NSString *)platform;

/// The backend's pixel for game pixel `v` of `native`, its screen `backend` across (pt::backendPixel):
/// here for `-sync-test` to hold it.
+ (int)backendPixel:(int)v native:(int)native backend:(int)backend;

/// The view the game is drawn into. Put it on screen at a 16:10-ish frame; the
/// engine (re)fits itself whenever the view is laid out.
@property (readonly, nonatomic) UIView *gameView;

/// Whether the game's picture is drawn into `gameView` (YES, as ever). NO while nobody sees it
/// (the game cast to a TV, the phone only its trackpad: docs/tv/POC.md, round 12): the game runs
/// on as before, its screen still read (the cast, screenshots), but nothing is drawn or presented
/// (the backend's iOS7_hostDraws, ios7_host_draws.patch). YES again draws the whole screen at the
/// game's next frame. Main thread; kept across sessions.
@property (nonatomic) BOOL drawsPicture;

/// Virtual resolution of the running game; pointer coordinates are in this space.
@property (nonatomic) CGSize nativeSize;

/// YES between startGame: and the engine thread returning.
@property (readonly, nonatomic) BOOL isRunning;

/// YES once a game stopped with a fatal error (ScummVM's error(); the session ends with -2): its thread is
/// parked for good, holding the one engine this process has, so no game starts again until the
/// app itself is opened afresh (every startGame: is refused with -1). Its sound is stopped.
@property (readonly, nonatomic, getter=isBroken) BOOL broken;

/// Boots straight into `gameId` (a ScummVM game id such as "sky" or "monkey2";
/// "scumm:monkey2" also works) using the data in `dataPath` and saves in
/// `savePath` (both absolute paths inside filesRoot). `completion` is called on
/// the main thread with ScummVM's exit code when the session ends (0 = clean
/// quit, negative = refused or fatal error; PTScummVMNoGame: ScummVM found no
/// such game at `dataPath`, and its launcher, which it would have opened, never shows).
/// `loadSlot` >= 0 asks ScummVM to load that save as the game boots
/// (--save-slot), but SCUMM ignores it in this build, so the app always
/// passes -1 and loads the save itself once the engine is up.
/// Extra ScummVM start-up options for the next startGame:, e.g. @[@"--renderer=software"]
/// (the game list's `renderer`: a 3D game drawn at its own resolution). Cleared after use.
@property (nonatomic, copy, nullable) NSArray<NSString *> *extraArgs;
/// Extra keys for the next startGame:'s ini ([scummvm] section), e.g.
/// @{@"grim_mouse": @"true"}: Grim Fandango played point-and-click (Grim Mouse,
/// ScummVMKit/patches/grim_mouse.patch; needs grim-mouse.lab in the bundle).
/// Cleared after use.
@property (nonatomic, copy, nullable) NSDictionary<NSString *, NSString *> *extraSettings;
/// The shared MT-32 ROMs (the app's MT32 folder, inside filesRoot) for the next
/// startGame:, set only for a game whose music was arranged for the MT-32.
/// The folder goes on ScummVM's search path (--extrapath, beside the game
/// folder's own extrapath) and the music through the MT-32 emulator, if both
/// files of one machine are there. Cleared after use.
@property (nonatomic, copy, nullable) NSString *mt32Path;
/// The file of the save the next startGame: boots into (`loadSlot`), from the
/// app (SaveFiles, the one place save-file names live), so it can be looked at
/// before the engine is up: Broken Sword II's conversation guard. Cleared after use.
@property (nonatomic, copy, nullable) NSString *bootSaveFile;

- (void)startGame:(NSString *)gameId
         dataPath:(NSString *)dataPath
         savePath:(NSString *)savePath
         loadSlot:(NSInteger)loadSlot
       completion:(void (^)(int exitCode))completion;

/// Moves the game cursor (a mouse-move event).
- (void)moveToX:(int)x y:(int)y;
/// Presses or releases a mouse button at a game position. Send `down` and, a
/// few dozen milliseconds later, `!down`; engines poll and may miss a same-frame pair.
- (void)button:(PTScummVMButton)button down:(BOOL)down x:(int)x y:(int)y;
/// Escape key press+release (skips cutscenes and dialogue in most engines).
- (void)keyEscape;
/// Generic key press (release follows 50 ms later). `keycode` is a
/// Common::KeyCode (see PTScummVMKey), `ascii` the character it types, or 0.
- (void)sendKey:(int)keycode ascii:(int)ascii;
/// One half of a key press, for keys a game reads as HELD (the dev rig's
/// `key` steps). `keycode` is a Common::KeyCode (273 Up, 274 Down, 275 Right,
/// 276 Left, 304 Left Shift, 13 Return, or the character's), `ascii` the
/// character or 0. A down for a key already held, or an up for one that
/// isn't, is ignored.
- (void)key:(int)keycode ascii:(int)ascii down:(BOOL)down;
/// The same, with modifier keys held with it (Common::KeyState's flags: KBD_CTRL 1, KBD_ALT 2, KBD_SHIFT 4; GameShortcut):
/// a game's own shortcut, as Leisure Suit Larry's Alt+X skips its age quiz (GameShortcut).
- (void)key:(int)keycode ascii:(int)ascii down:(BOOL)down modifiers:(int)modifiers;
/// Lets go of every key held with key:ascii:down:. Also done by pause:YES and
/// when the session ends, so a held key never outlives the touch that held it.
- (void)releaseAllKeys;

/// One look as a finger lifts (GameEngine.touchState, for TouchLayer): Grim's
/// coat and hand, from the game's own Lua, and whether a line is being said
/// that a tap should skip (pt::engine::touchState). Empty when nothing runs.
- (void)touchState:(void (^)(PTTouchState state))completion;
/// The running engine's own skip-line input (pt::engine::lineSkip: SCUMM '.',
/// Queen Space, Blade Runner Return, TLJ Escape, AGOS the right button, Lure a
/// click in the talk bubble, Grim the line's shut-up), asked again as it is
/// sent: nothing happens when no line is up by then (docs/SKIPLINE.md).
- (void)skipLine;
/// Keeps the game's cursor off the screen (a fight; a mouse off the picture: PlayMouse), or NO:
/// it is as the game itself has it (pt::engine::setCursorHidden, pt_cursor.h).
- (void)setCursorHidden:(BOOL)hidden;

/// Freezes the engine and its audio; NO resumes. Never once the session is quitting.
- (void)pause:(BOOL)paused;
/// Subtitles on or off in the running game, from its next line (pt::engine::setSubtitles).
- (void)setSubtitles:(BOOL)on;
/// The mixer in the running game, in ScummVM's 0-256 (pt::engine::setVolumes): music, speech, effects.
/// What the engine and its mixer then hold goes to the log.
- (void)setVolumesMusic:(int)music speech:(int)speech effects:(int)effects;
/// Asks the engine to quit; `completion` from startGame: fires when it has.
- (void)quit;
/// The session's state in one line, for the log (a start that waits, a boot that never came up).
@property (readonly, nonatomic) NSString *sessionDescription;

/// Captures the game screen (palette applied). Asynchronous because only the
/// engine thread may read the screen; `completion` runs on the main thread.
- (void)captureScreenshot:(void (^)(UIImage *_Nullable image))completion;

// MARK: Saves
//
// Slot 0 is the engine's autosave (written every `autosave_period` = 5 min
// when the game allows it); user saves go to slots 1...99. Save/load requests
// run on the engine thread between two frames, exactly where ScummVM's own
// Global Main Menu runs them; a paused engine services them after resume.
// SCUMM performs the actual save/load a frame later; `completion` waits for it,
// and for a save `ok` also means the file is on disk.

/// Whether the last started (or running) game's engine can list and write
/// saves (MetaEngine kSupportsListSaves + Engine kSupportsSavingDuringRuntime).
/// Known once the engine is in play or after the first listSaves:.
@property (readonly, nonatomic) BOOL supportsSaves;
/// The running game's highest save slot for the app (MetaEngine::getMaximumSaveSlot: 99 for
/// most, 95 for SAGA, 0 for an engine without slots), one lower when the engine's autosave
/// slot is its last (pt::engine::features: 23 for Groovie and Sanitarium, whose 24 is theirs; 98 for
/// Queen and Tucker). Known with featuresKnown, as supportsSaves and supportsState.
@property (readonly, nonatomic) NSInteger maximumSaveSlot;
/// What this session's engine can do (supportsSaves, maximumSaveSlot, supportsState) is
/// known: NO from each start until its engine is in play, asked twice a second until then
/// for as long as the session lasts (pt::Host's probe, the same rule).
@property (readonly, nonatomic) BOOL featuresKnown;
/// Lists the saves of the running game, or of the last game started in this
/// process when nothing runs (`startGame:` only records the target; the
/// listing then loads the engine plugins briefly without booting anything).
/// Also usable before any session by calling listSavesForGame:savePath:.
- (void)listSaves:(void (^)(NSArray<PTSaveInfo *> *saves))completion;
/// Same, for any game id / save folder, e.g. for the library before playing.
/// ScummVM's own game detection (the engines' detection tables, by file
/// contents) on each folder, which must be inside filesRoot. Completes on the
/// main thread with, per folder, what was recognised there (usually zero or
/// one game), each as ScummVM's DetectedGame describes it: "engine", "game",
/// "extra" (the variant: "SE", "CD", "Floppy", "Remastered", ""), "platform"
/// and "language" (ScummVM's codes: "pc", "windows", "fmtowns"; "en"),
/// "description" ("Monkey Island 2: LeChuck's Revenge (SE/DOS/English)"),
/// "target" (the preferred target: "-cd", "-demo", "-remastered" for the
/// advanced detector's flags) and "options" (the GUI options, as words).
/// Empty arrays while a game is running: the engine's singletons are busy,
/// so callers fall back to file names.
- (void)detectGamesIn:(NSArray<NSString *> *)folders completion:(void (^)(NSArray<NSArray<NSDictionary<NSString *, NSString *> *> *> *found))completion;
- (void)listSavesForGame:(NSString *)gameId savePath:(NSString *)savePath
              completion:(void (^)(NSArray<PTSaveInfo *> *saves))completion;
/// Whether the running game would accept a save right now (not during intros,
/// cutscenes or the game's own menus, depending on the engine).
- (void)canSaveNow:(void (^)(BOOL can))completion;
/// Whether the running game would accept a load right now (some scenes refuse every load
/// while you're in them: Monkey Island 2's coffin), as a load asks it (pt::engine::loadAllowed).
- (void)canLoadNow:(void (^)(BOOL can))completion;
/// Saves. `ok` means the save has been WRITTEN: SCUMM performs a requested save
/// on its next frame, and the completion waits for that frame (listSaves: too),
/// so a listing right after sees the new slot. Refused (NO) when the engine
/// does not allow saving at this moment (see quicksaveToSlot:).
- (void)saveToSlot:(int)slot name:(NSString *)name completion:(void (^)(BOOL ok))completion;
/// The same, with the save's picture: the game screen at its own resolution (palette applied, no
/// cursor or overlay: pt::engine::screenshot), taken on the engine thread as the save is asked for,
/// so it shows the moment the save holds. nil when the save wasn't written or the screen couldn't be
/// read (the save goes ahead without it).
- (void)saveToSlot:(int)slot name:(NSString *)name pictured:(void (^)(BOOL ok, UIImage *_Nullable picture))completion;
/// Loads; `ok` once the engine has performed the load (next frame for SCUMM).
- (void)loadSlot:(int)slot completion:(void (^)(BOOL ok))completion;
/// `force`: load even where the game has switched loading off, as ScummVM's
/// own start-into-a-save does. Only for Continue at boot (MI2's "Check one"
/// screen refuses loads; the game hasn't started yet, so nothing is lost).
- (void)loadSlot:(int)slot force:(BOOL)force completion:(void (^)(BOOL ok))completion;
/// Quicksave: accepted at any moment. SCUMM games (hosted) allow saving
/// anywhere, cutscenes and dialogue included, so this completes within a
/// frame or two; engines that refuse during a cutscene (sky, agos, tinsel)
/// keep the request and perform it at the first frame they allow, and the
/// completion fires only then (show "queued" until it does). NO if the session
/// ends first.
- (void)quicksaveToSlot:(int)slot name:(NSString *)name completion:(void (^)(BOOL ok))completion;
/// The text of the last message the engine wanted to show in a dialog (a save
/// or load failure, a missing disk, ...). Hosted engines never block on their
/// own dialogs; the text lands here (and in the log as "PTScummVM:") instead.
/// Read after a failed save/load; nil when there was none.
@property (readonly, nonatomic, copy, nullable) NSString *lastEngineMessage;
/// A game's own Save or Restore button, where it would open ScummVM's save
/// chooser (never shown here): the block is called on the main thread (save:
/// YES its Save, NO its Restore) and the game goes on having written and read
/// nothing, so the app does its own quick save or quick load (Sierra's games,
/// Drascula, DreamWeb, The 7th Guest; pt_host.h, setGameAskedHandler). nil (the
/// default): the engine does what it did before, a silent save to or load of slot 1.
@property (nonatomic, copy, nullable) void (^gameAskedHandler)(BOOL save);

// MARK: Audio

/// Whether the engine's mixer has an active speech / music channel (the
/// talkie voice of monster.sof, a CD track from Track*.fla, AdLib music, ...;
/// Audio::Mixer::hasActiveChannelOfType). Read from any thread; NO without a
/// running engine. Mostly for diagnostics: proves
/// the compressed-audio decoders are doing their job without listening.
@property (readonly, nonatomic) BOOL isSpeechPlaying;
@property (readonly, nonatomic) BOOL isMusicPlaying;
/// One line for the log: "speech=1 music=0 sfx=0 plain=0" (same source).
@property (readonly, nonatomic, copy) NSString *mixerStatus;
/// Debug builds only (ignored in Release): set before startGame:, the dev launches' silence
/// (DevArgs.muted). The engine's mixer is muted the moment the engine is in play (the features
/// probe's news, pt::engine::muteAll), over the ini's `mute=true` for an engine that never reads it.
@property (nonatomic) BOOL muteWhenUp;

// MARK: Game state (every reader: a row of the `readers` table in pt_host.cpp;
// ScummVMKit/README.md says what each reads)

/// YES when the running game's engine can report PTGameState: it has a row in pt_host.cpp's
/// `readers` table (ScummVMKit/README.md says what each reads). Known once the engine is in play (same probe as supportsSaves).
@property (readonly, nonatomic) BOOL supportsState;
/// The values the game's book names that its engine keeps by name rather than
/// in numbered arrays: key ("v89900002") -> its archive's key in the engine's
/// state store (the book's `probe` table; The Longest Journey). Each capture
/// reads them into `vars` under the same keys. Set from the main thread.
@property (nonatomic, copy, nullable) NSDictionary<NSString *, NSString *> *bookValues;
/// Reads the engine state on the engine thread (between two frames) and
/// completes on the main thread; nil when no game runs or the engine has no support.
- (void)captureState:(void (^)(PTGameState *_Nullable state))completion;
/// Everything the hint matcher reads, in one trip to the engine thread so it
/// all comes from the same frame: the state, every variable, bit, object state
/// and owner, and string resource `stringNumber` (-1: none). Same game check
/// as captureState.
- (void)captureFullState:(int)stringNumber completion:(void (^)(PTGameState *_Nullable state))completion;
/// Just the verb line ("Use monkey with pump"), for the -vmsentence check (and Android's hover tick until its Twin):
/// one trip, and only the verb line is read (PTScummProbe::sentence). nil when no game runs or it has no support.
- (void)captureSentence:(void (^)(NSString *_Nullable sentence))completion;
/// The room (scene, location) the running game is in, for every engine: one
/// small read-only adapter per engine (ScummVMKit/rooms). Completes on the
/// main thread with -1 when no game runs or the engine can't say yet. Numbers
/// mean what each engine's README row says; room maps use the same numbers.
- (void)currentRoom:(void (^)(NSInteger room))completion;
/// Research hook: every global script variable of the running SCUMM game
/// (index = variable number); nil without support. For finding which variable
/// tracks a puzzle (diff two captures).
- (void)captureRawVars:(void (^)(NSArray<NSNumber *> *_Nullable vars))completion;

// MARK: Driving the game (the book runner; SCUMM only)

/// Queues "verb objectA [with objectB]" exactly as a click would (doSentence).
- (void)act:(int)verb objectA:(int)objectA objectB:(int)objectB;
/// Presses a verb / dialogue choice by verb id (runInputScript, verb click).
- (void)pressVerb:(int)verbid;
/// Jumps to a room the way the debugger's "room" command does.
- (void)gotoRoom:(int)room;
/// Sentences queued but not yet run (0 = idle; -1 = no engine).
- (void)sentencesPending:(void (^)(int))completion;
/// A string resource's bytes, or nil (Atlantis: string 30 records each Indy Quotient award).
- (void)captureString:(int)number completion:(void (^)(NSData *_Nullable bytes))completion;
/// Every actor in use, in any room, as JSON (PTScummProbe::actorsJSON); nil without a SCUMM engine.
- (void)captureActors:(void (^)(NSString *_Nullable json))completion;

// MARK: The walkthrough lab: set game state directly (SCUMM only)

/// All queued and applied at the top of the engine's next frame, in order.
- (void)setVar:(int)var value:(int)value;
- (void)setBit:(int)bit value:(int)value;
- (void)setObject:(int)object state:(int)state;
- (void)setObject:(int)object owner:(int)owner;
/// Into the player's inventory, exactly as the game's pickupObject does it.
- (void)giveObject:(int)object fromRoom:(int)room;
/// Research hook: every object name of every room of the running SCUMM game as
/// JSON ({"rooms":[{"room","name","objects":[{"id","name"}]}],"actors":[...]});
/// loads each room resource briefly, so it takes a second or two. nil without support.
- (void)dumpObjectTable:(void (^)(NSString *_Nullable json))completion;

@end

NS_ASSUME_NONNULL_END
