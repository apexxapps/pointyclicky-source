// Twin: GOGContent.swift
package app.apexx.pointyclicky.services

import app.apexx.pointyclicky.models.GOGProduct
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.InstallOrigin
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
 *  go through the importer like any other. What's fetched is kept and carried on from (5 Dec 2026,
 *  reversing 27 Nov's "works or it doesn't"; docs/DOWNLOADS.md): a checked file is never fetched
 *  again, a half-written one goes on from its last whole piece, each piece is asked for until it
 *  comes (a fresh secure link when the CDNs refuse), and the app ending is no end (Installer.carryOn). Any trouble before the first byte and GOGAccount
 *  uses the installer instead. */
object GOGContent {
    sealed class Outcome { data object Installed : Outcome(); data object Failed : Outcome(); data class Unavailable(val why: String) : Outcome() }
    data class Chunk(val md5: String, val size: Long, val compressedMd5: String, val compressedSize: Long)
    data class FileEntry(val path: String, val size: Long, val md5: String?, val chunks: List<Chunk> = emptyList(), val offset: Long = 0) {
        /** What fetching it costs: the compressed chunks, or the bytes. */
        val download: Long get() = if (chunks.isEmpty()) size else chunks.sumOf { it.compressedSize }
    }
    data class Plan(
        val productID: Int, val os: String, val generation: Int, val timestamp: String, val root: String, val files: List<FileEntry>,
        /** The language these files are in (English when the build hasn't the one asked for), and
         *  every language the build has files of its own for (English first; none: no choice). */
        val language: GameLanguage = GameLanguage.english, val languages: List<GameLanguage> = emptyList(),
    ) {
        val bytes: Long get() = files.sumOf { it.size }
        val download: Long get() = files.sumOf { it.download }
    }
    class Problem(message: String) : IOException(message)

    /** Games fetched this way from one of their GOG products (Game.gogProducts): a keep list,
     *  and the product's own game (not a goodie, as Broken Sword's original or the 25th
     *  Anniversary Editions' legacy versions are: those stay on the installer route, while
     *  Simon's and The 7th Guest's delisted originals come this way). */
    fun suits(game: Game, product: GOGProduct): Boolean {
        if (game.keep.isEmpty() || product.closed) return false
        product.files.firstOrNull()?.let { if (it !in GOGAccount.installers) return false }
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

    /** A depot's files are for this language: GOG names it, or the depot is for every language. */
    fun speaks(langs: List<String>, language: GameLanguage) = GameLanguage.everyone(langs) || language.among(langs)

    /** The languages a build offers as a choice, from its depots' language lists (GOG's own
     *  depots left out): each one whose depots differ from English's, English first. A build with
     *  one copy for every language (Beneath a Steel Sky's: one depot naming seven) offers none:
     *  that copy's languages are switched in the game (Library.languages). */
    fun languages(depots: List<List<String>>): List<GameLanguage> {
        fun set(l: GameLanguage) = depots.indices.filter { speaks(depots[it], l) }
        val english = set(GameLanguage.english)
        val others = GameLanguage.all.filter { l -> l != GameLanguage.english && depots.any { l.among(it) } && set(l) != english }
        return if (others.isEmpty()) emptyList() else listOf(GameLanguage.english) + others
    }

    /** The language a build is fetched in: the one asked for when it's on offer, else English. */
    fun language(wanted: GameLanguage, depots: List<List<String>>): GameLanguage =
        if (wanted in languages(depots)) wanted else GameLanguage.english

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

    /** One of GOG's public answers; during an install, asked until the connection lets it through
     *  (Downloader.patiently), so a blip never sends the game to the installer route. */
    private suspend fun fetch(url: String): ByteArray {
        Downloader.installing()?.let { game -> return Downloader.patiently(game) { fetchOnce(url) } }
        return fetchOnce(url)
    }

    private suspend fun fetchOnce(url: String): ByteArray = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 30_000; c.readTimeout = 30_000
        try {
            val code = c.responseCode
            if (code >= 500 || code == 429) throw Downloader.StatusError(code)
            if (code != 200) throw Problem("GOG answered $code")
            c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    /** What to fetch for a game: its public build's files that its keep list names. Windows first
     *  (the flattest layout), then Mac. A pack's plan comes from the included game that is this one.
     *
     *  `from`: which of the game's GOG products (GOGAccount.product(game): the one the account holds).
     *
     *  `language`: the copy asked for, where the build has one of its own (`languages`); English
     *  otherwise, and when that copy hasn't the keep list's files. The plan says which it is. */
    suspend fun plan(game: Game, from: GOGProduct, language: GameLanguage = GameLanguage.english): Plan {
        val product = from.id
        if (game.keep.isEmpty()) throw Problem("the build hasn't the files the keep list names")
        try { return plan(product, game, language) } catch (e: Exception) {
            val included = runCatching { included(JSONObject(String(fetch("https://api.gog.com/v2/games/$product")))) }.getOrDefault(emptyList())
            if (included.isEmpty()) throw e
            for (id in included.sortedByDescending { names(game, it) }) {
                val p = runCatching { plan(id, game, language) }.getOrNull() ?: continue
                if (names(game, id) || holdsSignature(p, game)) return p
            }
            throw e
        }
    }

    /** The game's plan in each language GOG has files of its own for: English first, then each
     *  other language whose kept files really differ from English's (depots that differ only in
     *  what the keep list leaves out are one copy: no choice). One plan, English's: no choice
     *  before the download. */
    suspend fun plans(game: Game, from: GOGProduct): List<Plan> {
        val english = plan(game, from)
        val all = arrayListOf(english)
        for (l in english.languages) {
            if (l == GameLanguage.english) continue
            val p = runCatching { plan(game, from, l) }.getOrNull() ?: continue
            if (p.language == l && p.files != english.files) all += p
        }
        return all
    }

    private suspend fun plan(product: Int, game: Game, language: GameLanguage): Plan {
        var last: Exception = Problem("no public build")
        for (os in listOf("windows", "osx")) try {
            // Another language's copy that hasn't the keep list's files is no reason to leave the
            // build: the English one, as before there was a choice.
            if (language != GameLanguage.english) runCatching { plan(product, os, game, language) }.getOrNull()?.let { return it }
            return plan(product, os, game)
        } catch (e: Exception) { last = e }
        throw last
    }

    fun names(game: Game, product: Int) = "goggame-$product.info" in game.signatureFiles
    fun holdsSignature(plan: Plan, game: Game) = game.signed(plan.files.map { it.path.substringAfterLast('/').lowercase() }.toSet())

    suspend fun plan(product: Int, os: String, game: Game, wanted: GameLanguage = GameLanguage.english): Plan {
        val builds = json(fetch(buildsURL(product, os)))
        val items = objects(builds.optJSONArray("items"))
        val build = items.firstOrNull { it.isNull("branch") || !it.has("branch") } ?: items.firstOrNull() ?: throw Problem("no public build")
        val link = build.optString("link").ifEmpty { throw Problem("no public build") }
        val generation = build.optInt("generation", 2)
        val manifest = json(fetch(link))
        val all = ArrayList<FileEntry>(); var timestamp = ""
        // The game's own depots (not GOG's, not another product's), each with the languages GOG names for it.
        val depots: List<JSONObject>
        if (generation == 2) {
            val base = manifest.opt("baseProductId")?.toString() ?: product.toString()
            depots = objects(manifest.optJSONArray("depots")).filter {
                !it.optBoolean("isGogDepot", false) && (it.opt("productId")?.toString() ?: base) == base && it.optString("manifest").isNotEmpty()
            }
        } else {
            val p = manifest.optJSONObject("product") ?: throw Problem("GOG's manifest didn't read")
            timestamp = p.opt("timestamp")?.toString() ?: ""
            depots = objects(p.optJSONArray("depots")).filter { it.optString("manifest").isNotEmpty() && it.optJSONArray("gameIDs")?.opt(0) != null }
        }
        val spoken = depots.map { strings(it.optJSONArray("languages")) }
        val language = language(wanted, spoken)
        for ((d, langs) in depots.zip(spoken)) {
            if (!speaks(langs, language)) continue
            val name = d.optString("manifest")
            if (generation == 2) all += filesFromDepot(json(fetch(metaURL(name))))
            else {
                val gid = d.optJSONArray("gameIDs")?.opt(0)?.toString() ?: continue
                all += filesFromV1Depot(json(fetch("https://gog-cdn-fastly.gog.com/content-system/v1/manifests/$gid/$os/$timestamp/$name")))
            }
        }
        val (kept, root) = Trim.kept(all.map { it.path }, game, buildMap { all.forEach { putIfAbsent(it.path, it.size) } })
        if (root == null || kept.isEmpty()) throw Problem("the build hasn't the files the keep list names")
        val keep = kept.toSet()
        val files = all.filter { it.path in keep && it.path.startsWith(root) }
        if (files.isEmpty()) throw Problem("the build hasn't the files the keep list names")
        return Plan(product, os, generation, timestamp, root, files, language, languages(spoken))
    }

    // MARK: Fetching

    /** Where a game's files gather before they're filed: kept across a failure and the app ending,
     *  until the game is in, the player stops it, or it has been left for 14 days. */
    val fetching: File get() = File(Paths.appSupport, "Fetching")
    fun folder(game: Game) = File(fetching, game.id)

    /** A plan's fingerprint: the build's files as fetched (paths, sizes, md5s). What's kept is
     *  carried on only for the same files. */
    fun fingerprint(plan: Plan): String {
        val all = plan.files.map { "${it.path}|${it.size}|${it.md5 ?: ""}|${it.chunks.joinToString(",") { c -> c.compressedMd5 }}" }
        return md5((listOf(plan.productID.toString(), plan.os, plan.generation.toString(), plan.root) + all).joinToString("\n").toByteArray())
    }

    /** A file fetched before is whole: renamed from its `.part` only once its md5 matched. */
    fun kept(file: FileEntry, target: File) = target.isFile && target.length() == file.size

    /** The secure link's CDNs, asked again when every one of them refuses (an old link). */
    class Links(@Volatile var current: List<Endpoint>, private val ask: suspend () -> List<Endpoint>) {
        suspend fun renew(): Boolean { val fresh = ask(); if (fresh.isEmpty()) return false; current = fresh; return true }
    }

    /** The whole thing, for GOGAccount.install. `Unavailable` means try the installer; every other
     *  outcome has been ended with Installer.finish. */
    suspend fun install(game: Game, from: GOGProduct, library: Library, language: GameLanguage = GameLanguage.english): Outcome {
        val plan = try { plan(game, from, language) } catch (e: Exception) {
            if (Installs.isStopped(game.id) || DownloadKeeper.isPaused(game.id)) { Installer.finish(game.id, Installer.End.Failed(Downloader.Cancelled())); return Outcome.Failed }
            return Outcome.Unavailable(e.message ?: "no plan")
        }
        // The build has the game, but not in the language asked for: GOG's installers may (GOGAccount's own route).
        if (plan.language != language && plan.languages.isEmpty() && GOGAccount.hasInstaller(game, language))
            return Outcome.Unavailable("the build is ${plan.language.name} only")
        Installer.expect(InstallOrigin(InstallOrigin.Route.Gog, language = plan.language.code), game.id)    // the language that is coming, said by the plan
        AppLog.note("gog", "GOGContent: ${game.id} from build gen${plan.generation} (${plan.os}) in ${plan.language.code}: ${plan.files.size} files, ${plan.bytes / 1_000_000} MB, download ${plan.download / 1_000_000} MB")
        GOGAccount.measured(game, plan.download)
        val dir = folder(game)
        // What's kept is carried on only for the same build's files; another build starts from nothing.
        val print = fingerprint(plan); val stamp = File(dir, ".plan")
        if (runCatching { stamp.readText() }.getOrNull() != print) {
            if (dir.exists()) AppLog.note("gog", "GOGContent: ${game.id}: another build than what's kept: starting again")
            dir.deleteRecursively()
        }
        dir.mkdirs()
        stamp.writeText(print)
        // Room for the files still to come; the importer's move after is on the same volume.
        val have = plan.files.sumOf { f ->
            val target = File(dir, f.path.drop(plan.root.length))
            if (kept(f, target)) f.size else File(target.path + ".part").length()
        }
        Installer.noRoom(plan.bytes - have)?.let {
            Installer.finish(game.id, Installer.End.Failed(Installer.InstallError.NoSpace(it.first - it.second))); return Outcome.Failed
        }
        val linkURL = secureLinkURL(plan.productID, plan.generation, plan.os, plan.timestamp)
        val linkData = runCatching { GOGAccount.secureLink(linkURL) }.getOrNull()
        if (linkData == null) {
            if (Installs.isStopped(game.id) || DownloadKeeper.isPaused(game.id)) { Installer.finish(game.id, Installer.End.Failed(Downloader.Cancelled())); return Outcome.Failed }
            // Files of this build are kept: never thrown over for the installer (another download altogether).
            if (have > 0) { Installer.finish(game.id, Installer.End.Failed(Installer.InstallError.NotHandedOver(game.shortTitle))); return Outcome.Failed }
            return Outcome.Unavailable("GOG didn't hand over a download link")
        }
        val first = endpoints(linkData)
        if (first.isEmpty()) return Outcome.Unavailable("GOG didn't hand over a download link")
        val links = Links(first) { runCatching { endpoints(GOGAccount.secureLink(linkURL)) }.getOrDefault(emptyList()) }
        val total = maxOf(plan.download, 1)
        var done = 0L
        val id = game.id
        fun show(extra: Long) { Installs.downloading(id, (done + extra).toDouble() / total) }
        try {
            for (file in plan.files) {
                Downloader.checkStopped(id)     // stopped before or between files
                val target = File(dir, file.path.drop(plan.root.length))
                if (!kept(file, target))
                    withContext(Dispatchers.IO) { fetchFile(file, target, id, plan.generation, links) { w -> withContext(Dispatchers.Main) { show(w) } } }
                done += file.download; show(0)
            }
        } catch (e: Throwable) {       // an install always ends: an Error too (Twin's row; the 256 MB was an OutOfMemoryError, which no `Exception` catch takes)
            AppLog.warn("gog", "GOGContent: ${game.id} stopped: ${e.javaClass.simpleName}: ${e.message}")
            // What came down is kept for the next try where it can carry on from it (Installer.finish decides).
            Installer.finish(id, Installer.End.Failed(Downloader.plain(e)))      // a full disk is said as such, and keeps what's here
            return Outcome.Failed
        }
        Installs.stage[id] = Installs.Stage.Recognising
        stamp.delete()
        val (found, error) = Installer.take(dir, consume = true, library = library)
        dir.deleteRecursively()
        Installer.absent(game.id, found, error)?.let { Installer.finish(id, Installer.End.Failed(it)); return Outcome.Failed }
        Installer.finish(id, Installer.End.Installed)
        return Outcome.Installed
    }

    /** A generation 1 file's pieces: its bytes within main.bin, in order, none left out, none twice.
     *  8 MiB a piece, four in flight: each piece is held whole in memory, and the bar moves once
     *  per batch. At 64 MiB, Larry 6's 508 MB RESOURCE.AUD asked for 256 MB at once: more than an
     *  Android app's heap, and the install stood at 4% for good (a player, 29 Nov 2026). */
    const val PIECE_SIZE = 8L shl 20
    fun ranges(size: Long, offset: Long): List<LongRange> =
        (0 until size step PIECE_SIZE).map { (offset + it)..(offset + minOf(it + PIECE_SIZE, size) - 1) }

    /** The pieces of a `.part` already written: how many whole pieces its length holds, given each
     *  piece's raw size in order; a length between two pieces' ends counts only the whole ones. */
    fun whole(length: Long, raw: List<Long>): Pair<Int, Long> {
        var n = 0; var acc = 0L
        while (n < raw.size && acc + raw[n] <= length) { acc += raw[n]; n++ }
        return n to acc
    }

    /** A piece damaged this many times running is the end of the fetch (GOG's copy is bad). */
    const val DAMAGED_ALLOWED = 5

    /** One file: its chunks (gen 2) or byte ranges (gen 1), in order, to `<name>.part`, checked,
     *  then renamed. Four pieces in flight. A `.part` from before is carried on from its last whole
     *  piece (read once to rebuild its md5). A file whose md5 fails is fetched once more from
     *  nothing; twice is the honest end. */
    private suspend fun fetchFile(file: FileEntry, target: File, gameID: String, generation: Int, links: Links,
                                  progress: suspend (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        data class Piece(val sub: String, val range: LongRange?, val chunk: Chunk?, val bytes: Long, val raw: Long)
        val pieces = ArrayList<Piece>()
        if (generation == 2) file.chunks.forEach { pieces += Piece(galaxyPath(it.compressedMd5), null, it, it.compressedSize, it.size) }
        else ranges(file.size, file.offset).forEach { pieces += Piece("main.bin", it, null, it.last - it.first + 1, it.last - it.first + 1) }
        repeat(2) { attempt ->
            val hasher = MessageDigest.getInstance("MD5")
            val (index0, keep) = whole(part.length(), pieces.map { it.raw })
            java.io.RandomAccessFile(part, "rw").use { it.setLength(keep) }
            part.inputStream().use { input ->
                val buf = ByteArray(8 shl 20)
                while (true) { val n = input.read(buf); if (n < 0) break; hasher.update(buf, 0, n) }
            }
            if (index0 > 0) AppLog.note("gog", "GOGContent: ${file.path} carried on from piece $index0 of ${pieces.size}")
            var written = pieces.take(index0).sumOf { it.bytes }
            progress(written)
            FileOutputStream(part, true).use { out ->
                for (batch in pieces.drop(index0).chunked(4)) {
                    val bodies = coroutineScope {
                        batch.mapIndexed { n, p -> async { get(p.sub, p.range, p.chunk, Downloader.laneID(gameID, n + 1), links, gameID) } }.awaitAll()
                    }
                    for ((p, raw) in batch.zip(bodies)) {
                        out.write(raw); hasher.update(raw)
                        written += p.bytes
                    }
                    out.fd.sync()
                    progress(written)
                }
            }
            val sum = hasher.digest().joinToString("") { "%02x".format(it) }
            if (file.md5 != null && file.md5.lowercase() != sum) {
                AppLog.warn("gog", "GOGContent: ${file.path} didn't check out (try ${attempt + 1}): fetched again from nothing")
                part.delete()
                return@repeat
            }
            target.delete()
            if (!part.renameTo(target)) throw IOException("couldn't keep ${file.path}")
            return
        }
        throw Installer.InstallError.DamagedDownload(Downloader.title(gameID))
    }

    /** One piece through the Downloader, asked until it comes and checks out (inflated, for a
     *  chunk), for as long as the player hasn't stopped the install: across the CDNs, a fresh
     *  secure link when every one of them refuses, a pause when the connection is the trouble. */
    private suspend fun get(sub: String, range: LongRange?, chunk: Chunk?, lane: String, links: Links, gameID: String): ByteArray {
        val b = Downloader.Backoff()
        var attempt = 0; var refused = 0; var renewals = 0; var damaged = 0
        while (true) {
            Downloader.checkStopped(gameID)
            val endpoints = links.current
            val e = endpoints[attempt % endpoints.size]
            attempt++
            val headers = range?.let { mapOf("Range" to "bytes=${it.first}-${it.last}") } ?: emptyMap()
            try {
                val f = Downloader.download(e.url(sub), lane, headers) { _, _ -> }
                val body = try { f.readBytes() } finally { f.parentFile?.deleteRecursively() }
                // A chunk checks out by its md5s (before and after inflating), a range by its length.
                if (chunk != null) runCatching { open(body, chunk) }.getOrNull()?.let { return it }
                if (chunk == null && range != null && body.size.toLong() == range.last - range.first + 1) return body
                damaged++
                AppLog.warn("gog", "GOGContent: a piece of $gameID arrived damaged ($damaged)")
                if (damaged >= DAMAGED_ALLOWED) throw Installer.InstallError.DamagedDownload(Downloader.title(gameID))
            } catch (x: Downloader.StatusError) {
                if (x.code !in listOf(401, 403, 404, 410)) { if (Downloader.passing(x)) { Downloader.pause(b, gameID); continue } else throw x }
                // This CDN won't: the next. When none will, the link is old: a fresh one.
                refused++
                if (refused >= endpoints.size) {
                    refused = 0; renewals++
                    AppLog.note("gog", "GOGContent: every CDN refused a piece of $gameID (${x.code}): a fresh secure link ($renewals)")
                    if (renewals > Downloader.REFUSALS_ALLOWED) throw Installer.InstallError.NotHandedOver(Downloader.title(gameID))
                    if (!links.renew()) Downloader.pause(b, gameID)
                }
            } catch (x: Throwable) {
                if (!Downloader.passing(x)) throw x
                Downloader.pause(b, gameID)
            }
        }
    }
}
