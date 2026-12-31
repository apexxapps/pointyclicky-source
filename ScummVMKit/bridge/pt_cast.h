// pt_cast.h — PointyClicky Television, the phone's side (docs/tv/POC.md): the game's own pixels,
// palette, cursor and pointer, and its mixed sound, as the cast's messages, in plain C++17 for both
// shells (iOS: PTCast.mm; Android: android/engine/src/main/cpp/pt_jni.cpp). Each shell does only
// what its platform owns: the 16 ms timer and the engine thread's job queue, where the mixed sound is
// copied from (iOS: the AudioQueue; Android: Oboe's mixing thread), and the phone's own picture
// switched off while casting (iOS: ios7_host_draws.patch; Android: the link's --wrap).
//
// Every message: u32 length (of what follows), u8 type, the body, little-endian (CastProtocol).
// Times are the platform's own monotonic clock in nanoseconds (iOS: mach uptime, as CastProtocol.now();
// Android: CLOCK_MONOTONIC, as System.nanoTime()): the TV matches the two clocks by the pings.

#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>

namespace pt::cast {

/// Where every message goes, on whatever thread made it (the engine's: frames, palettes, the cursor;
/// the mixer's: sound; the main thread: HELLO and the pointer). Called outside any lock.
using Sink = std::function<void(const uint8_t *message, size_t length)>;

/// An LZ4 raw block encoder: bytes written to `dst` (at most `cap`), 0 if it didn't fit.
using Encoder = size_t (*)(uint8_t *dst, size_t cap, const uint8_t *src, size_t n);
/// The shell's own (iOS: Compression's COMPRESSION_LZ4_RAW); unset, `lz4` below.
void setEncoder(Encoder encoder);
/// LZ4's block format, a plain greedy encoder (any LZ4 raw decoder reads it: the TVs').
size_t lz4(uint8_t *dst, size_t cap, const uint8_t *src, size_t n);

/// This platform's monotonic clock, in nanoseconds (the shells' own CastProtocol.now()).
uint64_t now();

// MARK: Starting and stopping (main thread)

/// Starts a cast to `sink`: the counters reset and HELLO sent. The shell then queues
/// `resetOnEngine` (so the first frame is the whole screen) and starts its 16 ms timer.
/// `mutePhone`: the phone's own speaker silent while casting (`audio` says so).
void start(Sink sink, bool mutePhone);
/// Stops sending (the phone's sound back). The shell stops its timer.
void stop();
bool on();

// MARK: The engine thread

/// A new receiver: its first frame whole, the palette and the cursor sent again.
void resetOnEngine();
/// The timer's tick (main thread): true if a capture should be queued on the engine now (casting,
/// none already queued); the shell then queues `captureOnEngine(alive)`.
bool tickWanted();
/// Engine thread: the screen read (the surface ScummVM hands its backend), diffed against the last one
/// sent in 8-row bands, the changed bands sent LZ4'd, with the palette and the cursor when they changed.
void captureOnEngine(bool alive);

// MARK: Input (main thread)

/// A pointer move or button, in game pixels: its position sent at once. True if the shell should queue
/// `armOnEngine` (the oldest unanswered input, stamped on the next changed frame: the latency figure).
bool noteInput(int x, int y);
void armOnEngine(bool alive);

// MARK: Sound (the mixer's thread)

/// A chunk of the mixed sound, 16-bit signed interleaved PCM, as the backend gets it: sent while casting.
/// True if the phone's own copy should be silenced (casting with `mutePhone`).
bool audio(const void *pcm, size_t bytes, uint32_t sampleRate, uint8_t channels);

// MARK: What was sent

struct Counters { uint64_t frames, frameBytesRaw, frameBytesSent, audioChunks, audioBytes; };
Counters counters();

} // namespace pt::cast
