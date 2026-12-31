// Twin: Attract.swift (the DEBUG launch arguments it reads: -attract, -attract-steps, -shelf-seconds)
package app.apexx.pointyclicky.tv.app

import android.content.Intent
import app.apexx.pointyclicky.tv.BuildConfig

/** The receiver's dev flags (DEBUG only; a store copy can't be steered by them). Android has no command
 *  line: each tvOS flag is an intent extra of the same name without its dash (Twin's mapping):
 *  `-attract shelf` ↔ `--es attract shelf`, `-shelf-seconds 60` ↔ `--es shelf-seconds 60`. Also the
 *  TV's own `-code <letters>` (a fixed pairing code, the Mac stand-in's `--code`) and `-name <name>`
 *  (the name it advertises, for a proof beside another receiver). */
object DevArgs {
    private var extras: Map<String, String> = emptyMap()

    fun read(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        val e = intent?.extras ?: return
        extras = e.keySet().associateWith { k -> @Suppress("DEPRECATION") e.get(k)?.toString() ?: "" }
    }

    fun value(flag: String): String? = if (!BuildConfig.DEBUG) null else extras[flag.removePrefix("-")]
    fun has(flag: String): Boolean = value(flag) != null
}
