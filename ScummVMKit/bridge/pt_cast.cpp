// pt_cast.cpp — the cast's phone side, shared by both shells (pt_cast.h; the protocol: docs/tv/POC.md).
//
// Pictures: a capture job on the engine thread (the shell's queue, between two frames) reads the game
// screen as the screenshot does (lockScreen: the engine's own surface, 8-bit indices or true colour),
// diffs it against the last one sent and sends only the changed bands, LZ4'd, with the palette when it
// changed. No engine patch: the surface is the one ScummVM hands its backend. The game's cursor is
// read from CursorMan and the backend's pointer from its WindowedGraphicsManager.

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#include "common/system.h"
#include "graphics/surface.h"
#include "graphics/paletteman.h"
#include "graphics/pixelformat.h"
#include "graphics/cursorman.h"
#include "backends/modular-backend.h"
#include "backends/graphics/windowed.h"

#include "pt_cast.h"

#include <time.h>
#include <algorithm>
#include <atomic>
#include <climits>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

namespace pt::cast {

namespace {

enum : uint8_t { kHello = 1, kPalette = 2, kFrame = 3, kAudio = 4, kPointer = 5, kCursor = 8, kCursorShown = 9 };
constexpr uint16_t kVersion = 3;      // CastProtocol.version
enum : uint8_t { kIndexed8 = 1, kRGB565 = 2 };
constexpr int kBand = 8;              // rows per dirty band
constexpr uint64_t kMs = 1000000;

/// A message under construction: u32 length (of what follows), u8 type, the body. Little-endian.
struct Msg {
    std::vector<uint8_t> b;
    explicit Msg(uint8_t type) { b.resize(4); b.push_back(type); }
    void u8(uint8_t v) { b.push_back(v); }
    void u16(uint16_t v) { put(&v, 2); }
    void u32(uint32_t v) { put(&v, 4); }
    void u64(uint64_t v) { put(&v, 8); }
    void put(const void *p, size_t n) { const uint8_t *c = (const uint8_t *)p; b.insert(b.end(), c, c + n); }
    void seal() { uint32_t n = (uint32_t)b.size() - 4; std::memcpy(b.data(), &n, 4); }
};

std::mutex s_lock;
std::shared_ptr<Sink> s_sink;         // under s_lock
Encoder s_encoder = nullptr;
std::atomic<bool> s_on{false}, s_mute{false}, s_inFlight{false};
// An input's time, first pending (main thread, as it is sent), then armed once the engine has
// polled it (a job queued behind the input's own event): the next changed frame answers it.
std::atomic<uint64_t> s_inputPending{0}, s_inputAt{0};
std::atomic<uint64_t> s_rawFrames{0}, s_sentFrames{0}, s_audioBytes{0}, s_frames{0}, s_audioChunks{0};
std::atomic<uint32_t> s_audioSeq{0};

void send(Msg &m) {
    m.seal();
    std::shared_ptr<Sink> sink;
    { std::lock_guard<std::mutex> g(s_lock); sink = s_sink; }
    if (sink && *sink) (*sink)(m.b.data(), m.b.size());
}

// Engine thread only.
std::vector<uint8_t> s_prev;          // the last screen sent (indices, or RGB565)
int s_w = 0, s_h = 0, s_fmt = 0;
uint8_t s_pal[768];
bool s_palSent = false;
uint32_t s_seq = 0;

/// The screen now as `fmt` bytes; false without a 2D surface (a 3D engine).
bool readScreen(std::vector<uint8_t> &out, int &w, int &h, int &fmt, uint8_t pal[768]) {
    if (!g_system) return false;
    Graphics::Surface *s = g_system->lockScreen();
    if (!s) return false;
    w = s->w; h = s->h;
    const int bpp = s->format.bytesPerPixel;
    fmt = bpp == 1 ? kIndexed8 : kRGB565;
    out.resize((size_t)w * h * (bpp == 1 ? 1 : 2));
    if (bpp == 1) {
        for (int y = 0; y < h; ++y) std::memcpy(&out[(size_t)y * w], s->getBasePtr(0, y), w);
        g_system->getPaletteManager()->grabPalette(pal, 0, 256);
    } else {
        const Graphics::PixelFormat rgb565(2, 5, 6, 5, 0, 11, 5, 0, 0);
        uint16_t *dst = (uint16_t *)out.data();
        if (s->format == rgb565) {
            for (int y = 0; y < h; ++y) std::memcpy(dst + (size_t)y * w, s->getBasePtr(0, y), (size_t)w * 2);
        } else {
            for (int y = 0; y < h; ++y)
                for (int x = 0; x < w; ++x) {
                    uint8_t r, g, b;
                    s->format.colorToRGB(s->getPixel(x, y), r, g, b);
                    dst[(size_t)y * w + x] = (uint16_t)(((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3));
                }
        }
    }
    g_system->unlockScreen();
    return w > 0 && h > 0;
}

void cursorOnEngine(const uint8_t gamePal[768]);   // below, with the cursor

void capture() {
    const uint64_t armed = s_inputAt.load();
    std::vector<uint8_t> cur;
    int w, h, fmt;
    uint8_t pal[768];
    if (!readScreen(cur, w, h, fmt, pal)) return;
    if (fmt != kIndexed8) std::memset(pal, 0, 768);
    cursorOnEngine(pal);
    const uint64_t tCapture = now();
    const int bpp = fmt == kIndexed8 ? 1 : 2;
    const bool whole = w != s_w || h != s_h || fmt != s_fmt || s_prev.size() != cur.size();

    if (fmt == kIndexed8 && (!s_palSent || whole || std::memcmp(pal, s_pal, 768))) {
        std::memcpy(s_pal, pal, 768);
        s_palSent = true;
        Msg m(kPalette); m.u16(0); m.u16(256); m.put(pal, 768);
        send(m);
    }

    // Changed bands: each kBand rows with the span of columns that differ.
    struct Rect { uint16_t x, y, w, h; };
    std::vector<Rect> rects;
    for (int y0 = 0; y0 < h; y0 += kBand) {
        const int rows = std::min(kBand, h - y0);
        int lo = w, hi = -1;
        if (whole) { lo = 0; hi = w - 1; }
        else for (int y = y0; y < y0 + rows; ++y) {
            const uint8_t *a = &cur[(size_t)y * w * bpp], *b = &s_prev[(size_t)y * w * bpp];
            if (!std::memcmp(a, b, (size_t)w * bpp)) continue;
            int l = 0; while (l < w && !std::memcmp(a + l * bpp, b + l * bpp, bpp)) ++l;
            int r = w - 1; while (r > l && !std::memcmp(a + r * bpp, b + r * bpp, bpp)) --r;
            lo = std::min(lo, l); hi = std::max(hi, r);
        }
        if (hi >= lo) rects.push_back({(uint16_t)lo, (uint16_t)y0, (uint16_t)(hi - lo + 1), (uint16_t)rows});
    }
    s_w = w; s_h = h; s_fmt = fmt;
    if (rects.empty()) return;
    s_prev.swap(cur);

    std::vector<uint8_t> raw;
    for (const Rect &r : rects)
        for (int y = r.y; y < r.y + r.h; ++y) {
            const uint8_t *row = &s_prev[((size_t)y * w + r.x) * bpp];
            raw.insert(raw.end(), row, row + (size_t)r.w * bpp);
        }
    std::vector<uint8_t> packed(raw.size());
    const size_t n = (s_encoder ? s_encoder : lz4)(packed.data(), packed.size(), raw.data(), raw.size());
    const bool packs = n > 0 && n < raw.size();

    // The input this frame answers: one the engine had polled before this capture.
    uint64_t tInput = 0, expected = armed;
    if (armed && s_inputAt.compare_exchange_strong(expected, 0)) tInput = armed;

    Msg m(kFrame);
    m.u32(++s_seq); m.u64(tCapture); m.u64(tInput); m.u64(now());
    m.u16((uint16_t)w); m.u16((uint16_t)h); m.u8((uint8_t)fmt); m.u8(packs ? 1 : 0);
    m.u32((uint32_t)raw.size()); m.u16((uint16_t)rects.size());
    for (const Rect &r : rects) { m.u16(r.x); m.u16(r.y); m.u16(r.w); m.u16(r.h); }
    if (packs) m.put(packed.data(), n); else m.put(raw.data(), raw.size());
    s_rawFrames += raw.size();
    s_sentFrames += m.b.size();
    s_frames += 1;
    send(m);
}

// MARK: The game's own cursor

// CursorMan keeps the game's cursor (its image, hotspot, key colour, scale, its own palette) on a
// private stack and has no getter. An explicit instantiation may name a private member (the
// standard's one exception to access), so a member pointer to each stack is taken that way.
struct CursorStackTag { friend auto robbed(CursorStackTag); };
struct PaletteStackTag { friend auto robbed(PaletteStackTag); };
template <typename Tag, auto M> struct Robber { friend auto robbed(Tag) { return M; } };
template struct Robber<CursorStackTag, &Graphics::CursorManager::_cursorStack>;
template struct Robber<PaletteStackTag, &Graphics::CursorManager::_cursorPaletteStack>;

/// The backend's own: whether it draws the cursor now (the game's showMouse and our hiding,
/// pt_cursor.h), and where its pointer is, in game pixels (a game's warp included).
struct WindowPeek : WindowedGraphicsManager {
    static const WindowedGraphicsManager *get() {
        auto *modular = dynamic_cast<ModularGraphicsBackend *>(g_system);
        return modular ? dynamic_cast<WindowedGraphicsManager *>(modular->getGraphicsManager()) : nullptr;
    }
    static bool visible(const WindowedGraphicsManager &g) { return g.*(&WindowPeek::_cursorVisible); }
    static bool pointer(const WindowedGraphicsManager &g, int &x, int &y) {
        const DisplayArea &a = g.*(&WindowPeek::_activeArea);
        if (a.drawRect.isEmpty()) return false;
        Common::Point p = (g.*(&WindowPeek::convertWindowToVirtual))(g.*(&WindowPeek::_cursorX), g.*(&WindowPeek::_cursorY));
        x = p.x; y = p.y;
        return true;
    }
};

std::atomic<uint64_t> s_lastInput{0};  // our last pointer move (noteInput), any thread
constexpr uint64_t kInputQuietNs = 300 * kMs;
uint64_t s_cursorHash = 0;            // engine thread: the image last sent (0: none yet)
int s_cursorShown = -1, s_ptrX = INT_MIN, s_ptrY = INT_MIN;

uint64_t fnv(uint64_t h, const void *p, size_t n) {
    const uint8_t *c = (const uint8_t *)p;
    for (size_t i = 0; i < n; ++i) { h ^= c[i]; h *= 1099511628211ull; }
    return h;
}

/// Engine thread. Sends the cursor's image when it changed (RGBA, straight from the game's pixels:
/// the key colour or the mask's transparent pixels clear), whether it's drawn, and the pointer
/// when the backend's differs from what it last had (a warp; our own moves go at once, noteInput).
void cursorOnEngine(const uint8_t gamePal[768]) {
    const WindowedGraphicsManager *g = WindowPeek::get();
    if (!g) return;
    int px, py;
    if (WindowPeek::pointer(*g, px, py) && (px != s_ptrX || py != s_ptrY)) {
        s_ptrX = px; s_ptrY = py;
        // Not while our own moves are coming: the backend has yet to take them, and its older place
        // would pull the cursor back (seen in Broken Sword, 29 Dec).
        if (now() - s_lastInput.load() > kInputQuietNs) { Msg m(kPointer); m.u64(now()); m.u16((uint16_t)(int16_t)px); m.u16((uint16_t)(int16_t)py); send(m); }
    }

    auto &cursors = CursorMan.*robbed(CursorStackTag{});
    auto &palettes = CursorMan.*robbed(PaletteStackTag{});
    const bool shown = WindowPeek::visible(*g) && !cursors.empty();
    if (!cursors.empty()) {
        auto *c = cursors.top();
        const Graphics::Surface &s = c->_surf;
        const int bpp = s.format.bytesPerPixel;
        if (s.w > 0 && s.h > 0 && s.getPixels()) {
            // The colours an 8-bit cursor is drawn in: the game's palette, its own entries over it.
            uint8_t pal[768];
            std::memcpy(pal, gamePal, 768);
            if (bpp == 1 && !palettes.empty() && !palettes.top()->_disabled && palettes.top()->_data) {
                auto *p = palettes.top();
                const uint start = std::min<uint>(p->_start, 256), num = std::min<uint>(p->_num, 256 - start);
                std::memcpy(pal + start * 3, p->_data, num * 3);
            }
            uint64_t h = 1469598103934665603ull;
            for (int y = 0; y < s.h; ++y) h = fnv(h, s.getBasePtr(0, y), (size_t)s.w * bpp);
            const int32_t meta[] = { s.w, s.h, c->_hotspotX, c->_hotspotY, (int32_t)c->_keycolor, c->_scaleX, c->_scaleY, bpp };
            h = fnv(h, meta, sizeof meta);
            if (c->_mask) h = fnv(h, c->_mask, (size_t)s.w * s.h);
            if (bpp == 1) h = fnv(h, pal, 768);
            if (h != s_cursorHash) {
                s_cursorHash = h;
                Msg m(kCursor);
                m.u16((uint16_t)s.w); m.u16((uint16_t)s.h);
                m.u16((uint16_t)(int16_t)c->_hotspotX); m.u16((uint16_t)(int16_t)c->_hotspotY);
                m.u32((uint32_t)c->_scaleX); m.u32((uint32_t)c->_scaleY);     // frac_t, 1 << 16 = the game's own scale
                for (int y = 0; y < s.h; ++y)
                    for (int x = 0; x < s.w; ++x) {
                        const uint32_t v = s.getPixel(x, y);
                        bool clear = c->_mask ? c->_mask[y * s.w + x] != kCursorMaskOpaque : v == c->_keycolor;
                        uint8_t rgba[4] = {0, 0, 0, 0};
                        if (!clear) {
                            if (bpp == 1) { rgba[0] = pal[v * 3]; rgba[1] = pal[v * 3 + 1]; rgba[2] = pal[v * 3 + 2]; rgba[3] = 255; }
                            else { uint8_t a; s.format.colorToARGB(v, a, rgba[0], rgba[1], rgba[2]); rgba[3] = s.format.aBits() ? a : 255; }
                        }
                        m.put(rgba, 4);
                    }
                send(m);
            }
        }
    }
    if ((int)shown != s_cursorShown) {
        s_cursorShown = shown;
        Msg m(kCursorShown); m.u8(shown ? 1 : 0); send(m);
    }
}

inline uint32_t read32(const uint8_t *p) { uint32_t v; std::memcpy(&v, p, 4); return v; }

} // namespace

// MARK: - The shells' calls

uint64_t now() {
#if defined(__APPLE__)
    return clock_gettime_nsec_np(CLOCK_UPTIME_RAW);
#else
    timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
#endif
}

void setEncoder(Encoder encoder) { s_encoder = encoder; }

size_t lz4(uint8_t *dst, size_t cap, const uint8_t *src, size_t n) {
    // The block format's rules: the last 5 bytes are literals, and the last match starts at least 12
    // bytes before the end. Matches are found by a hash of 4 bytes, the nearest earlier place kept.
    constexpr size_t kLastLiterals = 5, kMatchLimit = 12;
    constexpr int kHashBits = 14;
    uint8_t *op = dst, *const end = dst + cap;
    auto length = [&](size_t v) -> bool {             // a length's extra bytes past its token's 15
        for (; v >= 255; v -= 255) { if (op >= end) return false; *op++ = 255; }
        if (op >= end) return false;
        *op++ = (uint8_t)v;
        return true;
    };
    size_t anchor = 0, i = 0;
    if (n >= kMatchLimit + 1) {
        std::vector<int32_t> table(1u << kHashBits, -1);
        const size_t matchEnd = n - kLastLiterals;
        while (i + kMatchLimit <= n) {
            const uint32_t seq = read32(src + i);
            const uint32_t hash = (seq * 2654435761u) >> (32 - kHashBits);
            const int32_t ref = table[hash];
            table[hash] = (int32_t)i;
            if (ref < 0 || i - (size_t)ref > 65535 || read32(src + ref) != seq) { ++i; continue; }
            size_t match = 4;
            while (i + match < matchEnd && src[ref + match] == src[i + match]) ++match;
            const size_t lit = i - anchor;
            if (op + 1 + lit + 2 > end) return 0;
            uint8_t *token = op++;
            *token = (uint8_t)(std::min<size_t>(lit, 15) << 4);
            if (lit >= 15 && !length(lit - 15)) return 0;
            if (op + lit + 2 > end) return 0;
            std::memcpy(op, src + anchor, lit); op += lit;
            const size_t offset = i - (size_t)ref;
            *op++ = (uint8_t)offset; *op++ = (uint8_t)(offset >> 8);
            *token |= (uint8_t)std::min<size_t>(match - 4, 15);
            if (match - 4 >= 15 && !length(match - 4 - 15)) return 0;
            i += match;
            anchor = i;
        }
    }
    const size_t lit = n - anchor;                     // the last sequence: literals only
    if (op >= end) return 0;
    *op++ = (uint8_t)(std::min<size_t>(lit, 15) << 4);
    if (lit >= 15 && !length(lit - 15)) return 0;
    if (op + lit > end) return 0;
    std::memcpy(op, src + anchor, lit); op += lit;
    return (size_t)(op - dst);
}

void start(Sink sink, bool mutePhone) {
    stop();
    { std::lock_guard<std::mutex> g(s_lock); s_sink = std::make_shared<Sink>(std::move(sink)); }
    s_rawFrames = 0; s_sentFrames = 0; s_audioBytes = 0; s_frames = 0; s_audioChunks = 0;   // per receiver
    Msg hello(kHello); hello.u16(kVersion); send(hello);
    s_mute = mutePhone;
    s_on = true;
}

void stop() {
    s_on = false;
    s_mute = false;
    std::lock_guard<std::mutex> g(s_lock);
    s_sink.reset();
}

bool on() { return s_on; }

void resetOnEngine() {
    s_prev.clear(); s_palSent = false; s_w = s_h = 0;
    s_cursorHash = 0; s_cursorShown = -1; s_ptrX = s_ptrY = INT_MIN;
}

bool tickWanted() { return s_on && !s_inFlight.exchange(true); }

void captureOnEngine(bool alive) {
    if (alive && s_on) capture();
    s_inFlight = false;
}

bool noteInput(int x, int y) {
    if (!s_on) return false;
    const uint64_t t = now();
    s_lastInput = t;
    uint64_t none = 0;
    const bool arm = s_inputPending.compare_exchange_strong(none, t);     // the oldest unanswered one
    Msg m(kPointer); m.u64(t); m.u16((uint16_t)(int16_t)x); m.u16((uint16_t)(int16_t)y);
    send(m);
    return arm;
}

void armOnEngine(bool alive) {
    uint64_t idle = 0;
    if (alive) s_inputAt.compare_exchange_strong(idle, s_inputPending.load());
    s_inputPending = 0;
}

bool audio(const void *pcm, size_t bytes, uint32_t sampleRate, uint8_t channels) {
    if (!s_on || !pcm || !bytes) return false;
    Msg m(kAudio);
    m.u32(++s_audioSeq); m.u64(now()); m.u32(sampleRate);
    m.u8(channels); m.u8(0);
    m.put(pcm, bytes);
    s_audioBytes += m.b.size();
    s_audioChunks += 1;
    send(m);
    return s_mute;
}

Counters counters() {
    return { s_frames.load(), s_rawFrames.load(), s_sentFrames.load(), s_audioChunks.load(), s_audioBytes.load() };
}

} // namespace pt::cast
