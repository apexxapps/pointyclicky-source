// Android: the JUnit DiscImageTest.kt (android/app/src/test/java/app/apexx/pointyclicky/)
#if DEBUG
import Foundation

/// `-disc-test` (and `-sync-test`, beside the save sync's cases): the disc
/// image reader on images made here, in a scratch folder. A small ISO 9660
/// writer (`Disc`) lays out the same tree three ways (ISO 9660's own names,
/// Joliet, Rock Ridge), `raw` wraps its sectors as a .bin's (Mode 1, Mode 2
/// Form 1 and 2, with or without the sync, with subchannels), and the cases
/// run the sector sums, the cue sheets, the telling of one kind of file from
/// another, the directory reading and the writing out. Writes
/// Documents/disc-test.txt, ending "ALL PASS" or what failed.
/// (tools/discs/mkdisc.py is the same wrapping for real games, on the Mac.)
enum DiscImageTest {
    static func run() {
        let fm = FileManager.default
        let base = fm.temporaryDirectory.appendingPathComponent("disc-test-\(UUID().uuidString)")
        try? fm.createDirectory(at: base, withIntermediateDirectories: true)
        var log: [String] = [], failures = 0
        func check(_ what: String, _ ok: Bool) { log.append("\(ok ? "PASS" : "FAIL") \(what)"); if !ok { failures += 1 } }
        func put(_ name: String, _ data: Data) -> URL {
            let u = base.appendingPathComponent(name)
            try? fm.createDirectory(at: u.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? data.write(to: u)
            return u
        }
        func bytes(_ n: Int, _ seed: Int) -> Data { Data((0..<n).map { UInt8(truncatingIfNeeded: $0 &* 31 &+ seed &* 7 &+ ($0 >> 8)) }) }
        /// Everything under a folder: relative path to contents.
        func tree(_ root: URL) -> [String: Data] {
            var out: [String: Data] = [:]
            let prefix = root.standardizedFileURL.path + "/"
            guard let e = fm.enumerator(at: root, includingPropertiesForKeys: [.isDirectoryKey]) else { return out }
            for case let u as URL in e where (try? u.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) != true {
                out[String(u.standardizedFileURL.path.dropFirst(prefix.count))] = try? Data(contentsOf: u)
            }
            return out
        }
        var outs = 0
        /// Opens an image and writes it out: the files, the audio tracks, what it said of the music, or the error.
        func open(_ url: URL, parts: [URL] = []) -> (files: [String: Data], audio: [String: Data], music: DiscImage.Music?, error: DiscImage.DiscError?) {
            outs += 1
            let out = base.appendingPathComponent("out\(outs)"), audio = base.appendingPathComponent("audio\(outs)")
            do {
                let disc = try DiscImage(url: url, parts: parts)
                try disc.extract(to: out, audio: audio)
                return (tree(out), tree(audio), disc.music, nil)
            } catch {
                return (tree(out), tree(audio), nil, error as? DiscImage.DiscError ?? .damaged)
            }
        }

        // 1. The sums.
        check("a cue's times are sectors, 75 a second", DiscImage.Cue.frames("00:02:00") == 150 && DiscImage.Cue.frames("02:30:15") == 11_265
              && DiscImage.Cue.frames("01:60:00") == nil && DiscImage.Cue.frames("1:2") == nil)
        check("a track's sector size by its mode", DiscImage.Cue.stride("MODE1/2352") == 2352 && DiscImage.Cue.stride("MODE2/2352") == 2352 && DiscImage.Cue.stride("AUDIO") == 2352
              && DiscImage.Cue.stride("MODE1/2048") == 2048 && DiscImage.Cue.stride("MODE2/2336") == 2336 && DiscImage.Cue.stride("MODE3/1") == nil)
        let one = bytes(2048, 1)
        func offset(_ sector: Data, _ stride: Int) -> Int? { try? DiscImage.userOffset(in: sector, stride: stride) }
        check("the user data starts after the header: 16 in Mode 1, 24 in Mode 2, 8 without the sync",
              offset(Disc.raw(one, mode: 1), 2352) == 16 && offset(Disc.raw(one, mode: 2), 2352) == 24
              && offset(Disc.raw(one, mode: 2, stride: 2336), 2336) == 8 && offset(one, 2048) == 0 && offset(Disc.raw(one, mode: 1, stride: 2448), 2448) == 16)
        var broken = Disc.raw(one, mode: 1); broken[3] = 0
        var modeless = Disc.raw(one, mode: 1); modeless[15] = 7
        check("a sector without its sync, or of no mode, is damage", offset(broken, 2352) == nil && offset(modeless, 2352) == nil)
        let header = DiscImage.wavHeader(samples: 2352 * 10)
        check("a WAV header for CD audio", header.count == 44 && header.prefix(4) == Data("RIFF".utf8) && header.u32(4) == 36 + 23_520
              && header.u16(22) == 2 && header.u32(24) == 44_100 && header.u16(34) == 16 && header.u32(40) == 23_520)

        // 2. Cue sheets.
        let sheet = """
        REM made by a ripper
        FILE "My Game (Disc 1).bin" BINARY
          TRACK 01 MODE1/2352
            INDEX 01 00:00:00
          TRACK 02 AUDIO
            PREGAP 00:02:00
            INDEX 00 00:10:00
            INDEX 01 00:12:00
          TRACK 03 AUDIO
            INDEX 01 00:20:00
        """
        let parsed = DiscImage.Cue.parse(sheet)
        check("a cue sheet: one file, three tracks, their indexes", parsed.count == 1 && parsed[0].file == "My Game (Disc 1).bin" && parsed[0].type == "BINARY"
              && parsed[0].tracks.map(\.number) == [1, 2, 3] && parsed[0].tracks.map(\.mode) == ["MODE1/2352", "AUDIO", "AUDIO"]
              && parsed[0].tracks[1].index0 == 750 && parsed[0].tracks[1].index1 == 900 && parsed[0].tracks[2].index0 == nil && parsed[0].tracks[2].index1 == 1500)
        let several = DiscImage.Cue.parse("\u{FEFF}FILE \"C:\\\\rips\\\\game (Track 1).bin\" BINARY\r\n TRACK 01 MODE2/2352\r\n  INDEX 01 00:00:00\r\nFILE \"game (Track 2).bin\" MOTOROLA\r\n TRACK 02 AUDIO\r\n  INDEX 00 00:00:00\r\n  INDEX 01 00:02:00\r\nFILE track03.wav WAVE\r\n TRACK 03 AUDIO\r\n  INDEX 01 00:00:00\r\n")
        check("a cue sheet: a file a track, Windows line ends and paths, an unquoted name", several.count == 3 && DiscImage.Cue.bare(several[0].file) == "game (Track 1).bin"
              && several[1].type == "MOTOROLA" && several[1].tracks[0].index1 == 150 && several[2].file == "track03.wav" && several[2].type == "WAVE")
        check("text that is no cue sheet", DiscImage.Cue.parse("Dear diary,\nFILE cabinets are dull.\n").isEmpty)

        // 3. A disc, written three ways, read back.
        let deep = "A/B/C/D/E/F/G/H/DEEP.DAT"
        var disc = Disc()
        disc.add("DW.SCN", bytes(5000, 2))
        disc.add("INDEX", bytes(300, 3))                       // no extension: "INDEX.;1" on the disc
        disc.add("EMPTY.DAT", Data())
        disc.add("DISCWLD/ENGLISH.TXT", bytes(4096, 4), long: "Discworld Files/English Text.txt")
        disc.add(deep, bytes(2049, 5))
        for i in 0..<70 { disc.add("MANY/F\(i).BIN", bytes(10 + i, 6 + i)) }      // a folder of more than one sector
        let wanted: [String: Data] = Dictionary(uniqueKeysWithValues: disc.files.map { ($0.path, $0.data) })
        let plain = disc.image(.plain)
        let iso = put("plain.iso", plain)
        var got = open(iso)
        check("ISO 9660's own names: the version and the last dot go, folders eight deep, a folder over a sector, an empty file",
              got.error == nil && got.files == wanted && got.music == DiscImage.Music.none && got.audio.isEmpty)
        got = open(put("joliet.iso", disc.image(.joliet)))
        var long = wanted
        long["Discworld Files/English Text.txt"] = long.removeValue(forKey: "DISCWLD/ENGLISH.TXT")
        check("Joliet's long names win where the disc has them", got.error == nil && got.files == long)
        got = open(put("ridge.iso", disc.image(.rockRidge)))
        check("Rock Ridge's names, one of them carried on in another sector", got.error == nil && got.files == long)

        // 4. Raw sectors, with and without a sheet.
        let audio2 = bytes(2352 * 40, 50), audio3 = bytes(2352 * 25, 60)
        let mode1 = Disc.raw(plain, mode: 1)
        let bin = put("game.bin", mode1 + Data(count: 2352 * 150) + audio2 + audio3)
        let sectors = plain.count / 2048
        func msf(_ f: Int) -> String { String(format: "%02d:%02d:%02d", f / 4500, f / 75 % 60, f % 75) }
        let cue = put("game.cue", Data("""
        FILE "game.bin" BINARY
          TRACK 01 MODE1/2352
            INDEX 01 00:00:00
          TRACK 02 AUDIO
            INDEX 00 \(msf(sectors))
            INDEX 01 \(msf(sectors + 150))
          TRACK 03 AUDIO
            INDEX 01 \(msf(sectors + 190))
        """.utf8))
        got = open(cue, parts: [bin])
        check("a .bin and .cue, Mode 1: the files, and the audio tracks as track1 and track2 (the data track isn't counted)",
              got.error == nil && got.files == wanted && got.music == .tracks && Set(got.audio.keys) == ["track1.wav", "track2.wav"]
              && got.audio["track1.wav"] == DiscImage.wavHeader(samples: audio2.count) + audio2
              && got.audio["track2.wav"] == DiscImage.wavHeader(samples: audio3.count) + audio3)
        got = open(bin)
        check("the .bin alone finds its sheet beside it", got.error == nil && got.music == .tracks && got.audio.count == 2)
        let lone = put("alone/game.bin", mode1 + Data(count: 2352 * 150) + audio2 + Data(count: 2352 * 400))
        got = open(lone)
        check("a .bin with no sheet: the data track by its sync, and a word that there is more it can't tell apart",
              got.error == nil && got.files == wanted && got.music == .needsCue && got.audio.isEmpty)
        got = open(put("alone/data.bin", mode1))
        check("a .bin of one data track has no music to miss", got.error == nil && got.files == wanted && got.music == DiscImage.Music.none)
        got = open(put("mode2.img", Disc.raw(plain, mode: 2)))
        check("Mode 2 Form 1 (.img)", got.error == nil && got.files == wanted)
        got = open(put("short.mdf", Disc.raw(plain, mode: 2, stride: 2336)))
        check("Mode 2 without the sync, 2336 bytes a sector (.mdf)", got.error == nil && got.files == wanted)
        got = open(put("sub.mdf", Disc.raw(plain, mode: 1, stride: 2448)))
        check("sectors with their subchannels, 2448 bytes", got.error == nil && got.files == wanted)

        // A file a track, the audio high byte first in one and a sound file in another.
        var swapped = audio2
        swapped.withUnsafeMutableBytes { b in var i = 0; while i + 1 < b.count { b.swapAt(i, i + 1); i += 2 } }
        let t1 = put("multi/game (Track 1).bin", Disc.raw(plain, mode: 2))
        let t2 = put("multi/game (Track 2).bin", Data(count: 2352 * 150) + swapped)
        let t3 = put("multi/Track03.ogg", bytes(999, 70))
        let multi = put("multi/game.cue", Data("FILE \"C:\\\\rips\\\\game (Track 1).bin\" BINARY\r\n TRACK 01 MODE2/2352\r\n  INDEX 01 00:00:00\r\nFILE \"game (Track 2).bin\" MOTOROLA\r\n TRACK 02 AUDIO\r\n  INDEX 00 00:00:00\r\n  INDEX 01 00:02:00\r\nFILE \"track03.ogg\" MP3\r\n TRACK 03 AUDIO\r\n  INDEX 01 00:00:00\r\n".utf8))
        got = open(multi, parts: [t1, t2, t3])
        check("a sheet naming a file a track: the gap before a track left out, samples turned the right way round, a sound file kept as it is",
              got.error == nil && got.files == wanted && got.audio["track1.wav"] == DiscImage.wavHeader(samples: audio2.count) + audio2 && got.audio["track2.ogg"] == bytes(999, 70))
        check("a sheet's files are found by their names", Set(DiscImage.companions(of: multi, among: [t1, t2, t3, bin, multi]).map(\.lastPathComponent)) == ["game (Track 1).bin", "game (Track 2).bin", "Track03.ogg"])
        try? fm.removeItem(at: t2)
        got = open(multi, parts: [t1, t3])
        check("a sheet without one of its files says which, and writes nothing", got.error == .missingFile("game (Track 2).bin") && got.files.isEmpty && got.audio.isEmpty)
        // Cooked data and audio in one file: each track starts where the one before ended.
        let mixed = put("mixed/disc.bin", plain + audio3)
        let mixedCue = put("mixed/disc.cue", Data("FILE \"renamed since.bin\" BINARY\n TRACK 01 MODE1/2048\n  INDEX 01 00:00:00\n TRACK 02 AUDIO\n  INDEX 01 \(msf(sectors))\n".utf8))
        got = open(mixedCue, parts: [mixed])
        check("2048-byte data and audio in one file, under a sheet whose file was renamed since", got.error == nil && got.files == wanted && got.audio["track1.wav"]?.dropFirst(44) == audio3)

        // 5. A PlayStation disc: Mode 2, a Form 2 stream among Form 1 files.
        var psx = Disc()
        psx.add("SYSTEM.CNF", bytes(70, 80))
        psx.add("DISCWLD/DW.SCN", bytes(5000, 81))
        psx.add("STR/INTRO.STR", bytes(2048 * 6, 82), form2: true)
        let psxImage = psx.image(.xa)
        let psxRaw = psx.rawXA(psxImage)
        got = open(put("psx.bin", psxRaw.image))
        check("a Form 2 file comes out as whole 2352-byte sectors, the files around it as their data",
              got.error == nil && got.files["SYSTEM.CNF"] == bytes(70, 80) && got.files["DISCWLD/DW.SCN"] == bytes(5000, 81) && got.files["STR/INTRO.STR"] == psxRaw.stream && psxRaw.stream.count == 2352 * 6)

        // 6. Telling one file from another.
        check("what a file is, by its bytes", DiscImage.sniff(iso) == .disc(stride: 2048) && DiscImage.sniff(bin) == .disc(stride: 2352)
              && DiscImage.sniff(base.appendingPathComponent("mode2.img")) == .disc(stride: 2352) && DiscImage.sniff(base.appendingPathComponent("short.mdf")) == .disc(stride: 2336)
              && DiscImage.sniff(base.appendingPathComponent("sub.mdf")) == .disc(stride: 2448) && DiscImage.sniff(cue) == .cue)
        let part = put("setup_game-1.bin", Data("idska32\u{1A}".utf8) + bytes(60_000, 90))
        check("a Windows installer's .bin part is no disc", DiscImage.sniff(part) == .none && open(part).error == .notADisc)
        // An .exe is a row of its own only if its bytes can be an installer (Inno Setup's loader table,
        // here the pre-5.1.5 form: "Inno" at 0x30 pointing at the 4.1.6 magic): a game's own
        // programs (King's Quest VII's SIERRA.EXE) are its files, so its folder is one row.
        var setup = Data("MZ".utf8) + Data(count: 510)
        func u32(_ v: UInt32, at i: Int) { for k in 0..<4 { setup[i + k] = UInt8(truncatingIfNeeded: v >> (8 * UInt32(k))) } }
        setup.replaceSubrange(0x30..<0x34, with: Data("Inno".utf8)); u32(0x100, at: 0x34); u32(~UInt32(0x100), at: 0x38)
        setup.replaceSubrange(0x100..<0x10C, with: Data("rDlPtS07".utf8) + Data([0x87, 0x65, 0x56, 0x78])); u32(0x140, at: 0x100 + 28); u32(0x180, at: 0x100 + 32)
        check("an installer is one by its bytes; a game's own program, an empty .exe aren't; one that can't be read isn't ruled out",
              !InnoSetup.ruledOut(put("setup_game.exe", setup)) && InnoSetup.ruledOut(put("SIERRA.EXE", Data("MZ".utf8) + bytes(4000, 94)))
              && InnoSetup.ruledOut(put("empty.exe", Data())) && !InnoSetup.ruledOut(base.appendingPathComponent("nowhere.exe")))
        // The installer's language rule (InnoSetup.language), the cases a real GOG installer brings.
        if let en = GameLanguage.of("en"), let es = GameLanguage.of("es"), let de = GameLanguage.of("de"),
           let fr = GameLanguage.of("fr"), let it = GameLanguage.of("it") {
            let five: Set = [en, es, de, fr, it]
            check("a one-language GOG installer (shared files marked with all five) gives its own language, whatever was asked",
                  InnoSetup.language(asked: es, marks: [five, five, [es], [es]]).taken == es
                  && InnoSetup.language(asked: en, marks: [five, [es]]).taken == es)
            check("a five-language installer gives the one asked for, else English",
                  InnoSetup.language(asked: de, marks: [five, [en], [es], [de], [fr], [it]]).taken == de
                  && InnoSetup.language(asked: GameLanguage.of("pl") ?? en, marks: [five, [en], [es], [de], [fr], [it]]).taken == en)
            check("files with no language marks take every file", InnoSetup.language(asked: es, marks: [[], []]).taken == nil
                  && InnoSetup.language(asked: es, marks: [five, five]).taken == es)
        } else {
            check("the languages table has English, Spanish, German, French and Italian", false)
        }
        check("CHD and ECM are known by their first bytes and not read", DiscImage.sniff(put("game.chd", Data("MComprHD".utf8) + bytes(500, 91))) == .unread
              && open(put("game.bin.ecm", Data([0x45, 0x43, 0x4D, 0]) + bytes(500, 92))).error == .unread && open(put("x.nrg", bytes(70_000, 93))).error == .unread)
        check("raw sectors with no ISO 9660 in them (a Mac or console disc) are known and not read", open(put("mac.bin", Disc.raw(Data(count: 2048 * 20), mode: 1))).error == .unread)

        // 7. Damage, and names that try to climb out.
        let cut = put("cut.iso", plain.prefix(plain.count - 2048 * 40))
        got = open(cut)
        check("an image cut short fails before anything is written", got.error == .damaged && got.files.isEmpty)
        got = open(put("cut.bin", mode1.prefix(2352 * 20)))
        check("a raw image cut short in its directories fails the same way", got.error == .damaged && got.files.isEmpty)
        var tricky = Disc()
        tricky.add("OK.DAT", bytes(100, 95))
        tricky.add("../UP.DAT", bytes(100, 96))
        tricky.add("/ABS.DAT", bytes(100, 97))
        tricky.add("SUB/..", bytes(100, 98))
        got = open(put("tricky.iso", tricky.image(.joliet)))
        check("names that would land outside the folder are left on the disc", got.error == nil && Set(got.files.keys) == ["OK.DAT"]
              && !fm.fileExists(atPath: base.appendingPathComponent("UP.DAT").path))
        // The root folder given a size no folder has.
        var loop = plain
        loop.replaceSubrange((16 * 2048 + 156 + 10)..<(16 * 2048 + 156 + 14), with: [0, 0, 0, 0x7F])
        check("a folder of an impossible size is damage, not a long wait", open(put("loop.iso", loop)).error == .damaged)
        // A record as long as its name and no longer: the padding byte an even name is owed isn't there.
        var tight = Disc()
        tight.add("AB/X.DAT", bytes(100, 99))
        var tightImage = tight.image(.plain)
        tightImage[20 * 2048 + 68] = 35          // the root's third record (after itself and the one above): the folder AB, written 36 long
        got = open(put("tight.iso", tightImage))
        check("a record with no room for its padding byte is read as it stands", got.error == nil && got.files == ["AB/X.DAT": bytes(100, 99)])

        // 8. A zip around an image, and the installer's choice left as it was.
        check("a zip's image: the sheet first, then its files; notes beside it don't count",
              DiscImage.choice(["Game/game.bin", "Game/game.cue", "Game/readme.txt", "__MACOSX/Game/._game.cue"]) ?? [] == ["Game/game.cue", "Game/game.bin"]
              && DiscImage.choice(["disc.iso"]) ?? [] == ["disc.iso"] && DiscImage.choice(["a.cue", "a.bin", "a (Track 2).wav"])?.count == 3)
        check("a zip of a game's own files is no image, nor is one of two discs", DiscImage.choice(["KQ6/RESOURCE.000", "KQ6/ACTORS/ALEX.BIN"]) == nil
              && DiscImage.choice(["a.iso", "b.iso"]) == nil && DiscImage.choice(["track1.ogg", "track2.ogg"]) == nil && DiscImage.choice([]) == nil)
        check("a zip of a Windows installer and its parts is still an installer", Installer.installerChoice(["setup_x.exe", "setup_x-1.bin"]) ?? [] == ["setup_x.exe", "setup_x-1.bin"])

        // 8b. A game on two discs, picked together (Discworld II from its two CDs as .bin and .cue,
        // 2 Dec 2026): each disc's own ENGLISH.SMP, the scenes on both, a file on one alone.
        check("a disc's number and its set's name, by its name",
              DiscImage.discNumber("Discworld II (Disc 2).cue") == 2 && DiscImage.discNumber("DW2_CD1.iso") == 1 && DiscImage.discNumber("game disk_02.bin") == 2
              && DiscImage.discNumber("Discworld II.cue") == nil && DiscImage.discNumber("track 3.bin") == nil
              && DiscImage.setName("Discworld II (Disc 1).cue") == DiscImage.setName("Discworld II (Disc 2).bin")
              && DiscImage.setName("Discworld II (Disc 1).cue") != DiscImage.setName("Broken Sword (Disc 1).cue"))
        let smp1 = bytes(9000, 71), smp2 = bytes(5000, 72), scene = bytes(3000, 73)
        var cd1 = Disc(), cd2 = Disc()
        cd1.add("DW2/DW2.SCN", scene); cd1.add("DW2/ENGLISH.SMP", smp1); cd1.add("DW2/INTRO.BMV", bytes(700, 74))
        cd2.add("DW2/DW2.SCN", scene); cd2.add("DW2/ENGLISH.SMP", smp2); cd2.add("DW2/CREDITS.BMV", bytes(800, 75))
        var picked: [URL] = []
        for (n, cd) in [(2, cd2), (1, cd1)] {       // picked in any order: disc 2's files first here
            picked.append(put("two/Discworld II (Disc \(n)).bin", Disc.raw(cd.image(.plain), mode: 1)))
            picked.append(put("two/Discworld II (Disc \(n)).cue", Data("FILE \"Discworld II (Disc \(n)).bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n".utf8)))
        }
        let sets = DiscImage.discs(picked)
        check("two discs picked together are two discs, disc 1 first, each cue with its .bin",
              sets.map(\.image.lastPathComponent) == ["Discworld II (Disc 1).cue", "Discworld II (Disc 2).cue"]
              && sets.map { $0.parts.map(\.lastPathComponent) } == [["Discworld II (Disc 1).bin"], ["Discworld II (Disc 2).bin"]]
              && DiscImage.discs([picked[2], picked[3]]).count == 1)
        let read = sets.enumerated().map { i, d in base.appendingPathComponent("two-out/disc\(i + 1)") }
        let merged = base.appendingPathComponent("two-merged")
        do {
            for (d, folder) in zip(sets, read) { try DiscImage(url: d.image, parts: d.parts).extract(to: folder, audio: base.appendingPathComponent("two-audio")) }
            try DiscImage.merge(read, into: merged)
        } catch { check("two discs read and merged without an error (\(error))", false) }
        check("two discs as one folder: what they share once, what differs numbered by disc (ScummVM's names), the rest as it is",
              tree(merged) == ["DW2/DW2.SCN": scene, "DW2/ENGLISH1.SMP": smp1, "DW2/ENGLISH2.SMP": smp2,
                               "DW2/INTRO.BMV": bytes(700, 74), "DW2/CREDITS.BMV": bytes(800, 75)])
        if let dw2 = Catalog.game("dw2") {
            _ = put("one-disc/dw2.scn", scene); _ = put("one-disc/english.smp", smp1)
            _ = put("two-discs/dw2.scn", scene); _ = put("two-discs/english1.smp", smp1); _ = put("two-discs/english2.smp", smp2)
            check("Discworld II from one disc is missing a disc; from both, none",
                  Installer.missingDisc(for: dw2, in: base.appendingPathComponent("one-disc")) == 1
                  && Installer.missingDisc(for: dw2, in: base.appendingPathComponent("two-discs")) == nil)
            // A folder from an install holding disc 1's German file: the one it lacks is named (a player's, 26 Dec 2026).
            _ = put("german-one/dw2.scn", scene); _ = put("german-one/german1.smp", smp1)
            check("Discworld II with disc 1's German file lacks disc 2's GERMAN2.SMP; a copy of one disc names none",
                  Installer.missingDiscFile(for: dw2, in: base.appendingPathComponent("german-one")) == Installer.DiscFile(disc: 2, file: "german2.smp")
                  && Installer.missingDiscFile(for: dw2, in: base.appendingPathComponent("one-disc")) == nil)
        }

        // 9. Which games play the disc's audio tracks, and which files count as having them.
        func copy(_ game: String, _ description: String) -> DetectedCopy { DetectedCopy(["game": game, "description": description]) }
        func plays(_ c: DetectedCopy) -> Bool { Installer.cdAudio[c.game].map { GameEdition.fits($0, c) } ?? false }
        check("the CD and FM Towns copies play the disc's tracks; the Special Edition, a floppy copy and Discworld don't",
              plays(copy("monkey", "The Secret of Monkey Island (CD/DOS/English)")) && plays(copy("loom", "Loom (FM-TOWNS/English)"))
              && plays(copy("gob1", "Gobliiins (CD v1.02/DOS/English (US))")) && plays(copy("kq6", "King's Quest VI: Heir Today, Gone Tomorrow (CD/DOS/English)"))
              && plays(copy("t7g", "The 7th Guest (DOS/English)")) && plays(copy("zak", "Zak McKracken and the Alien Mindbenders (FM-TOWNS/English)"))
              && !plays(copy("monkey", "The Secret of Monkey Island (SE/DOS/English)")) && !plays(copy("monkey", "The Secret of Monkey Island (VGA/DOS/English)"))
              && !plays(copy("dw", "Discworld (CD/DOS/English)")) && !plays(copy("kq6", "King's Quest VI: Heir Today, Gone Tomorrow (DOS/English)")))
        let has = base.appendingPathComponent("has")
        _ = put("has/a/Track01.flac", Data([1])); _ = put("has/b/tracker.wav", Data([1])); _ = put("has/c/CDDA.SOU", Data([1])); _ = put("has/d/track1.txt", Data([1]))
        check("a track by any of ScummVM's names counts, a file that only starts the same way doesn't", Installer.hasTracks(has.appendingPathComponent("a"))
              && !Installer.hasTracks(has.appendingPathComponent("b")) && Installer.hasTracks(has.appendingPathComponent("c")) && !Installer.hasTracks(has.appendingPathComponent("d")))

        // 10. A game kept in more than one of the disc's folders (Discworld's CD, as a player's ISO had
        // it, 12 Dec 2026): the game in DISCWLD\, the timbres its music plays with in DRIVERS\, the
        // installer beside them. Read from the image, the game's folder gathers what it plays from
        // the others (Installer.gather). It starts without them too (tinsel_dw1_timbre_fallback.patch).
        if let dw = Catalog.game("dw") {
            var cd = Disc()
            cd.add("DISCWLD/DW.SCN", bytes(5000, 90)); cd.add("DISCWLD/INDEX", bytes(300, 91)); cd.add("DISCWLD/ENGLISH.SMP", bytes(900, 92))
            cd.add("DISCWLD/MIDI.DAT", bytes(400, 93))
            cd.add("DRIVERS/SAMPLE.AD", bytes(320, 94)); cd.add("DRIVERS/SAMPLE.OPL", bytes(320, 95)); cd.add("DRIVERS/FAT.OPL", bytes(330, 96))
            cd.add("DRIVERS/SBLASTER.MDI", bytes(150, 97)); cd.add("INSTALL.EXE", bytes(200, 98)); cd.add("README.TXT", bytes(100, 99))
            cd.add("EXTRA/MIDI.DAT", bytes(410, 100))                                   // a name the game already has: never brought in
            let staged = base.appendingPathComponent("dw-cd")
            do { try DiscImage(url: put("dw-cd.iso", cd.image(.joliet))).extract(to: staged, audio: base.appendingPathComponent("dw-audio")) }
            catch { check("Discworld's CD read without an error (\(error))", false) }
            let game = staged.appendingPathComponent("DISCWLD")
            Installer.gather(dw, into: game, from: staged)
            check("gathered: the timbres in beside the game (FAT.OPL in drivers/, as the engine looks), nothing else, nothing replaced",
                  tree(game) == ["DW.SCN": bytes(5000, 90), "INDEX": bytes(300, 91), "ENGLISH.SMP": bytes(900, 92), "MIDI.DAT": bytes(400, 93),
                                 "SAMPLE.AD": bytes(320, 94), "SAMPLE.OPL": bytes(320, 95), "DRIVERS/FAT.OPL": bytes(330, 96)])
            // The same disc copied into a folder of its own (a zip of the CD): where the folders part decides the place.
            _ = put("dw-zip/Discworld CD/DISCWLD/DW.SCN", bytes(5000, 90)); _ = put("dw-zip/Discworld CD/DRIVERS/FAT.OPL", bytes(330, 96))
            _ = put("dw-zip/Discworld CD/DRIVERS/SAMPLE.AD", bytes(320, 94))
            let zipped = base.appendingPathComponent("dw-zip/Discworld CD/DISCWLD")
            Installer.gather(dw, into: zipped, from: base.appendingPathComponent("dw-zip"))
            check("a copy of the disc inside a folder gathers the same way",
                  tree(zipped) == ["DW.SCN": bytes(5000, 90), "SAMPLE.AD": bytes(320, 94), "DRIVERS/FAT.OPL": bytes(330, 96)])
        }

        log.append(failures == 0 ? "ALL PASS" : "\(failures) FAILED")
        try? log.joined(separator: "\n").write(to: Paths.documents.appendingPathComponent("disc-test.txt"), atomically: true, encoding: .utf8)
        AppLog.note("disc-test: %@", log.last ?? "-")
        try? fm.removeItem(at: base)
    }

    /// A small disc, laid out as ISO 9660: enough of the format for the reader's cases, no more.
    struct Disc {
        struct Entry { var path: String, long: String, data: Data, form2: Bool }
        enum Names { case plain, joliet, rockRidge, xa }
        var files: [Entry] = []

        /// `path`: as ISO 9660 names it, folders and all. `long`: the name Joliet and Rock Ridge give it.
        mutating func add(_ path: String, _ data: Data, long: String? = nil, form2: Bool = false) {
            files.append(Entry(path: path, long: long ?? path, data: data, form2: form2))
        }

        private static func both32(_ v: Int) -> [UInt8] { (0..<4).map { UInt8(truncatingIfNeeded: v >> (8 * $0)) } + (0..<4).reversed().map { UInt8(truncatingIfNeeded: v >> (8 * $0)) } }

        /// One directory record.
        private static func record(_ name: Data, lba: Int, bytes: Int, directory: Bool, use: Data = Data()) -> Data {
            var d = Data([0, 0])
            d.append(contentsOf: both32(lba)); d.append(contentsOf: both32(bytes))
            d.append(Data(count: 7))
            d.append(contentsOf: [directory ? 2 : 0, 0, 0, 1, 0, 0, 1, UInt8(name.count)])
            d.append(name)
            if name.count % 2 == 0 { d.append(0) }
            d.append(use)
            if d.count % 2 == 1 { d.append(0) }
            d[0] = UInt8(d.count)
            return d
        }

        /// The image: sixteen empty sectors, the volume descriptors, the folders, the files.
        func image(_ names: Names) -> Data {
            // The tree, by the names this layout shows. A file's sectors are the same in each.
            struct Folder { var path: String; var kids: [String] = []; var files: [Int] = []; var lba = 0; var block = Data() }
            func split(_ p: String) -> [String] {
                // A path of tricks is kept as written in its last step ("../UP.DAT" is a file of that name).
                p.hasPrefix("../") || p.hasPrefix("/") || !p.contains("/") ? [p] : p.components(separatedBy: "/")
            }
            let shown = files.map { names == .plain || names == .xa ? $0.path : $0.long }
            var folders: [Folder] = [Folder(path: "")]
            func folder(_ path: String) -> Int {
                if let i = folders.firstIndex(where: { $0.path == path }) { return i }
                let parent = folder(path.contains("/") ? String(path[..<path.lastIndex(of: "/")!]) : "")
                folders.append(Folder(path: path))
                folders[parent].kids.append(path)
                return folders.count - 1
            }
            for (i, p) in shown.enumerated() {
                let steps = split(p)
                folders[folder(steps.dropLast().joined(separator: "/"))].files.append(i)
            }
            func last(_ p: String) -> String { split(p).last ?? p }
            func isoName(_ n: String, file: Bool) -> Data {
                Data((file ? (n.contains(".") ? n : n + ".") + ";1" : n).utf8)
            }
            func jolietName(_ n: String, file: Bool) -> Data {
                var d = Data()
                for u in (file ? n + ";1" : n).utf16 { d.append(UInt8(u >> 8)); d.append(UInt8(u & 0xFF)) }
                return d
            }
            func nm(_ n: String) -> Data { Data("NM".utf8) + Data([UInt8(5 + n.utf8.count), 1, 0]) + Data(n.utf8) }
            // Sectors: 16 the primary descriptor, 17 Joliet's (or the end), 18 the end, 19 Rock Ridge's spare sector, 20 on the folders, then the files.
            let spare = 19
            var fileLBA: [Int] = [], next = 20
            // Two passes: the first sizes the folders, the second writes them with every address known.
            for pass in 0..<2 {
                var at = 20
                for i in folders.indices {
                    var block = Data()
                    func append(_ r: Data) {
                        if block.count / 2048 != (block.count + r.count - 1) / 2048 { block.append(Data(count: 2048 - block.count % 2048)) }
                        block.append(r)
                    }
                    let own = (folders[i].block.count + 2047) / 2048 * 2048
                    append(Disc.record(Data([0]), lba: folders[i].lba, bytes: own, directory: true))
                    append(Disc.record(Data([1]), lba: folders[i].lba, bytes: own, directory: true))
                    for kid in folders[i].kids {
                        let k = folders.firstIndex { $0.path == kid }!
                        let name = last(kid), size = (folders[k].block.count + 2047) / 2048 * 2048
                        switch names {
                        case .joliet: append(Disc.record(jolietName(name, file: false), lba: folders[k].lba, bytes: size, directory: true))
                        case .rockRidge: append(Disc.record(Data("D\(k)".utf8), lba: folders[k].lba, bytes: size, directory: true, use: nm(name)))
                        default: append(Disc.record(isoName(name, file: false), lba: folders[k].lba, bytes: size, directory: true))
                        }
                    }
                    for f in folders[i].files {
                        let name = last(shown[f]), lba = pass == 1 ? fileLBA[f] : 0, size = files[f].data.count
                        switch names {
                        case .joliet: append(Disc.record(jolietName(name, file: true), lba: lba, bytes: size, directory: false))
                        case .rockRidge:
                            // The long name carried on in the spare sector (CE), for the file that has one; the rest in the record.
                            if files[f].long != files[f].path {
                                var ce = Data("CE".utf8) + Data([28, 1])
                                ce.append(contentsOf: Disc.both32(spare) + Disc.both32(100) + Disc.both32(5 + name.utf8.count))
                                append(Disc.record(Data("F\(f).;1".utf8), lba: lba, bytes: size, directory: false, use: ce))
                            } else {
                                append(Disc.record(Data("F\(f).;1".utf8), lba: lba, bytes: size, directory: false, use: nm(name)))
                            }
                        case .xa:
                            // CD-ROM XA: owner, attributes (Form 1 0x0800, Form 2 0x1000), "XA", the file number.
                            let attributes: UInt16 = files[f].form2 ? 0x1555 : 0x0D55
                            append(Disc.record(isoName(name, file: true), lba: lba, bytes: size, directory: false,
                                               use: Data([0, 0, 0, 0, UInt8(attributes >> 8), UInt8(attributes & 0xFF), 0x58, 0x41, 1, 0, 0, 0, 0, 0])))
                        case .plain: append(Disc.record(isoName(name, file: true), lba: lba, bytes: size, directory: false))
                        }
                    }
                    folders[i].block = block
                    folders[i].lba = at
                    at += (block.count + 2047) / 2048
                }
                if pass == 0 {
                    next = at
                    for f in files { fileLBA.append(next); next += max(1, (f.data.count + 2047) / 2048) }
                }
            }
            var out = Data(count: 2048 * next)
            func write(_ d: Data, sector: Int, offset: Int = 0) { out.replaceSubrange((sector * 2048 + offset)..<(sector * 2048 + offset + d.count), with: d) }
            func descriptor(_ type: UInt8) -> Data {
                var d = Data(count: 2048)
                d[0] = type; d.replaceSubrange(1..<6, with: Data("CD001".utf8)); d[6] = 1
                d.replaceSubrange(80..<88, with: Disc.both32(next))
                d.replaceSubrange(156..<190, with: Disc.record(Data([0]), lba: folders[0].lba, bytes: (folders[0].block.count + 2047) / 2048 * 2048, directory: true))
                return d
            }
            if names == .joliet {
                // The primary tree is left empty: a reader that takes Joliet's never looks at it.
                var primary = descriptor(1)
                primary.replaceSubrange(156..<190, with: Disc.record(Data([0]), lba: spare, bytes: 2048, directory: true))
                write(primary, sector: 16)
                write(Disc.record(Data([0]), lba: spare, bytes: 2048, directory: true) + Disc.record(Data([1]), lba: spare, bytes: 2048, directory: true), sector: spare)
                var joliet = descriptor(2)
                joliet.replaceSubrange(88..<91, with: [0x25, 0x2F, 0x45])
                write(joliet, sector: 17)
            } else {
                write(descriptor(1), sector: 16)
                write(descriptor(255), sector: 17)
                if names == .rockRidge, let f = files.first(where: { $0.long != $0.path }) { write(nm(last(f.long)), sector: spare, offset: 100) }
            }
            write(descriptor(255), sector: 18)
            for folder in folders { write(folder.block, sector: folder.lba) }
            for (i, f) in files.enumerated() where !f.data.isEmpty { write(f.data, sector: fileLBA[i]) }
            return out
        }

        /// A 2048-byte image's sectors as a raw image's: the sync, the address
        /// (minutes, seconds, frames, two seconds on, in BCD) and the mode, then
        /// the data (after a subheader in Mode 2), then where the error codes
        /// go. The codes are left empty: the reader takes the data as it finds
        /// it. `stride` 2336 leaves out the sync and header, 2448 adds subchannels.
        static func raw(_ image: Data, mode: UInt8, stride: Int = 2352, form2: Set<Int> = []) -> Data {
            var out = Data(capacity: image.count / 2048 * stride)
            func bcd(_ v: Int) -> UInt8 { UInt8((v / 10) << 4 | v % 10) }
            for lba in 0..<(image.count / 2048) {
                var s = Data()
                let frame = lba + 150
                if stride != 2336 { s.append(DiscImage.sync); s.append(contentsOf: [bcd(frame / 4500), bcd(frame / 75 % 60), bcd(frame % 75), mode]) }
                let submode: UInt8 = form2.contains(lba) ? 0x20 : 0x08
                if mode == 2 { s.append(contentsOf: [0, 0, submode, 0, 0, 0, submode, 0]) }
                s.append(image[(image.startIndex + lba * 2048)..<(image.startIndex + (lba + 1) * 2048)])
                // A Form 2 sector's data runs on to 2324 bytes: marked, so the reader's copy can be told from a Form 1 one.
                if form2.contains(lba) { s.append(Data(repeating: UInt8(truncatingIfNeeded: lba), count: 276)) }
                s.append(Data(count: (stride == 2336 ? 2336 : 2352) - s.count))
                if stride == 2448 { s.append(Data(count: 96)) }
                out.append(s.prefix(stride))
            }
            return out
        }

        /// An XA image wrapped as Mode 2, its Form 2 file's sectors as Form 2: the image, and what that file should come out as.
        func rawXA(_ image: Data) -> (image: Data, stream: Data) {
            guard let f = files.first(where: \.form2) else { return (Disc.raw(image, mode: 2), Data()) }
            // The file's first sector: where its bytes sit in the image.
            var first = 0
            for lba in 20..<(image.count / 2048) where image[(lba * 2048)..<(lba * 2048 + 64)] == f.data.prefix(64) { first = lba; break }
            let sectors = Set(first..<(first + f.data.count / 2048))
            let raw = Disc.raw(image, mode: 2, form2: sectors)
            return (raw, raw[(first * 2352)..<((first + sectors.count) * 2352)])
        }
    }
}
#endif
