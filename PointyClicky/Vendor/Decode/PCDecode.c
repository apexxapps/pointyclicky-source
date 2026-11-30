// PCDecode.c — see PCDecode.h.

#include "PCDecode.h"
#include "../LZMA/LzmaDec.h"
#include "../LZMA/Lzma2Dec.h"
#include <stdlib.h>
#include <string.h>
#include <zlib.h>

struct PCDecoder {
    int kind;
    CLzmaDec lzma1;
    CLzma2Dec lzma2;
    z_stream zlib;
};

static void *pc_alloc(ISzAllocPtr p, size_t size) { (void)p; return malloc(size); }
static void pc_free(ISzAllocPtr p, void *address) { (void)p; free(address); }
static const ISzAlloc pc_allocator = { pc_alloc, pc_free };

PCDecoder *pc_decoder_new(int kind, const uint8_t *props, size_t propsLength) {
    PCDecoder *d = calloc(1, sizeof(PCDecoder));
    if (!d) return NULL;
    d->kind = kind;
    switch (kind) {
    case PCDecodeLZMA1:
        if (!props || propsLength != LZMA_PROPS_SIZE) break;
        LzmaDec_CONSTRUCT(&d->lzma1);
        if (LzmaDec_Allocate(&d->lzma1, props, LZMA_PROPS_SIZE, &pc_allocator) != SZ_OK) break;
        LzmaDec_Init(&d->lzma1);
        return d;
    case PCDecodeLZMA2:
        if (!props || propsLength != 1 || props[0] > 40) break;
        Lzma2Dec_CONSTRUCT(&d->lzma2);
        if (Lzma2Dec_Allocate(&d->lzma2, props[0], &pc_allocator) != SZ_OK) break;
        Lzma2Dec_Init(&d->lzma2);
        return d;
    case PCDecodeZlib:
        if (inflateInit(&d->zlib) != Z_OK) break;
        return d;
    }
    free(d);
    return NULL;
}

int pc_decoder_run(PCDecoder *d, const uint8_t *src, size_t srcLength, size_t *srcUsed,
                   uint8_t *dst, size_t dstLength, size_t *dstWritten) {
    *srcUsed = 0; *dstWritten = 0;
    static const uint8_t none = 0;
    if (!src) { src = &none; srcLength = 0; }
    switch (d->kind) {
    case PCDecodeLZMA1: {
        SizeT inLen = srcLength, outLen = dstLength;
        ELzmaStatus status;
        SRes r = LzmaDec_DecodeToBuf(&d->lzma1, dst, &outLen, src, &inLen, LZMA_FINISH_ANY, &status);
        *srcUsed = inLen; *dstWritten = outLen;
        if (r != SZ_OK) return -1;
        return status == LZMA_STATUS_FINISHED_WITH_MARK ? 1 : 0;
    }
    case PCDecodeLZMA2: {
        SizeT inLen = srcLength, outLen = dstLength;
        ELzmaStatus status;
        SRes r = Lzma2Dec_DecodeToBuf(&d->lzma2, dst, &outLen, src, &inLen, LZMA_FINISH_ANY, &status);
        *srcUsed = inLen; *dstWritten = outLen;
        if (r != SZ_OK) return -1;
        return status == LZMA_STATUS_FINISHED_WITH_MARK ? 1 : 0;
    }
    case PCDecodeZlib: {
        d->zlib.next_in = (Bytef *)src;
        d->zlib.avail_in = (uInt)srcLength;
        d->zlib.next_out = dst;
        d->zlib.avail_out = (uInt)dstLength;
        int r = inflate(&d->zlib, Z_NO_FLUSH);
        *srcUsed = srcLength - d->zlib.avail_in;
        *dstWritten = dstLength - d->zlib.avail_out;
        if (r == Z_STREAM_END) return 1;
        if (r == Z_OK || r == Z_BUF_ERROR) return 0;
        return -1;
    }
    }
    return -1;
}

void pc_decoder_free(PCDecoder *d) {
    if (!d) return;
    switch (d->kind) {
    case PCDecodeLZMA1: LzmaDec_Free(&d->lzma1, &pc_allocator); break;
    case PCDecodeLZMA2: Lzma2Dec_Free(&d->lzma2, &pc_allocator); break;
    case PCDecodeZlib: inflateEnd(&d->zlib); break;
    }
    free(d);
}

uint32_t pc_crc32(uint32_t crc, const uint8_t *bytes, size_t length) {
    return (uint32_t)crc32(crc, bytes, (uInt)length);
}
