# libscummvm.so: ScummVM's archive (ScummVMKit/lib/android, built only by
# tools/build-scummvmkit-android.sh), the bridge's portable core and its readers
# (ScummVMKit/bridge, the same files the iOS app compiles) and the JNI shell.
cmake_minimum_required(VERSION 3.22)
project(pointyclicky_engine CXX)

set(KIT ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../ScummVMKit)
get_filename_component(KIT ${KIT} ABSOLUTE)

add_library(scummvm SHARED
    pt_jni.cpp
    ${KIT}/bridge/pt_host.cpp
    ${KIT}/bridge/pt_cursor.cpp
    ${KIT}/bridge/pt_cast.cpp
    ${KIT}/bridge/PTAgosProbe.cpp
    ${KIT}/bridge/PTAsylumProbe.cpp
    ${KIT}/bridge/PTBladeRunnerProbe.cpp
    ${KIT}/bridge/PTCruiseProbe.cpp
    ${KIT}/bridge/PTDiscworldProbe.cpp
    ${KIT}/bridge/PTGobProbe.cpp
    ${KIT}/bridge/PTGrimProbe.cpp
    ${KIT}/bridge/PTKyraProbe.cpp
    ${KIT}/bridge/PTLastExpressProbe.cpp
    ${KIT}/bridge/PTLureProbe.cpp
    ${KIT}/bridge/PTMystProbe.cpp
    ${KIT}/bridge/PTQueenProbe.cpp
    ${KIT}/bridge/PTSciProbe.cpp
    ${KIT}/bridge/PTSkyProbe.cpp
    ${KIT}/bridge/PTStarkProbe.cpp
    ${KIT}/bridge/PTSword1Probe.cpp
    ${KIT}/bridge/PTSword2Probe.cpp
    ${KIT}/bridge/PTToonProbe.cpp
    ${KIT}/bridge/PTSagaProbe.cpp
    ${KIT}/bridge/PTDreamwebProbe.cpp
    ${KIT}/bridge/PTGroovieProbe.cpp
    ${KIT}/bridge/PTTonyProbe.cpp)

# The Android build's config.h first (it differs from iOS's in two networking lines),
# then the header copies the bridge compiles against (ScummVMKit/include).
target_include_directories(scummvm PRIVATE ${KIT}/lib/android ${KIT}/include ${KIT}/bridge)
# The library's own defines and the flags that change code generation (config.mk).
target_compile_definitions(scummvm PRIVATE HAVE_CONFIG_H ANDROID_BACKEND POSIX HAS_POSIX_SPAWN HAS_FSEEKO_OFFT_64)
target_compile_options(scummvm PRIVATE -std=gnu++17 -fsigned-char -fno-operator-names -Os
    -Wno-inconsistent-missing-override -Wno-deprecated-declarations)

target_link_libraries(scummvm PRIVATE
    ${KIT}/lib/android/libscummvm-android-arm64.a
    log android EGL GLESv2 jnigraphics OpenSLES z m)
# JNI_OnLoad (ScummVM's, jni-android.o) is called by the VM, never by code: keep it.
# The cast (pt_jni.cpp, "The cast"): the backend's calls to the mixer and to the GL screen go through
# the shell's wrappers, so the sound is copied and the phone's picture skipped with no backend patch.
target_link_options(scummvm PRIVATE
    -Wl,--wrap=_ZN5Audio9MixerImpl11mixCallbackEPhj
    -Wl,--wrap=_ZN6OpenGL21OpenGLGraphicsManager12updateScreenEv
    -Wl,-u,JNI_OnLoad -Wl,--gc-sections -Wl,-Bsymbolic -Wl,--no-undefined
    -Wl,-z,max-page-size=16384 -Wl,-z,noexecstack -Wl,--build-id=sha1)

# The guard (Play's 16 KB page rule): every LOAD segment of the built .so is aligned to
# 16 KB, checked after each link, never by hand. A failure stops the build.
find_program(PT_READELF NAMES llvm-readelf HINTS ${ANDROID_TOOLCHAIN_ROOT}/bin REQUIRED)
add_custom_command(TARGET scummvm POST_BUILD
    COMMAND ${CMAKE_COMMAND} -DREADELF=${PT_READELF} -DLIB=$<TARGET_FILE:scummvm>
            -P ${CMAKE_CURRENT_SOURCE_DIR}/check-pages.cmake
    VERBATIM)
