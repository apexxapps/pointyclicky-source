// pt_host.cpp — the bridge's portable core (pt_host.h). Twin: PTScummVM.mm: each
// routine here is that file's, word for word where it can be, with the ObjC
// (blocks, dispatch, NSString) swapped for std::function and pt::Platform.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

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
#include "graphics/surface.h"
#include "graphics/paletteman.h"
#include "audio/mixer.h"
#include "engines/scumm/pt_state.h"
#include "PTAgosProbe.h"
#include "PTBladeRunnerProbe.h"
#include "PTStarkProbe.h"
#include "PTSword1Probe.h"
#include "PTSword2Probe.h"
#include "PTDiscworldProbe.h"
#include "PTSkyProbe.h"
#include "PTQueenProbe.h"
#include "PTMystProbe.h"
#include "PTSciProbe.h"
#include "PTKyraProbe.h"
#include "PTGobProbe.h"
#include "PTLureProbe.h"
#include "PTCruiseProbe.h"
#include "PTGrimProbe.h"
#include "PTToonProbe.h"
#include "PTAsylumProbe.h"
#include "PTLastExpressProbe.h"
#include "PTSagaProbe.h"
#include "PTDreamwebProbe.h"
#include "PTGroovieProbe.h"
#include "PTTonyProbe.h"

#include "PTRunningEngine.h"
#include "pt_host.h"
#include <memory>
#include "pt_cursor.h"

// ScummVM's singletons live in the engine library (DECLARE_SINGLETON): declared here, never defined
// (as pt_cursor.cpp's CursorMan).
template<> Common::ConfigManager *Common::Singleton<Common::ConfigManager>::_singleton;
template<> EngineManager *Common::Singleton<EngineManager>::_singleton;

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <dirent.h>
#include <numeric>
#include <sys/stat.h>
#include <sys/time.h>

#if defined(__ANDROID__)
#include <GLES2/gl2.h>
#else
#include <OpenGLES/ES2/gl.h>
#endif

// MARK: - The engine's warnings, kept (pt_host.h)

namespace pt {

std::string WarningGate::pass(const char *message) {
    std::string text = message ? message : "";
    while (!text.empty() && (text.back() == '\n' || text.back() == ' ' || text.back() == '!')) text.pop_back();
    if (text.empty()) return "";
    // Said at every start, on every phone, and meaning nothing: the files a build without ScummVM's
    // launcher has no use for, and the game's folder added to the search twice.
    static const char *const quiet[] = { "generateZipSet: Could not find", "Could not find theme", "SearchSet::add: archive" };
    for (const char *q : quiet) if (text.compare(0, strlen(q), q) == 0) return "";
    std::string kind;
    for (char c : text) if (!(c >= '0' && c <= '9')) kind += c; else if (kind.empty() || kind.back() != '#') kind += '#';
    std::lock_guard<std::mutex> g(_lock);
    int &seen = _kinds[kind];
    seen++;
    if (seen > perKind || _kept >= perSession) {
        _dropped++;
        if (_kinds.size() > 500) _kinds.erase(kind);        // a flood of new kinds never grows the map without end
        return "";
    }
    _kept++;
    return "engine warning: " + text;
}

std::string WarningGate::reset() {
    std::lock_guard<std::mutex> g(_lock);
    std::string said = _dropped ? "engine warning: " + std::to_string(_dropped) + " more this session, not kept ("
        + std::to_string(_kinds.size()) + (_kinds.size() == 1 ? " kind)" : " kinds)") : "";
    _kinds.clear(); _kept = 0; _dropped = 0;
    return said;
}

WarningGate &warnings() { static WarningGate gate; return gate; }

} // namespace pt

// The room adapters (ScummVMKit/rooms/<engine>/pt_room.cpp): the one list, for both platforms.
#define PT_ROOM_ADAPTERS(X) \
    X(sci) X(gob) X(agos) X(kyra) X(tinsel) X(sky) X(sword1) X(sword2) X(queen) X(drascula) \
    X(dreamweb) X(mohawk) X(cruise) X(tucker) X(saga) X(tony) X(groovie) X(bladerunner) X(grim) \
    X(lure) X(toon) X(asylum) X(lastexpress)

extern "C" {
#define PT_ROOM_DECLARE(e) int pt_room_##e(void);
PT_ROOM_ADAPTERS(PT_ROOM_DECLARE)
#undef PT_ROOM_DECLARE
}

extern bool pt_launcherRefused;   // base_main_no_launcher.patch: a start that would have opened ScummVM's launcher
// What a hosted engine tells its host (pt_deferredSave, pt_deferredSaveFailed, pt_gameAskedHandler)
// is declared once, in engines/engine.h (engine_host_signals.patch), included above.

namespace pt {

// MARK: - The readers table (PTScummVM.mm's `readers`, one row per reader)

namespace {

struct Raw {
    std::optional<std::vector<int>> vars;
    std::optional<std::vector<unsigned char>> bits, states, owners, string;
};

template <bool (*read)(std::vector<int> &)>
void rawVarsOnly(Raw &r, int) {
    std::vector<int> v;
    if (read(v)) r.vars = v;
}

/// The readers whose raw read is variables and flags (Blade Runner, Myst, Kyrandia, Toonstruck, Sanitarium, Inherit the Earth, DreamWeb; gob's flags are the variables' bytes).
template <bool (*read)(std::vector<int> &, std::vector<unsigned char> &)>
void rawVarsAndBits(Raw &r, int) {
    std::vector<int> v; std::vector<unsigned char> b;
    if (read(v, b)) { r.vars = v; r.bits = b; }
}

struct Reader {
    bool (*available)();
    bool (*capture)(PTScummProbe::State &st, const PTStarkProbe::Wanted &wanted);
    void (*raw)(Raw &raw, int stringNumber);
};

const Reader readers[] = {
    {PTScummProbe::available,       [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTScummProbe::capture(st); },
        [](Raw &r, int stringNumber) {
            std::vector<int> v; std::vector<unsigned char> b, s, o, str;
            if (PTScummProbe::rawVars(v)) r.vars = v;
            if (PTScummProbe::rawFlags(b, s, o)) { r.bits = b; r.states = s; r.owners = o; }
            if (stringNumber >= 0 && PTScummProbe::rawString(stringNumber, str)) r.string = str;
        }},
    {PTAgosProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTAgosProbe::capture(st); },
        [](Raw &r, int) {
            std::vector<int> v; std::vector<unsigned char> b, s, o;
            if (PTAgosProbe::rawFlags(v, b, s, o)) { r.vars = v; r.bits = b; r.states = s; r.owners = o; }
        }},
    {PTBladeRunnerProbe::available, [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTBladeRunnerProbe::capture(st); }, rawVarsAndBits<PTBladeRunnerProbe::rawFlags>},
    {PTStarkProbe::available,       [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTStarkProbe::capture(st, w); }, nullptr},
    {PTSword1Probe::available,      [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTSword1Probe::capture(st); }, rawVarsOnly<PTSword1Probe::rawVars>},
    {PTSword2Probe::available,      [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTSword2Probe::capture(st); }, rawVarsOnly<PTSword2Probe::rawVars>},
    {PTDiscworldProbe::available,   [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTDiscworldProbe::capture(st); }, rawVarsOnly<PTDiscworldProbe::rawVars>},
    {PTSkyProbe::available,         [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTSkyProbe::capture(st); }, rawVarsOnly<PTSkyProbe::rawVars>},
    {PTQueenProbe::available,       [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTQueenProbe::capture(st); },
        [](Raw &r, int) {
            std::vector<int> v; std::vector<unsigned char> s;
            if (PTQueenProbe::rawFlags(v, s)) { r.vars = v; r.states = s; }
        }},
    {PTMystProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTMystProbe::capture(st); }, rawVarsAndBits<PTMystProbe::rawFlags>},
    {PTSciProbe::available,         [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTSciProbe::capture(st, w); }, rawVarsOnly<PTSciProbe::rawVars>},
    {PTKyraProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTKyraProbe::capture(st); }, rawVarsAndBits<PTKyraProbe::rawFlags>},
    {PTGobProbe::available,         [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTGobProbe::capture(st); }, rawVarsAndBits<PTGobProbe::rawVars>},
    {PTLureProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTLureProbe::capture(st); }, rawVarsOnly<PTLureProbe::rawVars>},
    {PTCruiseProbe::available,      [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTCruiseProbe::capture(st, w); }, nullptr},
    {PTToonProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTToonProbe::capture(st, w); }, rawVarsAndBits<PTToonProbe::rawFlags>},
    {PTAsylumProbe::available,      [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTAsylumProbe::capture(st, w); }, rawVarsAndBits<PTAsylumProbe::rawFlags>},
    {PTLastExpressProbe::available, [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTLastExpressProbe::capture(st, w); },
        [](Raw &r, int) {
            std::vector<int> v; std::vector<unsigned char> b, s, o;
            if (PTLastExpressProbe::raw(v, b, s, o)) { r.vars = v; r.bits = b; r.states = s; r.owners = o; }
        }},
    {PTSagaProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTSagaProbe::capture(st, w); }, rawVarsAndBits<PTSagaProbe::rawFlags>},
    {PTDreamwebProbe::available,    [](PTScummProbe::State &st, const PTStarkProbe::Wanted &w) { return PTDreamwebProbe::capture(st, w); }, rawVarsAndBits<PTDreamwebProbe::rawFlags>},
    {PTGroovieProbe::available,     [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTGroovieProbe::capture(st); }, rawVarsOnly<PTGroovieProbe::rawVars>},
    {PTTonyProbe::available,        [](PTScummProbe::State &st, const PTStarkProbe::Wanted &) { return PTTonyProbe::capture(st); }, rawVarsOnly<PTTonyProbe::rawVars>},
};

std::string lower(std::string s) {
    for (char &c : s) c = (char)tolower((unsigned char)c);
    return s;
}

bool exists(const std::string &path) {
    struct stat st;
    return stat(path.c_str(), &st) == 0;
}

/// A SaveStateDescriptor's thumbnail as RGBA.
void thumbnailOf(const Graphics::Surface *surface, Save &out) {
    if (!surface || surface->w <= 0 || surface->h <= 0) return;
    Graphics::Surface *rgba = surface->convertTo(Graphics::PixelFormat(4, 8, 8, 8, 8, 0, 8, 16, 24));
    if (!rgba) return;
    out.thumbWidth = rgba->w; out.thumbHeight = rgba->h;
    out.thumbnail.resize((size_t)rgba->w * rgba->h * 4);
    for (int y = 0; y < rgba->h; ++y)
        memcpy(&out.thumbnail[(size_t)y * rgba->w * 4], rgba->getBasePtr(0, y), (size_t)rgba->w * 4);
    rgba->free();
    delete rgba;
}

std::vector<Save> listOfMetaEngine(const MetaEngine &me, const char *target) {
    std::vector<Save> result;
    if (!me.hasFeature(MetaEngine::kSupportsListSaves)) return result;
    const bool meta = me.hasFeature(MetaEngine::kSavesSupportMetaInfo);
    const int autosaveSlot = me.getAutosaveSlot();
    // ScummVM caches the save folder's listing (DefaultSaveFileManager) and learns only of the
    // files it writes or removes itself: a save the app copies in (a kept copy, the seam a
    // rewind from a game's page keeps, a sync's arrival) would stay unlisted until the folder
    // changed. Asked afresh on every listing (the backend's own "refresh next time"; one folder read).
    if (Common::SaveFileManager *sfm = g_system->getSavefileManager()) {
        Common::StringArray none;
        sfm->updateSavefilesList(none);
    }
    SaveStateList list = me.listSaves(target);
    for (const SaveStateDescriptor &entry : list) {
        // listSaves gives slot + name only; the rest comes from the save header.
        SaveStateDescriptor desc = meta ? me.querySaveMetaInfos(target, entry.getSaveSlot()) : entry;
        if (!desc.isValid()) desc = entry;
        Save s;
        s.slot = entry.getSaveSlot();
        s.name = desc.getDescription().c_str();
        int y, m, d, hh = 0, mm = 0;
        if (sscanf(desc.getSaveDate().c_str(), "%d-%d-%d", &y, &m, &d) == 3) {
            sscanf(desc.getSaveTime().c_str(), "%d:%d", &hh, &mm);
            s.year = y; s.month = m; s.day = d; s.hour = hh; s.minute = mm;
        }
        s.playTime = desc.getPlayTimeMSecs() / 1000.0;
        thumbnailOf(desc.getThumbnail(), s);
        s.isAutosave = desc.isAutosave() || entry.getSaveSlot() == autosaveSlot;
        result.push_back(std::move(s));
    }
    return result;
}

State fromProbe(const PTScummProbe::State &st) {
    State s;
    s.gameId = st.gameId;
    s.room = st.room;
    s.roomName = st.roomName;
    for (const PTScummProbe::Object &o : st.objects)
        s.objects.push_back({o.id, o.name, o.hasRect, o.x, o.y, o.w, o.h, o.state, o.isActor});
    s.inventory = st.inventory;
    s.inventoryIds = st.inventoryIds;
    s.recentText = st.recentText;
    s.sentence = st.sentence;
    s.verbs = st.verbs;
    // In control is the probe's own reading, except where the engine says what it takes input by:
    // SCUMM's userPut > 0 (verbs.cpp's checks; only its probe gives it). Its cutscene stack isn't:
    // a SCUMM close-up is opened inside cutscene() and hands the player the cursor there (Monkey
    // Island 2's coffin, room 19: stack 1, userPut 1). Every other engine keeps its own reading
    // (1.8.1 started from "cutscene" for all of them, and every non-SCUMM game's hints went dead).
    s.inCutscene = st.inCutscene;
    for (const auto &v : st.vars)
        if (v.first == "userPut") s.inCutscene = v.second <= 0;
    s.vars = st.vars;
    return s;
}

/// A load that hands control to the game before it returns (PTScummVM.mm's
/// s_nestedAllowed / s_whenGameLoops): while it runs, the game's own polls may
/// run jobs, and the first one says the load is done.
bool s_nestedAllowed = false;
std::function<void()> s_whenGameLoops;
int s_depth = 0;

} // namespace

// MARK: - The start's words

bool hasRomPair(const std::vector<std::string> &names) {
    std::vector<std::string> l;
    for (const std::string &n : names) l.push_back(lower(n));
    auto has = [&](const char *n) { return std::find(l.begin(), l.end(), n) != l.end(); };
    return (has("mt32_control.rom") && has("mt32_pcm.rom")) || (has("cm32l_control.rom") && has("cm32l_pcm.rom"));
}

std::vector<std::string> heroSources(const std::string &bareId) {
    // As ScummVM's import screens list them (SciEngine::inQfGImportRoom, DirSeeker::firstFile).
    if (bareId == "qfg2") return {"qfg1", "qfg1vga"};
    if (bareId == "qfg3") return {"qfg1", "qfg1vga", "qfg2", "qfg2agdi"};
    if (bareId == "qfg4") return {"qfg1", "qfg1vga", "qfg2", "qfg2agdi", "qfg3"};
    return {};
}

std::vector<std::string> carryHeroes(const std::string &bareId, const std::string &savePath) {
    std::vector<std::string> carried;
    const std::vector<std::string> sources = heroSources(bareId);
    if (sources.empty()) return carried;
    std::string saves = savePath;
    while (saves.size() > 1 && saves.back() == '/') saves.pop_back();
    size_t cut = saves.rfind('/');
    if (cut == std::string::npos || cut == 0) return carried;
    const std::string savesName = saves.substr(cut + 1), gameRoot = saves.substr(0, cut);
    cut = gameRoot.rfind('/');
    if (cut == std::string::npos) return carried;
    const std::string games = gameRoot.substr(0, cut);
    auto isHero = [&](const std::string &name) {
        for (const std::string &s : sources)
            if (name.size() > s.size() + 1 && name.compare(0, s.size() + 1, s + "-") == 0) return true;
        return false;
    };
    auto read = [](const std::string &path, std::string &out) {
        FILE *f = fopen(path.c_str(), "rb");
        if (!f) return false;
        char buf[1024];
        size_t n;
        out.clear();
        while ((n = fread(buf, 1, sizeof buf, f)) > 0) out.append(buf, n);
        fclose(f);
        return true;
    };
    DIR *all = opendir(games.c_str());
    if (!all) return carried;
    while (dirent *g = readdir(all)) {
        std::string folder = g->d_name;
        if (folder == "." || folder == ".." || games + "/" + folder == gameRoot) continue;
        const std::string from = games + "/" + folder + "/" + savesName;
        DIR *d = opendir(from.c_str());
        if (!d) continue;
        while (dirent *e = readdir(d)) {
            const std::string name = e->d_name, src = from + "/" + name, dst = saves + "/" + name;
            struct stat s, t;
            if (!isHero(name) || stat(src.c_str(), &s) != 0 || !S_ISREG(s.st_mode) || s.st_size > 1024) continue;
            std::string have, want;
            bool there = stat(dst.c_str(), &t) == 0;
            if (there && (s.st_mtime <= t.st_mtime || (read(dst, have) && read(src, want) && have == want))) continue;
            if (want.empty() && !read(src, want)) continue;
            const std::string tmp = dst + ".carry";
            FILE *f = fopen(tmp.c_str(), "wb");
            if (!f) continue;
            bool ok = fwrite(want.data(), 1, want.size(), f) == want.size();
            ok = fclose(f) == 0 && ok;
            if (ok) {
                struct timeval times[2] = {{s.st_atime, 0}, {s.st_mtime, 0}};   // the original's date: the next start's compare
                utimes(tmp.c_str(), times);
                ok = rename(tmp.c_str(), dst.c_str()) == 0;
            }
            if (ok) carried.push_back(folder + "/" + name);
            else remove(tmp.c_str());
        }
        closedir(d);
    }
    closedir(all);
    return carried;
}

bool flagsInVariables(const std::string &gameId, int version, const std::string &platform) {
    if (version > 3) return false;
    if (gameId == "indy3" && platform == "fmtowns") return false;
    if (gameId == "loom" && platform == "pce") return false;
    return true;
}

std::string iniText(const std::string &dataChroot, bool mt32, const std::map<std::string, std::string> &extra) {
    std::string music = mt32 ? "music_driver=mt32\nnative_mt32=true\nenable_gs=false\n"
                             : "music_driver=auto\nnative_mt32=false\n";
    // Our few preferences, in one ini rewritten on every start so these keys always
    // win. It holds no game domains, so the transient target is named after the game id.
    std::string ini = "[scummvm]\n"
        "touch_mode_2d_games=direct\n"   // absolute pointer, not touchpad emulation
        "touch_mode_menus=direct\n"
        "touch_mode_3d_games=direct\n"   // Grim, The Longest Journey: the same pointer, not a gamepad
        "onscreen_control=false\n"
        "gamepad_controller=false\n"
        "aspect_ratio=false\n"            // the host frames the view at the native aspect
        "confirm_exit=false\n"
        "gui_return_to_launcher_at_exit=false\n"
        "autosave_period=0\n"            // the host autosaves (PlayView), only once a Continue is known to have loaded
        "warn_about_missing_files=false\n" // The Longest Journey: no "recommended files" dialog (the host shows none)
        "copy_protection=false\n"        // SCUMM: any answer passes MI2's recipe, Indy4/DOTT skip theirs
        "gmm_save_enabled=true\n"       // SCI: saving from outside, off in ScummVM by default; the app only
                                        // saves at quiet moments (canSaveNow), and not at all where the list says
                                        // `saves: "own-menu"`
        "gui_saveload_chooser=list\n"    // SCI: a Sierra game's own Save opens ScummVM's chooser, which the host
                                        // suppresses (gui_dialog.cpp.patch). The grid chooser (the default on a
                                        // screen of 640x400 or more) then asks for a name for ever: the game froze
                                        // and the log grew by megabytes a second. The list chooser returns once.
        + std::string(extra.count("subtitles") ? "" : "subtitles=true\n") +   // speech plays where the CD has it; the text stays
                                        // too, unless the player turned it off (`extra`, Setup's Subtitles)
        // Sanitarium's `subtitles` is its films' alone; its spoken lines' text is its own key, read once at start:
        // the same choice (docs/SUBTITLES.md).
        "show_encounter_subtitles=" + std::string(extra.count("subtitles") && extra.at("subtitles") == "false" ? "false" : "true") + "\n"
        "talkspeed=60\n"
        // The player's mixer (the app's SoundSetting, in `extra`); these only before it sends one.
        + std::string(extra.count("music_volume") ? "" : "music_volume=192\n")
        + std::string(extra.count("sfx_volume") ? "" : "sfx_volume=192\n")
        + std::string(extra.count("speech_volume") ? "" : "speech_volume=192\n") +
        "mute=false\n"
        "extrapath=" + dataChroot + "\n" + music;   // where the MT-32 ROMs live: beside the game
    for (const auto &kv : extra) ini += kv.first + "=" + kv.second + "\n";   // std::map: sorted, as iOS sorts the keys
    return ini;
}

// MARK: - The session

Host::Host(Platform &platform) : _p(platform) {
    PTScummProbe::setHosted(true);       // SCUMM: save anywhere, no "Successfully saved" dialog
}

namespace {
std::function<void(bool)> s_gameAsked;      // main thread
Host *s_askedHost = nullptr;
void gameAskedOnEngine(int save) {
    if (s_askedHost) s_askedHost->platform().toMain([save]() { if (s_gameAsked) s_gameAsked(save != 0); });
}
}

void Host::setGameAsked(std::function<void(bool save)> answer) {
    s_gameAsked = std::move(answer);
    s_askedHost = this;
    engine::setGameAskedHandler(s_gameAsked ? &gameAskedOnEngine : nullptr);
}

std::optional<std::string> Host::chrootPath(const std::string &absolute) const {
    std::string root = _root, path = absolute;
    while (root.size() > 1 && root.back() == '/') root.pop_back();
    while (path.size() > 1 && path.back() == '/') path.pop_back();
    if (path == root) return chrooted ? std::string("/") : path;
    if (path.compare(0, root.size() + 1, root + "/") == 0) return chrooted ? path.substr(root.size()) : path;
    return std::nullopt;
}

void Host::startGame(const std::string &gameIdIn, const std::string &dataPath, const std::string &savePath,
                     int loadSlot, std::function<void(int)> completion) {
    auto data = chrootPath(dataPath), saves = chrootPath(savePath);
    std::string gameId = gameIdIn;
    std::string bareId = gameId.substr(gameId.rfind(':') == std::string::npos ? 0 : gameId.rfind(':') + 1);
    _wanted = bareId;
    if (_broken || !data || !saves) {
        _p.log("PTScummVM: refusing to start (broken=" + std::to_string(_broken) + ")");
        completion(-1);
        return;
    }
    if (_running) {
        // Play -> quit -> play again: the old session is still winding down. Run
        // this start as soon as it has ended (only the latest request is kept).
        _p.log("PTScummVM: startGame:" + gameId + " while a session runs - quitting it first (" + describe() + ")");
        // A start already waiting is replaced: what was asked for it (its Continue's load) was
        // that game's, never this one's, so it is answered as a session that ended.
        if (_queuedStart && !_nextJobs.empty()) {
            auto dropped = std::move(_nextJobs);
            _nextJobs.clear();
            for (Job &job : dropped) job(false);
        }
        _queuedStart = [=]() { startGame(gameIdIn, dataPath, savePath, loadSlot, completion); };
        // Always sent again, woken first: a quit asked for before may never have
        // landed (the session suspended after it), and this start waits on it.
        _quitSent = false;
        quit();
        return;
    }
    mkdir(savePath.c_str(), 0755);
    for (const std::string &hero : carryHeroes(bareId, savePath)) _p.log("PTScummVM: hero carried over: " + hero);

    // The best available, never a choice: the MT-32 when both ROMs of one
    // machine are in the game folder, else the shared ones the app hands over.
    std::vector<std::string> files;
    if (DIR *d = opendir(dataPath.c_str())) {     // the host path (no g_system needed)
        while (dirent *e = readdir(d)) files.push_back(e->d_name);
        closedir(d);
    }
    bool mt32 = hasRomPair(files);
    std::string sharedROMs;
    if (!mt32 && !mt32Path.empty()) {
        auto dir = chrootPath(mt32Path);
        bool pair = false;
        for (const char *prefix : {"CM32L_", "MT32_"})
            pair = pair || (exists(mt32Path + "/" + prefix + "CONTROL.ROM") && exists(mt32Path + "/" + prefix + "PCM.ROM"));
        if (dir && pair) { sharedROMs = *dir; mt32 = true; }
    }
    mt32Path.clear();
    _p.log(std::string("PTScummVM: music ") + (!mt32 ? "auto" : !sharedROMs.empty() ? "MT-32 emulated (shared ROMs in " + sharedROMs + ")"
                                                                                     : "MT-32 emulated (ROMs in the game folder)"));
    std::string ini = iniText(*data, mt32, extraSettings);
    extraSettings.clear();
    if (FILE *f = fopen((_root + "/scummvm.ini").c_str(), "w")) { fwrite(ini.data(), 1, ini.size(), f); fclose(f); }

    std::vector<std::string> args = {"scummvm", "--config=" + *chrootPath(_root + "/scummvm.ini"), "--savepath=" + *saves};
    // Broken Sword II boots into its save itself (Continue at boot): one made inside a
    // conversation would crash it, so the game opens on its own panel instead.
    std::string file = bootSaveFile;
    bootSaveFile.clear();
    if (loadSlot >= 0 && !file.empty() && bareId == "sword2" && !PTSword2Probe::saveFileLoads(file.c_str())) {
        _p.log("PTScummVM: not booting into " + file + ": a save made inside a conversation");
        loadSlot = -1;
    }
    if (loadSlot >= 0) args.push_back("--save-slot=" + std::to_string(loadSlot));
    if (!sharedROMs.empty()) args.push_back("--extrapath=" + sharedROMs);
    for (const std::string &e : extraArgs) args.push_back(e);
    extraArgs.clear();
    args.push_back("-p"); args.push_back(*data); args.push_back(gameId);
    {   // a session that never ended (a fatal) says its unkept warnings here (iOS: PTScummVM.mm's start)
        std::string unkept = warnings().reset();
        if (!unkept.empty()) _p.log(unkept);
    }
    _p.log("PTScummVM: args" + std::accumulate(args.begin(), args.end(), std::string(), [](const std::string &a, const std::string &x) { return a + " " + x; }));

    _gameId = bareId;
    _savePath = *saves;
    _completion = completion;
    _running = true;
    _paused = false;
    _quitSent = false;
    featuresKnown = false;   // not known again until this game's engine is in play (the play screen waits on it before Continue)
    supportsSaves = false;
    supportsState = false;
    maximumSaveSlot = 0;
    pt_launcherRefused = false;
    _session++;
    _p.launch(args);
    probeEngineFeatures(_session);
}

void Host::sessionEnded(int code) {
    if (!_running) return;
    // No game at the path, or not the one asked for: ScummVM would have shown its launcher
    // and was stopped (base_main_no_launcher.patch). The host says so in its own words.
    if (pt_launcherRefused && code >= 0) code = kNoGame;
    _p.log("PTScummVM: session ended with code " + std::to_string(code) + " (quit requested by host: " + std::to_string(_quitSent) + ")");
    {
        std::string unkept = warnings().reset();
        if (!unkept.empty()) _p.log(unkept);
    }
    _running = false;
    // Nothing suspended carries into the next session (its boot would wait on a resume no one sends).
    if (_paused) { _paused = false; _p.suspend(false); }
    _heldKeys.clear();                   // the engine is gone, and its idea of what's held with it
    cursorSessionEnded();                // and the game's cursor hidden by us (pt_cursor.h)
    failPendingJobs();
    auto completion = std::move(_completion);
    _completion = nullptr;
    if (completion) completion(code);
    if (_queuedStart) {
        auto next = std::move(_queuedStart);
        _queuedStart = nullptr;
        auto held = std::move(_nextJobs);
        _nextJobs.clear();
        next();
        for (Job &job : held) runOnEngine(std::move(job));   // the new session's, or refused if it didn't start
    }
}

void Host::fatal(const std::string &message) {
    _p.log("PTScummVM fatal: " + message);
    _broken = true;
    sessionEnded(-2);
}

void Host::runOnEngine(Job job) {
    if (!_running) { job(false); return; }
    // Leave then play again at once: the last session still runs while the new
    // start waits for it to end. What's asked for now is for the new game (its
    // Continue's load above all): never the old one, which would take the load
    // and quit, leaving the new game at its own opening (6 Dec 2026).
    if (_queuedStart) { _nextJobs.push_back(std::move(job)); return; }
    { std::lock_guard<std::mutex> g(_jobsLock); _jobs.push_back(std::move(job)); }
    _p.wakeEngine();
}

void Host::runJobs() {
    // Engine thread. Take everything queued so far; jobs may queue more (those
    // run at the next poll). Not re-entrant, outside a load.
    if (s_depth > 0 && !s_nestedAllowed) {
        _p.wakeEngine();
        return;
    }
    if (s_depth > 0 && s_whenGameLoops) {
        auto done = std::move(s_whenGameLoops);
        s_whenGameLoops = nullptr;
        done();
    }
    std::vector<Job> jobs;
    { std::lock_guard<std::mutex> g(_jobsLock); jobs.swap(_jobs); }
    if (jobs.empty()) return;
    s_depth++;
    for (Job &job : jobs) job(true);
    s_depth--;
}

void Host::failPendingJobs() {
    std::vector<Job> jobs;
    { std::lock_guard<std::mutex> g(_jobsLock); jobs.swap(_jobs); }
    for (Job &job : jobs) job(false);
}

void Host::runOnEngineWhenSettled(Job job) {
    runOnEngine([this, job](bool alive) {
        if (alive && engine::saveLoadPending()) {
            _p.toMainAfter(20, [this, job]() { runOnEngineWhenSettled(job); });
            return;
        }
        job(alive);
    });
}

void Host::probeEngineFeatures(unsigned session) {
    // Asked twice a second until the engine is in play, for as long as this session lasts: an engine
    // can reach play late (the app left as it came up), and the boot card counts running time only
    // (PlaySession.ran). A start queued behind this session has its own probe: this one stops.
    if (!_running || session != _session) return;
    runOnEngine([this, session](bool alive) {
        if (!alive) return;
        bool saves = false, state = false; int maxSlot = 0;
        if (engine::features(saves, maxSlot, state)) {
            _p.log("sound: at start " + engine::soundReport());   // the player's mixer, as the ini gave it
            if (muteWhenUp) _p.log(std::string("dev: muted (ini mute=true, mixer muted=") + (engine::muteAll() ? "1" : "0") + ")");
            _p.toMain([=]() {
                if (session != _session) return;
                supportsSaves = saves; maximumSaveSlot = maxSlot; supportsState = state; featuresKnown = true;
            });
        } else {
            _p.toMainAfter(500, [this, session]() { probeEngineFeatures(session); });
        }
    });
}

void Host::key(int keycode, int ascii, bool down, int modifiers) {
    if (!_running || (down && _paused)) return;    // nothing new is held under a pause
    auto held = _heldKeys.find(keycode);
    if (down == (held != _heldKeys.end())) return;
    if (down) _heldKeys[keycode] = ascii;
    else { ascii = held->second; _heldKeys.erase(held); }
    runOnEngine([=](bool alive) {
        if (!alive || !g_system || !g_system->getEventManager()) return;
        Common::Event event;
        event.type = down ? Common::EVENT_KEYDOWN : Common::EVENT_KEYUP;
        event.kbd = Common::KeyState((Common::KeyCode)keycode, (uint16)ascii, (byte)modifiers);
        g_system->getEventManager()->pushEvent(event);
    });
}

void Host::releaseAllKeys() {
    std::map<int, int> held = _heldKeys;
    for (auto &k : held) key(k.first, k.second, false);
}

void Host::pause(bool paused) {
    // A session told to quit is never suspended again: a pause that arrives after
    // the quit (a leave-the-app save finishing late) would hold it short of the
    // quit for ever, and every later start waits on it (1 Dec 2026).
    if (!_running || paused == _paused || (paused && _quitSent)) return;
    if (paused) releaseAllKeys();          // Manny never walks on under the pause menu
    _paused = paused;
    _p.suspend(paused);
    if (!paused) {
        bool pending;
        { std::lock_guard<std::mutex> g(_jobsLock); pending = !_jobs.empty(); }
        if (pending) _p.wakeEngine();
    }
}

void Host::quit() {
    if (!_running || _quitSent) return;
    _p.log("PTScummVM: quit requested");
    _quitSent = true;
    pause(false);                          // a suspended engine would never see the quit
    _p.quitEvent();
}

std::string Host::describe() const {
    size_t jobs;
    { std::lock_guard<std::mutex> g(_jobsLock); jobs = _jobs.size(); }
    return "running=" + std::to_string(_running) + " game=" + _gameId + " paused=" + std::to_string(_paused) +
           " quitSent=" + std::to_string(_quitSent) + " queuedStart=" + std::to_string(_queuedStart != nullptr) +
           " jobs=" + std::to_string(jobs) + " broken=" + std::to_string(_broken);
}

// MARK: Saves

void Host::listSaves(std::function<void(std::vector<Save>)> done) {
    if (_running) {
        runOnEngineWhenSettled([this, done](bool alive) {
            bool supports = false;
            std::vector<Save> saves = alive ? engine::listRunning(supports) : std::vector<Save>();
            _p.toMain([=]() { supportsSaves = supports; done(saves); });
        });
    } else if (!_gameId.empty() && !_savePath.empty()) {
        std::string game = _gameId, path = _savePath;
        _p.runIdle([=]() {
            bool supports = false; std::string log;
            std::vector<Save> saves = engine::listOffline(game, path, supports, log);
            if (!log.empty()) _p.log(log);
            _p.toMain([=]() { supportsSaves = supports; done(saves); });
        });
    } else {
        done({});
    }
}

void Host::listSavesForGame(const std::string &gameIdIn, const std::string &savePath, std::function<void(std::vector<Save>)> done) {
    auto saves = chrootPath(savePath);
    std::string gameId = gameIdIn.substr(gameIdIn.rfind(':') == std::string::npos ? 0 : gameIdIn.rfind(':') + 1);
    if (_running && gameId == _gameId) { listSaves(done); return; }
    if (!saves || _running) { done({}); return; }    // another game is running: the engine singletons are busy
    std::string path = *saves;
    _p.runIdle([=]() {
        bool supports = false; std::string log;
        std::vector<Save> list = engine::listOffline(gameId, path, supports, log);
        if (!log.empty()) _p.log(log);
        _p.toMain([=]() { supportsSaves = supports; done(list); });
    });
}

void Host::detectGamesIn(const std::vector<std::string> &folders, std::function<void(std::vector<std::vector<Detected>>)> done) {
    if (_running) { done(std::vector<std::vector<Detected>>(folders.size())); return; }
    std::vector<std::string> paths;
    for (const std::string &f : folders) { auto rel = chrootPath(f); paths.push_back(rel ? *rel : ""); }
    _p.runIdle([=]() {
        auto found = engine::detect(paths);
        _p.toMain([=]() { done(found); });
    });
}

void Host::canSaveNow(std::function<void(bool)> done) {
    runOnEngine([this, done](bool alive) {
        std::string why;
        bool can = alive && engine::saveAllowed(why);
        _p.toMain([=]() { done(can); });
    });
}

bool Host::noteEngineMessage() {
    std::string msg = engine::takeEngineMessage();
    if (msg.empty()) return false;
    _p.log("PTScummVM: engine message: " + msg);
    _p.toMain([this, msg]() { lastEngineMessage = msg; });
    return true;
}

void Host::completeWhenSettled(std::function<void(bool)> done, int slot) {
    runOnEngineWhenSettled([this, done, slot](bool alive) {
        bool ok = alive;
        if (alive && slot >= 0 && g_engine) {
            std::string name;
            ok = engine::saveWritten(slot, name);
            _p.log("PTScummVM: save to slot " + std::to_string(slot) + (ok ? " written (" : " NOT written (") + name + ")");
        }
        // A load (slot -1): the game saying something as it settles is the load refused (SCUMM loads on
        // its next frame and says "Failed to load saved game" there: PTScummVM.mm's completeWhenSettled).
        if (noteEngineMessage() && slot < 0 && ok) {
            _p.log("PTScummVM: the load didn't take (the game said so as it settled)");
            ok = false;
        }
        _p.toMain([=]() { done(ok); });
    });
}

void Host::saveToSlot(int slot, const std::string &desc, std::function<void(bool)> done) {
    saveToSlotPictured(slot, desc, [done](bool ok, std::optional<Image>) { done(ok); });
}

void Host::saveToSlotPictured(int slot, const std::string &desc, std::function<void(bool, std::optional<Image>)> done) {
    runOnEngineWhenSettled([this, slot, desc, done](bool alive) {
        // The picture as the save is asked for, before anything the engine draws as it writes
        // (a deferred save keeps the request's picture). Unread, the save goes on without one.
        auto picture = std::make_shared<std::optional<Image>>();
        Image img;
        if (alive && engine::screenshot(img)) *picture = std::move(img);
        std::string log;
        bool ok = alive && engine::requestSave(slot, desc, log);
        if (!log.empty()) _p.log(log);
        if (!ok) {
            noteEngineMessage();
            _p.toMain([=]() { done(false, std::nullopt); });
            return;
        }
        completeWhenSettled([done, picture](bool written) {   // SCUMM writes it on the next frame
            done(written, written ? *picture : std::nullopt);
        }, slot);
    });
}

void Host::quicksaveToSlot(int slot, const std::string &desc, std::function<void(bool)> done) {
    runOnEngineWhenSettled([this, slot, desc, done](bool alive) {
        if (!alive) { _p.toMain([=]() { done(false); }); return; }
        std::string log;
        bool ok = engine::requestSave(slot, desc, log);
        if (!log.empty()) _p.log(log);
        if (ok) { completeWhenSettled(done, slot); return; }
        if (!engine::supportsSavesNow()) { _p.toMain([=]() { done(false); }); return; }
        // The engine refuses right now (a cutscene in sky/agos/tinsel): try again shortly.
        _p.toMainAfter(250, [=]() { quicksaveToSlot(slot, desc, done); });
    });
}

void Host::loadSlot(int slot, bool force, std::function<void(bool)> done) {
    runOnEngineWhenSettled([this, slot, force, done](bool alive) {
        bool ok = false;
        bool allowed = alive && engine::loadAllowed(force);
        if (alive && g_engine && !allowed) _p.log("PTScummVM: load of slot " + std::to_string(slot) + " refused by the game right now");
        if (allowed && !engine::sword2SlotLoads(slot)) {
            _p.log("PTScummVM: load of slot " + std::to_string(slot) + " refused: a Broken Sword II save made inside a conversation");
            allowed = false;
        }
        // Only this load's words count as its refusal (completeWhenSettled): any said before it go.
        if (allowed) PTScummProbe::takeLastMessage();
        if (allowed) {
            // Should the game take over inside the load, its first poll reports the load as done.
            bool reported = false;
            bool wasAllowed = s_nestedAllowed;
            auto outer = std::move(s_whenGameLoops);
            s_whenGameLoops = [this, &reported, slot, done]() {
                reported = true;
                _p.log("PTScummVM: load of slot " + std::to_string(slot) + " handed over to the game (a talk or a scene)");
                completeWhenSettled(done, -1);
            };
            s_nestedAllowed = true;
            _p.wakeEngine();                 // so the game's first poll calls
            Common::Error err = g_engine->loadGameState(slot);
            s_nestedAllowed = wasAllowed;
            s_whenGameLoops = std::move(outer);
            if (reported) return;
            ok = err.getCode() == Common::kNoError;
            if (!ok) _p.log("PTScummVM: load of slot " + std::to_string(slot) + " failed: " + err.getDesc().c_str());
        }
        if (ok) {
            _p.log("PTScummVM: load of slot " + std::to_string(slot) + " requested");
            completeWhenSettled(done, -1);
        } else {
            noteEngineMessage();
            _p.toMain([=]() { done(false); });
        }
    });
}

// MARK: State

void Host::captureState(bool full, int stringNumber, std::function<void(std::optional<State>)> done) {
    // While one game winds down and the next is queued, g_engine is still the
    // old one: a state from it would land in the new game's journal.
    std::string wanted = _wanted;
    auto values = bookValues;
    runOnEngine([=](bool alive) {
        std::optional<State> out;
        State st;
        if (alive && engine::capture(st, values, full, stringNumber)) {
            if (wanted.empty() || st.gameId == wanted) out = std::move(st);
            else _p.log("PTScummVM: dropping state from " + st.gameId + " while waiting for " + wanted);
        }
        bool supports = alive && engine::stateAvailable();
        _p.toMain([=]() { supportsState = supports; done(out); });
    });
}

void Host::captureSentence(std::function<void(std::optional<std::string>)> done) {
    std::string wanted = _wanted;
    runOnEngine([=](bool alive) {
        std::optional<std::string> out;
        std::string line;
        if (alive && (wanted.empty() || ConfMan.get("gameid") == wanted.c_str()) && engine::sentence(line)) out = line;
        _p.toMain([=]() { done(out); });
    });
}

void Host::currentRoom(std::function<void(int)> done) {
    std::string wanted = _wanted;
    runOnEngine([=](bool alive) {
        int room = -1;
        if (alive && engine::inPlay() && (wanted.empty() || ConfMan.get("gameid") == wanted.c_str())) room = engine::room();
        _p.toMain([=]() { done(room); });
    });
}

void Host::touchState(std::function<void(int)> done) {
    runOnEngine([=](bool alive) {
        int state = alive ? engine::touchState() : 0;
        _p.toMain([=]() { done(state); });
    });
}

void Host::skipLine() {
    runOnEngine([=](bool alive) {
        std::optional<engine::LineSkip> skip;
        if (alive) skip = engine::lineSkip();
        if (!skip || engine::skipOnEngine(*skip)) return;
        engine::LineSkip s = *skip;
        _p.toMain([=]() { if (_running) _p.keyPress(s.keycode, s.ascii); });
    });
}

void Host::captureScreenshot(std::function<void(std::optional<Image>)> done) {
    if (!_running || _paused) { done(std::nullopt); return; }
    runOnEngine([=](bool alive) {
        std::optional<Image> out;
        Image img;
        if (alive && engine::screenshot(img)) out = std::move(img);
        _p.toMain([=]() { done(out); });
    });
}

// MARK: Driving and the lab

void Host::act(int verb, int a, int b) {
    runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::act(verb, a, b)) _p.log("PTScummVM: act refused"); });
}
void Host::pressVerb(int verb) {
    runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::pressVerb(verb)) _p.log("PTScummVM: pressVerb refused"); });
}
void Host::gotoRoom(int room) {
    runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::gotoRoom(room)) _p.log("PTScummVM: gotoRoom refused"); });
}
void Host::sentencesPending(std::function<void(int)> done) {
    runOnEngine([=](bool alive) { int n = alive ? PTScummProbe::sentencesPending() : -1; _p.toMain([=]() { done(n); }); });
}
void Host::captureString(int number, std::function<void(std::optional<std::vector<uint8_t>>)> done) {
    runOnEngine([=](bool alive) {
        std::optional<std::vector<uint8_t>> out;
        std::vector<unsigned char> v;
        if (alive && PTScummProbe::rawString(number, v)) out = v;
        _p.toMain([=]() { done(out); });
    });
}
void Host::captureActors(std::function<void(std::optional<std::string>)> done) {
    runOnEngine([=](bool alive) {
        std::optional<std::string> out;
        if (alive) { std::string s = PTScummProbe::actorsJSON(); if (!s.empty()) out = s; }
        _p.toMain([=]() { done(out); });
    });
}
void Host::captureRawVars(std::function<void(std::optional<std::vector<int>>)> done) {
    runOnEngine([=](bool alive) {
        std::optional<std::vector<int>> out;
        std::vector<int> raw;
        if (alive && PTScummProbe::rawVars(raw)) out = raw;
        _p.toMain([=]() { done(out); });
    });
}
void Host::dumpObjectTable(std::function<void(std::optional<std::string>)> done) {
    runOnEngine([=](bool alive) {
        std::optional<std::string> out;
        if (alive) { std::string t = PTScummProbe::objectTableJSON(); if (!t.empty()) out = t; }
        _p.toMain([=]() { done(out); });
    });
}
void Host::setVar(int v, int value) { runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::setVar(v, value)) _p.log("PTScummVM: setVar refused"); }); }
void Host::setBit(int b, int value) { runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::setBit(b, value)) _p.log("PTScummVM: setBit refused"); }); }
void Host::setObjectState(int o, int s) { runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::setObjectState(o, s)) _p.log("PTScummVM: setState refused"); }); }
void Host::setObjectOwner(int o, int w) { runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::setObjectOwner(o, w)) _p.log("PTScummVM: setOwner refused"); }); }
void Host::giveObject(int o, int r) { runOnEngine([=](bool alive) { if (!alive || !PTScummProbe::giveObject(o, r)) _p.log("PTScummVM: give refused"); }); }

// MARK: - The engine thread

namespace engine {

bool inPlay() { return pt_engineInPlay(); }
bool canPause() { return inPlay(); }

void setSubtitles(bool on) {
    ConfMan.setBool("subtitles", on);
    // Never both off: no subtitles means the voices speak, unless the player's mixer has Speech at Off
    // (the app then sends Subtitles on: SubtitlesSetting.shown).
    ConfMan.setBool("speech_mute", ConfMan.getInt("speech_volume") <= 0);
    if (inPlay()) g_engine->syncSoundSettings();   // (an engine still starting reads them itself)
}

std::string setVolumes(int music, int speech, int sfx) {
    auto clamp = [](int v) { return std::max(0, std::min(v, (int)Audio::Mixer::kMaxMixerVolume)); };
    music = clamp(music); speech = clamp(speech); sfx = clamp(sfx);
    ConfMan.setInt("music_volume", music);
    ConfMan.setInt("speech_volume", speech);
    ConfMan.setInt("sfx_volume", sfx);
    ConfMan.setBool("speech_mute", speech == 0);
    // The mixer first, for an engine whose syncSoundSettings never reaches the default one; then the
    // engine, whose own players (iMuse, a MIDI driver) read ConfMan and may set the mixer their way.
    Audio::Mixer *m = g_system ? g_system->getMixer() : nullptr;
    if (m) {
        m->setVolumeForSoundType(Audio::Mixer::kMusicSoundType, music);
        m->setVolumeForSoundType(Audio::Mixer::kSpeechSoundType, speech);
        m->setVolumeForSoundType(Audio::Mixer::kSFXSoundType, sfx);
    }
    if (inPlay()) g_engine->syncSoundSettings();   // (an engine still starting reads them itself)
    return soundReport();
}

std::string soundReport() {
    Audio::Mixer *m = g_system ? g_system->getMixer() : nullptr;
    std::string out = "ini music=" + std::to_string(ConfMan.getInt("music_volume"))
        + " speech=" + std::to_string(ConfMan.getInt("speech_volume"))
        + " sfx=" + std::to_string(ConfMan.getInt("sfx_volume"))
        + " speech_mute=" + std::to_string(ConfMan.getBool("speech_mute"))
        + " subtitles=" + std::to_string(ConfMan.getBool("subtitles"));
    if (m) out += " | mixer music=" + std::to_string(m->getVolumeForSoundType(Audio::Mixer::kMusicSoundType))
        + " speech=" + std::to_string(m->getVolumeForSoundType(Audio::Mixer::kSpeechSoundType))
        + (m->isSoundTypeMuted(Audio::Mixer::kSpeechSoundType) ? "(muted)" : "")
        + " sfx=" + std::to_string(m->getVolumeForSoundType(Audio::Mixer::kSFXSoundType));
    return out;
}

bool supportsSavesNow() {
    return inPlay() && g_engine->hasFeature(Engine::kSupportsSavingDuringRuntime);
}

bool features(bool &saves, int &maxSlot, bool &state) {
    if (!inPlay()) return false;   // no reader knows its game before run(): asked then, it says no for the whole session
    MetaEngine *me = g_engine->getMetaEngine();
    saves = me && me->hasFeature(MetaEngine::kSupportsListSaves) && g_engine->hasFeature(Engine::kSupportsSavingDuringRuntime);
    maxSlot = me ? me->getMaximumSaveSlot() : 0;
    // The engine's own autosave slot, when it is its last, is never one of ours: Sanitarium's 24
    // is its quicksave key's (and autosave's), which would write over a kept moment there.
    // Groovie's (The 7th Guest, The 11th Hour) is 24 of 24 too, so their kept moments end at 23:
    // harmless. Queen's and Tucker's 99 become 98, already the app's last (SaveFiles.keptTo), and
    // Kyra's 999 becomes 998, past it.
    if (me && maxSlot > 0 && me->getAutosaveSlot() == maxSlot) maxSlot--;
    state = stateAvailable();
    return true;
}

bool saveAllowed(std::string &why) {
    if (!inPlay()) { why = "the game isn't running"; return false; }
    if (!g_engine->hasFeature(Engine::kSupportsSavingDuringRuntime)) { why = "engine does not save during runtime"; return false; }
    Common::U32String engineWhy;
    if (!g_engine->canSaveGameStateCurrently(&engineWhy)) { why = "engine says it cannot save now (" + std::string(engineWhy.encode().c_str()) + ")"; return false; }
    // Broken Sword II: a save made inside a conversation loads into a crash.
    if (PTSword2Probe::inConversation()) { why = "Broken Sword II is inside a conversation"; return false; }
    // Lure of the Temptress: never at Diermot's death or on its Restart/Restore screen (PTLureProbe::saveRefused).
    if (const char *lure = PTLureProbe::saveRefused()) { why = lure; return false; }
    // EcoQuest II: never while the game's own Save is off, as at the shaman's painted patterns (PTSciProbe::saveRefused).
    if (const char *sci = PTSciProbe::saveRefused()) { why = sci; return false; }
    return true;
}

/// A save's name as an engine keeps it: printable ASCII only. Engines take the name as bytes in
/// their own character set, and some draw it with their own font: Lure of the Temptress's Restore
/// list stopped the game at the first byte its font lacks (Surface::writeChar's error(); the
/// UTF-8 of the quicksave's "·", a player's report in 1.6.9). The app knows a save by its name's
/// start (SaveFiles.kind), never by what follows, so a dot becomes "-", any other space a space,
/// and anything else beyond ASCII "?".
std::string plainName(const std::string &name) {
    std::string out;
    for (size_t i = 0; i < name.size();) {
        unsigned char c = (unsigned char)name[i];
        size_t len = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 1;
        if (i + len > name.size()) len = name.size() - i;
        uint32_t cp = c;
        if (len > 1) {
            cp = c & (0xFF >> (len + 1));
            for (size_t k = 1; k < len; k++) cp = (cp << 6) | ((unsigned char)name[i + k] & 0x3F);
        }
        if (cp >= 0x20 && cp < 0x7F) out += (char)cp;
        else if (cp == 0xB7 || cp == 0x2022 || cp == 0x2013 || cp == 0x2014) out += '-';   // · • – —
        else if (cp == 0xA0 || cp == 0x202F || (cp >= 0x2000 && cp <= 0x200A)) out += ' ';  // no-break and narrow spaces (a time's "9:41 PM")
        else if (cp >= 0x80) out += '?';
        i += len;
    }
    return out;
}

bool requestSave(int slot, const std::string &desc, std::string &log) {
    std::string why;
    if (!saveAllowed(why)) { log = "PTScummVM: save to slot " + std::to_string(slot) + " refused: " + why; return false; }
    Common::Error err = g_engine->saveGameState(slot, Common::String(plainName(desc).c_str()));
    if (err.getCode() != Common::kNoError) {
        log = "PTScummVM: save to slot " + std::to_string(slot) + " failed: " + err.getDesc().c_str();
        return false;
    }
    log = "PTScummVM: save to slot " + std::to_string(slot) + " requested (" + (saveLoadPending() ? "deferred to the engine's next safe moment" : "done") + ")";
    return true;
}

bool saveLoadPending() { return PTScummProbe::saveLoadPending() || pt_deferredSave() != 0; }

void silence() {
    Audio::Mixer *m = g_system ? g_system->getMixer() : nullptr;
    if (m) m->pauseAll(true);
}

void setGameAskedHandler(void (*handler)(int save)) { pt_gameAskedHandler = handler; }

bool saveWritten(int slot, std::string &out) {
    // A save the engine put off and then gave up leaves the slot's old file there.
    if (pt_deferredSaveFailed()) { out = "given up by the engine"; return false; }
    Common::String name = g_engine->getSaveStateName(slot);
    bool ok = g_system->getSavefileManager()->exists(name);
    if (!ok && g_engine->getMetaEngine()) {
        // Some engines name their files only in their MetaEngine (The Longest Journey: tlj-006.tlj).
        name = g_engine->getMetaEngine()->getSavegameFile(slot, ConfMan.getActiveDomainName().c_str());
        ok = g_system->getSavefileManager()->exists(name);
    }
    out = name.c_str();
    return ok;
}

std::string takeEngineMessage() { return PTScummProbe::takeLastMessage(); }

bool loadAllowed(bool force) {
    return inPlay() && g_engine->hasFeature(Engine::kSupportsLoadingDuringRuntime) && (force || g_engine->canLoadGameStateCurrently());
}

bool sword2SlotLoads(int slot) { return PTSword2Probe::slotLoads(slot); }
bool sword2SaveFileLoads(const std::string &file) { return PTSword2Probe::saveFileLoads(file.c_str()); }

std::vector<Save> listRunning(bool &supports) {
    supports = false;
    if (!g_engine || !g_engine->getMetaEngine()) return {};
    MetaEngine *me = g_engine->getMetaEngine();
    supports = me->hasFeature(MetaEngine::kSupportsListSaves) && g_engine->hasFeature(Engine::kSupportsSavingDuringRuntime);
    return listOfMetaEngine(*me, ConfMan.getActiveDomainName().c_str());
}

std::vector<Save> listOffline(const std::string &game, const std::string &path, bool &supports, std::string &log) {
    std::vector<Save> result;
    supports = false;
    if (!g_system) { log = "PTScummVM: listSavesOffline before the engine exists; nothing to list"; return result; }
    ConfMan.setPath("savepath", Common::Path(path.c_str()));
    PluginManager::instance().loadAllPlugins();
    // Which engine owns this game id? Ask every (static) detection plugin.
    Common::Array<Common::String> engines;
    for (const Plugin *detection : EngineMan.getPlugins(PLUGIN_TYPE_ENGINE_DETECTION)) {
        const MetaEngineDetection &md = detection->get<MetaEngineDetection>();
        if (md.findGame(game.c_str()).gameId)
            engines.push_back(md.getName());
    }
    if (engines.size() == 1) {
        const Plugin *plugin = PluginMan.findEnginePlugin(engines[0]);
        if (plugin) {
            const MetaEngine &me = plugin->get<MetaEngine>();
            supports = me.hasFeature(MetaEngine::kSupportsListSaves);
            // The transient target scummvm creates for `-p dir gameid` is the game id. Between
            // sessions it no longer exists, and some engines read it while listing: Kyrandia's
            // querySaveMetaInfos takes ConfMan.getDomain(target)->getVal("gameid") unchecked, so
            // the listing after its ending (or its own Quit) crashed the app (Charlie, 9 Dec
            // 2026). Made here as the launcher would have it.
            if (!ConfMan.hasGameDomain(game.c_str())) ConfMan.addGameDomain(game.c_str());
            ConfMan.getDomain(game.c_str())->setVal("gameid", game.c_str());
            result = listOfMetaEngine(me, game.c_str());
        }
    } else {
        log = "PTScummVM: " + std::to_string(engines.size()) + " engines match game id '" + game + "'";
    }
    PluginManager::destroy();
    EngineManager::destroy();
    Common::ConfigManager::destroy();
    return result;
}

std::vector<std::vector<Detected>> detect(const std::vector<std::string> &paths) {
    std::vector<std::vector<Detected>> result;
    if (!g_system) return std::vector<std::vector<Detected>>(paths.size());
    PluginManager::instance().loadAllPlugins();
    for (const std::string &path : paths) {
        std::vector<Detected> games;
        Common::FSNode dir{Common::Path(path.c_str())};
        Common::FSList files;
        if (!path.empty() && dir.isDirectory() && dir.getChildren(files, Common::FSNode::kListAll)) {
            DetectionResults found = EngineMan.detectGames(files);
            for (const DetectedGame &g : found.listRecognizedGames())
                games.push_back({
                    {"engine", g.engineId.c_str()},
                    {"game", g.gameId.c_str()},
                    {"extra", g.extra.c_str()},
                    {"platform", Common::getPlatformCode(g.platform) ? Common::getPlatformCode(g.platform) : ""},
                    {"language", Common::getLanguageCode(g.language) ? Common::getLanguageCode(g.language) : ""},
                    {"description", g.description.c_str()},
                    {"target", g.preferredTarget.c_str()},
                    {"options", g.getGUIOptions().c_str()},
                });
        }
        result.push_back(games);
    }
    PluginManager::destroy();
    EngineManager::destroy();
    Common::ConfigManager::destroy();
    return result;
}

bool stateAvailable() {
    for (const Reader &r : readers) if (r.available()) return true;
    return false;
}

namespace {

// The running SCUMM game's platform, found as ScummVM found it: by detecting the game's files
// (a game started by its id has no platform in its target). Once per game and folder.
std::string scummPlatform(const std::string &gameId) {
    static std::string key, platform;
    const Common::Path path = ConfMan.getPath("path");
    const std::string k = gameId + "|" + path.toString().c_str();
    if (k == key) return platform;
    key = k;
    platform.clear();
    Common::FSNode dir(path);
    Common::FSList files;
    if (dir.isDirectory() && dir.getChildren(files, Common::FSNode::kListAll))
        for (const DetectedGame &g : EngineMan.detectGames(files).listRecognizedGames())
            if (g.gameId == gameId.c_str()) {
                const char *code = Common::getPlatformCode(g.platform);
                platform = code ? code : "";
                break;
            }
    return platform;
}

// flagsInVariables for the running game (only Indy 3's and Loom's platform decide it).
bool scummFlagsInVariables(const PTScummProbe::State &st) {
    int version = 99;
    for (const auto &kv : st.vars) if (kv.first == "version") version = kv.second;
    const bool platformDecides = st.gameId == "indy3" || st.gameId == "loom";
    return flagsInVariables(st.gameId, version, platformDecides && version <= 3 ? scummPlatform(st.gameId) : "");
}

} // namespace

bool capture(State &out, const std::map<std::string, std::string> &bookValues, bool full, int stringNumber) {
    PTStarkProbe::Wanted wanted;
    for (const auto &kv : bookValues) wanted.push_back(kv);
    PTScummProbe::State st;
    for (const Reader &r : readers) {
        if (!r.capture(st, wanted)) continue;
        out = fromProbe(st);
        if (full && r.raw) {
            Raw raw;
            r.raw(raw, stringNumber);
            if (raw.vars) out.rawVars = *raw.vars;
            if (raw.bits) out.bits = *raw.bits;
            if (raw.states) out.objectStates = *raw.states;
            if (raw.owners) out.owners = *raw.owners;
            if (raw.string) out.stringBytes = *raw.string;
            // (SCUMM version 3 and below: the flags where the game keeps them, flagsInVariables)
            if (r.available == PTScummProbe::available && raw.vars && scummFlagsInVariables(st)) {
                std::vector<uint8_t> bits(raw.vars->size() * 16);
                for (size_t n = 0; n < bits.size(); n++) bits[n] = ((*raw.vars)[n >> 4] >> (n & 15)) & 1;
                out.bits = bits;
            }
        }
        return true;
    }
    return false;
}

bool sentence(std::string &line) { return PTScummProbe::sentence(line) || PTAgosProbe::sentence(line); }

int room() {
    const Common::String engineId = ConfMan.get("engineid");
    if (engineId == "scumm") {
        PTScummProbe::State st;
        return PTScummProbe::capture(st) ? st.room : -1;
    }
    if (engineId == "stark") return PTStarkProbe::room();     // level * 100 + location
    static const struct { const char *engine; int (*read)(void); } adapters[] = {
#define PT_ROOM_ROW(e) {#e, pt_room_##e},
        PT_ROOM_ADAPTERS(PT_ROOM_ROW)
#undef PT_ROOM_ROW
    };
    for (const auto &a : adapters)
        if (engineId == a.engine) return a.read();
    return -1;
}

int touchState() {
    if (!inPlay()) return 0;
    int bits = 0;
    bool coat = false, holding = false;
    if (PTGrimProbe::controlState(coat, holding)) bits |= (coat ? kTouchCoat : 0) | (holding ? kTouchHolding : 0);
    if (lineSkip()) bits |= kTouchTalking;
    return bits;
}

/// SCUMM: a line is up (the message on screen, or its time still running) and
/// the game has the player's input switched off (a talk, a cutscene). With
/// input on, a click already starts a new sentence, which replaces the line.
static bool scummLineUp() {
    PTScummProbe::State st;
    if (!PTScummProbe::capture(st)) return false;
    int haveMsg = 0, talkDelay = 0, userPut = 1;
    for (const auto &v : st.vars) {
        if (v.first == "engineHaveMsg") haveMsg = v.second;
        else if (v.first == "talkDelay") talkDelay = v.second;
        else if (v.first == "userPut") userPut = v.second;
    }
    return (haveMsg != 0 || talkDelay > 0) && userPut <= 0;
}

std::optional<LineSkip> lineSkip() {
    if (!inPlay()) return std::nullopt;
    const Common::String id = ConfMan.get("engineid");
    // Each engine's own skip-line input, only under its exact signal (docs/SKIPLINE.md).
    // The engines whose click already skips a line need no row; gob, groovie
    // and mohawk are left as they are (no line a click can't end, or no one-line skip).
    if (id == "scumm" && scummLineUp()) return LineSkip::key(Common::KEYCODE_PERIOD, '.');          // VAR_TALKSTOP_KEY
    if (id == "queen" && PTQueenProbe::speaking() && speechPlaying()) return LineSkip::key(Common::KEYCODE_SPACE, ' ');  // SKIPTEXT
    if (id == "bladerunner" && PTBladeRunnerProbe::lineUp()) return LineSkip::key(Common::KEYCODE_RETURN, Common::ASCII_RETURN);  // SKIPDLG
    if (id == "agos" && PTAgosProbe::speechWait()) return LineSkip::button(LineSkip::kRightButton);   // waitForSync's skipSpeech
    if (id == "stark" && PTStarkProbe::lineUp()) return LineSkip::key(Common::KEYCODE_ESCAPE, Common::ASCII_ESCAPE);   // SKIP: skipCurrentSpeeches first
    if (id == "grim" && PTGrimProbe::lineUp()) return LineSkip::button(LineSkip::kShutUp);   // Lua's ShutUpActor ('.' skips nothing here)
    int x = 0, y = 0;
    if (id == "lure" && PTLureProbe::closableBubble(x, y)) return LineSkip::button(LineSkip::kLeftButton, x, y);   // Game::handleClick
    return std::nullopt;
}

bool skipOnEngine(const LineSkip &skip) {
    if (skip.input == LineSkip::kKey) return false;
    if (skip.input == LineSkip::kShutUp) { PTGrimProbe::shutUpLine(); return true; }
    if (!g_system || !g_system->getEventManager()) return true;
    Common::EventManager *em = g_system->getEventManager();
    const Common::Point back = em->getMousePos();
    const bool right = skip.input == LineSkip::kRightButton;
    Common::Event e;
    e.type = right ? Common::EVENT_RBUTTONDOWN : Common::EVENT_LBUTTONDOWN;
    e.mouse = skip.x >= 0 ? Common::Point(skip.x, skip.y) : back;
    em->pushEvent(e);
    // The release where the pointer is: the engine's own pointer goes back
    // with it (the backend's never moved), so the next touch carries on from there.
    e.type = right ? Common::EVENT_RBUTTONUP : Common::EVENT_LBUTTONUP;
    e.mouse = back;
    em->pushEvent(e);
    return true;
}

/// The backend's mixer exists once initBackend() ran and is never deleted
/// while the process lives; its queries take its own lock (any thread).
static Audio::Mixer *liveMixer() { return (g_engine && g_system) ? g_system->getMixer() : nullptr; }

bool speechPlaying() { Audio::Mixer *m = liveMixer(); return m && m->hasActiveChannelOfType(Audio::Mixer::kSpeechSoundType); }
bool musicPlaying() { Audio::Mixer *m = liveMixer(); return m && m->hasActiveChannelOfType(Audio::Mixer::kMusicSoundType); }
std::string mixerStatus() {
    Audio::Mixer *m = liveMixer();
    if (!m) return "no mixer";
    return "speech=" + std::to_string(m->hasActiveChannelOfType(Audio::Mixer::kSpeechSoundType))
        + " music=" + std::to_string(m->hasActiveChannelOfType(Audio::Mixer::kMusicSoundType))
        + " sfx=" + std::to_string(m->hasActiveChannelOfType(Audio::Mixer::kSFXSoundType))
        + " plain=" + std::to_string(m->hasActiveChannelOfType(Audio::Mixer::kPlainSoundType));
}

bool muteAll() {
    Audio::Mixer *m = liveMixer();
    if (!m) return false;
    bool all = true;
    for (auto t : { Audio::Mixer::kPlainSoundType, Audio::Mixer::kMusicSoundType,
                    Audio::Mixer::kSFXSoundType, Audio::Mixer::kSpeechSoundType }) {
        m->muteSoundType(t, true);
        all = all && m->isSoundTypeMuted(t);
    }
    return all;
}

bool screenshot(Image &img) {
    // The game screen as RGBA (palette applied). A 3D engine has no game
    // surface: read the last frame from GL instead (ios7_osys_events.cpp.patch).
    if (!g_system) return false;
    Graphics::Surface *screen = g_system->lockScreen();
    if (!screen) {
        const int w = g_system->getWidth(), h = g_system->getHeight();
        if (w <= 0 || h <= 0) return false;
        img.rgba.resize((size_t)w * h * 4);
        glPixelStorei(GL_PACK_ALIGNMENT, 4);
        glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, img.rgba.data());
        for (int y = 0; y < h / 2; ++y)            // GL rows run bottom-up
            std::swap_ranges(&img.rgba[(size_t)y * w * 4], &img.rgba[(size_t)(y + 1) * w * 4], &img.rgba[(size_t)(h - 1 - y) * w * 4]);
        for (size_t i = 3; i < img.rgba.size(); i += 4) img.rgba[i] = 0xFF;
        img.width = w; img.height = h;
        return true;
    }
    bool ok = false;
    if (screen->w > 0 && screen->h > 0) {
        img.width = screen->w; img.height = screen->h;
        img.rgba.resize((size_t)screen->w * screen->h * 4);
        if (screen->format.bytesPerPixel == 1) {
            byte palette[256 * 3];
            g_system->getPaletteManager()->grabPalette(palette, 0, 256);
            for (int y = 0; y < screen->h; ++y) {
                const byte *src = (const byte *)screen->getBasePtr(0, y);
                byte *dst = &img.rgba[(size_t)y * screen->w * 4];
                for (int x = 0; x < screen->w; ++x, ++src, dst += 4) {
                    dst[0] = palette[*src * 3]; dst[1] = palette[*src * 3 + 1]; dst[2] = palette[*src * 3 + 2]; dst[3] = 0xFF;
                }
            }
        } else {
            for (int y = 0; y < screen->h; ++y) {
                byte *dst = &img.rgba[(size_t)y * screen->w * 4];
                for (int x = 0; x < screen->w; ++x, dst += 4) {
                    byte a;
                    screen->format.colorToARGB(screen->getPixel(x, y), a, dst[0], dst[1], dst[2]);
                    dst[3] = 0xFF;
                }
            }
        }
        ok = true;
    }
    g_system->unlockScreen();
    return ok;
}

} // namespace engine
} // namespace pt
