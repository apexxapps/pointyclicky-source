// No iOS twin: Saf is Android's alone (the Storage Access Framework; iOS reads real paths).
package app.apexx.pointyclicky

import app.apexx.pointyclicky.services.Saf
import org.junit.Assert.assertThrows
import org.junit.Test

/** Twin's rule (27 Dec 2026): a picked file's provider is never asked on the main thread. A debug
 *  build stops at the door, so the caller is found the first time it runs; a player's build only
 *  says so in the log; off the main thread nothing is said. */
class SafThreadTest {
    @Test fun debugStopsOnTheMainThread() {
        assertThrows(IllegalStateException::class.java) { Saf.refuse(onMain = true, what = "size", debug = true) }
    }

    @Test fun releaseCarriesOn() {
        Saf.refuse(onMain = true, what = "size", debug = false)
        Saf.refuse(onMain = true, what = "size", debug = false)
    }

    @Test fun offTheMainThreadIsFine() {
        Saf.refuse(onMain = false, what = "size", debug = true)
    }

    /** JUnit has no main looper: the door itself never takes the test's thread for the main one. */
    @Test fun theDoorKnowsTheThread() {
        Saf.offMain("size")
    }
}
