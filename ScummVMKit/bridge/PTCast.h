// PTCast.h — Apple TV casting, the phone's side (docs/tv/POC.md): the game's own pixels,
// palette and mixed sound, as protocol messages for a receiver (from 1.10.0).

#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/// Main thread. Starts sending: every message (framed as docs/tv/POC.md says) goes to `sink`,
/// on whatever thread made it (engine thread: frames, palettes; audio thread: sound). The first
/// frame is the whole screen. `mutePhone`: the phone's own speaker silenced while casting.
FOUNDATION_EXTERN void PTCastStart(void (^sink)(NSData *message), BOOL mutePhone);
/// Main thread. Stops sending (the phone's sound comes back).
FOUNDATION_EXTERN void PTCastStop(void);
/// Main thread, from the bridge's input: a pointer move or button, in game pixels. Stamps the
/// next frame that changes (the latency figure) and sends the pointer's position at once.
FOUNDATION_EXTERN void PTCastNoteInput(int x, int y);
/// What has been sent so far: bytes before and after compression, per kind ("frames", "audio").
FOUNDATION_EXTERN NSDictionary<NSString *, NSNumber *> *PTCastCounters(void);
/// Frames the phone has drawn of the game since the app opened (its view's presents), casting or not.
FOUNDATION_EXTERN uint64_t PTCastPhonePresents(void);

NS_ASSUME_NONNULL_END
