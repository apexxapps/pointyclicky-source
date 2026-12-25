// Twin: DownloadTest.swift
package app.apexx.pointyclicky.app

import app.apexx.pointyclicky.services.AppLog
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Downloader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.time.Instant

/** `-dl-test <url>` (docs/DOWNLOADS.md's proof, debug builds only, as every DevLaunch flag): the
 *  app's own Downloader brings a file down from the local test server (tools/dltest/server.py,
 *  reached from the emulator at 10.0.2.2), exactly as a game's download comes, under `-dl-game`'s
 *  bar (default "sky"), and writes how it went to dl-test.txt in the dev mailbox: each change of
 *  the bar's stage, and at the end the file's md5 against the server's. */
object DownloadTest {
    fun run(url: String, scope: CoroutineScope) {
        val id = DevArgs.value("-dl-game") ?: "sky"
        val out = File(Paths.documents, "dl-test.txt")
        fun say(line: String) { AppLog.note("dl-test", line); synchronized(this) { out.appendText("${Instant.now()} $line\n") } }
        val server = URL(url).let { "${it.protocol}://${it.authority}" }
        Installs.stage[id] = Installs.Stage.Downloading(0.0)
        Installs.begin(id)
        say("start $id $url kept ${Downloader.dataFile(id).length() / 1_048_576} MB in data")
        val watching = scope.launch {
            var last = ""
            while (isActive) {
                Installs.stage[id]?.let { s ->
                    val now = "${s.label} ${s.percent / 10 * 10}%"
                    if (now != last) { say("stage $now"); last = now }
                }
                delay(1000)
            }
        }
        scope.launch {
            val start = System.currentTimeMillis()
            val fetch = Downloader.Fetch(id, url, renew = {
                withContext(Dispatchers.IO) { runCatching { URL("$server/fresh").readText().trim() }.getOrNull() }.also { say("renewed: $it") }
            }, md5InETag = true)
            try {
                val file = Downloader.download(fetch) { w, t ->
                    CoroutineScope(Dispatchers.Main).launch { if (t > 0) Installs.downloading(id, w.toDouble() / t) }
                }
                val got = withContext(Dispatchers.IO) { Downloader.md5(file) }
                val want = withContext(Dispatchers.IO) { runCatching { URL("$server/md5").readText().trim() }.getOrDefault("-") }
                say("DONE ${file.length()} bytes md5 $got server $want ${if (got == want) "MATCH" else "MISMATCH"} in ${(System.currentTimeMillis() - start) / 1000} s")
            } catch (e: Throwable) {
                say("ENDED ${e.javaClass.simpleName}: ${e.message}")
            }
            Downloader.clear(id)
            watching.cancel()
            Installs.end(id)
        }
    }
}
