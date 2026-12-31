// PTCast.mm — the TV proof of concept's phone side (PTCast.h; the protocol: docs/tv/POC.md).
//
// Pictures: a capture job on the engine thread (the host's own queue, between two frames) reads
// the game screen as the screenshot does (lockScreen: the engine's own surface, 8-bit indices or
// true colour), diffs it against the last one sent and sends only the changed bands, LZ4'd, with
// the palette when it changed. No engine patch: the surface is the one ScummVM hands its backend.
// Sound: ScummVM's ios7 backend fills an AudioQueue from the mixer; this file stands in front of AudioQueueNewOutput / AudioQueueEnqueueBuffer (a definition in the app's own
// image wins over AudioToolbox's for the static library's calls), copies each mixed buffer as it
// is queued and, casting, can silence the phone's own copy. Compiled without ARC (the bridge's flags).

#define FORBIDDEN_SYMBOL_ALLOW_ALL

#include "common/system.h"
#include "graphics/surface.h"
#include "graphics/paletteman.h"
#include "graphics/pixelformat.h"
#include "graphics/cursorman.h"
#include "backends/modular-backend.h"
#include "backends/graphics/windowed.h"

#import "PTScummVM.h"
#import "PTCast.h"


#include <AudioToolbox/AudioToolbox.h>
#import <OpenGLES/EAGL.h>
#include <objc/runtime.h>
#include <compression.h>
#include <dlfcn.h>
#include <os/lock.h>
#include <time.h>
#include <atomic>
#include <climits>
#include <cstring>
#include <vector>

@interface PTScummVM (CastEngine)
- (void)runOnEngine:(void (^)(BOOL alive))job;
@end

namespace {

enum : uint8_t { kHello = 1, kPalette = 2, kFrame = 3, kAudio = 4, kPointer = 5, kCursor = 8, kCursorShown = 9 };
constexpr uint16_t kVersion = 3;      // CastProtocol.version
enum : uint8_t { kIndexed8 = 1, kRGB565 = 2 };
constexpr int kBand = 8;              // rows per dirty band
constexpr int kCaptureMs = 16;        // the capture job's cadence (one 60 Hz frame)

uint64_t now() { return clock_gettime_nsec_np(CLOCK_UPTIME_RAW); }

/// A message under construction: u32 length (of what follows), u8 type, the body. Little-endian.
struct Msg {
    std::vector<uint8_t> b;
    explicit Msg(uint8_t type) { b.resize(4); b.push_back(type); }
    void u8(uint8_t v) { b.push_back(v); }
    void u16(uint16_t v) { put(&v, 2); }
    void u32(uint32_t v) { put(&v, 4); }
    void u64(uint64_t v) { put(&v, 8); }
    void put(const void *p, size_t n) { const uint8_t *c = (const uint8_t *)p; b.insert(b.end(), c, c + n); }
    NSData *data() { uint32_t n = (uint32_t)b.size() - 4; std::memcpy(b.data(), &n, 4); return [NSData dataWithBytes:b.data() length:b.size()]; }
};

os_unfair_lock s_lock = OS_UNFAIR_LOCK_INIT;
void (^s_sink)(NSData *) = nil;       // retained copy; under s_lock
std::atomic<bool> s_on{false}, s_mute{false}, s_inFlight{false};
// An input's time, first pending (main thread, as it is sent), then armed once the engine has
// polled it (a job queued behind the input's own event): the next changed frame answers it.
std::atomic<uint64_t> s_inputPending{0}, s_inputAt{0};
std::atomic<uint64_t> s_rawFrames{0}, s_sentFrames{0}, s_audioBytes{0}, s_frames{0}, s_audioChunks{0};
dispatch_source_t s_timer = nil;

void send(NSData *d) {
    os_unfair_lock_lock(&s_lock);
    void (^sink)(NSData *) = [s_sink retain];
    os_unfair_lock_unlock(&s_lock);
    if (sink) { sink(d); [sink release]; }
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

void captureOnEngine() {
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
        send(m.data());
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
    size_t n = compression_encode_buffer(packed.data(), packed.size(), raw.data(), raw.size(), nullptr, COMPRESSION_LZ4_RAW);
    const bool lz4 = n > 0 && n < raw.size();

    // The input this frame answers: one the engine had polled before this capture.
    uint64_t tInput = 0, expected = armed;
    if (armed && s_inputAt.compare_exchange_strong(expected, 0)) tInput = armed;

    Msg m(kFrame);
    m.u32(++s_seq); m.u64(tCapture); m.u64(tInput); m.u64(now());
    m.u16((uint16_t)w); m.u16((uint16_t)h); m.u8((uint8_t)fmt); m.u8(lz4 ? 1 : 0);
    m.u32((uint32_t)raw.size()); m.u16((uint16_t)rects.size());
    for (const Rect &r : rects) { m.u16(r.x); m.u16(r.y); m.u16(r.w); m.u16(r.h); }
    if (lz4) m.put(packed.data(), n); else m.put(raw.data(), raw.size());
    s_rawFrames += raw.size();
    s_sentFrames += m.b.size();
    s_frames += 1;
    send(m.data());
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

std::atomic<uint64_t> s_lastInput{0};  // our last pointer move (PTCastNoteInput), any thread
constexpr uint64_t kInputQuietNs = 300 * NSEC_PER_MSEC;
uint64_t s_cursorHash = 0;            // engine thread: the image last sent (0: none yet)
int s_cursorShown = -1, s_ptrX = INT_MIN, s_ptrY = INT_MIN;

uint64_t fnv(uint64_t h, const void *p, size_t n) {
    const uint8_t *c = (const uint8_t *)p;
    for (size_t i = 0; i < n; ++i) { h ^= c[i]; h *= 1099511628211ull; }
    return h;
}

/// Engine thread. Sends the cursor's image when it changed (RGBA, straight from the game's pixels:
/// the key colour or the mask's transparent pixels clear), whether it's drawn, and the pointer
/// when the backend's differs from what it last had (a warp; our own moves go at once, PTCastNoteInput).
void cursorOnEngine(const uint8_t gamePal[768]) {
    const WindowedGraphicsManager *g = WindowPeek::get();
    if (!g) return;
    int px, py;
    if (WindowPeek::pointer(*g, px, py) && (px != s_ptrX || py != s_ptrY)) {
        s_ptrX = px; s_ptrY = py;
        // Not while our own moves are coming: the backend has yet to take them, and its older place
        // would pull the cursor back (seen in Broken Sword, 29 Dec).
        if (now() - s_lastInput.load() > kInputQuietNs) { Msg m(kPointer); m.u64(now()); m.u16((uint16_t)(int16_t)px); m.u16((uint16_t)(int16_t)py); send(m.data()); }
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
                send(m.data());
            }
        }
    }
    if ((int)shown != s_cursorShown) {
        s_cursorShown = shown;
        Msg m(kCursorShown); m.u8(shown ? 1 : 0); send(m.data());
    }
}

void tick() {
    if (!s_on || s_inFlight.exchange(true)) return;
    PTScummVM *vm = PTScummVM.shared;
    if (!vm.isRunning) { s_inFlight = false; return; }
    [vm runOnEngine:^(BOOL alive) {
        if (alive && s_on) captureOnEngine();
        s_inFlight = false;
    }];
}

// MARK: Sound

AudioQueueRef s_queue = nullptr;      // ScummVM's output queue (the newest one made)
AudioStreamBasicDescription s_format = {};
uint32_t s_audioSeq = 0;

template <typename F> F real(const char *name) {
    static void *kit = dlopen("/System/Library/Frameworks/AudioToolbox.framework/AudioToolbox", RTLD_LAZY | RTLD_NOLOAD);
    return (F)dlsym(kit ? kit : RTLD_NEXT, name);
}

} // namespace

extern "C" OSStatus AudioQueueNewOutput(const AudioStreamBasicDescription *inFormat, AudioQueueOutputCallback inCallbackProc,
                                        void *inUserData, CFRunLoopRef inCallbackRunLoop, CFStringRef inCallbackRunLoopMode,
                                        UInt32 inFlags, AudioQueueRef *outAQ) {
    static auto fn = real<decltype(&AudioQueueNewOutput)>("AudioQueueNewOutput");
    OSStatus st = fn(inFormat, inCallbackProc, inUserData, inCallbackRunLoop, inCallbackRunLoopMode, inFlags, outAQ);
    // ScummVM's: 16-bit signed interleaved PCM (ios7_osys_sound.cpp).
    if (st == noErr && inFormat && inFormat->mFormatID == kAudioFormatLinearPCM && inFormat->mBitsPerChannel == 16) {
        s_queue = *outAQ;
        s_format = *inFormat;
    }
    return st;
}

extern "C" OSStatus AudioQueueEnqueueBuffer(AudioQueueRef inAQ, AudioQueueBufferRef inBuffer, UInt32 inNumPacketDescs,
                                            const AudioStreamPacketDescription *inPacketDescs) {
    static auto fn = real<decltype(&AudioQueueEnqueueBuffer)>("AudioQueueEnqueueBuffer");
    if (s_on && inAQ == s_queue && inBuffer && inBuffer->mAudioDataByteSize) {
        Msg m(kAudio);
        m.u32(++s_audioSeq); m.u64(now()); m.u32((uint32_t)s_format.mSampleRate);
        m.u8((uint8_t)s_format.mChannelsPerFrame); m.u8(0);
        m.put(inBuffer->mAudioData, inBuffer->mAudioDataByteSize);
        s_audioBytes += m.b.size();
        s_audioChunks += 1;
        send(m.data());
        if (s_mute) std::memset(inBuffer->mAudioData, 0, inBuffer->mAudioDataByteSize);
    }
    return fn(inAQ, inBuffer, inNumPacketDescs, inPacketDescs);
}

void PTCastStart(void (^sink)(NSData *), BOOL mutePhone) {
    PTCastStop();
    os_unfair_lock_lock(&s_lock);
    s_sink = [sink copy];
    os_unfair_lock_unlock(&s_lock);
    // A new receiver gets the whole screen and the palette first (the engine thread's state, reset there).
    [PTScummVM.shared runOnEngine:^(BOOL alive) {
        s_prev.clear(); s_palSent = false; s_w = s_h = 0;
        s_cursorHash = 0; s_cursorShown = -1; s_ptrX = s_ptrY = INT_MIN;
    }];
    s_rawFrames = 0; s_sentFrames = 0; s_audioBytes = 0; s_frames = 0; s_audioChunks = 0;   // per receiver
    Msg hello(kHello); hello.u16(kVersion); send(hello.data());
    s_mute = mutePhone;
    PTScummVM.shared.drawsPicture = NO;      // the game is the TV's: the phone draws none of it (round 12)
    s_on = true;
    s_timer = dispatch_source_create(DISPATCH_SOURCE_TYPE_TIMER, 0, 0, dispatch_get_main_queue());
    dispatch_source_set_timer(s_timer, DISPATCH_TIME_NOW, kCaptureMs * NSEC_PER_MSEC, NSEC_PER_MSEC);
    dispatch_source_set_event_handler(s_timer, ^{ tick(); });
    dispatch_resume(s_timer);
}

void PTCastStop(void) {
    s_on = false;
    s_mute = false;
    PTScummVM.shared.drawsPicture = YES;
    if (s_timer) { dispatch_source_cancel(s_timer); dispatch_release(s_timer); s_timer = nil; }
    os_unfair_lock_lock(&s_lock);
    void (^old)(NSData *) = s_sink;
    s_sink = nil;
    os_unfair_lock_unlock(&s_lock);
    [old release];
}

void PTCastNoteInput(int x, int y) {
    if (!s_on) return;
    const uint64_t t = now();
    s_lastInput = t;
    uint64_t none = 0;
    if (s_inputPending.compare_exchange_strong(none, t))     // the oldest unanswered one
        [PTScummVM.shared runOnEngine:^(BOOL alive) {
            uint64_t idle = 0;
            if (alive) s_inputAt.compare_exchange_strong(idle, s_inputPending.load());
            s_inputPending = 0;
        }];
    Msg m(kPointer); m.u64(t); m.u16((uint16_t)(int16_t)x); m.u16((uint16_t)(int16_t)y);
    send(m.data());
}

NSDictionary<NSString *, NSNumber *> *PTCastCounters(void) {
    return @{ @"frames": @(s_frames.load()), @"frameBytesRaw": @(s_rawFrames.load()), @"frameBytesSent": @(s_sentFrames.load()),
              @"audioChunks": @(s_audioChunks.load()), @"audioBytes": @(s_audioBytes.load()) };
}

// The phone's own pictures (round 12's proof): every frame the engine presents to its view is an
// EAGLContext present (the backend's refreshScreen; nothing else in the app draws with GL), counted
// here by standing in front of it, so the log can say the phone drew nothing while casting.
static std::atomic<uint64_t> s_presents{0};
static BOOL (*s_present)(id, SEL, NSUInteger) = nullptr;
static BOOL PTCountedPresent(id self, SEL _cmd, NSUInteger target) { s_presents += 1; return s_present(self, _cmd, target); }
__attribute__((constructor)) static void PTCountPresents(void) {
    Method m = class_getInstanceMethod(EAGLContext.class, @selector(presentRenderbuffer:));
    if (m) s_present = (BOOL (*)(id, SEL, NSUInteger))method_setImplementation(m, (IMP)PTCountedPresent);
}

uint64_t PTCastPhonePresents(void) { return s_presents.load(); }

