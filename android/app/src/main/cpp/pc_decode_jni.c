// The JNI shell over PCDecode.h (PointyClicky/Vendor/Decode), for InnoSetup.kt's Decoder.
// Twin: the Swift calls in InnoSetup.swift's Decoder (pc_decoder_new / run / free).
#include <jni.h>
#include <stdint.h>
#include "PCDecode.h"

JNIEXPORT jlong JNICALL
Java_app_apexx_pointyclicky_services_PCDecode_create(JNIEnv *env, jclass cls, jint kind, jbyteArray props) {
    (void)cls;
    jsize n = props ? (*env)->GetArrayLength(env, props) : 0;
    jbyte *p = props ? (*env)->GetByteArrayElements(env, props, NULL) : NULL;
    PCDecoder *d = pc_decoder_new(kind, (const uint8_t *)p, (size_t)n);
    if (p) (*env)->ReleaseByteArrayElements(env, props, p, JNI_ABORT);
    return (jlong)(intptr_t)d;
}

// Decodes src[srcOff, srcOff+srcLen) into dst. out[0] = bytes used, out[1] = bytes written.
// Returns 0 to go on, 1 at the end of the stream, -1 on bad data.
JNIEXPORT jint JNICALL
Java_app_apexx_pointyclicky_services_PCDecode_run(JNIEnv *env, jclass cls, jlong handle, jbyteArray src,
                                                  jint srcOff, jint srcLen, jbyteArray dst, jintArray out) {
    (void)cls;
    PCDecoder *d = (PCDecoder *)(intptr_t)handle;
    jbyte *s = src ? (*env)->GetPrimitiveArrayCritical(env, src, NULL) : NULL;
    jbyte *o = (*env)->GetPrimitiveArrayCritical(env, dst, NULL);
    jsize dstLen = (*env)->GetArrayLength(env, dst);
    size_t used = 0, wrote = 0;
    int r = pc_decoder_run(d, s ? (const uint8_t *)s + srcOff : NULL, s ? (size_t)srcLen : 0, &used,
                           (uint8_t *)o, (size_t)dstLen, &wrote);
    (*env)->ReleasePrimitiveArrayCritical(env, dst, o, 0);
    if (s) (*env)->ReleasePrimitiveArrayCritical(env, src, s, JNI_ABORT);
    jint res[2] = { (jint)used, (jint)wrote };
    (*env)->SetIntArrayRegion(env, out, 0, 2, res);
    return r;
}

JNIEXPORT void JNICALL
Java_app_apexx_pointyclicky_services_PCDecode_free(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    pc_decoder_free((PCDecoder *)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_app_apexx_pointyclicky_services_PCDecode_crc32(JNIEnv *env, jclass cls, jint crc, jbyteArray bytes, jint off, jint len) {
    (void)cls;
    jbyte *b = (*env)->GetPrimitiveArrayCritical(env, bytes, NULL);
    uint32_t r = pc_crc32((uint32_t)crc, (const uint8_t *)b + off, (size_t)len);
    (*env)->ReleasePrimitiveArrayCritical(env, bytes, b, JNI_ABORT);
    return (jint)r;
}
