# The app's own native code (Twin: native code of our own is shared, not ported): the iOS
# app's installer decoders (PointyClicky/Vendor: LZMA SDK + PCDecode.c), compiled from the
# same sources, never copied, with a JNI shell (pc_decode_jni.c) for InnoSetup.kt.
cmake_minimum_required(VERSION 3.22)
project(pointyclicky_decode C)

set(VENDOR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../PointyClicky/Vendor)

add_library(pcdecode SHARED
    pc_decode_jni.c
    ${VENDOR}/Decode/PCDecode.c
    ${VENDOR}/LZMA/LzmaDec.c
    ${VENDOR}/LZMA/Lzma2Dec.c)
target_include_directories(pcdecode PRIVATE ${VENDOR}/Decode ${VENDOR}/LZMA)
target_compile_options(pcdecode PRIVATE -O2)
# 16 KB pages (Play's rule for Android 15+); NDK r28+ does it by default, said here so it's checked.
target_link_options(pcdecode PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(pcdecode z)
