// Twin: CastReceiver.swift (`targetEnvironment(simulator)`: a test receiver)
package app.apexx.pointyclicky.tv.cast

import android.os.Build

/** The Android emulator (iOS's Simulator): its TV app is a test receiver, which a real phone never lists. */
object Emulator {
    val running: Boolean by lazy {
        val hardware = Build.HARDWARE.orEmpty()
        hardware.contains("ranchu") || hardware.contains("goldfish") || Build.FINGERPRINT.orEmpty().startsWith("generic")
    }
}
