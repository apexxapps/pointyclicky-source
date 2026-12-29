// Twin: Languages.swift
package app.apexx.pointyclicky.models

import app.apexx.pointyclicky.services.Prefs

/** The languages a game can be played in: the one table for the app (docs/LANGUAGES.md). Its
 *  twin is the hint server's LANGUAGES (server/api/src/language.ts): a code added here is added
 *  there, or NudgeAI answers that game in English.
 *
 *  A language's code is ScummVM's own (common/language.cpp: "de", "fr", "br"), so it is what a
 *  start is given (`--language=de`), what detection says about a copy, what the library keeps and
 *  what NudgeAI is told. Names are in the language itself, as a player looks for theirs. The
 *  app's own words stay English. */
data class GameLanguage(
    val code: String,
    /** In its own language: "Deutsch". */
    val name: String,
    /** ScummVM's own name for it ("German"): a detected copy's options list the languages it can
     *  be played in as "lang_German" (what ScummVM's launcher offers for that copy). */
    val scummvm: String,
    /** How GOG says it, lowercased: an installer's `language` ("de"), a build's depot ("de-de";
     *  generation 1 spells it out: "german"). */
    val gog: List<String>,
    /** How a file path says it: a folder ("german", "deutch": GOG's own spelling in Simon's
     *  legacy zip) or GOG's tag ("deDE"). */
    val paths: List<String>,
) {
    /** GOG's words include this language. */
    fun among(words: List<String>): Boolean = words.any { it.lowercase() in gog }

    /** An installer's own word for a language (lower case) is this one: GOG's word for it
     *  ("english", "en"), or a locale of its code ("en-us", "en_gb"). */
    fun says(word: String): Boolean = word in gog || word.startsWith("$code-") || word.startsWith("${code}_")

    /** A path says it's this language's: a folder named for it, or GOG's tag in the file's name
     *  ("english/…", "…_enUS_…", "…_deDE_classic…"). */
    fun named(path: String): Boolean {
        val parts = path.lowercase().split("/").filter { it.isNotEmpty() }
        if (parts.dropLast(1).any { it in paths }) return true
        val file = parts.lastOrNull() ?: return false
        val words = ArrayList<String>(); val word = StringBuilder()
        for (c in file) {
            if (c.isLetter() || c == '-') word.append(c) else if (word.isNotEmpty()) { words += word.toString(); word.clear() }
        }
        if (word.isNotEmpty()) words += word.toString()
        // Two letters in a file's name are a language only as "_en_" (GOG's own); "it" and "es" are words too.
        return words.any { (it.length > 2 || it == "en") && it in paths }
    }

    companion object {
        /** English first (the default everywhere), then by how many of the supported games have them. */
        val all: List<GameLanguage> = listOf(
            GameLanguage("en", "English", "English", listOf("en", "en-us", "english"), listOf("english", "en", "enus", "en-us")),
            GameLanguage("de", "Deutsch", "German", listOf("de", "de-de", "german"), listOf("german", "deutsch", "deutch", "de", "dede", "de-de")),
            GameLanguage("fr", "Français", "French", listOf("fr", "fr-fr", "french"), listOf("french", "francais", "fr", "frfr", "fr-fr")),
            GameLanguage("it", "Italiano", "Italian", listOf("it", "it-it", "italian"), listOf("italian", "italiano", "it", "itit", "it-it")),
            GameLanguage("es", "Español", "Spanish", listOf("es", "es-es", "spanish"), listOf("spanish", "espanol", "es", "eses", "es-es")),
            GameLanguage("pl", "Polski", "Polish", listOf("pl", "pl-pl", "polish"), listOf("polish", "polski", "pl", "plpl", "pl-pl")),
            GameLanguage("br", "Português (Brasil)", "Portuguese (Brazil)", listOf("br", "pt-br", "portuguese"), listOf("portuguese", "br", "ptbr", "pt-br")),
            GameLanguage("sv", "Svenska", "Swedish", listOf("sv", "sv-se", "swedish"), listOf("swedish", "svenska", "sv", "svse", "sv-se")),
            GameLanguage("ru", "Русский", "Russian", listOf("ru", "ru-ru", "russian"), listOf("russian", "ru", "ruru", "ru-ru")),
            GameLanguage("cs", "Čeština", "Czech", listOf("cz", "cs", "cs-cz", "czech"), listOf("czech", "cz", "cs", "cscz", "cs-cz")),
        )

        val english = all[0]
        private val byCode = all.associateBy { it.code }

        /** By our code; ScummVM's two Englishes ("gb", "us") are English. */
        fun of(code: String?): GameLanguage? {
            val c = code?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return byCode[c] ?: if (c == "gb" || c == "us") english else null
        }

        /** By GOG's word for it ("de", "de-DE", "German"); null for one we don't offer and for "*" / "Neutral". */
        fun gog(word: String): GameLanguage? { val w = word.lowercase(); return all.firstOrNull { w in it.gog } }

        /** A depot's or installer's languages are for every language ("*", "Neutral"). */
        fun everyone(words: List<String>): Boolean = words.any { it.lowercase() in listOf("*", "neutral") }

        /** Codes in the table's order, each once: a set of languages as a list to show. */
        fun ordered(codes: Iterable<String>): List<GameLanguage> {
            val have = codes.mapNotNull { of(it)?.code }.toSet()
            return all.filter { it.code in have }
        }

        /** The languages a copy can be played in, as ScummVM tells them: the language of each of
         *  its answers for the game (Kyrandia 2's one CD is three answers, one a language) and the
         *  languages an answer's options list (Beneath a Steel Sky's one answer lists eight). The
         *  rule is ScummVM's launcher's: what it would offer for this copy, and no more.
         *
         *  As ScummVM's own codes, in its order, each language once: "gb" and "us" are kept as
         *  they are, because a start must name the copy's own (its detection matches codes
         *  exactly: "en" finds no "gb" copy). Languages outside the table are left out. */
        fun playable(copies: List<DetectedCopy>): List<String> {
            val codes = ArrayList<String>()
            fun add(code: String) {
                val l = of(code) ?: return
                if (codes.any { of(it) == l }) return
                codes += code.lowercase()
            }
            for (copy in copies) {
                add(copy.language)
                // "lang_English (GB) lang_German lang_Portuguese (Brazil)": names may have a bracket after a space.
                for (part in copy.options.split("lang_").drop(1)) {
                    val words = part.split(" ").filter { it.isNotEmpty() }
                    val first = words.firstOrNull() ?: continue
                    val name = if (words.size > 1 && words[1].startsWith("(")) first + " " + words[1] else first
                    scummvmCodes[name]?.let(::add)
                }
            }
            return codes
        }
        /** ScummVM's name for a language -> its code, with its two Englishes. */
        private val scummvmCodes: Map<String, String> = mapOf("English (GB)" to "gb", "English (US)" to "us") + all.associate { it.scummvm to it.code }

        /** A game's own words, made readable for NudgeAI: the bridge hands a game's 8-bit text
         *  over as Latin-1, and a DOS game's accented letters sit where Latin-1 has only control
         *  codes (German Sam & Max's "erz\u0084hlst" is "erzählst"). Those 32 codes are read as
         *  the DOS code page's letters; everything else is left as it came (the letters the two
         *  pages put elsewhere, Spanish's among them, can't be told apart from here). */
        fun readable(text: String): String {
            if (text.none { it.code in 0x80..0x9F }) return text
            return buildString(text.length) { for (c in text) append(if (c.code in 0x80..0x9F) DOS[c.code - 0x80] else c) }
        }
        /** Code page 850, 0x80 to 0x9F. */
        private const val DOS = "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜø£Ø×ƒ"

        // MARK: The preferred game language (Setup)

        private const val PREFERRED_KEY = "gameLanguage"
        /** Setup's "Game language": the language a game comes in from GOG, where GOG has
         *  that game in it, and the one a copy that holds it plays in (Library.language). The
         *  device's language until the player sets another (`device`), and set nowhere but there
         *  (GOGAccount.preferred, which the screens watch): a language chosen for one game is that
         *  game's alone. */
        var preferred: GameLanguage
            get() = of(Prefs.string(PREFERRED_KEY)) ?: device(deviceTags())
            set(value) = Prefs.set(PREFERRED_KEY, value.code)

        /** The phone's languages, first first, as BCP 47 tags (none in a JVM test, which has no phone). */
        internal fun deviceTags(): List<String> {
            // Typed nullable on purpose: the platform promises a list, but a JVM test's stub answers null
            // (isReturnDefaultValues), and a bare `?.` on the promise is a compiler warning.
            val list: android.os.LocaleList? = android.os.LocaleList.getDefault()
            return list?.toLanguageTags()?.split(",") ?: emptyList()
        }

        /** The preference before the player sets one: the device's first language where the table
         *  has it, else English (26 Dec 2026; it started at English until then). Brazilian
         *  Portuguese is the table's only Portuguese, so only a Brazilian device's Portuguese is it.
         *  `tags`: the phone's languages as BCP 47 tags, first first. Pure, for JUnit. */
        fun device(tags: List<String>): GameLanguage {
            val first = tags.firstOrNull()?.takeIf { it.isNotBlank() } ?: return english
            val locale = java.util.Locale.forLanguageTag(first)
            val code = locale.language.lowercase().takeIf { it.isNotEmpty() } ?: return english
            if (code == "pt") return if (locale.country == "BR") of("br")!! else english
            return if (code == "br") english else of(code) ?: english
        }

        /** Of the languages GOG has a game in, the one it comes in when none was chosen for it:
         *  the preferred one where the game has it, else English, else the first there is. */
        fun first(offered: List<GameLanguage>, preferred: GameLanguage): GameLanguage =
            offered.firstOrNull { it == preferred } ?: offered.firstOrNull { it == english } ?: offered.firstOrNull() ?: english
    }
}

/** Why the copy here can't be played in the preferred language, said under Your version
 *  (docs/LANGUAGES.md, "A language the copy hasn't"). Read from GOG's own answers as the app
 *  has them (GOGAccount: its copies, `languages`; what its shop lists, `listed`), never from a
 *  table of ours. Nothing to say when English is preferred or the copy can be played in it. */
enum class LanguageLack {
    /** GOG has the game in it as a copy of its own. */
    GogHasCopy,
    /** GOG lists it, but has no copy in it that we play (Monkey Island 2: the Special Edition is what's listed). */
    NotTheVersionWePlay,
    /** GOG lists the game in English only. */
    EnglishOnlyOnGOG,
    /** GOG lists other languages, and not this one. */
    NotOnGOGInIt,
    /** The game isn't on GOG. */
    NotOnGOG,
    /** GOG hasn't answered (offline, or not yet): the copy alone is said. */
    CopyOnly;

    companion object {
        /** `copies`: the languages GOG has the game in as copies of their own, null until GOG has
         *  said (an empty list: one copy); `listed`: what GOG's shop lists, null until it has said. */
        fun of(preferred: GameLanguage, playable: Boolean, onGOG: Boolean, copies: List<GameLanguage>?, listed: List<GameLanguage>?): LanguageLack? {
            if (preferred == GameLanguage.english || playable) return null
            if (!onGOG) return NotOnGOG
            copies ?: return CopyOnly
            if (preferred in copies) return GogHasCopy
            if (listed.isNullOrEmpty()) return CopyOnly
            if (preferred in listed) return NotTheVersionWePlay
            return if (listed == listOf(GameLanguage.english)) EnglishOnlyOnGOG else NotOnGOGInIt
        }
    }
}
