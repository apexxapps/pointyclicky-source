// Android: models/Languages.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import Foundation

/// The languages a game can be played in: the one table for the app
/// (docs/LANGUAGES.md). Its twin is the hint server's LANGUAGES
/// (server/api/src/language.ts): a code added here is added there, or
/// NudgeAI answers that game in English.
///
/// A language's code is ScummVM's own (common/language.cpp: "de", "fr",
/// "br"), so it is what a start is given (`--language=de`), what detection
/// says about a copy, what the library keeps and what NudgeAI is told. Names
/// are in the language itself, as a player looks for theirs. The app's own
/// words stay English.
struct GameLanguage: Hashable, Sendable {
    let code: String
    /// In its own language: "Deutsch".
    let name: String
    /// ScummVM's own name for it ("German"): a detected copy's options list the languages it
    /// can be played in as "lang_German" (what ScummVM's launcher offers for that copy).
    let scummvm: String
    /// How GOG says it, lowercased: an installer's `language` ("de"), a
    /// build's depot ("de-de"; generation 1 spells it out: "german").
    let gog: [String]
    /// How a file path says it: a folder ("german", "deutch": GOG's own
    /// spelling in Simon's legacy zip) or GOG's tag ("deDE").
    let paths: [String]

    /// English first (the default everywhere), then by how many of the supported games have them.
    static let all: [GameLanguage] = [
        GameLanguage(code: "en", name: "English", scummvm: "English", gog: ["en", "en-us", "english"], paths: ["english", "en", "enus", "en-us"]),
        GameLanguage(code: "de", name: "Deutsch", scummvm: "German", gog: ["de", "de-de", "german"], paths: ["german", "deutsch", "deutch", "de", "dede", "de-de"]),
        GameLanguage(code: "fr", name: "Français", scummvm: "French", gog: ["fr", "fr-fr", "french"], paths: ["french", "francais", "fr", "frfr", "fr-fr"]),
        GameLanguage(code: "it", name: "Italiano", scummvm: "Italian", gog: ["it", "it-it", "italian"], paths: ["italian", "italiano", "it", "itit", "it-it"]),
        GameLanguage(code: "es", name: "Español", scummvm: "Spanish", gog: ["es", "es-es", "spanish"], paths: ["spanish", "espanol", "es", "eses", "es-es"]),
        GameLanguage(code: "pl", name: "Polski", scummvm: "Polish", gog: ["pl", "pl-pl", "polish"], paths: ["polish", "polski", "pl", "plpl", "pl-pl"]),
        GameLanguage(code: "br", name: "Português (Brasil)", scummvm: "Portuguese (Brazil)", gog: ["br", "pt-br", "portuguese"], paths: ["portuguese", "br", "ptbr", "pt-br"]),
        GameLanguage(code: "sv", name: "Svenska", scummvm: "Swedish", gog: ["sv", "sv-se", "swedish"], paths: ["swedish", "svenska", "sv", "svse", "sv-se"]),
        GameLanguage(code: "ru", name: "Русский", scummvm: "Russian", gog: ["ru", "ru-ru", "russian"], paths: ["russian", "ru", "ruru", "ru-ru"]),
        GameLanguage(code: "cs", name: "Čeština", scummvm: "Czech", gog: ["cz", "cs", "cs-cz", "czech"], paths: ["czech", "cz", "cs", "cscz", "cs-cz"]),
    ]

    static let english = all[0]
    private static let byCode = Dictionary(uniqueKeysWithValues: all.map { ($0.code, $0) })

    /// By our code; ScummVM's two Englishes ("gb", "us") are English.
    static func of(_ code: String?) -> GameLanguage? {
        guard let c = code?.lowercased(), !c.isEmpty else { return nil }
        return byCode[c] ?? (c == "gb" || c == "us" ? english : nil)
    }

    /// By GOG's word for it ("de", "de-DE", "German"); nil for one we don't offer and for "*" / "Neutral".
    static func gog(_ word: String) -> GameLanguage? {
        let w = word.lowercased()
        return all.first { $0.gog.contains(w) }
    }

    /// A depot's or installer's languages are for every language ("*", "Neutral").
    static func everyone(_ words: [String]) -> Bool {
        words.contains { ["*", "neutral"].contains($0.lowercased()) }
    }

    /// GOG's words include this language.
    func among(_ words: [String]) -> Bool { words.contains { gog.contains($0.lowercased()) } }

    /// An installer's own word for a language (lower case) is this one: GOG's word for it
    /// ("english", "en"), or a locale of its code ("en-us", "en_gb").
    func says(_ word: String) -> Bool { gog.contains(word) || word.hasPrefix(code + "-") || word.hasPrefix(code + "_") }

    /// A path says it's this language's: a folder named for it, or GOG's tag in the file's name
    /// ("english/…", "…_enUS_…", "…_deDE_classic…").
    func named(in path: String) -> Bool {
        let p = path.lowercased()
        if p.split(separator: "/").dropLast().contains(where: { paths.contains(String($0)) }) { return true }
        let file = p.split(separator: "/").last.map(String.init) ?? p
        let words = file.split(whereSeparator: { !$0.isLetter && $0 != "-" }).map(String.init)
        // Two letters in a file's name are a language only as "_en_" (GOG's own); "it" and "es" are words too.
        return words.contains { ($0.count > 2 || $0 == "en") && paths.contains($0) }
    }

    /// Codes in the table's order, each once: a set of languages as a list to show.
    static func ordered(_ codes: some Sequence<String>) -> [GameLanguage] {
        let have = Set(codes.compactMap { of($0)?.code })
        return all.filter { have.contains($0.code) }
    }

    /// The languages a copy can be played in, as ScummVM tells them: the language of each of
    /// its answers for the game (Kyrandia 2's one CD is three answers, one a language) and the
    /// languages an answer's options list (Beneath a Steel Sky's one answer lists eight). The
    /// rule is ScummVM's launcher's: what it would offer for this copy, and no more.
    ///
    /// As ScummVM's own codes, in its order, each language once: "gb" and "us" are kept as
    /// they are, because a start must name the copy's own (its detection matches codes
    /// exactly: "en" finds no "gb" copy). Languages outside the table are left out.
    static func playable(_ copies: [DetectedCopy]) -> [String] {
        var codes: [String] = []
        func add(_ code: String) {
            guard let l = of(code), !codes.contains(where: { of($0) == l }) else { return }
            codes.append(code.lowercased())
        }
        for copy in copies {
            add(copy.language)
            // "lang_English (GB) lang_German lang_Portuguese (Brazil)": names may have a bracket after a space.
            for part in copy.options.components(separatedBy: "lang_").dropFirst() {
                let words = part.split(separator: " ", omittingEmptySubsequences: true).map(String.init)
                guard let first = words.first else { continue }
                let name = words.count > 1 && words[1].hasPrefix("(") ? first + " " + words[1] : first
                if let code = scummvmCodes[name] { add(code) }
            }
        }
        return codes
    }
    /// ScummVM's name for a language -> its code, with its two Englishes.
    private static let scummvmCodes: [String: String] = Dictionary(uniqueKeysWithValues: all.map { ($0.scummvm, $0.code) })
        .merging(["English (GB)": "gb", "English (US)": "us"]) { a, _ in a }

    /// A game's own words, made readable for NudgeAI: the bridge hands a game's 8-bit text
    /// over as Latin-1, and a DOS game's accented letters sit where Latin-1 has only control
    /// codes (German Sam & Max's "erz\u{84}hlst" is "erzählst"). Those 32 codes are read as
    /// the DOS code page's letters; everything else is left as it came (the letters the two
    /// pages put elsewhere, Spanish's among them, can't be told apart from here).
    static func readable(_ text: String) -> String {
        guard text.unicodeScalars.contains(where: { (0x80...0x9F).contains($0.value) }) else { return text }
        return String(String.UnicodeScalarView(text.unicodeScalars.map { s in
            (0x80...0x9F).contains(s.value) ? dos[Int(s.value) - 0x80] : s
        }))
    }
    /// Code page 850, 0x80 to 0x9F.
    private static let dos = Array("ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜø£Ø×ƒ".unicodeScalars)

    // MARK: The preferred game language (Setup)

    private static let preferredKey = "gameLanguage"
    /// Setup's "Game language": the language a game comes in from GOG, where GOG
    /// has that game in it, and the one a copy that holds it plays in (Library.language).
    /// The device's language until the player sets another (`device`), and set nowhere but
    /// there (GOGAccount.preferred, which the screens watch): a language chosen for one
    /// game is that game's alone.
    static var preferred: GameLanguage {
        get { of(UserDefaults.standard.string(forKey: preferredKey)) ?? device(Locale.preferredLanguages) }
        set { UserDefaults.standard.set(newValue.code, forKey: preferredKey) }
    }

    /// The preference before the player sets one: the device's first language where the table
    /// has it, else English (26 Dec 2026; it started at English until then). Brazilian
    /// Portuguese is the table's only Portuguese, so only a Brazilian device's Portuguese is it.
    static func device(_ identifiers: [String]) -> GameLanguage {
        guard let first = identifiers.first else { return english }
        let locale = Locale(identifier: first)
        guard let code = locale.language.languageCode?.identifier.lowercased() else { return english }
        if code == "pt" { return locale.region?.identifier == "BR" ? of("br")! : english }
        return code == "br" ? english : of(code) ?? english
    }

    /// Of the languages GOG has a game in, the one it comes in when none was chosen for it:
    /// the preferred one where the game has it, else English, else the first there is.
    static func first(among offered: [GameLanguage], preferred: GameLanguage) -> GameLanguage {
        offered.first { $0 == preferred } ?? offered.first { $0 == english } ?? offered.first ?? english
    }
}

/// Why the copy here can't be played in the preferred language, said under Your version
/// (docs/LANGUAGES.md, "A language the copy hasn't"). Read from GOG's own answers as the app
/// has them (GOGAccount: its copies, `languages`; what its shop lists, `listed`), never from a
/// table of ours. Nothing to say when English is preferred or the copy can be played in it.
enum LanguageLack: Equatable {
    /// GOG has the game in it as a copy of its own.
    case gogHasCopy
    /// GOG lists it, but has no copy in it that we play (Monkey Island 2: the Special Edition is what's listed).
    case notTheVersionWePlay
    /// GOG lists the game in English only.
    case englishOnlyOnGOG
    /// GOG lists other languages, and not this one.
    case notOnGOGInIt
    /// The game isn't on GOG.
    case notOnGOG
    /// GOG hasn't answered (offline, or not yet): the copy alone is said.
    case copyOnly

    /// `copies`: the languages GOG has the game in as copies of their own, nil until GOG has
    /// said (an empty list: one copy); `listed`: what GOG's shop lists, nil until it has said.
    static func of(preferred: GameLanguage, playable: Bool, onGOG: Bool, copies: [GameLanguage]?, listed: [GameLanguage]?) -> LanguageLack? {
        guard preferred != .english, !playable else { return nil }
        guard onGOG else { return .notOnGOG }
        guard let copies else { return .copyOnly }
        if copies.contains(preferred) { return .gogHasCopy }
        guard let listed, !listed.isEmpty else { return .copyOnly }
        if listed.contains(preferred) { return .notTheVersionWePlay }
        return listed == [.english] ? .englishOnlyOnGOG : .notOnGOGInIt
    }
}
