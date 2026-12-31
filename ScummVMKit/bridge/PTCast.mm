// PTCast.mm — the cast's phone side on iOS (PTCast.h): the shell over the shared logic
// (pt_cast.cpp: the capture, the cursor, the pointer, the messages), with what is iOS's own:
// the 16 ms timer on the main queue and the engine's job queue (PTScummVM), Compression's LZ4,
// the phone's picture off while casting (drawsPicture: ios7_host_draws.patch), and the sound.
// Sound: ScummVM's ios7 backend fills an AudioQueue from the mixer; this file stands in front of AudioQueueNewOutput / AudioQueueEnqueueBuffer (a definition in the app's own
// image wins over AudioToolbox's for the static library's calls), copies each mixed buffer as it
// is queued and, casting, can silence the phone's own copy. Compiled without ARC (the bridge's flags).

#import "PTScummVM.h"
#import "PTCast.h"
#include "pt_cast.h"

#include <AudioToolbox/AudioToolbox.h>
#import <OpenGLES/EAGL.h>
#include <objc/runtime.h>
#include <compression.h>
#include <dlfcn.h>
#include <atomic>
#include <cstring>
#include <memory>

@interface PTScummVM (CastEngine)
- (void)runOnEngine:(void (^)(BOOL alive))job;
@end

namespace {

constexpr int kCaptureMs = 16;        // the capture job's cadence (one 60 Hz frame)
dispatch_source_t s_timer = nil;

size_t appleLZ4(uint8_t *dst, size_t cap, const uint8_t *src, size_t n) {
    return compression_encode_buffer(dst, cap, src, n, nullptr, COMPRESSION_LZ4_RAW);
}

void tick() {
    if (!pt::cast::tickWanted()) return;
    PTScummVM *vm = PTScummVM.shared;
    if (!vm.isRunning) { pt::cast::captureOnEngine(false); return; }
    [vm runOnEngine:^(BOOL alive) { pt::cast::captureOnEngine(alive); }];
}

// MARK: Sound

AudioQueueRef s_queue = nullptr;      // ScummVM's output queue (the newest one made)
AudioStreamBasicDescription s_format = {};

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
    if (inAQ == s_queue && inBuffer && inBuffer->mAudioDataByteSize &&
        pt::cast::audio(inBuffer->mAudioData, inBuffer->mAudioDataByteSize, (uint32_t)s_format.mSampleRate, (uint8_t)s_format.mChannelsPerFrame))
        std::memset(inBuffer->mAudioData, 0, inBuffer->mAudioDataByteSize);
    return fn(inAQ, inBuffer, inNumPacketDescs, inPacketDescs);
}

void PTCastStart(void (^sink)(NSData *), BOOL mutePhone) {
    PTCastStop();
    pt::cast::setEncoder(appleLZ4);
    // A new receiver gets the whole screen and the palette first (the engine thread's state, reset there).
    [PTScummVM.shared runOnEngine:^(BOOL alive) { pt::cast::resetOnEngine(); }];
    // The block kept (MRC) for as long as the shared code holds the sink.
    std::shared_ptr<void> kept((void *)[sink copy], [](void *b) { [(id)b release]; });
    pt::cast::start([kept](const uint8_t *m, size_t n) { ((void (^)(NSData *))kept.get())([NSData dataWithBytes:m length:n]); }, mutePhone);
    PTScummVM.shared.drawsPicture = NO;      // the game is the TV's: the phone draws none of it (round 12)
    s_timer = dispatch_source_create(DISPATCH_SOURCE_TYPE_TIMER, 0, 0, dispatch_get_main_queue());
    dispatch_source_set_timer(s_timer, DISPATCH_TIME_NOW, kCaptureMs * NSEC_PER_MSEC, NSEC_PER_MSEC);
    dispatch_source_set_event_handler(s_timer, ^{ tick(); });
    dispatch_resume(s_timer);
}

void PTCastStop(void) {
    pt::cast::stop();
    PTScummVM.shared.drawsPicture = YES;
    if (s_timer) { dispatch_source_cancel(s_timer); dispatch_release(s_timer); s_timer = nil; }
}

void PTCastNoteInput(int x, int y) {
    if (pt::cast::noteInput(x, y))
        [PTScummVM.shared runOnEngine:^(BOOL alive) { pt::cast::armOnEngine(alive); }];
}

NSDictionary<NSString *, NSNumber *> *PTCastCounters(void) {
    const pt::cast::Counters c = pt::cast::counters();
    return @{ @"frames": @(c.frames), @"frameBytesRaw": @(c.frameBytesRaw), @"frameBytesSent": @(c.frameBytesSent),
              @"audioChunks": @(c.audioChunks), @"audioBytes": @(c.audioBytes) };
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

