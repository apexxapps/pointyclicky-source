// Twin: GOGContent.swift
package app.apexx.pointyclicky.services

import android.util.Log
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A GOG game fetched file by file: only the files its `keep` list names (11 Nov 2026),
 *  from GOG Galaxy's content system as heroic-gogdl and lgogdownloader read it. Generation 2 is
 *  chunked (zlib chunks by compressedMd5 through a secure link); generation 1 is one main.bin
 *  read by byte ranges. Files are written into the game's layout in files/Fetching/<game>, then
 *  go through the importer like any other. A fetch that stops for any reason takes the folder
 *  with it, and a launch sweeps away one a killed app left: an install works or it doesn't, never
 *  carried on from parts (27 Nov 2026). Any trouble before the first byte and GOGAccount
 *  uses the installer instead. */
object GOGContent {
    sealed class Outcome { data object Installed : Outcome(); data object Failed : Outcome(); data class Unavailable(val why: String) : Outcome() }
    data class Chunk(val md5: String, val size: Long, val compressedMd5: String, val compressedSize: Long)
    data class FileEntry(val path: String, val size: Long, val md5: String?, val chunks: List<Chunk> = emptyList(), val offset: Long = 0) {
        /** What fetching it costs: the compressed chunks, or the bytes. */
        val download: Long get() = if (chunks.isEmpty()) size else chunks.sumOf { it.compressedSize }
    }
    data class Plan(val productID: Int, val os: String, val generation: Int, val timestamp: String, val root: String, val files: List<FileEntry>) {
        val bytes: Long get() = files.sumOf { it.size }
        val download: Long get() = files.sumOf { it.download }
    }
    class Problem(message: String) : IOException(message)

    /** Games fetched this way: a keep list, sold by GOG, and GOG's own game (not a goodie). */
    fun suits(game: Game): Boolean {
        if (game.keep.isEmpty() || game.gogID == null) return false
        if (game.storeHow != null && game.gogFiles.isEmpty()) return false
        game.gogFiles.firstOrNull()?.let { if (it !in GOGAccount.installers) return false }
        return true
    }

    // MARK: Small pure pieces (GOGContentTest checks them)

    /** GOG's store path for a hash: "ab/cd/abcd…". */
    fun galaxyPath(hash: String): String = if (hash.length <= 4) hash else "${hash.take(2)}/${hash.drop(2).take(2)}/$hash"
    fun metaURL(hash: String) = "https://gog-cdn-fastly.gog.com/content-system/v2/meta/${galaxyPath(hash)}"
    fun buildsURL(product: Int, os: String) = "https://content-system.gog.com/products/$product/os/$os/builds?generation=2"
    fun secureLinkURL(product: Int, generation: Int, os: String, timestamp: String) =
        if (generation == 2) "https://content-system.gog.com/products/$product/secure_link?_version=2&generation=2&path=/"
        else "https://content-system.gog.com/products/$product/secure_link?_version=2&type=depot&path=/$os/$timestamp/"

    /** One of a secure link's CDNs: a URL with `{key}` holes, and what fills them. */
    data class Endpoint(val name: String, val format: String, val parameters: Map<String, String>, val priority: Int, val fallbackOnly: Boolean) {
        fun url(sub: String): String {
            val p = parameters.toMutableMap()
            p["path"] = (p["path"] ?: "") + "/" + sub
            var s = format
            for ((k, v) in p) s = s.replace("{$k}", v)
            return s
        }
    }

    /** A secure link's answer, best CDN first (not fallback-only, then highest priority). */
    fun endpoints(data: ByteArray): List<Endpoint> {
        val root = runCatching { JSONObject(String(data)) }.getOrNull() ?: return emptyList()
        val urls = root.optJSONArray("urls") ?: return emptyList()
        val all = (0 until urls.length()).mapNotNull { i ->
            val u = urls.getJSONObject(i)
            val format = u.optString("url_format").ifEmpty { return@mapNotNull null }
            val params = u.optJSONObject("parameters")?.let { o -> o.keys().asSequence().associateWith { o.get(it).toString() } } ?: emptyMap()
            Endpoint(u.optString("endpoint_name"), format, params, u.optInt("priority", 0), u.optBoolean("fallback_only", false))
        }
        return all.sortedWith(compareBy({ if (it.fallbackOnly) 1 else 0 }, { -it.priority }))
    }

    fun md5(data: ByteArray): String = MessageDigest.getInstance("MD5").digest(data).joinToString("") { "%02x".format(it) }

    /** zlib (with its header), of a size not known ahead: a buffer that grows until it fits. */
    fun inflate(z: ByteArray, expected: Int? = null): ByteArray {
        if (expected != null) return PkgArchive.inflateZlib(z, expected)
        var cap = maxOf(z.size * 8, 1 shl 16)
        repeat(6) {
            val out = PkgArchive.inflateZlib(z, cap)
            if (out.size < cap) return out
            cap *= 4
        }
        throw Problem("GOG's manifest didn't read")
    }

    /** A downloaded chunk, checked before and after inflating. */
    fun open(body: ByteArray, c: Chunk): ByteArray {
        if (md5(body) != c.compressedMd5) throw Problem("a piece of ${c.compressedMd5} arrived damaged")
        val raw = PkgArchive.inflateZlib(body, c.size.toInt())
        if (raw.size != c.size.toInt() || md5(raw) != c.md5) throw Problem("a piece of ${c.compressedMd5} arrived damaged")
        return raw
    }

    /** A manifest: zlib JSON, or plain JSON (gen 1). */
    fun json(data: ByteArray): JSONObject =
        runCatching { JSONObject(String(data)) }.getOrNull() ?: runCatching { JSONObject(String(inflate(data))) }.getOrNull()
            ?: throw Problem("GOG's manifest didn't read")

    /** Depots in English (or any language). */
    fun english(langs: List<String>) = langs.any { it.lowercase() in setOf("*", "en", "en-us", "english", "neutral") }

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
    private fun objects(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }

    /** A gen 2 depot manifest's files (support files and directories left out). */
    fun filesFromDepot(j: JSONObject): List<FileEntry> = objects(j.optJSONObject("depot")?.optJSONArray("items")).mapNotNull { i ->
        if (i.optString("type") != "DepotFile") return@mapNotNull null
        val path = i.optString("path").ifEmpty { return@mapNotNull null }
        if ("support" in strings(i.optJSONArray("flags"))) return@mapNotNull null
        val chunks = objects(i.optJSONArray("chunks")).mapNotNull { c ->
            val m = c.optString("md5").ifEmpty { return@mapNotNull null }; val cm = c.optString("compressedMd5").ifEmpty { return@mapNotNull null }
            Chunk(m, c.optLong("size", 0), cm, c.optLong("compressedSize", 0))
        }
        // A one-chunk file's own md5 is its chunk's.
        val md5 = i.optString("md5").ifEmpty { null } ?: if (chunks.size == 1) chunks[0].md5 else null
        FileEntry(normal(path), chunks.sumOf { it.size }, md5, chunks)
    }

    /** A gen 1 depot's files. */
    fun filesFromV1Depot(j: JSONObject): List<FileEntry> = objects(j.optJSONObject("depot")?.optJSONArray("files")).mapNotNull { f ->
        if (f.has("directory") || f.optBoolean("support", false)) return@mapNotNull null
        val path = f.optString("path").ifEmpty { return@mapNotNull null }
        FileEntry(normal(path), f.optLong("size", 0), f.optString("hash").ifEmpty { null }, offset = f.optLong("offset", 0))
    }

    /** `\` or `/`, never a leading one. */
    fun normal(p: String): String = p.replace("\\", "/").trimStart('/')

    /** api.gog.com/v2/games' `_links.includesGames`: the games in a pack. */
    fun included(fromGame: JSONObject): List<Int> =
        objects(fromGame.optJSONObject("_links")?.optJSONArray("includesGames")).mapNotNull { l ->
            l.optString("href").ifEmpty { null }?.let { runCatching { URL(it).path.substringAfterLast('/').toInt() }.getOrNull() }
        }

    // MARK: The plan (public: no sign-in needed)

    private suspend fun fetch(url: String): ByteArray = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 30_000; c.readTimeout = 30_000
        try {
            val code = c.responseCode
            if (code != 200) throw Problem("GOG answered $code")
            c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    /** What to fetch for a game: its public build's files that its keep list names. Windows first
     *  (the flattest layout), then Mac. A pack's plan comes from the included game that is this one. */
    suspend fun plan(game: Game): Plan {
        val product = game.gogID ?: throw Problem("the build hasn't the files the keep list names")
        if (game.keep.isEmpty()) throw Problem("the build hasn't the files the keep list names")
        try { return plan(product, game) } catch (e: Exception) {
            val included = runCatching { included(JSONObject(String(fetch("https://api.gog.com/v2/games/$product")))) }.getOrDefault(emptyList())
            if (included.isEmpty()) throw e
            for (id in included.sortedByDescending { names(game, it) }) {
                val p = runCatching { plan(id, game) }.getOrNull() ?: continue
                if (names(game, id) || holdsSignature(p, game)) return p
            }
            throw e
        }
    }

    private suspend fun plan(product: Int, game: Game): Plan {
        var last: Exception = Problem("no public build")
        for (os in listOf("windows", "osx")) try { return plan(product, os, game) } catch (e: Exception) { last = e }
        throw last
    }

    fun names(game: Game, product: Int) = "goggame-$product.info" in game.signatureFiles
    fun holdsSignature(plan: Plan, game: Game) = game.signed(plan.files.map { it.path.substringAfterLast('/').lowercase() }.toSet())

    suspend fun plan(product: Int, os: String, game: Game): Plan {
        val builds = json(fetch(buildsURL(product, os)))
        val items = objects(builds.optJSONArray("items"))
        val build = items.firstOrNull { it.isNull("branch") || !it.has("branch") } ?: items.firstOrNull() ?: throw Problem("no public build")
        val link = build.optString("link").ifEmpty { throw Problem("no public build") }
        val generation = build.optInt("generation", 2)
        val manifest = json(fetch(link))
        val all = ArrayList<FileEntry>(); var timestamp = ""
        if (generation == 2) {
            val base = manifest.opt("baseProductId")?.toString() ?: product.toString()
            for (d in objects(manifest.optJSONArray("depots"))) {
                if (d.optBoolean("isGogDepot", false) || !english(strings(d.optJSONArray("languages")))) continue
                if ((d.opt("productId")?.toString() ?: base) != base) continue
                val hash = d.optString("manifest").ifEmpty { continue }
                all += filesFromDepot(json(fetch(metaURL(hash))))
            }
        } else {
            val p = manifest.optJSONObject("product") ?: throw Problem("GOG's manifest didn't read")
            timestamp = p.opt("timestamp")?.toString() ?: ""
            for (d in objects(p.optJSONArray("depots"))) {
                val name = d.optString("manifest").ifEmpty { continue }
                if (!english(strings(d.optJSONArray("languages")))) continue
                val gid = d.optJSONArray("gameIDs")?.opt(0)?.toString() ?: continue
                all += filesFromV1Depot(json(fetch("https://gog-cdn-fastly.gog.com/content-system/v1/manifests/$gid/$os/$timestamp/$name")))
            }
        }
        val (kept, root) = Trim.kept(all.map { it.path }, game)
        if (root == null || kept.isEmpty()) throw Problem("the build hasn't the files the keep list names")
        val keep = kept.toSet()
        val files = all.filter { it.path in keep && it.path.startsWith(root) }
        if (files.isEmpty()) throw Problem("the build hasn't the files the keep list names")
        return Plan(product, os, generation, timestamp, root, files)
    }

    // MARK: Fetching

    /** Where a game's files gather before they're filed. */
    val fetching: File get() = File(Paths.appSupport, "Fetching")
    fun folder(game: Game) = File(fetching, game.id)

    /** The whole thing, for GOGAccount.install. `Unavailable` means try the installer; every other
     *  outcome has been ended with Installer.finish. */
    suspend fun install(game: Game, library: Library): Outcome {
        val plan = try { plan(game) } catch (e: Exception) { return Outcome.Unavailable(e.message ?: "no plan") }
        Log.i("gog", "GOGContent: ${game.id} from build gen${plan.generation} (${plan.os}): ${plan.files.size} files, ${plan.bytes / 1_000_000} MB, download ${plan.download / 1_000_000} MB")
        GOGAccount.measured(game, plan.download)
        Installer.noRoom(plan.bytes)?.let {
            Installer.finish(game.id, Installer.End.Failed(Installer.InstallError.NoSpace(it.first - it.second))); return Outcome.Failed
        }
        val linkData = runCatching { GOGAccount.secureLink(secureLinkURL(plan.productID, plan.generation, plan.os, plan.timestamp)) }.getOrNull()
            ?: return Outcome.Unavailable("GOG didn't hand over a download link")
        val endpoints = endpoints(linkData)
        if (endpoints.isEmpty()) return Outcome.Unavailable("GOG didn't hand over a download link")
        val dir = folder(game)
        dir.deleteRecursively()         // always from nothing
        dir.mkdirs()
        val total = maxOf(plan.download, 1)
        var done = 0L
        val id = game.id
        fun show(extra: Long) { Installs.stage[id] = Installs.Stage.Downloading((done + extra).toDouble() / total) }
        try {
            for (file in plan.files) {
                if (Installs.isStopped(id)) throw Problem("stopped")
                val target = File(dir, file.path.drop(plan.root.length))
                withContext(Dispatchers.IO) { fetchFile(file, target, id, plan.generation, endpoints) { w -> withContext(Dispatchers.Main) { show(w) } } }
                done += file.download; show(0)
            }
        } catch (e: Exception) {
            Log.w("gog", "GOGContent: ${game.id} stopped: ${e.message}")
            // Whatever came down goes: the next try starts from nothing.
            dir.deleteRecursively()
            Installer.finish(id, Installer.End.Failed(Installer.Said("The ${game.shortTitle} download stopped and none of it was kept. Tap \"Install from GOG\" to start it again from the beginning.")))
            return Outcome.Failed
        }
        Installs.stage[id] = Installs.Stage.Recognising
        val (found, error) = Installer.take(dir, consume = true, library = library)
        dir.deleteRecursively()
        Installer.absent(game.id, found, error)?.let { Installer.finish(id, Installer.End.Failed(it)); return Outcome.Failed }
        Installer.finish(id, Installer.End.Installed)
        return Outcome.Installed
    }

    /** One file: its chunks (gen 2) or byte ranges (gen 1), in order, to `<name>.part`,
     *  checked, then renamed. Four pieces in flight. */
    private suspend fun fetchFile(file: FileEntry, target: File, gameID: String, generation: Int, endpoints: List<Endpoint>,
                                  progress: suspend (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        part.delete()
        val hasher = MessageDigest.getInstance("MD5")
        data class Piece(val sub: String, val range: LongRange?, val chunk: Chunk?, val bytes: Long)
        val pieces = ArrayList<Piece>()
        if (generation == 2) file.chunks.forEach { pieces += Piece(galaxyPath(it.compressedMd5), null, it, it.compressedSize) }
        else {
            val step = 64L shl 20; var at = 0L
            while (at < file.size) {
                val n = minOf(step, file.size - at)
                pieces += Piece("main.bin", (file.offset + at)..(file.offset + at + n - 1), null, n)
                at += n
            }
        }
        var written = 0L
        FileOutputStream(part).use { out ->
            for (batch in pieces.chunked(4)) {
                val bodies = coroutineScope {
                    batch.mapIndexed { n, p -> async { get(p.sub, p.range, Downloader.laneID(gameID, n + 1), endpoints) } }.awaitAll()
                }
                for ((p, body) in batch.zip(bodies)) {
                    val raw = p.chunk?.let { open(body, it) } ?: body
                    if (p.chunk == null && raw.size.toLong() != p.bytes) throw Problem("${file.path} didn't check out")
                    out.write(raw); hasher.update(raw)
                    written += p.bytes
                }
                progress(written)
            }
        }
        val sum = hasher.digest().joinToString("") { "%02x".format(it) }
        if (file.md5 != null && file.md5.lowercase() != sum) { part.delete(); throw Problem("${file.path} didn't check out") }
        target.delete()
        if (!part.renameTo(target)) throw IOException("couldn't keep ${file.path}")
    }

    /** One piece through the Downloader, from the best CDN, the next on failure; three tries. */
    private suspend fun get(sub: String, range: LongRange?, lane: String, endpoints: List<Endpoint>): ByteArray {
        var last: Exception = Problem("GOG didn't hand over a download link")
        for (attempt in 0 until maxOf(3, endpoints.size)) {
            val e = endpoints[attempt % endpoints.size]
            val headers = range?.let { mapOf("Range" to "bytes=${it.first}-${it.last}") } ?: emptyMap()
            try {
                val f = Downloader.download(e.url(sub), lane, headers) { _, _ -> }
                try { return f.readBytes() } finally { f.parentFile?.deleteRecursively() }
            } catch (x: Exception) { last = x }
        }
        throw last
    }
}
