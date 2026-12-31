// PTScummVM.mm — hosts ScummVM's ios7 backend inside PointyClicky.
//
// Compiled without ARC (the ios7 backend is MRC Objective-C++) and with the
// same defines as the static library. This mirrors what ScummVM's own
// iOS7AppDelegate does at launch — create an iPhoneView, build the OSystem,
// run iOS7_main() on a background queue — minus the UIApplication ownership,
// which the host app keeps. See ScummVMKit/README.md for the backend changes
// this relies on (all behind `iOS7_hosted`).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

// ScummVM headers first: common/types.h declares an enum with members named
// YES and NO, which UIKit (pulled in by PTScummVM.h) turns into macros.
#include "base/plugins.h"
#include "common/config-manager.h"
#include "common/events.h"
#include "common/keyboard.h"
#include "common/savefile.h"
#include "common/system.h"
#include "engines/engine.h"
#include "engines/metaengine.h"
#include "engines/savestate.h"
#include "engines/game.h"
#include "common/language.h"
#include "common/platform.h"
#include "common/fs.h"
#include "common/log.h"
#include "graphics/surface.h"
#include "backends/platform/ios7/ios7_common.h"
#include "backends/platform/ios7/ios7_video.h"
#include "backends/platform/ios7/ios7_app_delegate.h"
#include "backends/fs/chroot/chroot-fs-factory.h"
#include "backends/saves/default/default-saves.h"
#include "engines/scumm/pt_state.h"
#include "PTSword2Probe.h"               // Broken Sword II: its conversations kept out of saves
#pragma push_macro("YES")
#undef YES                               // mixer.h spells DisposeAfterUse::YES; ObjC's YES macro would eat it
#include "audio/mixer.h"
#pragma pop_macro("YES")

// The logic both platforms share (Android: android/engine/src/main/cpp/pt_jni.cpp):
// the readers table, the room adapters, the save rule and request, the listings,
// detection, the mixer's reads, the ini of a start. This file keeps the iOS shell:
// the view, the session and its engine-thread queue, the ObjC shapes.
#include "pt_host.h"
#include <memory>
#include "pt_cursor.h"

// ConfMan's instance lives in the engine library (DECLARE_SINGLETON): declared here, never defined (as pt_host.cpp's).
template<> Common::ConfigManager *Common::Singleton<Common::ConfigManager>::_singleton;

#import "PTScummVM.h"
#import "PTCast.h"

#include <string>
#include <numeric>
#include <vector>
#include <map>
#include <optional>

// Every line the bridge writes for itself (24 Dec 2026): to the app's log keeper
// (Swift's AppLog, through logSink) once it is set, which says it to the system log too;
// to NSLog alone before then. Any thread. This file is MRC: the block is copied and released.
static void (^s_logSink)(NSString *) = nil;
static NSLock *s_logLock = [[NSLock alloc] init];
static void PTLog(NSString *format, ...) NS_FORMAT_FUNCTION(1, 2);
static void PTLog(NSString *format, ...) {
    va_list ap;
    va_start(ap, format);
    NSString *line = [[NSString alloc] initWithFormat:format arguments:ap];
    va_end(ap);
    [s_logLock lock];
    void (^sink)(NSString *) = [s_logSink retain];
    [s_logLock unlock];
    if (sink) sink(line); else NSLog(@"%@", line);
    [sink release];
    [line release];
}

static inline bool engineInPlay() { return pt::engine::inPlay(); }

// The engine's warnings into the app's log, through the shared gate (pt_host.h, WarningGate): any thread.
// Its errors come by the backend's fatal path (PTScummVMHostError), its debug lines never.
static void PTEngineLogHeard(LogMessageType::Type type, int, uint32, const char *message) {
    if (type != LogMessageType::kWarning) return;
    std::string kept = pt::warnings().pass(message);
    if (!kept.empty()) PTLog(@"%s", kept.c_str());
}

// Declared extern by the backend and normally defined by ios7_main.mm, which
// is left out of the library because it defines main().
// base_main_no_launcher.patch: a start that would have opened ScummVM's launcher (no such game
// at the path) ended instead. Read on the engine thread as iOS7_main returns.
extern bool pt_launcherRefused;

int iOS7_argc = 0;
char **iOS7_argv = nullptr;

// Backend -> host callbacks (engine thread).
static void PTScummVMHostError(const char *message);
static void PTScummVMHostScreenshot(const unsigned char *rgba, int width, int height);
static void PTScummVMHostRun();

/// Work queued for the engine thread; `alive` is NO when the session ended first.
typedef void (^PTEngineJob)(BOOL alive);

// MARK: - PTSaveInfo

@implementation PTSaveInfo {
    int _slot;
    NSString *_name;
    NSDate *_date;
    NSTimeInterval _playTime;
    UIImage *_thumbnail;
    BOOL _isAutosave;
}
@synthesize slot = _slot, name = _name, date = _date, playTime = _playTime, thumbnail = _thumbnail, isAutosave = _isAutosave;

- (instancetype)initWithSlot:(int)slot name:(NSString *)name date:(NSDate *)date
                    playTime:(NSTimeInterval)playTime thumbnail:(UIImage *)thumbnail autosave:(BOOL)autosave {
    if ((self = [super init])) {
        _slot = slot;
        _name = [name copy];
        _date = [date retain];
        _playTime = playTime;
        _thumbnail = [thumbnail retain];
        _isAutosave = autosave;
    }
    return self;
}

- (void)dealloc {
    [_name release];
    [_date release];
    [_thumbnail release];
    [super dealloc];
}

- (NSString *)description {
    return [NSString stringWithFormat:@"<PTSaveInfo slot=%d name=\"%@\" date=%@ play=%.0fs thumb=%@ auto=%d>",
            _slot, _name, _date, _playTime, _thumbnail ? NSStringFromCGSize(_thumbnail.size) : @"none", _isAutosave];
}

@end

// MARK: - PTGameObject / PTGameState

/// A raw read's numbers, as the app gets them (autoreleased).
static NSArray<NSNumber *> *numbersFrom(const std::vector<int> &v) {
    NSMutableArray<NSNumber *> *a = [NSMutableArray arrayWithCapacity:v.size()];
    for (int n : v) [a addObject:@(n)];
    return a;
}

/// A raw read's bytes (retained, +1).
static NSData *dataFrom(const std::vector<unsigned char> &v) {
    return [[NSData alloc] initWithBytes:v.data() length:v.size()];
}

/// Engine strings are the game's own 8-bit text (DOS code page); Latin-1 never fails.
static NSString *stringFromGame(const std::string &s) {
    return [[[NSString alloc] initWithBytes:s.data() length:s.size() encoding:NSISOLatin1StringEncoding] autorelease] ?: @"";
}

@implementation PTGameObject {
    int _id;
    NSString *_name;
    CGRect _rect;
    int _state;
    BOOL _isActor;
}
@synthesize id = _id, name = _name, rect = _rect, state = _state, isActor = _isActor;

- (instancetype)initWithObject:(const pt::Object &)o {
    if ((self = [super init])) {
        _id = o.id;
        _name = [stringFromGame(o.name) copy];
        _rect = o.hasRect ? CGRectMake(o.x, o.y, o.w, o.h) : CGRectNull;
        _state = o.state;
        _isActor = o.isActor;
    }
    return self;
}

- (void)dealloc {
    [_name release];
    [super dealloc];
}

- (NSString *)description {
    return [NSString stringWithFormat:@"<PTGameObject %d \"%@\" %@ state=%d%@>", _id, _name,
            CGRectIsNull(_rect) ? @"(no rect)" : NSStringFromCGRect(_rect), _state, _isActor ? @" actor" : @""];
}

@end

@implementation PTGameState {
    int _room;
    NSString *_roomName;
    NSArray<PTGameObject *> *_objects;
    NSArray<NSString *> *_inventory;
    NSArray<NSNumber *> *_inventoryIds;
    NSArray<NSString *> *_recentText;
    NSString *_sentence;
    NSArray<NSString *> *_verbs;
    BOOL _inCutscene;
    NSDictionary<NSString *, NSNumber *> *_vars;
    NSArray<NSNumber *> *_rawVars;
    NSData *_bits, *_objectStates, *_owners, *_stringBytes;
}
@synthesize room = _room, roomName = _roomName, objects = _objects, inventory = _inventory, inventoryIds = _inventoryIds, recentText = _recentText,
            sentence = _sentence, verbs = _verbs, inCutscene = _inCutscene, vars = _vars,
            rawVars = _rawVars, bits = _bits, objectStates = _objectStates, owners = _owners, stringBytes = _stringBytes;

static NSArray<NSString *> *stringsFromGame(const std::vector<std::string> &v) {
    NSMutableArray *a = [NSMutableArray arrayWithCapacity:v.size()];
    for (const std::string &s : v) [a addObject:stringFromGame(s)];
    return a;
}

/// A reader's frame (pt::engine::capture), the rest of it (`rawVars`...) only when
/// captureFullState asked for it.
- (instancetype)initWithState:(const pt::State &)st {
    if ((self = [super init])) {
        _room = st.room;
        _roomName = [stringFromGame(st.roomName) copy];
        NSMutableArray *objects = [NSMutableArray arrayWithCapacity:st.objects.size()];
        for (const pt::Object &o : st.objects) {
            PTGameObject *obj = [[PTGameObject alloc] initWithObject:o];
            [objects addObject:obj];
            [obj release];
        }
        _objects = [objects copy];
        _inventory = [stringsFromGame(st.inventory) copy];
        NSMutableArray *ids = [NSMutableArray arrayWithCapacity:st.inventoryIds.size()];
        for (int id : st.inventoryIds) [ids addObject:@(id)];
        _inventoryIds = [ids copy];
        _recentText = [stringsFromGame(st.recentText) copy];
        _sentence = [stringFromGame(st.sentence) copy];
        _verbs = [stringsFromGame(st.verbs) copy];
        _inCutscene = st.inCutscene;
        NSMutableDictionary *vars = [NSMutableDictionary dictionaryWithCapacity:st.vars.size()];
        for (const auto &kv : st.vars) vars[stringFromGame(kv.first)] = @(kv.second);
        _vars = [vars copy];
        if (st.rawVars) _rawVars = [numbersFrom(*st.rawVars) copy];
        if (st.bits) _bits = dataFrom(*st.bits);
        if (st.objectStates) _objectStates = dataFrom(*st.objectStates);
        if (st.owners) _owners = dataFrom(*st.owners);
        if (st.stringBytes) _stringBytes = dataFrom(*st.stringBytes);
    }
    return self;
}

- (void)dealloc {
    [_roomName release];
    [_objects release];
    [_inventory release];
    [_inventoryIds release];
    [_recentText release];
    [_sentence release];
    [_verbs release];
    [_vars release];
    [_rawVars release];
    [_bits release];
    [_objectStates release];
    [_owners release];
    [_stringBytes release];
    [super dealloc];
}

- (NSString *)description {
    return [NSString stringWithFormat:@"<PTGameState room=%d \"%@\" objects=%lu inventory=%@ sentence=\"%@\" cutscene=%d text=%@>",
            _room, _roomName, (unsigned long)_objects.count, _inventory, _sentence, _inCutscene, _recentText];
}

@end

// MARK: - Game view

/// The view Swift gets. Owns the engine's iPhoneView and, because the engine
/// can only size its render buffer once the view has a real frame, kicks off
/// the pending session from the first non-empty layout.
@interface PTScummVMGameView : UIView
@property (nonatomic, readonly) iPhoneView *engineView;
@property (nonatomic, copy, nullable) void (^onFirstLayout)(void);
@end

@implementation PTScummVMGameView

- (instancetype)initWithFrame:(CGRect)frame {
    if ((self = [super initWithFrame:frame])) {
        self.backgroundColor = UIColor.blackColor;
        self.multipleTouchEnabled = NO;
        _engineView = [[iPhoneView alloc] initWithFrame:self.bounds];   // creates the EAGL context
        [self addSubview:_engineView];
        [iOS7AppDelegate setHostView:_engineView];
    }
    return self;
}

- (void)layoutSubviews {
    [super layoutSubviews];
    _engineView.frame = self.bounds;
    if (self.onFirstLayout && !CGRectIsEmpty(self.bounds)) {
        void (^start)(void) = [[self.onFirstLayout copy] autorelease];
        self.onFirstLayout = nil;
        start();
    }
}

- (void)dealloc {
    [_engineView release];
    [_onFirstLayout release];
    [super dealloc];
}

@end

// MARK: - Image helpers

/// RGBA bytes (R first in memory, alpha ignored) -> UIImage. Safe on any thread.
static UIImage *imageFromRGBA(const void *rgba, int width, int height, int pitch) {
    UIImage *image = nil;
    CGColorSpaceRef rgb = CGColorSpaceCreateDeviceRGB();
    CGContextRef ctx = CGBitmapContextCreate((void *)rgba, width, height, 8, pitch, rgb,
                                             kCGImageAlphaNoneSkipLast | kCGBitmapByteOrder32Big);
    if (ctx) {
        CGImageRef cg = CGBitmapContextCreateImage(ctx);
        image = [UIImage imageWithCGImage:cg];
        CGImageRelease(cg);
        CGContextRelease(ctx);
    }
    CGColorSpaceRelease(rgb);
    return image;
}

// MARK: - Save listing (pt::engine reads it; the ObjC shape here)

/// The core's saves as PTSaveInfo: the date in local time, the thumbnail as a UIImage (any thread).
static NSArray<PTSaveInfo *> *savesFrom(const std::vector<pt::Save> &saves) {
    NSMutableArray<PTSaveInfo *> *result = [NSMutableArray array];
    for (const pt::Save &s : saves) {
        NSDate *date = nil;
        if (s.year) {
            NSDateComponents *c = [[[NSDateComponents alloc] init] autorelease];
            c.year = s.year; c.month = s.month; c.day = s.day; c.hour = s.hour; c.minute = s.minute;
            date = [NSCalendar.currentCalendar dateFromComponents:c];
        }
        UIImage *thumb = s.thumbnail.empty() ? nil : imageFromRGBA(s.thumbnail.data(), s.thumbWidth, s.thumbHeight, s.thumbWidth * 4);
        PTSaveInfo *info = [[PTSaveInfo alloc] initWithSlot:s.slot
                                                       name:[NSString stringWithUTF8String:s.name.c_str()] ?: @""
                                                       date:date
                                                   playTime:s.playTime
                                                  thumbnail:thumb
                                                   autosave:s.isAutosave];
        [result addObject:info];
        [info release];
    }
    return result;
}

// MARK: - PTScummVM

@implementation PTScummVM {
    PTScummVMGameView *_view;
    dispatch_queue_t _engineQueue;       // serial: scummvm_main() and, between sessions, save listings
    std::vector<std::string> _args;      // argv storage; ScummVM keeps pointers into it
    std::vector<char *> _argv;
    void (^_completion)(int);
    void (^_queuedStart)(void);          // a startGame: that arrived while the previous session was quitting
    NSMutableArray<PTEngineJob> *_nextJobs;   // asked for while _queuedStart waits: the next game's (main thread)
    NSMutableArray<void (^)(UIImage *)> *_screenshotCompletions;
    NSMutableArray<PTEngineJob> *_jobs;  // guarded by @synchronized(_jobs); drained on the engine thread
    NSString *_gameId;                   // last target started, for listSaves: between sessions
    NSString *_wantedGameId;             // the game the host asked for last, even while an older session winds down
    NSString *_savePath;                 // its chroot save folder ("/Saves")
    BOOL _paused;
    BOOL _quitSent;                      // one kInputHostQuit per session, never one for the next
    BOOL _broken;                        // a fatal error parked the engine thread for good
    NSUInteger _session;                 // counts starts: what a session's own features probe goes by
    BOOL _suspendPending;                // -suspend's 50 ms retry is waiting (one at a time)
    NSString *_lastEngineMessage;
    void (^_gameAskedHandler)(BOOL);
    std::map<int, int> _heldKeys;        // key:ascii:down: keys now down (keycode -> ascii); main thread
}

@synthesize isRunning = _isRunning;
@synthesize supportsSaves = _supportsSaves;
@synthesize maximumSaveSlot = _maximumSaveSlot;
@synthesize featuresKnown = _featuresKnown;
@synthesize supportsState = _supportsState;
@synthesize lastEngineMessage = _lastEngineMessage;

static PTScummVM *s_shared;

+ (PTScummVM *)shared {
    static dispatch_once_t once;
    dispatch_once(&once, ^{ s_shared = [[PTScummVM alloc] init]; });
    return s_shared;
}

- (instancetype)init {
    if ((self = [super init])) {
        _nativeSize = CGSizeMake(320, 200);
        _drawsPicture = YES;
        _engineQueue = dispatch_queue_create("app.apexx.pointyclicky.scummvm", DISPATCH_QUEUE_SERIAL);
        _screenshotCompletions = [[NSMutableArray alloc] init];
        _jobs = [[NSMutableArray alloc] init];
        _nextJobs = [[NSMutableArray alloc] init];
        iOS7_hosted = true;
        iOS7_hostErrorHandler = &PTScummVMHostError;
        iOS7_hostScreenshotHandler = &PTScummVMHostScreenshot;
        iOS7_hostRunHandler = &PTScummVMHostRun;
        PTScummProbe::setHosted(true);       // SCUMM: save anywhere, no "Successfully saved" dialog
    }
    return self;
}

- (UIView *)gameView {
    if (!_view)
        _view = [[PTScummVMGameView alloc] initWithFrame:CGRectZero];
    return _view;
}

- (iPhoneView *)engineView { return ((PTScummVMGameView *)self.gameView).engineView; }

// MARK: - The engine's root

// ScummVM's ios7 backend sees the host's files through a chroot filesystem
// (backends/fs/chroot) rooted at Documents: OSystem_iOS7's constructor makes
// a ChRootFilesystemFactory on iOS7_getDocumentsDir(), and its save manager
// (SandboxedSaveFileManager) resolves removals against the same folder. Every
// path the engine is given (-p, --savepath, --config, extrapath) is relative
// to that root, so nothing outside it can be played, saved or detected. Since
// 26 Nov 2026 the player's data is in Application Support (the app's Paths),
// so the root is moved there here, from the outside, before the engine first
// uses either: the OSystem's filesystem factory and save manager (OSystem
// members, protected) are replaced by the same two classes on the new root.
// No engine patch, so no rebuild of the libraries. Left on Documents: the
// backend's log (iOS7_main; moved out below in release builds), its chdir,
// and clearState's removal of the suspend-state file, which saveState now
// writes in the new root (that file is only read when no engine runs, which
// never happens in a hosted session).

static NSString *s_filesRoot = nil;       // what the app asked for (Paths.appSupport)
static NSString *s_engineRoot = nil;      // the root the engine really has, once built

static NSString *documentsDir() { return [NSString stringWithUTF8String:iOS7_getDocumentsDir().c_str()]; }

/// Reaches OSystem's protected members through a derived class (never made).
struct PTSystemAccess : OSystem {
    static FilesystemFactory *OSystem::*filesystem() { return &PTSystemAccess::_fsFactory; }
    static Common::SaveFileManager *OSystem::*saves() { return &PTSystemAccess::_savefileManager; }
};

/// The backend's own SandboxedSaveFileManager (ios7_osys_main.cpp), on our root.
class PTSandboxedSaveFileManager : public DefaultSaveFileManager {
    Common::Path _root;
public:
    PTSandboxedSaveFileManager(const Common::Path &root, const Common::Path &defaultSavepath)
        : DefaultSaveFileManager(defaultSavepath), _root(root) {}
    Common::ErrorCode removeFile(const Common::FSNode &fileNode) override {
        Common::Path real(_root.join(fileNode.getPath()));
        if (remove(real.toString(Common::Path::kNativeSeparator).c_str()) == 0) return Common::kNoError;
        if (errno == EACCES) return Common::kWritePermissionDenied;
        if (errno == ENOENT) return Common::kPathDoesNotExist;
        return Common::kUnknownError;
    }
};

/// Builds the OSystem (main thread) and, the first time, moves its root to
/// filesRoot. Every use of the engine starts here (and chrootPath, which
/// every path goes through). Should the save manager
/// already exist (it can't: only the calls after this one make it), the root
/// stays Documents and chrootPath refuses anything outside it, so a game out
/// of reach is refused rather than run on the wrong files.
static void PTBuildSystem() {
    [PTScummVM.shared gameView];             // the OSystem wants its view
    iOS7_buildSharedOSystemInstance();
    if (s_engineRoot) return;
    s_engineRoot = [documentsDir() copy];
    NSString *root = s_filesRoot.stringByStandardizingPath;
    if (!root.length || [root isEqualToString:s_engineRoot]) return;
    OSystem *before = g_system;              // g_system stays as it was (unset until a first session)
    iOS7_hostEnsureSystem();
    OSystem *sys = g_system;
    g_system = before;
    if (!sys || sys->*PTSystemAccess::saves()) {
        PTLog(@"PTScummVM: the engine's root stays %@ (save manager already made)", s_engineRoot);
        return;
    }
    [NSFileManager.defaultManager createDirectoryAtPath:root withIntermediateDirectories:YES attributes:nil error:nil];
    ChRootFilesystemFactory *fs = new ChRootFilesystemFactory(Common::String(root.fileSystemRepresentation));
    Common::String bundle = iOS7_getAppBundleDir();
    if (!bundle.empty()) fs->addVirtualDrive("appbundle:", bundle);    // as the backend's own has
#if DEBUG
    // Debug builds: Documents too, read-only, for the dev tools' inputs (-detect).
    fs->addVirtualDrive("documents:", documentsDir().fileSystemRepresentation);
#endif
    // The old factory is left alone (a few bytes): nothing may still hold it.
    sys->*PTSystemAccess::filesystem() = fs;
    sys->*PTSystemAccess::saves() = new PTSandboxedSaveFileManager(
        Common::Path(root.fileSystemRepresentation, Common::Path::kNativeSeparator), "/Savegames");
    [s_engineRoot release];
    s_engineRoot = [root copy];
    PTLog(@"PTScummVM: the engine's root is %@", root);
}

/// Release builds: the backend's log goes from Documents to the engine's root
/// once iOS7_main has it open (the open file follows the rename; one volume),
/// replacing the last launch's. Debug builds keep it in Documents for the dev
/// tools (smoke.py, the rigs).
static void PTMoveLogOutOfDocuments() {
#if !DEBUG
    static BOOL done = NO;
    if (done || !s_engineRoot || [s_engineRoot isEqualToString:documentsDir()]) return;
    done = YES;
    NSString *from = [documentsDir() stringByAppendingPathComponent:@"scummvm.log"];
    NSString *to = [s_engineRoot stringByAppendingPathComponent:@"scummvm.log"];
    if ([NSFileManager.defaultManager fileExistsAtPath:from]) rename(from.fileSystemRepresentation, to.fileSystemRepresentation);
#endif
}

/// Host paths go to the engine relative to its root ("/Games/Beneath a Steel
/// Sky/Game"); nil for one outside it. Debug builds also reach Documents
/// (read-only, "documents:/...").
static NSString *chrootPath(NSString *absolute) {
    PTBuildSystem();                         // the root is settled with the OSystem (main thread)
    NSString *root = s_engineRoot;
    NSString *path = absolute.stringByStandardizingPath;
    if ([path isEqualToString:root]) return @"/";
    if ([path hasPrefix:[root stringByAppendingString:@"/"]]) return [path substringFromIndex:root.length];
#if DEBUG
    NSString *docs = documentsDir();
    if (![root isEqualToString:docs] && [path hasPrefix:[docs stringByAppendingString:@"/"]])
        return [@"documents:" stringByAppendingString:[path substringFromIndex:docs.length]];
#endif
    return nil;
}

// MARK: - Session

+ (NSString *)filesRoot { return s_filesRoot; }
+ (void (^)(NSString *))logSink { [s_logLock lock]; auto sink = [[s_logSink retain] autorelease]; [s_logLock unlock]; return sink; }
+ (void)setLogSink:(void (^)(NSString *))sink {
    [s_logLock lock];
    auto old = s_logSink;
    s_logSink = [sink copy];
    [s_logLock unlock];
    [old release];
}
+ (void)setFilesRoot:(NSString *)root {
    if (s_engineRoot) { PTLog(@"PTScummVM: filesRoot set after the engine was built; stays %@", s_engineRoot); return; }
    [s_filesRoot release];
    s_filesRoot = [root copy];
}

+ (BOOL)flagsInVariablesForGame:(NSString *)gameId version:(int)version platform:(NSString *)platform {
    return pt::flagsInVariables(gameId.UTF8String, version, platform.UTF8String);
}

+ (int)backendPixel:(int)v native:(int)native backend:(int)backend {
    return pt::backendPixel(v, native, backend);
}

- (void)startGame:(NSString *)gameId dataPath:(NSString *)dataPath savePath:(NSString *)savePath
         loadSlot:(NSInteger)loadSlot completion:(void (^)(int))completion {
    NSString *data = chrootPath(dataPath), *saves = chrootPath(savePath);
    NSString *bareId = [gameId componentsSeparatedByString:@":"].lastObject;   // "scumm:monkey2" -> "monkey2"
    [_wantedGameId release];
    _wantedGameId = [bareId copy];
    if (_broken || !data || !saves) {
        PTLog(@"PTScummVM: refusing to start (broken=%d data=%@ saves=%@)", _broken, data, saves);
        completion(-1);
        return;
    }
    if (_isRunning) {
        // Play -> quit -> play again: the old session is still winding down. Run
        // this start as soon as it has ended (only the latest request is kept).
        PTLog(@"PTScummVM: startGame:%@ while a session runs - quitting it first (%@)", gameId, self.sessionDescription);
        // A start already waiting is replaced: what was asked for it (its Continue's load) was
        // that game's, never this one's, so it is answered as a session that ended.
        if (_queuedStart && _nextJobs.count) {
            NSArray<PTEngineJob> *dropped = [[_nextJobs copy] autorelease];
            [_nextJobs removeAllObjects];
            for (PTEngineJob job in dropped) job(NO);
        }
        [_queuedStart release];
        _queuedStart = [^{ [self startGame:gameId dataPath:dataPath savePath:savePath loadSlot:loadSlot completion:completion]; } copy];
        // Always sent again, woken first: a quit asked for before may never have
        // landed (the session suspended after it), and this start waits on it.
        _quitSent = NO;
        [self quit];
        return;
    }
    [NSFileManager.defaultManager createDirectoryAtPath:savePath withIntermediateDirectories:YES attributes:nil error:nil];
    for (const std::string &hero : pt::carryHeroes(bareId.UTF8String, savePath.UTF8String)) PTLog(@"PTScummVM: hero carried over: %s", hero.c_str());

    // Our few preferences live in one ini next to the engine's own log file.
    // Rewritten on every start so the keys below always win. It holds no game
    // domains, so the transient target ScummVM creates is named after the game id.
    // scummvm_main() registers the usual defaults (Base::registerDefaults) before
    // any engine reads them; the engine-facing ones are still spelled out here so
    // the behaviour does not hinge on that, and so they are easy to tweak.
    // The best available, never a choice: if the game folder carries the MT-32
    // ROMs, the music plays through the MT-32 emulator, which is the sound the
    // LucasArts composers wrote for. Only when both ROMs are really there: the
    // driver pops a (hostile, modal) dialog when they are missing.
    std::vector<std::string> names;
    for (NSString *f in [NSFileManager.defaultManager contentsOfDirectoryAtPath:dataPath error:nil] ?: @[]) names.push_back(f.UTF8String);
    BOOL mt32 = pt::hasRomPair(names);
    // Setup's MT-32 sound (12 Nov 2026): the ROMs added once, outside every game,
    // handed over only for a game whose music was arranged for the MT-32 (the app
    // decides). ScummVM opens them through SearchMan, so the folder goes in as a
    // second extra path: --extrapath lands in the session domain, which base/main.cpp
    // adds first, and the ini's app-domain extrapath (the game folder) is added after
    // it, as before. Nothing is copied into the game.
    NSString *sharedROMs = nil;
    if (!mt32 && self.mt32Path) {
        NSString *dir = chrootPath(self.mt32Path);
        NSFileManager *fm = NSFileManager.defaultManager;
        BOOL pair = NO;
        for (NSString *prefix in @[@"CM32L_", @"MT32_"])
            pair = pair || ([fm fileExistsAtPath:[self.mt32Path stringByAppendingPathComponent:[prefix stringByAppendingString:@"CONTROL.ROM"]]]
                         && [fm fileExistsAtPath:[self.mt32Path stringByAppendingPathComponent:[prefix stringByAppendingString:@"PCM.ROM"]]]);
        if (dir && pair) { sharedROMs = dir; mt32 = YES; }
    }
    self.mt32Path = nil;
    PTLog(@"PTScummVM: music %@", !mt32 ? @"auto" : sharedROMs ? [NSString stringWithFormat:@"MT-32 emulated (shared ROMs in %@)", sharedROMs]
                                                              : @"MT-32 emulated (ROMs in the game folder)");
    std::map<std::string, std::string> extra;   // sorted by key, as the ini always was
    for (NSString *key in self.extraSettings) extra[key.UTF8String] = self.extraSettings[key].UTF8String;
    self.extraSettings = nil;
    NSString *ini = @(pt::iniText(data.UTF8String, mt32, extra).c_str());   // the keys and their reasons: pt_host.cpp
    [ini writeToFile:[s_engineRoot stringByAppendingPathComponent:@"scummvm.ini"] atomically:YES
            encoding:NSUTF8StringEncoding error:nil];

    _args = { "scummvm", "--config=/scummvm.ini",
              std::string("--savepath=") + saves.UTF8String };
    // Broken Sword II boots into its save itself (Continue at boot): one made inside a
    // conversation would crash it, so the game opens on its own panel instead.
    NSString *file = [[self.bootSaveFile retain] autorelease];
    self.bootSaveFile = nil;
    if (loadSlot >= 0 && file && [bareId isEqualToString:@"sword2"]) {
        if (!PTSword2Probe::saveFileLoads(file.fileSystemRepresentation)) {
            PTLog(@"PTScummVM: not booting into %@: a save made inside a conversation", file.lastPathComponent);
            loadSlot = -1;
        }
    }
    if (loadSlot >= 0) _args.push_back(std::string("--save-slot=") + std::to_string((long)loadSlot));
    if (sharedROMs) _args.push_back(std::string("--extrapath=") + sharedROMs.UTF8String);
    for (NSString *extra in self.extraArgs ?: @[]) _args.push_back(extra.UTF8String);
    self.extraArgs = nil;
    _args.push_back("-p"); _args.push_back(data.UTF8String); _args.push_back(gameId.UTF8String);
    _argv.clear();
    for (auto &a : _args) _argv.push_back(&a[0]);
    PTLog(@"PTScummVM: args %s", [[NSString stringWithFormat:@"%s", std::accumulate(_args.begin(), _args.end(), std::string(), [](const std::string &acc, const std::string &x) { return acc + " " + x; }).c_str()] UTF8String]);
    iOS7_argc = (int)_argv.size();
    iOS7_argv = _argv.data();

    [_gameId release];
    _gameId = [bareId copy];
    [_savePath release];
    _savePath = [saves copy];
    [_completion release];
    _completion = [completion copy];
    _isRunning = YES;
    _paused = NO;
    _quitSent = NO;
    _featuresKnown = NO;    // not known again until this game's engine is in play (PlayView waits on it before Continue)
    _supportsSaves = NO;
    _supportsState = NO;
    _maximumSaveSlot = 0;
    _session++;
    Common::setLogWatcher(PTEngineLogHeard);
    std::string unkept = pt::warnings().reset();             // a session that never ended (a fatal) says its count here
    if (!unkept.empty()) PTLog(@"%s", unkept.c_str());

    PTScummVMGameView *view = (PTScummVMGameView *)self.gameView;
    __block PTScummVM *me = self;
    void (^launch)(void) = ^{
        InternalEvent stale;                                     // nothing from before this session
        while ([view.engineView fetchEvent:&stale]) {}
        BOOL pending;                                            // jobs queued between startGame: and now
        @synchronized(me->_jobs) { pending = me->_jobs.count > 0; }
        if (pending) [view.engineView addEvent:InternalEvent(kInputHostRun, 0, 0)];
        PTBuildSystem();                                         // must happen on the main thread
        iOS7_hostDraws = me->_drawsPicture;                      // no engine thread runs yet
        dispatch_async(me->_engineQueue, ^{
            pt_launcherRefused = false;
            iOS7_main(iOS7_argc, iOS7_argv);                     // returns when the game quits
            int code = pt_launcherRefused ? PTScummVMNoGame : 0;
            dispatch_async(dispatch_get_main_queue(), ^{ [me sessionEndedWithCode:code]; });
        });
        [me probeEngineFeatures];
        [me runOnEngine:^(BOOL alive) { if (alive) PTMoveLogOutOfDocuments(); }];   // iOS7_main has it open by then
    };
    if (CGRectIsEmpty(view.bounds))
        view.onFirstLayout = launch;
    else
        launch();
}

- (void)sessionEndedWithCode:(int)code {
    if (!_isRunning) return;
    PTLog(@"PTScummVM: session ended with code %d (quit requested by host: %d)", code, _quitSent);
    std::string unkept = pt::warnings().reset();
    if (!unkept.empty()) PTLog(@"%s", unkept.c_str());
    _isRunning = NO;
    // Nothing suspended carries into the next session (its boot would wait on a resume no one sends).
    if (_paused) { _paused = NO; [self.engineView applicationResume]; }
    _heldKeys.clear();                   // the engine is gone, and its idea of what's held with it
    pt::cursorSessionEnded();            // and the game's cursor hidden by us (pt_cursor.h)
    [self failPendingJobs];
    void (^completion)(int) = _completion;
    _completion = nil;
    if (completion) {
        completion(code);
        [completion release];
    }
    if (_queuedStart) {
        void (^next)(void) = [_queuedStart autorelease];
        _queuedStart = nil;
        NSArray<PTEngineJob> *held = [[_nextJobs copy] autorelease];
        [_nextJobs removeAllObjects];
        next();
        for (PTEngineJob job in held) [self runOnEngine:job];   // the new session's, or refused if it didn't start
    }
}

/// Engine thread: the game's own Save or Restore button (gameAskedHandler).
static void PTScummVMGameAsked(int save) {
    dispatch_async(dispatch_get_main_queue(), ^{
        PTLog(@"PTScummVM: the game's own %s button: the app's quick%s", save ? "Save" : "Restore", save ? "save" : "load");
        if (s_shared->_gameAskedHandler) s_shared->_gameAskedHandler(save != 0);
    });
}

- (void (^)(BOOL))gameAskedHandler { return _gameAskedHandler; }

- (void)setGameAskedHandler:(void (^)(BOOL))handler {
    void (^old)(BOOL) = _gameAskedHandler;
    _gameAskedHandler = [handler copy];
    [old release];
    pt::engine::setGameAskedHandler(_gameAskedHandler ? &PTScummVMGameAsked : nullptr);
}

static void PTScummVMHostError(const char *message) {
    NSString *text = message ? @(message) : @"ScummVM fatal error";
    dispatch_async(dispatch_get_main_queue(), ^{
        PTLog(@"PTScummVM fatal: %@", text);
        s_shared->_broken = YES;
        // The parked game's sound stops with it, never playing on under the menus (pt_host.h, silence).
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{ pt::engine::silence(); });
        [s_shared sessionEndedWithCode:-2];
    });
}

// MARK: - Drawing

- (void)setDrawsPicture:(BOOL)draws {
    if (_drawsPicture == draws) return;
    _drawsPicture = draws;
    PTLog(@"PTScummVM: the picture %@", draws ? @"drawn again" : @"not drawn (nobody sees it)");
    // The backend reads it on the engine thread, so it changes there, between two frames; with no
    // session the job runs here at once (no engine thread to race), and a start takes the latest.
    [self runOnEngine:^(BOOL alive) { iOS7_hostDraws = draws; }];
}

// MARK: - Engine-thread jobs

/// Runs `job` on the engine thread at its next event poll (between two frames).
/// If the session ends first the job gets `alive == NO` on the main thread.
- (void)runOnEngine:(PTEngineJob)job {
    if (!_isRunning) { job(NO); return; }
    // Leave then play again at once: the last session still runs while the new
    // start waits for it to end. What's asked for now is for the new game (its
    // Continue's load above all): never the old one, which would take the load
    // and quit, leaving the new game at its own opening (6 Dec 2026).
    if (_queuedStart) { [_nextJobs addObject:[[job copy] autorelease]]; return; }
    @synchronized(_jobs) { [_jobs addObject:[[job copy] autorelease]]; }
    [self.engineView addEvent:InternalEvent(kInputHostRun, 0, 0)];
}

// A load that hands control to the game before it returns. Simon 1 and 2 load
// as the original's quick load did, then run the room's start-up script at
// once: a save made where that script opens a talk (the monster in Simon 2's
// eerie passage) sits in the talk's own loop, waiting for the player, before
// loadGameState returns. While such a job runs, the game's own polls may run
// jobs (state reads, saves), and the first one says the load is done (10 Nov
// 2026: Continue from that save waited for ever).
static BOOL s_nestedAllowed = NO;
static void (^s_whenGameLoops)(void) = nil;

static void PTScummVMHostRun() {
    // Engine thread. Take everything queued so far; jobs may queue more (those
    // run at the next poll). Not re-entrant, outside a load (above): should a
    // job's engine call poll events itself, the nested poll leaves the queue
    // alone and re-posts.
    static int depth = 0;
    if (depth > 0 && !s_nestedAllowed) {
        PTLog(@"PTScummVM: nested host run (engine polled events inside a job) - deferred");
        [s_shared.engineView addEvent:InternalEvent(kInputHostRun, 0, 0)];
        return;
    }
    if (depth > 0 && s_whenGameLoops) {
        void (^done)(void) = s_whenGameLoops;
        s_whenGameLoops = nil;
        done();
        [done release];
    }
    depth++;
    NSArray<PTEngineJob> *jobs;
    @synchronized(s_shared->_jobs) {
        jobs = [[s_shared->_jobs copy] autorelease];
        [s_shared->_jobs removeAllObjects];
    }
    for (PTEngineJob job in jobs) job(YES);
    depth--;
}

- (void)failPendingJobs {
    NSArray<PTEngineJob> *jobs;
    @synchronized(_jobs) {
        jobs = [[_jobs copy] autorelease];
        [_jobs removeAllObjects];
    }
    for (PTEngineJob job in jobs) job(NO);
}

/// Runs `job` on the engine thread once no requested save/load is pending.
/// SCUMM defers both to its next frame, and the Coktel games write a save at
/// their next safe moment (pt::engine::saveLoadPending); a job that arrives in
/// between (a listing, a second save) would otherwise see the old state. Re-queued every
/// frame while pending; the wait ends with the session.
- (void)runOnEngineWhenSettled:(PTEngineJob)job {
    [self runOnEngine:^(BOOL alive) {
        if (alive && pt::engine::saveLoadPending()) {
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(20 * NSEC_PER_MSEC)), dispatch_get_main_queue(), ^{
                [self runOnEngineWhenSettled:job];
            });
            return;
        }
        job(alive);
    }];
}

/// What the engine can do is known only once it is in play (pt::engine::features): asked twice a
/// second until then, for as long as this session lasts (pt::Host::probeEngineFeatures, the same rule).
/// An engine can reach play late (the app left as it came up), and the boot card counts running time
/// only (PlaySession.ran). A start queued behind this session has its own probe: this one stops.
- (void)probeEngineFeatures {
    NSUInteger session = _session;
    __block void (^probe)(void) = nil;
    probe = [^{
        if (!self->_isRunning || self->_session != session) { [probe release]; return; }
        [self runOnEngine:^(BOOL alive) {
            if (!alive) { [probe release]; return; }
            bool supports = false, state = false;
            int maxSlot = 0;
            if (pt::engine::features(supports, maxSlot, state)) {
                PTLog(@"PTScummVM: save_slot present=%d value=%d", ConfMan.hasKey("save_slot"), ConfMan.getInt("save_slot"));
                PTLog(@"sound: at start %s", pt::engine::soundReport().c_str());   // the player's mixer, as the ini gave it
#if DEBUG
                if (self.muteWhenUp) PTLog(@"dev: muted (ini mute=true, mixer muted=%d)", pt::engine::muteAll() ? 1 : 0);
#endif
                dispatch_async(dispatch_get_main_queue(), ^{
                    if (self->_session == session) {
                        self->_supportsSaves = supports;
                        self->_maximumSaveSlot = maxSlot;
                        self->_supportsState = state;
                        self->_featuresKnown = YES;
                    }
                    [probe release];
                });
            } else {
                dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(0.5 * NSEC_PER_SEC)), dispatch_get_main_queue(), probe);
            }
        }];
    } copy];
    probe();
}

// MARK: - Input

/// Game pixel -> window pixel (what the backend's touch events carry), by the backend's own rule
/// (pt::windowPoint, pt_cursor.cpp, shared with Android), so the game gets the very pixel we name:
/// never worked out here from the view's size (an even scale gave x 0 as 1: a Sierra room's left exit
/// never reached, 23 Dec 2026). Read on the main thread: the rect changes only as the view does.
- (BOOL)windowPoint:(int)x y:(int)y into:(Common::Point &)out {
    int wx = 0, wy = 0;
    if (!pt::windowPoint(x, y, (int)_nativeSize.width, (int)_nativeSize.height, wx, wy)) return NO;
    out = Common::Point(wx, wy);
    return YES;
}

- (void)moveToX:(int)x y:(int)y {
    // Not while suspended: the suspend loop reads one event each 100 ms, so a pointer's stream of
    // moves would bury the resume behind them (a mouse on an iPad, 19 Dec 2026: play never came back).
    if (!_isRunning || _paused) return;
    Common::Point p;
    if (![self windowPoint:x y:y into:p]) return;
    [self.engineView addEvent:InternalEvent(kInputTouchMoved, p.x, p.y)];
    PTCastNoteInput(x, y);     // the cast (PTCast.h): no-op unless casting
}

- (void)button:(PTScummVMButton)button down:(BOOL)down x:(int)x y:(int)y {
    if (!_isRunning) return;
    Common::Point at;
    if (![self windowPoint:x y:y into:at]) return;    // no picture yet: no press at a stale point
    [self moveToX:x y:y];    // button events fire at the current cursor position
    InputEvent type = button == PTScummVMButtonRight
        ? (down ? kInputMouseRightButtonDown : kInputMouseRightButtonUp)
        : (down ? kInputMouseLeftButtonDown : kInputMouseLeftButtonUp);
    [self.engineView addEvent:InternalEvent(type, 0, 0)];
#if DEBUG
    // `-pointer-log`: where the game has the pointer once the press is read.
    if (down && [NSProcessInfo.processInfo.arguments containsObject:@"-pointer-log"]) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(0.03 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{
            [self runOnEngine:^(BOOL alive) {
                if (!alive || !g_system || !g_system->getEventManager()) return;
                const Common::Point m = g_system->getEventManager()->getMousePos();
                PTLog(@"pointer: game has %d,%d (sent %d,%d)", m.x, m.y, x, y);
            }];
        });
    }
#endif
}

- (void)keyEscape {
    [self sendKey:Common::KEYCODE_ESCAPE ascii:Common::ASCII_ESCAPE];
}

- (void)sendKey:(int)keycode ascii:(int)ascii {
    if (!_isRunning) return;
    [self.engineView addEvent:InternalEvent(kInputHostKey, keycode, ascii)];
}

/// A key down or up on its own, as the event manager's artificial events (the
/// backend's kInputHostKey always pairs a down with an up 50 ms later, which a
/// held key can't use). Queued as an engine-thread job, so it lands between two
/// frames, in order with everything else the host sends.
- (void)key:(int)keycode ascii:(int)ascii down:(BOOL)down {
    [self key:keycode ascii:ascii down:down modifiers:0];
}

- (void)key:(int)keycode ascii:(int)ascii down:(BOOL)down modifiers:(int)modifiers {
    if (!_isRunning || (down && _paused)) return;    // nothing new is held under a pause
    auto held = _heldKeys.find(keycode);
    if (down == (held != _heldKeys.end())) return;
    if (down) _heldKeys[keycode] = ascii;
    else { ascii = held->second; _heldKeys.erase(held); }
    [self runOnEngine:^(BOOL alive) {
        if (!alive || !g_system || !g_system->getEventManager()) return;
        Common::Event event;
        event.type = down ? Common::EVENT_KEYDOWN : Common::EVENT_KEYUP;
        event.kbd = Common::KeyState((Common::KeyCode)keycode, (uint16)ascii, (byte)modifiers);
        g_system->getEventManager()->pushEvent(event);
    }];
}

- (void)releaseAllKeys {
    std::map<int, int> held = _heldKeys;
    for (auto &k : held) [self key:k.first ascii:k.second down:NO];
}

- (void)touchState:(void (^)(PTTouchState))completion {
    void (^done)(PTTouchState) = [[completion copy] autorelease];
    [self runOnEngine:^(BOOL alive) {
        PTTouchState state = alive && engineInPlay() ? (PTTouchState)pt::engine::touchState() : 0;
        dispatch_async(dispatch_get_main_queue(), ^{ done(state); });
    }];
}

- (void)setCursorHidden:(BOOL)hidden {
    [self runOnEngine:^(BOOL alive) {
        if (alive && engineInPlay()) pt::engine::setCursorHidden(hidden);
    }];
}

- (void)skipLine {
    [self runOnEngine:^(BOOL alive) {
        std::optional<pt::engine::LineSkip> skip;
        if (alive && engineInPlay()) skip = pt::engine::lineSkip();
        if (!skip || pt::engine::skipOnEngine(*skip)) return;     // a button or a shut-up happens here, on the engine thread
        pt::engine::LineSkip s = *skip;
        dispatch_async(dispatch_get_main_queue(), ^{ [self sendKey:s.keycode ascii:s.ascii]; });
    }];
}

// MARK: - Audio

/// The backend's mixer exists once initBackend() ran, which is before g_engine
/// is set; it is never deleted while the process lives, and its queries take
/// the mixer mutex, so this is safe from any thread. hasActiveChannelOfType is
/// what the engines' "is speech/music still playing" checks use too.
- (BOOL)isSpeechPlaying { return _isRunning && pt::engine::speechPlaying(); }
- (BOOL)isMusicPlaying { return _isRunning && pt::engine::musicPlaying(); }
- (NSString *)mixerStatus { return _isRunning ? @(pt::engine::mixerStatus().c_str()) : @"no mixer"; }

// MARK: - Lifecycle

- (void)setSubtitles:(BOOL)on {
    [self runOnEngine:^(BOOL alive) { if (alive) pt::engine::setSubtitles(on); }];
}

- (void)setVolumesMusic:(int)music speech:(int)speech effects:(int)effects {
    [self runOnEngine:^(BOOL alive) {
        if (alive) PTLog(@"sound: %s", pt::engine::setVolumes(music, speech, effects).c_str());
    }];
}

/// The engine loops in suspendLoop(), audio stopped, from its next poll: once it can be paused
/// (pt::engine::canPause), asked again until then unless the pause is lifted first (main thread, as pause: is).
/// One retry waits at a time (`_suspendPending`): a pause, resume and pause in one tick never starts a second.
- (void)suspend {
    if (!_isRunning || !_paused || _suspendPending) return;
    if (pt::engine::canPause()) { [self.engineView applicationSuspend]; return; }
    _suspendPending = YES;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(50 * NSEC_PER_MSEC)), dispatch_get_main_queue(), ^{
        self->_suspendPending = NO;
        [self suspend];
    });
}

- (void)pause:(BOOL)paused {
    // A session told to quit is never suspended again: a pause that arrives after
    // the quit (a leave-the-app save finishing late) would hold it short of the
    // quit for ever, and every later start waits on it (1 Dec 2026).
    if (!_isRunning || paused == _paused || (paused && _quitSent)) return;
    if (paused) [self releaseAllKeys];          // Manny never walks on under the pause menu
    _paused = paused;
    if (paused)
        [self suspend];
    else {
        [self.engineView applicationResume];
        BOOL pending;                            // jobs queued while suspended: make sure they get their turn
        @synchronized(_jobs) { pending = _jobs.count > 0; }
        if (pending) [self.engineView addEvent:InternalEvent(kInputHostRun, 0, 0)];
    }
}

- (void)quit {
    if (!_isRunning || _quitSent) return;
    PTLog(@"PTScummVM: quit requested");
    _quitSent = YES;
    [self pause:NO];                             // a suspended engine would never see the quit
    [self.engineView addEvent:InternalEvent(kInputHostQuit, 0, 0)];
}

- (BOOL)isBroken { return _broken; }

- (NSString *)sessionDescription {
    NSUInteger jobs;
    @synchronized(_jobs) { jobs = _jobs.count; }
    return [NSString stringWithFormat:@"running=%d game=%@ paused=%d quitSent=%d queuedStart=%d jobs=%lu broken=%d",
            _isRunning, _gameId, _paused, _quitSent, _queuedStart != nil, (unsigned long)jobs, _broken];
}

// MARK: - Screenshot

- (void)captureScreenshot:(void (^)(UIImage *))completion {
    if (!_isRunning || _paused) { completion(nil); return; }
    [_screenshotCompletions addObject:[[completion copy] autorelease]];
    [self.engineView addEvent:InternalEvent(kInputHostScreenshot, 0, 0)];
}

static void PTScummVMHostScreenshot(const unsigned char *rgba, int width, int height) {
    // Engine thread: copy the pixels, build the image on the main thread.
    NSData *pixels = [NSData dataWithBytes:rgba length:(NSUInteger)width * height * 4];
    dispatch_async(dispatch_get_main_queue(), ^{
        UIImage *image = imageFromRGBA(pixels.bytes, width, height, width * 4);
        NSMutableArray *queue = s_shared->_screenshotCompletions;
        if (queue.count) {
            void (^cb)(UIImage *) = [[queue.firstObject retain] autorelease];
            [queue removeObjectAtIndex:0];
            cb(image);
        }
    });
}

// MARK: - Saves

- (void)listSaves:(void (^)(NSArray<PTSaveInfo *> *))completion {
    if (_isRunning) {
        [self runOnEngineWhenSettled:^(BOOL alive) {
            NSArray<PTSaveInfo *> *saves = @[];
            bool supports = false;
            if (alive) saves = savesFrom(pt::engine::listRunning(supports));
            [saves retain];
            dispatch_async(dispatch_get_main_queue(), ^{
                self->_supportsSaves = supports;
                completion([saves autorelease]);
            });
        }];
    } else if (_gameId && _savePath) {
        [self listSavesOffline:_gameId savePath:_savePath completion:completion];
    } else {
        completion(@[]);
    }
}

- (void)listSavesForGame:(NSString *)gameId savePath:(NSString *)savePath
              completion:(void (^)(NSArray<PTSaveInfo *> *))completion {
    NSString *saves = chrootPath(savePath);
    gameId = [gameId componentsSeparatedByString:@":"].lastObject;
    if (_isRunning && [gameId isEqualToString:_gameId]) { [self listSaves:completion]; return; }
    if (!saves || _isRunning) { completion(@[]); return; }    // another game is running: the engine singletons are busy
    [self listSavesOffline:gameId savePath:saves completion:completion];
}

/// No session running: do the part of scummvm_main() that listSaves needs —
/// load the (static) plugins, point `savepath` at the folder, ask the game's
/// MetaEngine — then tear the singletons down again the way scummvm_main()
/// does, so the next session starts from a clean slate. Serialised with the
/// engine on `_engineQueue`, so it can never overlap a running game.
- (void)listSavesOffline:(NSString *)gameId savePath:(NSString *)saves
              completion:(void (^)(NSArray<PTSaveInfo *> *))completion {
    [self gameView];                                             // the OSystem wants its view
    PTBuildSystem();
    iOS7_hostEnsureSavefileManager();
    // g_system is only assigned once iOS7_main has run, i.e. after a first
    // session; the meta engines dereference it, so before that there is
    // nothing safe to list. (The library reads the save directory itself.)
    if (!g_system) {
        PTLog(@"PTScummVM: listSavesOffline before any session; nothing to list");
        completion(@[]);
        return;
    }
    std::string game = gameId.UTF8String, path = saves.UTF8String;
    dispatch_async(_engineQueue, ^{
        bool supports = false;
        std::string log;
        NSArray<PTSaveInfo *> *result = [savesFrom(pt::engine::listOffline(game, path, supports, log)) retain];
        if (!log.empty()) PTLog(@"%s", log.c_str());
        dispatch_async(dispatch_get_main_queue(), ^{
            self->_supportsSaves = supports;
            completion([result autorelease]);
        });
    });
}

/// A detection string for the host: UTF-8, else Latin-1, never nil.
static NSString *detectionString(const char *s) {
    if (!s) return @"";
    return [NSString stringWithUTF8String:s] ?: [NSString stringWithCString:s encoding:NSISOLatin1StringEncoding] ?: @"";
}

- (void)detectGamesIn:(NSArray<NSString *> *)folders completion:(void (^)(NSArray<NSArray<NSDictionary<NSString *, NSString *> *> *> *))completion {
    NSMutableArray<NSArray<NSDictionary<NSString *, NSString *> *> *> *none = [NSMutableArray array];
    for (NSUInteger i = 0; i < folders.count; i++) [none addObject:@[]];
    if (_isRunning) { completion(none); return; }
    std::vector<std::string> paths;
    for (NSString *f in folders) { NSString *rel = chrootPath(f); paths.push_back(rel ? rel.UTF8String : ""); }
    [self gameView];                                             // the OSystem wants its view
    PTBuildSystem();
    iOS7_hostEnsureSavefileManager();
    iOS7_hostEnsureSystem();                                     // FSNode needs g_system, even before a first session
    dispatch_async(_engineQueue, ^{
        // What ScummVM knows about each copy, passed through as it is: the app's
        // game list matches its editions against these (Editions.swift).
        NSMutableArray<NSArray<NSDictionary<NSString *, NSString *> *> *> *result = [NSMutableArray array];
        for (const std::vector<pt::Detected> &found : pt::engine::detect(paths)) {
            NSMutableArray<NSDictionary<NSString *, NSString *> *> *games = [NSMutableArray array];
            for (const pt::Detected &g : found) {
                NSMutableDictionary<NSString *, NSString *> *d = [NSMutableDictionary dictionary];
                for (const auto &kv : g) d[@(kv.first.c_str())] = detectionString(kv.second.c_str());
                [games addObject:d];
            }
            [result addObject:games];
        }
        [result retain];
        dispatch_async(dispatch_get_main_queue(), ^{ completion([result autorelease]); });
    });
}

/// Engine thread. The one answer to "can the game save right now?" (pt::engine::saveAllowed).
static BOOL saveAllowed(std::string &why) { return pt::engine::saveAllowed(why); }

- (void)canSaveNow:(void (^)(BOOL))completion {
    [self runOnEngine:^(BOOL alive) {
        std::string why;
        BOOL can = alive && saveAllowed(why);
        dispatch_async(dispatch_get_main_queue(), ^{ completion(can); });
    }];
}

- (void)canLoadNow:(void (^)(BOOL))completion {
    [self runOnEngine:^(BOOL alive) {
        BOOL can = alive && pt::engine::loadAllowed(false);
        dispatch_async(dispatch_get_main_queue(), ^{ completion(can); });
    }];
}

/// Engine thread. Requests the save; YES if the engine accepted it. Every
/// branch logs, so a failed quicksave is diagnosable from the device log.
static BOOL requestSave(int slot, const std::string &desc) {
    std::string log;
    BOOL ok = pt::engine::requestSave(slot, desc, log);
    PTLog(@"%s", log.c_str());
    return ok;
}

/// Engine thread. Picks up the engine's dialog text, if any, for lastEngineMessage. YES if there was one.
- (BOOL)noteEngineMessage {
    std::string msg = PTScummProbe::takeLastMessage();
    if (msg.empty()) return NO;
    NSString *text = [stringFromGame(msg) retain];
    PTLog(@"PTScummVM: engine message: %@", text);
    dispatch_async(dispatch_get_main_queue(), ^{
        [self->_lastEngineMessage release];
        self->_lastEngineMessage = text;
    });
    return YES;
}

/// Completes `completion` once the engine has performed the pending save/load;
/// for a save, `ok` also requires the file to exist afterwards. For a load (`slot` -1), the
/// game saying something as it settles is the load refused: SCUMM loads on its next frame and
/// says "Failed to load saved game" there, never through loadGameState's answer (a save from
/// another edition, Loom, Dec 2026). Android: pt_host.cpp's Host::completeWhenSettled.
- (void)completeWhenSettled:(void (^)(BOOL))completion savedSlot:(int)slot {
    [self runOnEngineWhenSettled:^(BOOL alive) {
        BOOL ok = alive;
        if (alive && slot >= 0 && g_engine) {
            std::string name;
            ok = pt::engine::saveWritten(slot, name);
            PTLog(@"PTScummVM: save to slot %d %s (%s)", slot, ok ? "written" : "NOT written", name.c_str());
        }
        if ([self noteEngineMessage] && slot < 0 && ok) {
            PTLog(@"PTScummVM: the load didn't take (the game said so as it settled)");
            ok = NO;
        }
        dispatch_async(dispatch_get_main_queue(), ^{ completion(ok); });
    }];
}

- (void)saveToSlot:(int)slot name:(NSString *)name completion:(void (^)(BOOL))completion {
    [self saveToSlot:slot name:name pictured:^(BOOL ok, UIImage *) { completion(ok); }];
}

- (void)saveToSlot:(int)slot name:(NSString *)name pictured:(void (^)(BOOL, UIImage *))completion {
    std::string desc = name.UTF8String ?: "";
    [self runOnEngineWhenSettled:^(BOOL alive) {
        // The picture as the save is asked for, before anything the engine draws as it writes
        // (a deferred save keeps the request's picture). Unread, the save goes on without one.
        auto picture = std::make_shared<pt::Image>();
        if (!alive || !pt::engine::screenshot(*picture)) picture.reset();
        if (!alive || !requestSave(slot, desc)) {
            [self noteEngineMessage];
            dispatch_async(dispatch_get_main_queue(), ^{ completion(NO, nil); });
            return;
        }
        [self completeWhenSettled:^(BOOL ok) {   // SCUMM writes it on the next frame
            UIImage *image = ok && picture ? imageFromRGBA(picture->rgba.data(), picture->width, picture->height, picture->width * 4) : nil;
            completion(ok, image);
        } savedSlot:slot];
    }];
}

- (void)quicksaveToSlot:(int)slot name:(NSString *)name completion:(void (^)(BOOL))completion {
    std::string desc = name.UTF8String ?: "";
    [self runOnEngineWhenSettled:^(BOOL alive) {
        if (!alive) { dispatch_async(dispatch_get_main_queue(), ^{ completion(NO); }); return; }
        if (requestSave(slot, desc)) { [self completeWhenSettled:completion savedSlot:slot]; return; }
        if (!pt::engine::supportsSavesNow()) {
            dispatch_async(dispatch_get_main_queue(), ^{ completion(NO); });
            return;
        }
        // The engine refuses right now (a cutscene in sky/agos/tinsel): try again shortly.
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(250 * NSEC_PER_MSEC)), dispatch_get_main_queue(), ^{
            [self quicksaveToSlot:slot name:name completion:completion];
        });
    }];
}

- (void)loadSlot:(int)slot completion:(void (^)(BOOL))completion {
    [self loadSlot:slot force:NO completion:completion];
}

- (void)loadSlot:(int)slot force:(BOOL)force completion:(void (^)(BOOL))completion {
    [self runOnEngineWhenSettled:^(BOOL alive) {
        BOOL ok = NO;
        BOOL allowed = alive && pt::engine::loadAllowed(force);
        if (alive && g_engine && !allowed) PTLog(@"PTScummVM: load of slot %d refused by the game right now", slot);
        // Broken Sword II: a save made inside a conversation (not by this app) would crash the game.
        if (allowed && !pt::engine::sword2SlotLoads(slot)) {
            PTLog(@"PTScummVM: load of slot %d refused: a Broken Sword II save made inside a conversation", slot);
            allowed = NO;
        }
        // Only this load's words count as its refusal (completeWhenSettled): any said before it go.
        if (allowed) PTScummProbe::takeLastMessage();
        if (allowed) {
            // Should the game take over inside the load (see s_nestedAllowed), its
            // first poll reports the load as done; the room check after Continue
            // (PlaySession.load) confirms it took.
            __block BOOL reported = NO;
            BOOL wasAllowed = s_nestedAllowed;
            void (^outer)(void) = s_whenGameLoops;
            s_whenGameLoops = [^{
                reported = YES;
                PTLog(@"PTScummVM: load of slot %d handed over to the game (a talk or a scene)", slot);
                [self completeWhenSettled:completion savedSlot:-1];
            } copy];
            s_nestedAllowed = YES;
            [self.engineView addEvent:InternalEvent(kInputHostRun, 0, 0)];   // so the game's first poll calls
            Common::Error err = g_engine->loadGameState(slot);
            s_nestedAllowed = wasAllowed;
            [s_whenGameLoops release];
            s_whenGameLoops = outer;
            if (reported) return;
            ok = err.getCode() == Common::kNoError;
            if (!ok) PTLog(@"PTScummVM: load of slot %d failed: %s", slot, err.getDesc().c_str());
        }
        if (ok) {
            PTLog(@"PTScummVM: load of slot %d requested", slot);
            [self completeWhenSettled:completion savedSlot:-1];
        } else {
            [self noteEngineMessage];
            dispatch_async(dispatch_get_main_queue(), ^{ completion(NO); });
        }
    }];
}

// MARK: - Game state

/// Main thread: bookValues, as the engine thread reads it.
static std::map<std::string, std::string> wantedValues(NSDictionary<NSString *, NSString *> *values) {
    std::map<std::string, std::string> w;
    for (NSString *key in values) w[key.UTF8String] = values[key].UTF8String ?: "";
    return w;
}

- (void)captureState:(void (^)(PTGameState *_Nullable))completion {
    // While one game winds down and the next is queued, g_engine is still the
    // old one: a state from it would land in the new game's journal.
    std::string wanted = _wantedGameId ? _wantedGameId.UTF8String : "";
    std::map<std::string, std::string> values = wantedValues(self.bookValues);
    [self runOnEngine:^(BOOL alive) {
        PTGameState *state = nil;
        pt::State st;
        if (alive && pt::engine::capture(st, values, false, -1)) {
            if (wanted.empty() || st.gameId == wanted)
                state = [[PTGameState alloc] initWithState:st];
            else
                PTLog(@"PTScummVM: dropping state from %s while waiting for %s", st.gameId.c_str(), wanted.c_str());
        }
        BOOL supports = alive && pt::engine::stateAvailable();
        dispatch_async(dispatch_get_main_queue(), ^{
            self->_supportsState = supports;
            completion([state autorelease]);
        });
    }];
}

- (void)captureFullState:(int)stringNumber completion:(void (^)(PTGameState *_Nullable))completion {
    std::string wanted = _wantedGameId ? _wantedGameId.UTF8String : "";
    std::map<std::string, std::string> values = wantedValues(self.bookValues);
    [self runOnEngine:^(BOOL alive) {
        PTGameState *state = nil;
        pt::State st;
        if (alive && pt::engine::capture(st, values, true, stringNumber)) {
            if (wanted.empty() || st.gameId == wanted) {
                state = [[PTGameState alloc] initWithState:st];
            } else
                PTLog(@"PTScummVM: dropping state from %s while waiting for %s", st.gameId.c_str(), wanted.c_str());
        }
        BOOL supports = alive && pt::engine::stateAvailable();
        dispatch_async(dispatch_get_main_queue(), ^{
            self->_supportsState = supports;
            completion([state autorelease]);
        });
    }];
}

- (void)captureSentence:(void (^)(NSString *_Nullable))completion {
    std::string wanted = _wantedGameId ? _wantedGameId.UTF8String : "";
    [self runOnEngine:^(BOOL alive) {
        NSString *sentence = nil;
        std::string line;
        if (alive && (wanted.empty() || ConfMan.get("gameid") == wanted.c_str()) && pt::engine::sentence(line))
            sentence = [stringFromGame(line) copy];
        dispatch_async(dispatch_get_main_queue(), ^{ completion([sentence autorelease]); });
    }];
}

- (void)currentRoom:(void (^)(NSInteger))completion {
    std::string wanted = _wantedGameId ? _wantedGameId.UTF8String : "";
    [self runOnEngine:^(BOOL alive) {
        NSInteger room = -1;
        if (alive && engineInPlay() && (wanted.empty() || ConfMan.get("gameid") == wanted.c_str())) {
            room = pt::engine::room();       // every engine's adapter (pt_host.cpp)
        }
        dispatch_async(dispatch_get_main_queue(), ^{ completion(room); });
    }];
}

- (void)act:(int)verb objectA:(int)objectA objectB:(int)objectB {
    [self runOnEngine:^(BOOL alive) {
        if (!alive || !PTScummProbe::act(verb, objectA, objectB)) PTLog(@"PTScummVM: act %d %d %d refused", verb, objectA, objectB);
    }];
}

- (void)pressVerb:(int)verbid {
    [self runOnEngine:^(BOOL alive) {
        if (!alive || !PTScummProbe::pressVerb(verbid)) PTLog(@"PTScummVM: pressVerb %d refused", verbid);
    }];
}

- (void)gotoRoom:(int)room {
    [self runOnEngine:^(BOOL alive) {
        if (!alive || !PTScummProbe::gotoRoom(room)) PTLog(@"PTScummVM: gotoRoom %d refused", room);
    }];
}

- (void)captureString:(int)number completion:(void (^)(NSData *_Nullable))completion {
    [self runOnEngine:^(BOOL alive) {
        NSData *bytes = nil;
        std::vector<unsigned char> v;
        if (alive && PTScummProbe::rawString(number, v))
            bytes = [[NSData alloc] initWithBytes:v.data() length:v.size()];
        dispatch_async(dispatch_get_main_queue(), ^{ completion([bytes autorelease]); });
    }];
}

- (void)captureActors:(void (^)(NSString *_Nullable))completion {
    [self runOnEngine:^(BOOL alive) {
        NSString *json = nil;
        if (alive) {
            std::string s = PTScummProbe::actorsJSON();
            if (!s.empty()) json = [[NSString alloc] initWithUTF8String:s.c_str()];
        }
        dispatch_async(dispatch_get_main_queue(), ^{ completion([json autorelease]); });
    }];
}

- (void)setVar:(int)var value:(int)value {
    [self runOnEngine:^(BOOL alive) { if (!alive || !PTScummProbe::setVar(var, value)) PTLog(@"PTScummVM: setVar %d refused", var); }];
}

- (void)setBit:(int)bit value:(int)value {
    [self runOnEngine:^(BOOL alive) { if (!alive || !PTScummProbe::setBit(bit, value)) PTLog(@"PTScummVM: setBit %d refused", bit); }];
}

- (void)setObject:(int)object state:(int)state {
    [self runOnEngine:^(BOOL alive) { if (!alive || !PTScummProbe::setObjectState(object, state)) PTLog(@"PTScummVM: setState %d refused", object); }];
}

- (void)setObject:(int)object owner:(int)owner {
    [self runOnEngine:^(BOOL alive) { if (!alive || !PTScummProbe::setObjectOwner(object, owner)) PTLog(@"PTScummVM: setOwner %d refused", object); }];
}

- (void)giveObject:(int)object fromRoom:(int)room {
    [self runOnEngine:^(BOOL alive) { if (!alive || !PTScummProbe::giveObject(object, room)) PTLog(@"PTScummVM: give %d refused", object); }];
}

- (void)sentencesPending:(void (^)(int))completion {
    [self runOnEngine:^(BOOL alive) {
        int n = alive ? PTScummProbe::sentencesPending() : -1;
        dispatch_async(dispatch_get_main_queue(), ^{ completion(n); });
    }];
}

- (void)captureRawVars:(void (^)(NSArray<NSNumber *> *_Nullable))completion {
    [self runOnEngine:^(BOOL alive) {
        NSArray<NSNumber *> *vars = nil;
        std::vector<int> raw;
        if (alive && PTScummProbe::rawVars(raw)) vars = [numbersFrom(raw) retain];
        dispatch_async(dispatch_get_main_queue(), ^{ completion([vars autorelease]); });
    }];
}

- (void)dumpObjectTable:(void (^)(NSString *_Nullable))completion {
    [self runOnEngine:^(BOOL alive) {
        NSString *json = nil;
        if (alive) {
            std::string table = PTScummProbe::objectTableJSON();
            if (!table.empty()) json = [stringFromGame(table) retain];
        }
        dispatch_async(dispatch_get_main_queue(), ^{ completion([json autorelease]); });
    }];
}

@end
