// pt_jni.cpp — the bridge's Android shell: the JNI face of pt::Host
// (ScummVMKit/bridge/pt_host.h), called by Native.kt. Twin: PTScummVM.mm, the
// iOS shell over the same logic. The engine runs on EngineThread (a hosted
// org.scummvm.scummvm.ScummVM); this file only turns calls and results into
// Java's shapes and back.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#include "common/system.h"
#include "common/events.h"
#include "common/keyboard.h"
#include "common/log.h"

#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <atomic>
#include <chrono>
#include <thread>

#include "pt_host.h"
#include "pt_cursor.h"

// The hosted Android backend (android_android.h.patch): declared here as the
// iOS bridge declares pt_engineInRun, so the shell needs no backend header.
extern bool android_hosted;
typedef void (*AndroidHostRunHandler)();
extern AndroidHostRunHandler android_hostRunHandler;
void android_hostPushEvent(const Common::Event &event);
// The save manager before a first game (android_host_savefile.patch): engine thread.
void android_hostEnsureSavefileManager();
// A play screen made again while paused, taken up and the paused picture drawn on it (android_screen_back.patch).
void android_hostScreenBack();

namespace {

JavaVM *g_vm = nullptr;
jclass g_native = nullptr;          // app.apexx.pointyclicky.engine.Native
jmethodID m_postMain, m_postIdle, m_launch, m_quitEvent, m_suspend, m_complete, m_log, m_gameAsked;
jmethodID m_makeSave, m_makeState, m_makeImage, m_makeDetected;
pt::Host *g_host = nullptr;
/// A game stopped with a fatal error (ScummVM's error()): its thread is parked for good, holding the
/// one engine this process has, so no game starts again until the app is opened afresh (iOS's
/// PTScummVM.broken, kept by its shell as this one is).
static std::atomic<bool> g_broken{false};
/// Whether the game should be paused: said on the main thread, done on the engine's (suspendWhileAsked).
std::atomic<bool> g_pauseAsked{false};

JNIEnv *env() {
    JNIEnv *e = nullptr;
    if (g_vm->GetEnv((void **)&e, JNI_VERSION_1_6) != JNI_OK) g_vm->AttachCurrentThread(&e, nullptr);
    return e;
}

jbyteArray bytes(JNIEnv *e, const std::string &s) {
    jbyteArray a = e->NewByteArray((jsize)s.size());
    e->SetByteArrayRegion(a, 0, (jsize)s.size(), (const jbyte *)s.data());
    return a;
}

jbyteArray bytes(JNIEnv *e, const std::vector<uint8_t> &v) {
    jbyteArray a = e->NewByteArray((jsize)v.size());
    e->SetByteArrayRegion(a, 0, (jsize)v.size(), (const jbyte *)v.data());
    return a;
}

jintArray ints(JNIEnv *e, const std::vector<int> &v) {
    jintArray a = e->NewIntArray((jsize)v.size());
    e->SetIntArrayRegion(a, 0, (jsize)v.size(), v.data());
    return a;
}

jobjectArray byteArrays(JNIEnv *e, const std::vector<std::string> &v) {
    jclass cls = e->FindClass("[B");
    jobjectArray a = e->NewObjectArray((jsize)v.size(), cls, nullptr);
    for (size_t i = 0; i < v.size(); i++) {
        jbyteArray b = bytes(e, v[i]);
        e->SetObjectArrayElement(a, (jsize)i, b);
        e->DeleteLocalRef(b);
    }
    e->DeleteLocalRef(cls);
    return a;
}

std::string str(JNIEnv *e, jstring s) {
    if (!s) return "";
    const char *c = e->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    e->ReleaseStringUTFChars(s, c);
    return out;
}

std::vector<std::string> strs(JNIEnv *e, jobjectArray a) {
    std::vector<std::string> out;
    if (!a) return out;
    for (jsize i = 0; i < e->GetArrayLength(a); i++) {
        jstring s = (jstring)e->GetObjectArrayElement(a, i);
        out.push_back(str(e, s));
        e->DeleteLocalRef(s);
    }
    return out;
}

std::map<std::string, std::string> pairs(JNIEnv *e, jobjectArray kv) {
    std::vector<std::string> v = strs(e, kv);
    std::map<std::string, std::string> m;
    for (size_t i = 0; i + 1 < v.size(); i += 2) m[v[i]] = v[i + 1];
    return m;
}

void complete(long long token, jobject value) {
    JNIEnv *e = env();
    e->CallStaticVoidMethod(g_native, m_complete, (jlong)token, value);
    if (value) e->DeleteLocalRef(value);
}

jobject boxInt(JNIEnv *e, int v) {
    jclass c = e->FindClass("java/lang/Integer");
    jobject o = e->CallStaticObjectMethod(c, e->GetStaticMethodID(c, "valueOf", "(I)Ljava/lang/Integer;"), v);
    e->DeleteLocalRef(c);
    return o;
}

jobject boxBool(JNIEnv *e, bool v) {
    jclass c = e->FindClass("java/lang/Boolean");
    jobject o = e->CallStaticObjectMethod(c, e->GetStaticMethodID(c, "valueOf", "(Z)Ljava/lang/Boolean;"), (jboolean)v);
    e->DeleteLocalRef(c);
    return o;
}

jobject saveList(JNIEnv *e, const std::vector<pt::Save> &saves) {
    jclass obj = e->FindClass("java/lang/Object");
    jobjectArray a = e->NewObjectArray((jsize)saves.size(), obj, nullptr);
    for (size_t i = 0; i < saves.size(); i++) {
        const pt::Save &s = saves[i];
        jbyteArray name = bytes(e, s.name);
        jbyteArray thumb = s.thumbnail.empty() ? nullptr : bytes(e, s.thumbnail);
        jobject o = e->CallStaticObjectMethod(g_native, m_makeSave, s.slot, name, s.year, s.month, s.day, s.hour, s.minute,
                                              (jdouble)s.playTime, thumb, s.thumbWidth, s.thumbHeight, (jboolean)s.isAutosave);
        e->SetObjectArrayElement(a, (jsize)i, o);
        e->DeleteLocalRef(o); e->DeleteLocalRef(name);
        if (thumb) e->DeleteLocalRef(thumb);
    }
    e->DeleteLocalRef(obj);
    return a;
}

jobject stateObject(JNIEnv *e, const pt::State &st) {
    std::vector<int> ids, rects, states, actors;
    std::vector<std::string> names;
    for (const pt::Object &o : st.objects) {
        ids.push_back(o.id); names.push_back(o.name);
        rects.insert(rects.end(), {o.hasRect ? 1 : 0, o.x, o.y, o.w, o.h});
        states.push_back(o.state); actors.push_back(o.isActor ? 1 : 0);
    }
    std::vector<std::string> varNames;
    std::vector<int> varValues;
    for (const auto &kv : st.vars) { varNames.push_back(kv.first); varValues.push_back(kv.second); }
    jobject locals[] = {
        bytes(e, st.gameId), bytes(e, st.roomName), ints(e, ids), byteArrays(e, names), ints(e, rects), ints(e, states), ints(e, actors),
        byteArrays(e, st.inventory), ints(e, st.inventoryIds), byteArrays(e, st.recentText), bytes(e, st.sentence), byteArrays(e, st.verbs),
        byteArrays(e, varNames), ints(e, varValues),
        st.rawVars ? (jobject)ints(e, *st.rawVars) : nullptr,
        st.bits ? (jobject)bytes(e, *st.bits) : nullptr,
        st.objectStates ? (jobject)bytes(e, *st.objectStates) : nullptr,
        st.owners ? (jobject)bytes(e, *st.owners) : nullptr,
        st.stringBytes ? (jobject)bytes(e, *st.stringBytes) : nullptr,
    };
    jobject o = e->CallStaticObjectMethod(g_native, m_makeState, locals[0], st.room, locals[1], locals[2], locals[3], locals[4], locals[5],
                                          locals[6], locals[7], locals[8], locals[9], locals[10], locals[11], (jboolean)st.inCutscene,
                                          locals[12], locals[13], locals[14], locals[15], locals[16], locals[17], locals[18]);
    for (jobject l : locals) if (l) e->DeleteLocalRef(l);
    return o;
}

/// pt::Platform on Android: the main thread is Native.kt's Handler, the engine
/// thread is EngineThread, the backend's input queue is ScummVM.java's pushEvent.
struct AndroidPlatform : pt::Platform {
    void post(std::function<void()> fn, int ms) {
        auto *p = new std::function<void()>(std::move(fn));
        env()->CallStaticVoidMethod(g_native, m_postMain, (jlong)(intptr_t)p, ms);
    }
    void toMain(std::function<void()> fn) override { post(std::move(fn), 0); }
    void toMainAfter(int ms, std::function<void()> fn) override { post(std::move(fn), ms); }
    void wakeEngine() override {}             // the hosted backend asks at every poll, paused or not
    void launch(const std::vector<std::string> &args) override {
        JNIEnv *e = env();
        jclass s = e->FindClass("java/lang/String");
        jobjectArray a = e->NewObjectArray((jsize)args.size(), s, nullptr);
        for (size_t i = 0; i < args.size(); i++) {
            jstring j = e->NewStringUTF(args[i].c_str());
            e->SetObjectArrayElement(a, (jsize)i, j);
            e->DeleteLocalRef(j);
        }
        e->CallStaticVoidMethod(g_native, m_launch, a);
        e->DeleteLocalRef(a); e->DeleteLocalRef(s);
    }
    void pointer(int, int) override {}         // Native.kt pushes pointer events itself
    void mouseButton(bool, bool) override {}
    /// A press and its release 50 ms later, into the backend's own queue so the
    /// keymapper sees it (iOS: kInputHostKey). Host::skipLine sends its keys here.
    void keyPress(int keycode, int ascii) override {
        auto push = [keycode, ascii](bool down) {
            Common::Event event;
            event.type = down ? Common::EVENT_KEYDOWN : Common::EVENT_KEYUP;
            event.kbd = Common::KeyState((Common::KeyCode)keycode, (uint16)ascii);
            android_hostPushEvent(event);
        };
        push(true);
        toMainAfter(50, [push]() { if (g_host && g_host->isRunning()) push(false); });
    }
    void quitEvent() override { env()->CallStaticVoidMethod(g_native, m_quitEvent); }
    void suspend(bool paused) override { g_pauseAsked = paused; }   // suspendWhileAsked, at the next poll
    void runIdle(std::function<void()> fn) override {
        auto *p = new std::function<void()>(std::move(fn));
        env()->CallStaticVoidMethod(g_native, m_postIdle, (jlong)(intptr_t)p);
    }
    /// Every line the bridge and the core write for themselves (24 Dec 2026): to the app's log
    /// keeper (Native.log → PTScummVM.logSink → AppLog, which says it to logcat too) once the shell is
    /// up; to logcat alone before then. As bytes, never NewStringUTF: a game's name in its own
    /// encoding isn't modified UTF-8. Any thread. Twin: PTScummVM.mm's PTLog.
    void log(const std::string &line) override {
        if (!g_vm || !g_native || !m_log) { __android_log_write(ANDROID_LOG_INFO, "PointyClicky", line.c_str()); return; }
        JNIEnv *e = env();
        jbyteArray b = bytes(e, line);
        e->CallStaticVoidMethod(g_native, m_log, b);
        if (e->ExceptionCheck()) { e->ExceptionClear(); __android_log_write(ANDROID_LOG_INFO, "PointyClicky", line.c_str()); }
        e->DeleteLocalRef(b);
    }
};

AndroidPlatform g_platform;

/// Engine thread, at a poll: a pause asked for is taken here and held until it's lifted, with the
/// host's jobs still run, as iOS's suspendLoop does. The backend's setPause runs the engine's own
/// pause and resume code on whichever thread calls it, so never the main one: a pause just after a
/// load opened Lure's files under its loading thread, and a SCUMM resume drew with no GL context
/// (21 Dec 2026). A job that polls while paused comes back in here and waits for the resume too.
/// Only where the engine can be paused (pt::engine::canPause); a later poll takes it. The play screen
/// made again while paused (the app back in front) gets the paused picture at once, drawn here on the
/// engine's thread, as iOS's stays behind the pause menu: it was black until Resume (21 Dec 2026).
void suspendWhileAsked() {
    static bool suspended = false;
    if (!suspended && !pt::engine::canPause()) return;
    auto setPause = [](bool on) { suspended = on; env()->CallStaticVoidMethod(g_native, m_suspend, (jboolean)on); };
    while (g_pauseAsked) {
        if (!suspended) setPause(true);
        g_system->delayMillis(100);
        g_host->runJobs();
        android_hostScreenBack();
    }
    if (suspended) setPause(false);
}

/// Any thread: ScummVM's error(), heard as it is logged, before anything else it does. The app stays up
/// and says the game stopped; the thread is parked for good (iOS: OSystem_iOS7::fatalError). Not by
/// ScummVM's own error handler (android_hostErrorHandler), which every engine swaps for its own as it is
/// made (engines/engine.cpp): an error in a game then ended in exit(1), the app gone without a word (21 Dec 2026).
/// Its warnings come here too, into the app's log through the shared gate (pt_host.h, WarningGate); its
/// debug lines never.
void errorHeard(LogMessageType::Type type, int, uint32, const char *message) {
    if (type == LogMessageType::kWarning) {
        std::string kept = pt::warnings().pass(message);
        if (!kept.empty()) g_platform.log(kept);
        return;
    }
    if (type != LogMessageType::kError) return;
    std::string text = message ? message : "ScummVM fatal error";
    if (g_system) g_system->logMessage(type, text.c_str());
    g_broken = true;
    // The parked game's sound stops with it, never playing on under the menus (pt_host.h, silence):
    // off the main thread and this one, as iOS's shell does (the thread that stopped may hold the mixer's lock).
    std::thread([]() { pt::engine::silence(); }).detach();
    g_platform.toMain([text]() { g_host->fatal(text); });
    for (;;) std::this_thread::sleep_for(std::chrono::hours(1));
}

} // namespace

#define FN(name) JNIEXPORT void JNICALL Java_app_apexx_pointyclicky_engine_Native_##name
#define FNR(type, name) JNIEXPORT type JNICALL Java_app_apexx_pointyclicky_engine_Native_##name

extern "C" {

FN(nativeInit)(JNIEnv *e, jclass cls, jstring root) {
    if (g_host) { g_host->setRoot(str(e, root)); return; }
    e->GetJavaVM(&g_vm);
    g_native = (jclass)e->NewGlobalRef(cls);
    m_postMain = e->GetStaticMethodID(cls, "postMain", "(JI)V");
    m_postIdle = e->GetStaticMethodID(cls, "postIdle", "(J)V");
    m_launch = e->GetStaticMethodID(cls, "launch", "([Ljava/lang/String;)V");
    m_quitEvent = e->GetStaticMethodID(cls, "quitEvent", "()V");
    m_suspend = e->GetStaticMethodID(cls, "suspend", "(Z)V");
    m_complete = e->GetStaticMethodID(cls, "complete", "(JLjava/lang/Object;)V");
    m_log = e->GetStaticMethodID(cls, "log", "([B)V");
    m_gameAsked = e->GetStaticMethodID(cls, "gameAsked", "(Z)V");
    m_makeSave = e->GetStaticMethodID(cls, "makeSave", "(I[BIIIIID[BIIZ)Ljava/lang/Object;");
    m_makeState = e->GetStaticMethodID(cls, "makeState", "([BI[B[I[[B[I[I[I[[B[I[[B[B[[BZ[[B[I[I[B[B[B[B)Ljava/lang/Object;");
    m_makeImage = e->GetStaticMethodID(cls, "makeImage", "([BII)Ljava/lang/Object;");
    m_makeDetected = e->GetStaticMethodID(cls, "makeDetected", "([[B)Ljava/lang/Object;");
    g_host = new pt::Host(g_platform);
    g_host->setRoot(str(e, root));
    g_host->chrooted = false;                 // Android's filesystem factory reads real paths
    android_hosted = true;
    android_hostRunHandler = []() { if (g_host) { g_host->runJobs(); suspendWhileAsked(); } };
    Common::setLogWatcher(errorHeard);
}

FN(runMain)(JNIEnv *, jclass, jlong ptr) {
    auto *fn = (std::function<void()> *)(intptr_t)ptr;
    (*fn)();
    delete fn;
}

/// Idle work (a save listing, detection) on the engine thread, between sessions.
/// The Android backend makes its save manager in initBackend(), which only a
/// session's scummvm_main() calls, while g_system exists from the engine
/// thread's start: so the shell makes it first, as iOS's does before the same
/// calls (iOS7_hostEnsureSavefileManager), and a listing before the process's
/// first game finds a manager where it once dereferenced null (a launch with a
/// save the library hadn't met crashed in ScummMetaEngine::listSaves, 29 Nov 2026).
FN(runIdle)(JNIEnv *, jclass, jlong ptr) {
    android_hostEnsureSavefileManager();
    auto *fn = (std::function<void()> *)(intptr_t)ptr;
    (*fn)();
    delete fn;
}

FN(startGame)(JNIEnv *e, jclass, jstring gameId, jstring data, jstring saves, jint loadSlot, jlong token) {
    g_host->startGame(str(e, gameId), str(e, data), str(e, saves), loadSlot, [token](int code) { complete(token, boxInt(env(), code)); });
}

FN(sessionEnded)(JNIEnv *, jclass, jint code) { g_host->sessionEnded(code); }

FN(setNextStart)(JNIEnv *e, jclass, jobjectArray extraArgs, jobjectArray extraSettings, jstring mt32Path, jstring bootSaveFile) {
    g_host->extraArgs = strs(e, extraArgs);
    g_host->extraSettings = pairs(e, extraSettings);
    g_host->mt32Path = str(e, mt32Path);
    g_host->bootSaveFile = str(e, bootSaveFile);
}

FN(setBookValues)(JNIEnv *e, jclass, jobjectArray kv) { g_host->bookValues = pairs(e, kv); }
// Debug builds' silent dev launches (Host::muteWhenUp; the app sets it only in a debug build, as iOS's #if DEBUG).
FN(setMuteWhenUp)(JNIEnv *, jclass, jboolean on) { g_host->muteWhenUp = on; }

FNR(jboolean, isRunning)(JNIEnv *, jclass) { return g_host && g_host->isRunning(); }
FNR(jboolean, isPaused)(JNIEnv *, jclass) { return g_host && g_host->paused(); }
FNR(jboolean, isBroken)(JNIEnv *, jclass) { return g_broken.load(); }
FNR(jstring, sessionDescription)(JNIEnv *e, jclass) { return e->NewStringUTF(g_host ? g_host->describe().c_str() : "no host"); }
FNR(jboolean, flagsInVariables)(JNIEnv *e, jclass, jstring gameId, jint version, jstring platform) {
    return pt::flagsInVariables(str(e, gameId), version, str(e, platform));
}
FNR(jboolean, featuresKnown)(JNIEnv *, jclass) { return g_host && g_host->featuresKnown; }
FNR(jboolean, supportsSaves)(JNIEnv *, jclass) { return g_host && g_host->supportsSaves; }
FNR(jboolean, supportsState)(JNIEnv *, jclass) { return g_host && g_host->supportsState; }
FNR(jint, maximumSaveSlot)(JNIEnv *, jclass) { return g_host ? g_host->maximumSaveSlot : 0; }
FNR(jbyteArray, lastEngineMessage)(JNIEnv *e, jclass) {
    return g_host && !g_host->lastEngineMessage.empty() ? bytes(e, g_host->lastEngineMessage) : nullptr;
}
FNR(jboolean, speechPlaying)(JNIEnv *, jclass) { return g_host && g_host->isRunning() && pt::engine::speechPlaying(); }
FNR(jboolean, musicPlaying)(JNIEnv *, jclass) { return g_host && g_host->isRunning() && pt::engine::musicPlaying(); }
FNR(jstring, mixerStatus)(JNIEnv *e, jclass) {
    return e->NewStringUTF(g_host && g_host->isRunning() ? pt::engine::mixerStatus().c_str() : "no mixer");
}

FN(key)(JNIEnv *, jclass, jint keycode, jint ascii, jboolean down, jint modifiers) { g_host->key(keycode, ascii, down, modifiers); }
FN(releaseAllKeys)(JNIEnv *, jclass) { g_host->releaseAllKeys(); }
/// A press and its release 50 ms later (the Platform's keyPress; Escape skips through the game's keymap).
FN(sendKey)(JNIEnv *, jclass, jint keycode, jint ascii) {
    if (g_host->isRunning()) g_platform.keyPress(keycode, ascii);
}
/// The game's own Save or Restore button (pt_host.h, Host::setGameAsked; iOS:
/// gameAskedHandler): on, Native.gameAsked(save) is called on the main thread and
/// the app does its quick save or quick load; off, the engine does what it did before.
FN(setGameAsked)(JNIEnv *, jclass, jboolean on) {
    if (!on) { g_host->setGameAsked(nullptr); return; }
    g_host->setGameAsked([](bool save) {
        g_platform.log(std::string("PTScummVM: the game's own ") + (save ? "Save" : "Restore") + " button: the app's quick" + (save ? "save" : "load"));
        env()->CallStaticVoidMethod(g_native, m_gameAsked, (jboolean)save);
    });
}
FN(pause)(JNIEnv *, jclass, jboolean paused) { g_host->pause(paused); }
/// Subtitles on or off in the running game, from its next line (pt::engine::setSubtitles; iOS: PTScummVM setSubtitles:).
FN(setSubtitles)(JNIEnv *, jclass, jboolean on) {
    bool o = on;
    g_host->runOnEngine([o](bool alive) { if (alive) pt::engine::setSubtitles(o); });
}
/// The mixer in the running game, ScummVM's 0-256 (pt::engine::setVolumes; iOS: PTScummVM setVolumesMusic:speech:effects:).
/// What the engine and its mixer then hold goes to the log.
FN(setVolumes)(JNIEnv *, jclass, jint music, jint speech, jint effects) {
    int m = music, s = speech, f = effects;
    g_host->runOnEngine([m, s, f](bool alive) { if (alive) g_platform.log("sound: " + pt::engine::setVolumes(m, s, f)); });
}
/// The game's cursor kept off the screen (a fight; a mouse off the picture: PlayMouse), or as the game
/// itself has it (pt::engine::setCursorHidden, pt_cursor.h; iOS: PTScummVM setCursorHidden:).
FN(setCursorHidden)(JNIEnv *, jclass, jboolean hidden) {
    bool h = hidden;
    g_host->runOnEngine([h](bool alive) {
        if (!alive || !pt::engine::inPlay()) return;
        pt::engine::setCursorHidden(h);
    });
}
/// Game pixel -> the window pixel the backend's pointer events carry, by its own rule (pt::windowPoint,
/// pt_cursor.h; iOS: PTScummVM windowPoint:y:into:): x in the high 32 bits, y in the low; -1 until the
/// backend has a picture.
FNR(jlong, windowPoint)(JNIEnv *, jclass, jint x, jint y, jint nativeW, jint nativeH) {
    int wx = 0, wy = 0;
    if (!pt::windowPoint(x, y, nativeW, nativeH, wx, wy)) return -1;
    return ((jlong)(uint32_t)wx << 32) | (jlong)(uint32_t)wy;
}
/// `-pointer-log`: where the game has the pointer, read on the engine thread (iOS: PTScummVM button:down:x:y:).
FN(logGameMouse)(JNIEnv *, jclass, jint x, jint y) {
    int sx = x, sy = y;
    g_host->runOnEngine([sx, sy](bool alive) {
        if (!alive || !g_system || !g_system->getEventManager()) return;
        const Common::Point m = g_system->getEventManager()->getMousePos();
        g_platform.log("pointer: game has " + std::to_string(m.x) + "," + std::to_string(m.y) +
                       " (sent " + std::to_string(sx) + "," + std::to_string(sy) + ")");
    });
}
FN(quit)(JNIEnv *, jclass) { g_host->quit(); }

FN(listSaves)(JNIEnv *, jclass, jlong token) {
    g_host->listSaves([token](std::vector<pt::Save> s) { complete(token, saveList(env(), s)); });
}
FN(listSavesForGame)(JNIEnv *e, jclass, jstring gameId, jstring savePath, jlong token) {
    g_host->listSavesForGame(str(e, gameId), str(e, savePath), [token](std::vector<pt::Save> s) { complete(token, saveList(env(), s)); });
}
FN(detectGamesIn)(JNIEnv *e, jclass, jobjectArray folders, jlong token) {
    g_host->detectGamesIn(strs(e, folders), [token](std::vector<std::vector<pt::Detected>> found) {
        JNIEnv *e = env();
        jclass obj = e->FindClass("java/lang/Object");
        jobjectArray a = e->NewObjectArray((jsize)found.size(), obj, nullptr);
        for (size_t i = 0; i < found.size(); i++) {
            std::vector<std::string> flat;   // per game: key, value, key, value ...; games apart by an empty key
            for (const pt::Detected &g : found[i]) {
                for (const auto &kv : g) { flat.push_back(kv.first); flat.push_back(kv.second); }
                flat.push_back(""); flat.push_back("");
            }
            jobjectArray f = byteArrays(e, flat);
            jobject d = e->CallStaticObjectMethod(g_native, m_makeDetected, f);
            e->SetObjectArrayElement(a, (jsize)i, d);
            e->DeleteLocalRef(d); e->DeleteLocalRef(f);
        }
        e->DeleteLocalRef(obj);
        complete(token, a);
    });
}
FN(canSaveNow)(JNIEnv *, jclass, jlong token) { g_host->canSaveNow([token](bool ok) { complete(token, boxBool(env(), ok)); }); }
/// Would the running game take a load now (some scenes refuse every load: Monkey Island 2's coffin), as a
/// load asks it (pt::engine::loadAllowed; iOS: PTScummVM canLoadNow:).
FN(canLoadNow)(JNIEnv *, jclass, jlong token) {
    g_host->runOnEngine([token](bool alive) {
        bool can = alive && pt::engine::loadAllowed(false);
        g_platform.toMain([token, can]() { complete(token, boxBool(env(), can)); });
    });
}
FN(saveToSlot)(JNIEnv *e, jclass, jint slot, jstring name, jlong token) {
    g_host->saveToSlot(slot, str(e, name), [token](bool ok) { complete(token, boxBool(env(), ok)); });
}
/// A save with its picture (Host::saveToSlotPictured): null when it wasn't written, else the
/// picture as a Bitmap, or Boolean.TRUE when the screen couldn't be read. iOS: saveToSlot:name:pictured:.
FN(saveToSlotPictured)(JNIEnv *e, jclass, jint slot, jstring name, jlong token) {
    g_host->saveToSlotPictured(slot, str(e, name), [token](bool ok, std::optional<pt::Image> img) {
        JNIEnv *e = env();
        if (!ok) { complete(token, nullptr); return; }
        if (!img) { complete(token, boxBool(e, true)); return; }
        jbyteArray px = bytes(e, img->rgba);
        jobject o = e->CallStaticObjectMethod(g_native, m_makeImage, px, img->width, img->height);
        e->DeleteLocalRef(px);
        complete(token, o);
    });
}
FN(quicksaveToSlot)(JNIEnv *e, jclass, jint slot, jstring name, jlong token) {
    g_host->quicksaveToSlot(slot, str(e, name), [token](bool ok) { complete(token, boxBool(env(), ok)); });
}
FN(loadSlot)(JNIEnv *, jclass, jint slot, jboolean force, jlong token) {
    g_host->loadSlot(slot, force, [token](bool ok) { complete(token, boxBool(env(), ok)); });
}

FN(captureState)(JNIEnv *, jclass, jboolean full, jint stringNumber, jlong token) {
    g_host->captureState(full, stringNumber, [token](std::optional<pt::State> st) {
        complete(token, st ? stateObject(env(), *st) : nullptr);
    });
}
FN(captureSentence)(JNIEnv *, jclass, jlong token) {
    g_host->captureSentence([token](std::optional<std::string> s) { complete(token, s ? (jobject)bytes(env(), *s) : nullptr); });
}
FN(currentRoom)(JNIEnv *, jclass, jlong token) { g_host->currentRoom([token](int r) { complete(token, boxInt(env(), r)); }); }
FN(touchState)(JNIEnv *, jclass, jlong token) { g_host->touchState([token](int s) { complete(token, boxInt(env(), s)); }); }
/// The engine's own skip-line (Host::skipLine: a key comes back through keyPress
/// above, a button or Grim's shut-up happens on the engine thread). iOS: skipLine.
FN(skipLine)(JNIEnv *, jclass) { if (g_host->isRunning()) g_host->skipLine(); }
FN(captureScreenshot)(JNIEnv *, jclass, jlong token) {
    g_host->captureScreenshot([token](std::optional<pt::Image> img) {
        JNIEnv *e = env();
        if (!img) { complete(token, nullptr); return; }
        jbyteArray px = bytes(e, img->rgba);
        jobject o = e->CallStaticObjectMethod(g_native, m_makeImage, px, img->width, img->height);
        e->DeleteLocalRef(px);
        complete(token, o);
    });
}

FN(act)(JNIEnv *, jclass, jint verb, jint a, jint b) { g_host->act(verb, a, b); }
FN(pressVerb)(JNIEnv *, jclass, jint verb) { g_host->pressVerb(verb); }
FN(gotoRoom)(JNIEnv *, jclass, jint room) { g_host->gotoRoom(room); }
FN(sentencesPending)(JNIEnv *, jclass, jlong token) { g_host->sentencesPending([token](int n) { complete(token, boxInt(env(), n)); }); }
FN(captureString)(JNIEnv *, jclass, jint n, jlong token) {
    g_host->captureString(n, [token](std::optional<std::vector<uint8_t>> v) { complete(token, v ? (jobject)bytes(env(), *v) : nullptr); });
}
FN(captureActors)(JNIEnv *, jclass, jlong token) {
    g_host->captureActors([token](std::optional<std::string> s) { complete(token, s ? (jobject)bytes(env(), *s) : nullptr); });
}
FN(captureRawVars)(JNIEnv *, jclass, jlong token) {
    g_host->captureRawVars([token](std::optional<std::vector<int>> v) { complete(token, v ? (jobject)ints(env(), *v) : nullptr); });
}
FN(dumpObjectTable)(JNIEnv *, jclass, jlong token) {
    g_host->dumpObjectTable([token](std::optional<std::string> s) { complete(token, s ? (jobject)bytes(env(), *s) : nullptr); });
}
FN(setVar)(JNIEnv *, jclass, jint v, jint value) { g_host->setVar(v, value); }
FN(setBit)(JNIEnv *, jclass, jint b, jint value) { g_host->setBit(b, value); }
FN(setObjectState)(JNIEnv *, jclass, jint o, jint s) { g_host->setObjectState(o, s); }
FN(setObjectOwner)(JNIEnv *, jclass, jint o, jint w) { g_host->setObjectOwner(o, w); }
FN(giveObject)(JNIEnv *, jclass, jint o, jint r) { g_host->giveObject(o, r); }

} // extern "C"
