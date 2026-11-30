// Twin: DevArgs.swift
package app.apexx.pointyclicky.app

import android.content.Intent
import android.graphics.PointF
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.models.Paths
import java.io.File

/** Launch options for development (`-play monkey2`, `-server …`). Empty in release builds, so a
 *  store copy can't be steered by them.
 *
 *  Android has no command line: each iOS flag is an intent extra of the same name without its
 *  dash (Twin's mapping, the DEBUG launch arguments). A bare flag is a boolean extra
 *  (`-resume` ↔ `--ez resume true`), a valued flag a string extra (`-tab add` ↔ `--es tab add`).
 *  They're read once, from the launch intent, and turned back into iOS's argument list, so
 *  everything below reads exactly as DevArgs.swift does. */
object DevArgs {
    private var args: List<String> = emptyList()

    /** The launch intent's extras, once per launch (MainActivity, never on a recreation). */
    fun read(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        val extras = intent?.extras ?: return
        val out = ArrayList<String>()
        for (key in extras.keySet().sorted()) {
            @Suppress("DEPRECATION") val v = extras.get(key)
            when (v) {
                is Boolean -> if (v) out += "-$key"
                is String -> { out += "-$key"; out += v }
                is Int, is Long, is Float, is Double -> { out += "-$key"; out += v.toString() }
            }
        }
        args = out
    }

    val all: List<String>
        get() = if (!BuildConfig.DEBUG) emptyList() else {
            // `-shot <name>` stands for the flags its screen needs (Shot).
            args + (Shot.name?.let(Shot::flags) ?: emptyList())
        }

    internal val raw: List<String> get() = args

    /** `-flag` is on the command line. */
    fun has(flag: String): Boolean = flag in all

    /** The word after `-flag`: `value("-play")` is "monkey2" for `-play monkey2`. */
    fun value(flag: String): String? {
        val a = all; val i = a.indexOf(flag)
        return if (i >= 0 && i + 1 < a.size) a[i + 1] else null
    }

    /** Files after `-flag`, as "a|b": a full path as it is, a bare name a file in the dev mailbox
     *  (Paths.documents: a phone has no Mac paths). `-local-book`, `-mt32-add`. */
    fun paths(flag: String): List<File> =
        (value(flag) ?: "").split("|").filter { it.isNotEmpty() }.map { if (it.startsWith("/")) File(it) else File(Paths.documents, it) }

    /** Points after `-flag`, as "x,y;x,y" (the sign-off's start clicks, in game pixels). */
    fun points(flag: String): List<PointF> = (value(flag) ?: "").split(";").mapNotNull { pair ->
        val n = pair.split(",").mapNotNull { it.toFloatOrNull() }
        if (n.size == 2) PointF(n[0], n[1]) else null
    }
}
