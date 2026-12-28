// Twin: Game.swift, Game+Readme.swift, Versions.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.design.Theme
import app.apexx.pointyclicky.hints.SaveStory
import app.apexx.pointyclicky.services.Addons
import app.apexx.pointyclicky.services.Assets
import app.apexx.pointyclicky.services.Feed
import org.json.JSONObject
import java.time.Instant

/** Where a game comes from. In catalog.json: {"kind": "shop", "store", "url", "gog": <product
 *  id>}, {"kind": "freeware", "url", "bytes"}, {"kind": "unavailable"}, {"kind": "imported"}. */
sealed class GameSource {
    /** Legally free, redistributed with the ScummVM team's permission. */
    data class Freeware(val url: String, val bytes: Long) : GameSource()
    /** Sold by a store; we link out and import the purchased files. The price is asked live. */
    data class Shop(val store: String, val url: String, val gogID: Int?) : GameSource()
    /** Brought in by the player. */
    data object Imported : GameSource()
    /** Not sold anywhere at the moment (rights in limbo); bring your own copy. */
    data object Unavailable : GameSource()

    companion object {
        fun decode(o: JSONObject?): GameSource = when (o?.str("kind")) {
            "freeware" -> Freeware(o.getString("url"), o.getLong("bytes"))
            "shop" -> Shop(o.getString("store"), o.getString("url"), o.int("gog"))
            "unavailable" -> Unavailable
            else -> Imported
        }
    }
}

/** Files matching any pattern (relative to the game folder, `*` and `?`, any case) are moved
 *  into the folder `into`. */
data class LayoutRule(val into: String, val match: List<String>)

/** How Continue opens a save, per game (the game list's `continue`). */
enum class ContinueMode(val raw: String) {
    /** The usual: load once the engine is up, while the boot card covers the opening. */
    AfterBoot("after-boot"),
    /** Boot straight into the save (ScummVM's --save-slot). */
    AtBoot("at-boot"),
    /** The engine refuses a load in its intro and cutscenes: skip ahead and ask again. */
    WhenAllowed("when-allowed"),
    /** Skip the opening first, then load. */
    AfterSkip("after-skip");

    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

/** One GOG product that gives a game (Game.gogProducts): its id and which of its downloads to
 *  install from (`gog_files`, as Game.gogFiles: empty is GOG's installers). */
data class GOGProduct(
    val id: Int,
    val files: List<String> = emptyList(),
    /** Its installers are the wrong game and no goodie is named (the game's `store_how` with no
     *  `gog_files`): nothing of it installs from GOG. Never in the list: Game.gogProducts sets it. */
    val closed: Boolean = false,
) {
    companion object {
        /** The list's `gog_also`. One that doesn't read costs the game nothing: no further products. */
        fun decode(a: Any?): List<GOGProduct> = runCatching {
            val list = a as? org.json.JSONArray ?: return emptyList()
            (0 until list.length()).map { i -> list.getJSONObject(i).let { GOGProduct(it.getInt("id"), Json.strings(it.arr("gog_files"))) } }
        }.getOrDefault(emptyList())
    }
}

data class Game(
    val id: String,            // ScummVM game id: "sky", "monkey2"...
    val title: String,
    val year: Int = 0,
    val developer: String = "",
    val synopsis: String = "",
    /** One line on what the game is, for a card with room for no more (the first launch's free
     *  games; the game list's `hook`, through the copy editor). null where none is written. */
    val hook: String? = null,
    val cover: String = "cover-$id",   // image name
    val source: GameSource = GameSource.Imported,
    /** Files whose presence identifies this game in a folder (lowercased). Any one is enough. */
    val signatureFiles: List<String> = emptyList(),
    val engineID: String = "",
    val hasVoice: Boolean = false,
    val hours: String = "",
    /** A line under the store button when the store's edition needs explaining. */
    val buyNote: String = "",
    /** A line about how this game saves, where the usual page would mislead (the game list's
     *  `savesNote`; Gobliiins: a save is a level, docs/gob-saves.md). Shown in the game page's saves
     *  section once the app's saves work for the copy; empty for nearly every game. */
    val savesNote: String = "",
    /** The GOG screen's step 2 when the usual one is wrong for this game. */
    val storeHow: String? = null,
    /** Where ScummVM expects this game's files, when copies often arrive laid out differently. */
    val layout: List<LayoutRule> = emptyList(),
    /** The game's own frame. Nearly everything is 320×200; the late-90s ones are 640×480. */
    val nativeWidth: Int = 320,
    val nativeHeight: Int = 200,
    private val ownMenu: Boolean = false,
    private val ownMenuUntilEngineSaves: Boolean = false,
    /** `continue`: how Continue opens a save (absent: after boot, the usual way). */
    val continueMode: ContinueMode = ContinueMode.AfterBoot,
    /** `skip: false`: no Skip (Escape) in the play tray. */
    val skipAllowed: Boolean = true,
    /** `awardString`: the string resource where the game records each puzzle's award. */
    val awardString: Int? = null,
    /** `gog_files`: which of GOG's downloads to install from with a connected account. */
    val gogFiles: List<String> = emptyList(),
    /** `gog_also`: further GOG products that give the game we play, after the one the list sells
     *  (`source.gog`): [{"id": 1207658699}], each with its own `gog_files` where its downloads
     *  need naming (absent: GOG's installers, as for any game). The delisted originals of Simon
     *  the Sorcerer 1 and 2 and The 7th Guest, still owned by those who bought them before the
     *  25th Anniversary Editions took their place. An account that owns any of a game's products
     *  owns the game, and installs from the one it holds (GOGAccount.held; `gogProducts` is the
     *  list in order). An app from before it ignores the key. */
    val gogAlso: List<GOGProduct> = emptyList(),
    /** `gog`: a free game that GOG also gives away (Steel Sky, Amazon Queen, Lure), by its GOG product id. */
    val freeOnGOG: Int? = null,
    /** `you_get`: the line before `versions`, read only from a game list that predates it. */
    val youGet: String? = null,
    /** `versions`: the best version and where to get it, the editions ScummVM tells apart. */
    val versions: GameVersions? = null,
    /** `adds`: what PointyClicky does on top of the files you bring, one line each. */
    val adds: List<String> = emptyList(),
    /** `adds_only`: beside `adds`, line for line, the editions a line is true for, or null for every copy. */
    val addsOnly: List<List<String>?> = emptyList(),
    /** `renderer`: how ScummVM draws a 3D game ("software": at the game's own resolution). */
    val renderer: String? = null,
    /** `experimental: true`: it runs, but not yet the way the list's games do. */
    val experimental: Boolean = false,
    /** `mt32: true`: the best edition's music was arranged for the Roland MT-32. */
    val mt32: Boolean = false,
    /** When `mt32` names copies ({"platform": "pc"}): only those (MT32.uses). */
    val mt32Match: Map<String, String> = emptyMap(),
    /** `keep`: the only files this game needs (Trim): glob patterns relative to the game's root. */
    val keep: List<String> = emptyList(),
    /** `required`: files the game can't start without, beyond the one that recognised it
     *  (`a|b` means either), from ScummVM's own detection tables. Installer.missing refuses a
     *  copy without one and the library flags an installed copy that lost one (Upgrades).
     *  The Curse of Monkey Island's first spoken line opens its font and voices
     *  (nut_renderer.cpp, dimuse_bndmgr.cpp): a copy without them played its opening and stopped.
     *  In the game list, beside `keep` (which must keep every one: tools/feed/build.py checks),
     *  so a missing file is mended by publishing the feed, for iOS and Android alike. */
    val required: List<String> = emptyList(),
    /** `discs`: for a game on several discs, the file each disc brings once they are one folder
     *  (DiscImage.merge names it with the disc's number; `a|b` means either, by language).
     *  Without one the game would stop at the disc change, so the player is asked for every
     *  disc together (Installer.missingDisc). Discworld II's engine asks for english2.smp when
     *  the story moves to the second disc; The Curse of Monkey Island's second voice file
     *  speaks from Part Three on (Jon, 19 Dec 2026). */
    val discs: List<String> = emptyList(),
    /** `addons`: official free extras the app adds to every copy (Addons). */
    val addons: List<Addons.Addon> = emptyList(),
    /** `critic`: the critics' score out of 100 (the master list's own column: MobyGames' critics
     *  average, the number the list's 70% rule is checked against). Null from a game list
     *  without it: the page then shows no critics' score. */
    val critic: Int? = null,
    /** The share of a save's picture that is the room, the verbs and inventory under it left off
     *  where a scene is shown (HeroCard, DetailsHeader): `room` in the game list (SCUMM's 0.72,
     *  Amazon Queen's 0.75, Simon 2's 0.66); 1, the whole picture. */
    val room: Float = 1f,
    /** A still from the game's ending (15 Dec 2026: "an iconic frame from the end scene of
     *  each game", curated by us and served like a cover: content/endframes, tools/feed/build.py),
     *  shown only in THE END's cabinet, to a player who has finished the game. Null until chosen. */
    val endFrame: String? = null,
    /** Our own collection's manual of the game, when the server has one (content/manuals.json, published
     *  by tools/manuals.py; the game list's `manual`): fetched for a copy on the device (Manuals). */
    val manual: app.apexx.pointyclicky.components.Manual.Listing? = null,
) {
    /** The 28×39 cover for rows: pixelated from the raw art at that size. */
    val smallCover: String get() = if (Feed.image("$cover-half") != null) "$cover-half" else "cover-generic-half"

    /** These file names (lowercased) hold the game's signature: the one rule for detection. */
    fun signed(names: Set<String>): Boolean = signatureFiles.any { it in names }

    /** The game saves only from its own menu (with what its engine said, `library.savesInOwnMenu`). */
    fun savesInOwnMenu(engineSaves: Boolean): Boolean = ownMenu && !(ownMenuUntilEngineSaves && engineSaves)
    /** Continue can open a save (`library.canContinue`). */
    fun canContinue(engineSaves: Boolean): Boolean = !savesInOwnMenu(engineSaves) || continueMode == ContinueMode.AtBoot

    /** The `adds` lines true for this copy (its edition), or, before a copy is in, for the best edition. */
    fun adds(edition: GameEdition?, onDevice: Boolean): List<String> {
        val id = if (onDevice) edition?.id else versions?.editions?.firstOrNull { it.best }?.id
        return adds.mapIndexedNotNull { i, line ->
            val only = addsOnly.getOrNull(i) ?: return@mapIndexedNotNull line
            if (id != null && id in only) line else null
        }
    }
    /** The advice line: `versions.best`, else an older game list's `you_get`. */
    val bestVersion: String? get() = versions?.best ?: youGet
    /** Why its best edition is the best, in the game's own words (`versions.why`). */
    val why: String? get() = versions?.why
    /** The one best-version text a game shows (13 Nov 2026): its own note, else the advice line. */
    val bestNote: String? get() = why ?: bestVersion

    /** The game's accent, from its theme (authored or derived from the cover). */
    val accentColor get() = Theme.forGame(this).amber
    /** The game's folder's name (Paths.games): "Monkey Island 2", "Beneath a Steel Sky".
     *  One folder is one game: games whose short titles are the same (the three Kyrandias, the
     *  two Indiana Joneses) each take their whole title (Catalog.sharedFolders): "The Legend of
     *  Kyrandia Hand of Fate". */
    val folderName: String get() = folderName(Catalog.sharedFolders)
    fun folderName(shared: Set<String>): String =
        if (shortFolderName.lowercase() in shared) folderName(title) else shortFolderName
    /** The short title as a folder's name: every game's folder up to 1.4.7, when games that
     *  share it were filed over each other (Paths.separate). From the cut title, never
     *  shortTitle: folders were named before shortTitle looked at the other games, and the
     *  list's own building (Catalog) asks this. */
    val shortFolderName: String get() = folderName(cut(title))

    /** The title before any colon or "and the", for places with one line: "Monkey Island 2",
     *  "Sam & Max". Unless another game on the list cuts to the same words: then the whole
     *  title, so two games never share a name (the three Kyrandias were all "The Legend of
     *  Kyrandia", both Indys "Indiana Jones"; 24 Dec 2026). */
    val shortTitle: String
        get() {
            val t = cut(title)
            return if (Catalog.all.any { it.id != id && cut(it.title) == t }) title else t
        }

    /** The title as a main title and its subtitle, apart (a game's page): split at ": "
     *  ("Monkey Island 2" / "LeChuck's Revenge") or before " and the " ("Indiana Jones" /
     *  "and the Fate of Atlantis"); a title with neither stays whole. */
    val titleParts: Pair<String, String?>
        get() {
            title.indexOf(": ").takeIf { it >= 0 }?.let { return title.substring(0, it) to title.substring(it + 2) }
            title.indexOf(" and the ").takeIf { it >= 0 }?.let { return title.substring(0, it) to title.substring(it + 1) }
            return title to null
        }

    /** The game's own scene (the site's header scenes, in the feed): its name for Feed.image and SceneCrop. */
    val scene: String get() = "scene-$id"

    val isFree: Boolean get() = source is GameSource.Freeware

    /** The readme a freeware game ships with (Resources/Games/<id>-readme.txt), its paragraphs
     *  joined so they wrap on a phone. The file itself is bundled untouched, as its licence asks. */
    val readme: String? get() = synchronized(readmes) { readmes.getOrPut(id) { readReadme(id) } }

    companion object {
        /** A title as a folder's name. */
        fun folderName(title: String): String = title.replace("/", "-").replace(":", "").trim(' ')
        /** The title before any colon, "and the" or "Hit the" (shortTitle's cut, before it looks at the other games). */
        fun cut(title: String): String {
            var t = title
            t.indexOf(":").takeIf { it >= 0 }?.let { t = t.substring(0, it) }
            t.indexOf(" and the ").takeIf { it >= 0 }?.let { t = t.substring(0, it) }
            t.indexOf(" Hit the ").takeIf { it >= 0 }?.let { t = t.substring(0, it) }
            return t
        }

        private val readmes = HashMap<String, String?>()

        private fun readReadme(id: String): String? {
            val raw = runCatching { Assets.context.assets.open("Games/$id-readme.txt").use { it.readBytes().toString(Charsets.ISO_8859_1) } }.getOrNull() ?: return null
            // Rule lines (----, ****) end a paragraph; runs of spaces were column padding.
            val paras = ArrayList<String>(); val cur = ArrayList<String>()
            for (line in raw.replace("\r", "").split("\n")) {
                val t = line.split(" ").filter { it.isNotEmpty() }.joinToString(" ")
                if (t.isEmpty() || t.all { it in "*- " }) { if (cur.isNotEmpty()) { paras += cur.joinToString(" "); cur.clear() } } else cur += t
            }
            if (cur.isNotEmpty()) paras += cur.joinToString(" ")
            return paras.joinToString("\n\n")
        }

        /** catalog.json: keys with sensible defaults (cover = "cover-<id>", nativeSize as [w, h]). */
        fun decode(o: JSONObject): Game {
            val id = o.getString("id")
            val engine = o.str("engine") ?: ""
            val wh = Json.ints(o.arr("nativeSize")).takeIf { it.size == 2 }
            val mt32Raw = o.opt("mt32")
            return Game(
                id = id, title = o.getString("title"), year = o.int("year") ?: 0, developer = o.str("developer") ?: "",
                synopsis = o.str("synopsis") ?: "", hook = o.str("hook"), cover = o.str("cover") ?: "cover-$id",
                source = GameSource.decode(o.obj("source")), signatureFiles = Json.strings(o.arr("signatureFiles")),
                engineID = engine, hasVoice = o.bool("hasVoice") ?: false, hours = o.str("hours") ?: "",
                buyNote = o.str("buyNote") ?: "", savesNote = o.str("savesNote") ?: "", storeHow = o.str("store_how"),
                layout = Json.objects(o.arr("layout")).map { LayoutRule(it.getString("into"), Json.strings(it.arr("match"))) },
                nativeWidth = wh?.get(0) ?: 320, nativeHeight = wh?.get(1) ?: 200,
                ownMenu = o.str("saves") == "own-menu", ownMenuUntilEngineSaves = o.bool("ownMenuUntilEngineSaves") ?: false,
                continueMode = ContinueMode.of(o.str("continue")) ?: ContinueMode.AfterBoot,
                // A game list from before these fields says what the app used to: no Skip in
                // Broken Sword, Atlantis's awards in string 30.
                skipAllowed = o.bool("skip") ?: (engine !in listOf("sword1", "sword2")),
                awardString = o.int("awardString") ?: if (id == "atlantis") 30 else null,
                gogFiles = Json.strings(o.arr("gog_files")), gogAlso = GOGProduct.decode(o.opt("gog_also")), freeOnGOG = o.int("gog"), youGet = o.str("you_get"),
                versions = o.obj("versions")?.let(GameVersions::decode),
                adds = Json.strings(o.arr("adds")),
                addsOnly = o.arr("adds_only")?.let { a -> (0 until a.length()).map { if (a.isNull(it)) null else Json.strings(a.optJSONArray(it)) } } ?: emptyList(),
                renderer = o.str("renderer"), experimental = o.bool("experimental") ?: false,
                // `true`, or the copies it holds for, as an edition's match: {"platform": "pc"}.
                mt32 = mt32Raw is JSONObject || mt32Raw == true,
                mt32Match = (mt32Raw as? JSONObject)?.let(Json::stringMap) ?: emptyMap(),
                keep = Json.strings(o.arr("keep")),
                required = Json.strings(o.arr("required")), discs = Json.strings(o.arr("discs")),
                addons = Json.objects(o.arr("addons")).map(Addons.Addon::decode),
                critic = o.int("critic"),
                room = o.dbl("room")?.toFloat() ?: 1f,
                endFrame = o.str("endFrame"),
                manual = o.obj("manual")?.let(app.apexx.pointyclicky.components.Manual.Listing::decode),
            )
        }
    }
}

/** One save slot, as ScummVM writes it (description, play time, date, thumbnail). */
data class SaveSlot(
    val slot: Int,
    val gameID: String,
    val description: String,     // in-game location or player's label
    val date: Instant,
    val playTime: Double,         // how far into its run, 0 when not known
    val progress: Double,         // 0...1, estimated
    val thumbnail: String?,       // file name under Saves/, null = none yet
    val story: SaveStory? = null, // its card (SaveStory, from its journal)
    /** `playTime` is this run's, never the game's total. Null in caches from before (12 Nov 2026). */
    val runTime: Boolean? = null,
) {
    /** Quicksave, kept moment or autosave (SaveFiles has the rules). */
    val kind: SaveFiles.Kind get() = SaveFiles.kind(slot, description)
    val progressPercent: Int get() = Format.percent(Completion.shown(progress, finished = story?.ended == true))   // 100% only past THE END
    /** The place kept before a rewind: Rewind's seam. Its journal says so; a seam saved in play
     *  also carries the name, which holds when its journal never arrived. */
    val isSeam: Boolean get() = kind == SaveFiles.Kind.Kept && (story?.seam == true || description == SaveFiles.SEAM_NAME)

    fun encode(): JSONObject = JSONObject().apply {
        put("slot", slot); put("gameID", gameID); put("description", description); put("date", Json.seconds(date))
        put("playTime", playTime); put("progress", progress); thumbnail?.let { put("thumbnail", it) }
        story?.let { put("story", it.encode()) }; runTime?.let { put("runTime", it) }
    }

    companion object {
        fun decode(o: JSONObject) = SaveSlot(
            o.getInt("slot"), o.getString("gameID"), o.getString("description"), Json.date(o.getDouble("date")),
            o.getDouble("playTime"), o.getDouble("progress"), o.str("thumbnail"),
            o.obj("story")?.let(SaveStory::decode), o.bool("runTime"),
        )
    }
}

/** A game you own, while its files are on this device. `onDevice` is kept for older library
 *  files; it is always true now. */
data class InstalledGame(
    val gameID: String,
    val installedAt: Instant,
    val folder: String,           // the game's folder name in Paths.games
    val lastPlayed: Instant?,
    val totalPlayTime: Double,
    val onDevice: Boolean,
    val hintProgress: Double? = null,   // the live journal's progress when play last stopped
    /** Which copy this is, as ScummVM identified it once it was in place. */
    val copy: DetectedCopy? = null,
    /** How it got here; null for a copy installed before then. */
    val origin: InstallOrigin? = null,
    /** When the files now here were put in place. */
    val placedAt: Instant? = null,
    /** The language chosen for this copy (a GameLanguage code): the player's choice among those
     *  it holds, or the one asked of GOG. null: as the copy comes (Library.language). */
    val language: String? = null,
    /** `language` is the player's choice on the game's page (Library.setLanguage), so it stands
     *  over the preferred language; null for one asked of GOG, and for a choice made before this
     *  was kept, which counts as one unless the copy came from GOG (Library.chosen). */
    val chose: Boolean? = null,
    /** The languages this copy can be played in, as ScummVM tells them and in its own codes
     *  ("gb", "de": GameLanguage.playable): null until asked (identifyCopies); two or more
     *  languages is a choice on its page. */
    val languages: List<String>? = null,
) {
    fun encode(): JSONObject = JSONObject().apply {
        put("gameID", gameID); put("installedAt", Json.seconds(installedAt)); put("folder", folder)
        lastPlayed?.let { put("lastPlayed", Json.seconds(it)) }
        put("totalPlayTime", totalPlayTime); put("onDevice", onDevice); hintProgress?.let { put("hintProgress", it) }
        copy?.let { put("copy", it.encode()) }; origin?.let { put("origin", it.encode()) }
        placedAt?.let { put("placedAt", Json.seconds(it)) }
        language?.let { put("language", it) }; chose?.let { put("chose", it) }; languages?.let { put("languages", org.json.JSONArray(it)) }
    }

    companion object {
        fun decode(o: JSONObject) = InstalledGame(
            o.getString("gameID"), Json.date(o.getDouble("installedAt")), o.getString("folder"),
            o.dbl("lastPlayed")?.let(Json::date), o.getDouble("totalPlayTime"), o.getBoolean("onDevice"),
            o.dbl("hintProgress"), o.obj("copy")?.let(DetectedCopy::decode), o.obj("origin")?.let(InstallOrigin::decode),
            o.dbl("placedAt")?.let(Json::date), o.str("language"), if (o.has("chose")) o.optBoolean("chose") else null, o.arr("languages")?.let(Json::strings),
        )
    }
}

/** What ScummVM's detection said about one copy of a game, as the bridge passes it through. */
data class DetectedCopy(
    val engine: String = "", val game: String = "", val extra: String = "", val platform: String = "",
    val language: String = "", val description: String = "", val target: String = "", val options: String = "",
) {
    /** A field by the game list's name for it (an edition's `match`). */
    fun value(key: String): String? = when (key) {
        "engine" -> engine; "game" -> game; "extra" -> extra; "platform" -> platform; "language" -> language
        "description" -> description; "target" -> target; "options" -> options; else -> null
    }

    /** "(SE/DOS/English)": the bracket ScummVM puts after the title, or the whole description. */
    val variantLabel: String
        get() {
            if (!description.endsWith(")")) return description
            var depth = 0
            for (i in description.indices.reversed()) {
                if (description[i] == ')') depth += 1
                if (description[i] == '(') { depth -= 1; if (depth == 0) return description.substring(i) }
            }
            return description
        }

    fun encode(): JSONObject = Json.obj(mapOf("engine" to engine, "game" to game, "extra" to extra, "platform" to platform,
        "language" to language, "description" to description, "target" to target, "options" to options))

    companion object {
        fun of(d: Map<String, String>) = DetectedCopy(d["engine"] ?: "", d["game"] ?: "", d["extra"] ?: "", d["platform"] ?: "",
            d["language"] ?: "", d["description"] ?: "", d["target"] ?: "", d["options"] ?: "")
        fun decode(o: JSONObject) = of(Json.stringMap(o))
    }
}

/** `versions` in the game list: what to get, and the editions ScummVM tells apart. */
data class GameVersions(
    val best: String,
    val editions: List<GameEdition> = emptyList(),
    val gog: String? = null,
    val unconfirmed: String? = null,
    val why: String? = null,
    /** `gog_in`: where GOG's copy in another language is another edition (a GameLanguage code to
     *  an edition id): GOG's German, French, Italian and Spanish Fate of Atlantis is the floppy
     *  game, without the CD's voices. A language not named is `gog`'s. */
    val gogIn: Map<String, String>? = null,
) {
    fun edition(id: String): GameEdition? = editions.firstOrNull { it.id == id }
    /** GOG's edition when it is the best there is (`gog` marked best). */
    val gogBest: GameEdition? get() = gog?.let(::edition)?.takeIf { it.best }
    /** The same for GOG's copy in a language: the star is the edition's to earn, never the
     *  language's (28 Nov 2026: a copy without voices isn't the best in any language). */
    fun gogBest(language: GameLanguage): GameEdition? = (gogIn?.get(language.code) ?: gog)?.let(::edition)?.takeIf { it.best }
    /** The edition a detected copy is, if the list knows it: the first whose match fits. */
    fun edition(copy: DetectedCopy): GameEdition? = editions.firstOrNull { it.matches(copy) }

    companion object {
        fun decode(o: JSONObject) = GameVersions(
            o.getString("best"), Json.objects(o.arr("editions")).map(GameEdition::decode), o.str("gog"), o.str("unconfirmed"), o.str("why"),
            o.obj("gog_in")?.let(Json::stringMap),
        )
    }
}

/** One edition of a game: how ScummVM's detection names it, and, for any but the best, what it lacks. */
data class GameEdition(
    val id: String,
    val name: String,
    val match: Map<String, String> = emptyMap(),
    val best: Boolean = false,
    val lacks: String? = null,
    val saves: List<String> = emptyList(),
) {
    fun matches(copy: DetectedCopy): Boolean = fits(match, copy)
    /** Saves made with this edition load in `other`'s data. */
    fun savesCarry(other: GameEdition): Boolean = other.id == id || other.id in saves

    companion object {
        fun decode(o: JSONObject) = GameEdition(
            o.getString("id"), o.getString("name"), Json.stringMap(o.obj("match")), o.bool("best") ?: false, o.str("lacks"), Json.strings(o.arr("saves")),
        )

        /** A `match` against a detected copy (also the game list's `mt32` when it names copies). */
        fun fits(match: Map<String, String>, copy: DetectedCopy): Boolean = match.all { (key, want) ->
            val have = copy.value(key)?.lowercase() ?: return@all false
            val options = want.lowercase().split("|")
            when (key) {
                "target", "description", "options" -> options.any { if (it.isEmpty()) have.isEmpty() else have.contains(it) }
                else -> have in options
            }
        }
    }
}

/** Where an installed copy came from, so an upgrade can tell whether the private collection's
 *  copy has been replaced since (its `version`). */
data class InstallOrigin(
    val route: Route, val master: String? = null,
    /** The language asked of GOG for this copy (a GameLanguage code), when one was; the library
     *  keeps what the copy turned out to be (Library.language). */
    val language: String? = null,
) {
    enum class Route(val raw: String) { PrivateCollection("private"), Gog("gog"), Free("free"), Files("files") }

    fun encode(): JSONObject = JSONObject().apply { put("route", route.raw); master?.let { put("master", it) }; language?.let { put("language", it) } }

    companion object {
        fun decode(o: JSONObject): InstallOrigin? =
            Route.entries.firstOrNull { it.raw == o.str("route") }?.let { InstallOrigin(it, o.str("master"), o.str("language")) }
    }
}
