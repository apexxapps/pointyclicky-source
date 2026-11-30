// PCDecode.h — streaming decoders for the installers PointyClicky opens:
// LZMA1 and LZMA2 (Igor Pavlov's LZMA SDK, public domain, in ../LZMA) and
// zlib (the system's libz). Inno Setup, which builds GOG's Windows
// installers, packs its files with these. Pure C, no state outside the
// decoder object, safe on any thread.

#ifndef PC_DECODE_H
#define PC_DECODE_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    PCDecodeLZMA1 = 1,   // props: 5 bytes (lc/lp/pb byte, dictionary size LE)
    PCDecodeLZMA2 = 2,   // props: 1 byte (dictionary size code)
    PCDecodeZlib = 3,    // props: none (a zlib stream with its 2-byte header)
} PCDecodeKind;

typedef struct PCDecoder PCDecoder;

/// A decoder, or NULL if the props are bad or memory ran out.
PCDecoder *_Nullable pc_decoder_new(int kind, const uint8_t *_Nullable props, size_t propsLength);

/// Decodes as much of `src` into `dst` as fits. Reports what was used and
/// written. Returns 0 to go on, 1 at the end of the stream, -1 on bad data.
int pc_decoder_run(PCDecoder *_Nonnull decoder,
                   const uint8_t *_Nullable src, size_t srcLength, size_t *_Nonnull srcUsed,
                   uint8_t *_Nonnull dst, size_t dstLength, size_t *_Nonnull dstWritten);

void pc_decoder_free(PCDecoder *_Nullable decoder);

/// CRC-32 (zlib's), for Inno Setup's block checksums.
uint32_t pc_crc32(uint32_t crc, const uint8_t *_Nullable bytes, size_t length);

#ifdef __cplusplus
}
#endif

#endif
