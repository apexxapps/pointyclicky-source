package org.scummvm.scummvm;

/**
 * Ours, not ScummVM's (PointyClicky's hosted engine): the library is built with
 * --disable-tts, so nothing calls this; ScummVM.java's getTTSManager() names the
 * class and the native side looks that method up by its signature, so it must
 * exist. ScummVM's own (backends/platform/android) needs its app's resources.
 */
public class TextToSpeechManager {
}
