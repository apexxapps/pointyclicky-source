// Twin: DiscImageTest.swift (`-disc-test`, run by `-sync-test`), case for case: the disc image
// reader on images made here, in a scratch folder. A small ISO 9660 writer (`Disc`) lays out the
// same tree three ways (ISO 9660's own names, Joliet, Rock Ridge), `raw` wraps its sectors as a
// .bin's (Mode 1, Mode 2 Form 1 and 2, with or without the sync, with subchannels), and the cases
// run the sector sums, the cue sheets, the telling of one kind of file from another, the
// directory reading and the writing out. Every file here is a file on disk (DiscImage.OnDisk);
// a picked document is read through the same Blob (Saf.Document), proved on the emulator.
// (tools/discs/mkdisc.py is the same wrapping for real games, on the Mac.)
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.DetectedCopy
import app.apexx.pointyclicky.models.GameEdition
import app.apexx.pointyclicky.models.GameLanguage
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.services.Blob
import app.apexx.pointyclicky.services.DiscImage
import app.apexx.pointyclicky.services.DiscImage.DiscError
import app.apexx.pointyclicky.services.DiscImage.Kind
import app.apexx.pointyclicky.services.DiscImage.Music
import app.apexx.pointyclicky.services.Feed
import app.apexx.pointyclicky.services.InnoSetup
import app.apexx.pointyclicky.services.Installer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class DiscImageTest {
    private lateinit var base: File
    private var outs = 0

    @Before fun scratch() { base = Files.createTempDirectory("disc-test").toFile() }
    @After fun gone() { base.deleteRecursively() }

    private fun check(what: String, ok: Boolean) = assertTrue(what, ok)
    private fun put(name: String, data: ByteArray): File = File(base, name).apply { parentFile!!.mkdirs(); writeBytes(data) }
    private fun bytes(n: Int, seed: Int) = ByteArray(n) { (it * 31 + seed * 7 + (it shr 8)).toByte() }
    private fun zeros(n: Int) = ByteArray(n)
    private fun src(f: File) = DiscImage.OnDisk(f)

    /** Everything under a folder: relative path to contents. */
    private fun tree(root: File): Map<String, ByteArray> =
        if (!root.exists()) emptyMap() else root.walkTopDown().filter { it.isFile }.associate { it.relativeTo(root).path to it.readBytes() }
    private fun same(a: Map<String, ByteArray>, b: Map<String, ByteArray>) = a.keys == b.keys && a.all { (k, v) -> v.contentEquals(b[k]) }
    private infix fun ByteArray?.eq(other: ByteArray?) = this != null && other != null && contentEquals(other)

    private class Opened(val files: Map<String, ByteArray>, val audio: Map<String, ByteArray>, val music: Music?, val error: DiscError?)

    /** Opens an image and writes it out: the files, the audio tracks, what it said of the music, or the error. */
    private fun open(file: File, parts: List<File> = emptyList()): Opened {
        outs += 1
        val out = File(base, "out$outs"); val audio = File(base, "audio$outs")
        return try {
            DiscImage(src(file), parts.map(::src)).use { disc ->
                disc.extract(out, audio)
                Opened(tree(out), tree(audio), disc.music, null)
            }
        } catch (e: Exception) {
            Opened(tree(out), tree(audio), null, e as? DiscError ?: DiscError.Damaged)
        }
    }

    private fun msf(f: Int) = String.format("%02d:%02d:%02d", f / 4500, f / 75 % 60, f % 75)

    /** The disc the reading cases share, and what should come out of it. */
    private fun shared(): Disc {
        val disc = Disc()
        disc.add("DW.SCN", bytes(5000, 2))
        disc.add("INDEX", bytes(300, 3))                       // no extension: "INDEX.;1" on the disc
        disc.add("EMPTY.DAT", ByteArray(0))
        disc.add("DISCWLD/ENGLISH.TXT", bytes(4096, 4), long = "Discworld Files/English Text.txt")
        disc.add("A/B/C/D/E/F/G/H/DEEP.DAT", bytes(2049, 5))
        for (i in 0 until 70) disc.add("MANY/F$i.BIN", bytes(10 + i, 6 + i))      // a folder of more than one sector
        return disc
    }
    private fun wanted(disc: Disc) = disc.files.associate { it.path to it.data }

    // 1. The sums.
    @Test fun sums() {
        check("a cue's times are sectors, 75 a second", DiscImage.Cue.frames("00:02:00") == 150 && DiscImage.Cue.frames("02:30:15") == 11_265
            && DiscImage.Cue.frames("01:60:00") == null && DiscImage.Cue.frames("1:2") == null)
        check("a track's sector size by its mode", DiscImage.Cue.stride("MODE1/2352") == 2352 && DiscImage.Cue.stride("MODE2/2352") == 2352 && DiscImage.Cue.stride("AUDIO") == 2352
            && DiscImage.Cue.stride("MODE1/2048") == 2048 && DiscImage.Cue.stride("MODE2/2336") == 2336 && DiscImage.Cue.stride("MODE3/1") == null)
        val one = bytes(2048, 1)
        fun offset(sector: ByteArray, stride: Int): Int? = runCatching { DiscImage.userOffset(sector, stride) }.getOrNull()
        check("the user data starts after the header: 16 in Mode 1, 24 in Mode 2, 8 without the sync",
            offset(Disc.raw(one, 1), 2352) == 16 && offset(Disc.raw(one, 2), 2352) == 24
                && offset(Disc.raw(one, 2, stride = 2336), 2336) == 8 && offset(one, 2048) == 0 && offset(Disc.raw(one, 1, stride = 2448), 2448) == 16)
        val broken = Disc.raw(one, 1)
        broken[3] = 0
        val modeless = Disc.raw(one, 1)
        modeless[15] = 7
        check("a sector without its sync, or of no mode, is damage", offset(broken, 2352) == null && offset(modeless, 2352) == null)
        val header = DiscImage.wavHeader(2352 * 10)
        fun u32(i: Int) = Blob.le(header, i, 4)
        fun u16(i: Int) = Blob.le(header, i, 2)
        check("a WAV header for CD audio", header.size == 44 && String(header, 0, 4) == "RIFF" && u32(4) == 36L + 23_520
            && u16(22) == 2L && u32(24) == 44_100L && u16(34) == 16L && u32(40) == 23_520L)
    }

    // 2. Cue sheets.
    @Test fun cueSheets() {
        val sheet = """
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
        """.trimIndent()
        val parsed = DiscImage.Cue.parse(sheet)
        check("a cue sheet: one file, three tracks, their indexes", parsed.size == 1 && parsed[0].file == "My Game (Disc 1).bin" && parsed[0].type == "BINARY"
            && parsed[0].tracks.map { it.number } == listOf(1, 2, 3) && parsed[0].tracks.map { it.mode } == listOf("MODE1/2352", "AUDIO", "AUDIO")
            && parsed[0].tracks[1].index0 == 750 && parsed[0].tracks[1].index1 == 900 && parsed[0].tracks[2].index0 == null && parsed[0].tracks[2].index1 == 1500)
        val several = DiscImage.Cue.parse("\uFEFFFILE \"C:\\\\rips\\\\game (Track 1).bin\" BINARY\r\n TRACK 01 MODE2/2352\r\n  INDEX 01 00:00:00\r\nFILE \"game (Track 2).bin\" MOTOROLA\r\n TRACK 02 AUDIO\r\n  INDEX 00 00:00:00\r\n  INDEX 01 00:02:00\r\nFILE track03.wav WAVE\r\n TRACK 03 AUDIO\r\n  INDEX 01 00:00:00\r\n")
        check("a cue sheet: a file a track, Windows line ends and paths, an unquoted name", several.size == 3 && DiscImage.Cue.bare(several[0].file) == "game (Track 1).bin"
            && several[1].type == "MOTOROLA" && several[1].tracks[0].index1 == 150 && several[2].file == "track03.wav" && several[2].type == "WAVE")
        check("text that is no cue sheet", DiscImage.Cue.parse("Dear diary,\nFILE cabinets are dull.\n").isEmpty())
    }

    // 3. A disc, written three ways, read back.
    @Test fun threeWays() {
        val disc = shared(); val wanted = wanted(disc)
        var got = open(put("plain.iso", disc.image(Disc.Names.Plain)))
        check("ISO 9660's own names: the version and the last dot go, folders eight deep, a folder over a sector, an empty file",
            got.error == null && same(got.files, wanted) && got.music == Music.None && got.audio.isEmpty())
        got = open(put("joliet.iso", disc.image(Disc.Names.Joliet)))
        val long = wanted.toMutableMap()
        long["Discworld Files/English Text.txt"] = long.remove("DISCWLD/ENGLISH.TXT")!!
        check("Joliet's long names win where the disc has them", got.error == null && same(got.files, long))
        got = open(put("ridge.iso", disc.image(Disc.Names.RockRidge)))
        check("Rock Ridge's names, one of them carried on in another sector", got.error == null && same(got.files, long))
    }

    // 4. Raw sectors, with and without a sheet.
    @Test fun rawSectors() {
        val disc = shared(); val wanted = wanted(disc)
        val plain = disc.image(Disc.Names.Plain)
        val audio2 = bytes(2352 * 40, 50); val audio3 = bytes(2352 * 25, 60)
        val mode1 = Disc.raw(plain, 1)
        val bin = put("game.bin", mode1 + zeros(2352 * 150) + audio2 + audio3)
        val sectors = plain.size / 2048
        val cue = put("game.cue", """
            FILE "game.bin" BINARY
              TRACK 01 MODE1/2352
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                INDEX 00 ${msf(sectors)}
                INDEX 01 ${msf(sectors + 150)}
              TRACK 03 AUDIO
                INDEX 01 ${msf(sectors + 190)}
        """.trimIndent().toByteArray())
        var got = open(cue, listOf(bin))
        check("a .bin and .cue, Mode 1: the files, and the audio tracks as track1 and track2 (the data track isn't counted)",
            got.error == null && same(got.files, wanted) && got.music == Music.Tracks && got.audio.keys == setOf("track1.wav", "track2.wav")
                && got.audio["track1.wav"] eq (DiscImage.wavHeader(audio2.size) + audio2)
                && got.audio["track2.wav"] eq (DiscImage.wavHeader(audio3.size) + audio3))
        got = open(bin)
        check("the .bin alone finds its sheet beside it", got.error == null && got.music == Music.Tracks && got.audio.size == 2)
        val lone = put("alone/game.bin", mode1 + zeros(2352 * 150) + audio2 + zeros(2352 * 400))
        got = open(lone)
        check("a .bin with no sheet: the data track by its sync, and a word that there is more it can't tell apart",
            got.error == null && same(got.files, wanted) && got.music == Music.NeedsCue && got.audio.isEmpty())
        got = open(put("alone/data.bin", mode1))
        check("a .bin of one data track has no music to miss", got.error == null && same(got.files, wanted) && got.music == Music.None)
        got = open(put("mode2.img", Disc.raw(plain, 2)))
        check("Mode 2 Form 1 (.img)", got.error == null && same(got.files, wanted))
        got = open(put("short.mdf", Disc.raw(plain, 2, stride = 2336)))
        check("Mode 2 without the sync, 2336 bytes a sector (.mdf)", got.error == null && same(got.files, wanted))
        got = open(put("sub.mdf", Disc.raw(plain, 1, stride = 2448)))
        check("sectors with their subchannels, 2448 bytes", got.error == null && same(got.files, wanted))

        // A file a track, the audio high byte first in one and a sound file in another.
        val swapped = audio2.copyOf()
        run { var i = 0; while (i + 1 < swapped.size) { val a = swapped[i]; swapped[i] = swapped[i + 1]; swapped[i + 1] = a; i += 2 } }
        val t1 = put("multi/game (Track 1).bin", Disc.raw(plain, 2))
        val t2 = put("multi/game (Track 2).bin", zeros(2352 * 150) + swapped)
        val t3 = put("multi/Track03.ogg", bytes(999, 70))
        val multi = put("multi/game.cue", "FILE \"C:\\\\rips\\\\game (Track 1).bin\" BINARY\r\n TRACK 01 MODE2/2352\r\n  INDEX 01 00:00:00\r\nFILE \"game (Track 2).bin\" MOTOROLA\r\n TRACK 02 AUDIO\r\n  INDEX 00 00:00:00\r\n  INDEX 01 00:02:00\r\nFILE \"track03.ogg\" MP3\r\n TRACK 03 AUDIO\r\n  INDEX 01 00:00:00\r\n".toByteArray())
        got = open(multi, listOf(t1, t2, t3))
        check("a sheet naming a file a track: the gap before a track left out, samples turned the right way round, a sound file kept as it is",
            got.error == null && same(got.files, wanted) && got.audio["track1.wav"] eq (DiscImage.wavHeader(audio2.size) + audio2) && got.audio["track2.ogg"] eq bytes(999, 70))
        check("a sheet's files are found by their names",
            DiscImage.companions(src(multi), listOf(t1, t2, t3, bin, multi).map(::src)).map { it.name }.toSet() == setOf("game (Track 1).bin", "game (Track 2).bin", "Track03.ogg"))
        t2.delete()
        got = open(multi, listOf(t1, t3))
        check("a sheet without one of its files says which, and writes nothing", got.error == DiscError.MissingFile("game (Track 2).bin") && got.files.isEmpty() && got.audio.isEmpty())
        // Cooked data and audio in one file: each track starts where the one before ended.
        val mixed = put("mixed/disc.bin", plain + audio3)
        val mixedCue = put("mixed/disc.cue", "FILE \"renamed since.bin\" BINARY\n TRACK 01 MODE1/2048\n  INDEX 01 00:00:00\n TRACK 02 AUDIO\n  INDEX 01 ${msf(sectors)}\n".toByteArray())
        got = open(mixedCue, listOf(mixed))
        check("2048-byte data and audio in one file, under a sheet whose file was renamed since",
            got.error == null && same(got.files, wanted) && got.audio["track1.wav"]?.let { it.copyOfRange(44, it.size) } eq audio3)
    }

    // 5. A PlayStation disc: Mode 2, a Form 2 stream among Form 1 files.
    @Test fun playStation() {
        val psx = Disc()
        psx.add("SYSTEM.CNF", bytes(70, 80))
        psx.add("DISCWLD/DW.SCN", bytes(5000, 81))
        psx.add("STR/INTRO.STR", bytes(2048 * 6, 82), form2 = true)
        val (image, stream) = psx.rawXA(psx.image(Disc.Names.Xa))
        val got = open(put("psx.bin", image))
        check("a Form 2 file comes out as whole 2352-byte sectors, the files around it as their data",
            got.error == null && got.files["SYSTEM.CNF"] eq bytes(70, 80) && got.files["DISCWLD/DW.SCN"] eq bytes(5000, 81) && got.files["STR/INTRO.STR"] eq stream && stream.size == 2352 * 6)
    }

    // 6. Telling one file from another.
    @Test fun telling() {
        val plain = shared().image(Disc.Names.Plain)
        val iso = put("plain.iso", plain)
        val bin = put("game.bin", Disc.raw(plain, 1))
        val cue = put("game.cue", "FILE \"game.bin\" BINARY\n TRACK 01 MODE1/2352\n  INDEX 01 00:00:00\n".toByteArray())
        check("what a file is, by its bytes", DiscImage.sniff(src(iso)) == Kind.Disc(2048) && DiscImage.sniff(src(bin)) == Kind.Disc(2352)
            && DiscImage.sniff(src(put("mode2.img", Disc.raw(plain, 2)))) == Kind.Disc(2352) && DiscImage.sniff(src(put("short.mdf", Disc.raw(plain, 2, stride = 2336)))) == Kind.Disc(2336)
            && DiscImage.sniff(src(put("sub.mdf", Disc.raw(plain, 1, stride = 2448)))) == Kind.Disc(2448) && DiscImage.sniff(src(cue)) == Kind.Cue)
        val part = put("setup_game-1.bin", "idska32\u001A".toByteArray() + bytes(60_000, 90))
        check("a Windows installer's .bin part is no disc", DiscImage.sniff(src(part)) == Kind.None && open(part).error == DiscError.NotADisc)
        // An .exe is a row of its own only if its bytes can be an installer (Inno Setup's loader table,
        // here the pre-5.1.5 form: "Inno" at 0x30 pointing at the 4.1.6 magic): a game's own
        // programs (King's Quest VII's SIERRA.EXE) are its files, so its folder is one row.
        val setup = "MZ".toByteArray() + ByteArray(510)
        fun u32(v: Long, at: Int) { for (k in 0 until 4) setup[at + k] = (v shr (8 * k)).toByte() }
        "Inno".toByteArray().copyInto(setup, 0x30); u32(0x100, 0x34); u32(0x100L.inv() and 0xFFFFFFFFL, 0x38)
        ("rDlPtS07".toByteArray() + byteArrayOf(0x87.toByte(), 0x65, 0x56, 0x78)).copyInto(setup, 0x100); u32(0x140, 0x100 + 28); u32(0x180, 0x100 + 32)
        check("an installer is one by its bytes; a game's own program, an empty .exe aren't; one that can't be read isn't ruled out",
            !InnoSetup.ruledOut(src(put("setup_game.exe", setup))) && InnoSetup.ruledOut(src(put("SIERRA.EXE", "MZ".toByteArray() + bytes(4000, 94))))
                && InnoSetup.ruledOut(src(put("empty.exe", ByteArray(0)))) && !InnoSetup.ruledOut(src(File(base, "nowhere.exe"))))
        // The installer's language rule (InnoSetup.language), the cases a real GOG installer brings (iOS's disc-test, case for case).
        val en = GameLanguage.of("en"); val es = GameLanguage.of("es"); val de = GameLanguage.of("de")
        val fr = GameLanguage.of("fr"); val it = GameLanguage.of("it")
        if (en != null && es != null && de != null && fr != null && it != null) {
            val five = setOf(en, es, de, fr, it)
            check("a one-language GOG installer (shared files marked with all five) gives its own language, whatever was asked",
                InnoSetup.language(es, listOf(five, five, setOf(es), setOf(es))).taken == es
                    && InnoSetup.language(en, listOf(five, setOf(es))).taken == es)
            check("a five-language installer gives the one asked for, else English",
                InnoSetup.language(de, listOf(five, setOf(en), setOf(es), setOf(de), setOf(fr), setOf(it))).taken == de
                    && InnoSetup.language(GameLanguage.of("pl") ?: en, listOf(five, setOf(en), setOf(es), setOf(de), setOf(fr), setOf(it))).taken == en)
            check("files with no language marks take every file", InnoSetup.language(es, listOf(emptySet(), emptySet())).taken == null
                && InnoSetup.language(es, listOf(five, five)).taken == es)
        } else {
            check("the languages table has English, Spanish, German, French and Italian", false)
        }
        check("CHD and ECM are known by their first bytes and not read", DiscImage.sniff(src(put("game.chd", "MComprHD".toByteArray() + bytes(500, 91)))) == Kind.Unread
            && open(put("game.bin.ecm", byteArrayOf(0x45, 0x43, 0x4D, 0) + bytes(500, 92))).error == DiscError.Unread && open(put("x.nrg", bytes(70_000, 93))).error == DiscError.Unread)
        check("raw sectors with no ISO 9660 in them (a Mac or console disc) are known and not read", open(put("mac.bin", Disc.raw(zeros(2048 * 20), 1))).error == DiscError.Unread)
    }

    // 7. Damage, and names that try to climb out.
    @Test fun damage() {
        val plain = shared().image(Disc.Names.Plain)
        var got = open(put("cut.iso", plain.copyOf(plain.size - 2048 * 40)))
        check("an image cut short fails before anything is written", got.error == DiscError.Damaged && got.files.isEmpty())
        got = open(put("cut.bin", Disc.raw(plain, 1).copyOf(2352 * 20)))
        check("a raw image cut short in its directories fails the same way", got.error == DiscError.Damaged && got.files.isEmpty())
        val tricky = Disc()
        tricky.add("OK.DAT", bytes(100, 95))
        tricky.add("../UP.DAT", bytes(100, 96))
        tricky.add("/ABS.DAT", bytes(100, 97))
        tricky.add("SUB/..", bytes(100, 98))
        got = open(put("tricky.iso", tricky.image(Disc.Names.Joliet)))
        check("names that would land outside the folder are left on the disc", got.error == null && got.files.keys == setOf("OK.DAT")
            && !File(base, "UP.DAT").exists())
        // The root folder given a size no folder has.
        val loop = plain.copyOf()
        byteArrayOf(0, 0, 0, 0x7F).copyInto(loop, 16 * 2048 + 156 + 10)
        check("a folder of an impossible size is damage, not a long wait", open(put("loop.iso", loop)).error == DiscError.Damaged)
        // A record as long as its name and no longer: the padding byte an even name is owed isn't there.
        val tight = Disc()
        tight.add("AB/X.DAT", bytes(100, 99))
        val tightImage = tight.image(Disc.Names.Plain)
        tightImage[20 * 2048 + 68] = 35          // the root's third record (after itself and the one above): the folder AB, written 36 long
        got = open(put("tight.iso", tightImage))
        check("a record with no room for its padding byte is read as it stands", got.error == null && same(got.files, mapOf("AB/X.DAT" to bytes(100, 99))))
    }

    // 8. A zip around an image, and the installer's choice left as it was.
    @Test fun zips() {
        check("a zip's image: the sheet first, then its files; notes beside it don't count",
            DiscImage.choice(listOf("Game/game.bin", "Game/game.cue", "Game/readme.txt", "__MACOSX/Game/._game.cue")) == listOf("Game/game.cue", "Game/game.bin")
                && DiscImage.choice(listOf("disc.iso")) == listOf("disc.iso") && DiscImage.choice(listOf("a.cue", "a.bin", "a (Track 2).wav"))?.size == 3)
        check("a zip of a game's own files is no image, nor is one of two discs", DiscImage.choice(listOf("KQ6/RESOURCE.000", "KQ6/ACTORS/ALEX.BIN")) == null
            && DiscImage.choice(listOf("a.iso", "b.iso")) == null && DiscImage.choice(listOf("track1.ogg", "track2.ogg")) == null && DiscImage.choice(emptyList()) == null)
        check("a zip of a Windows installer and its parts is still an installer", Installer.installerChoice(listOf("setup_x.exe", "setup_x-1.bin")) == listOf("setup_x.exe", "setup_x-1.bin"))
    }

    // 8b. A game on two discs, picked together (Discworld II from its two CDs as .bin and .cue,
    // 2 Dec 2026): each disc's own ENGLISH.SMP, the scenes on both, a file on one alone.
    @Test fun twoDiscs() {
        check("a disc's number and its set's name, by its name",
            DiscImage.discNumber("Discworld II (Disc 2).cue") == 2 && DiscImage.discNumber("DW2_CD1.iso") == 1 && DiscImage.discNumber("game disk_02.bin") == 2
                && DiscImage.discNumber("Discworld II.cue") == null && DiscImage.discNumber("track 3.bin") == null
                && DiscImage.setName("Discworld II (Disc 1).cue") == DiscImage.setName("Discworld II (Disc 2).bin")
                && DiscImage.setName("Discworld II (Disc 1).cue") != DiscImage.setName("Broken Sword (Disc 1).cue"))
        val smp1 = bytes(9000, 71); val smp2 = bytes(5000, 72); val scene = bytes(3000, 73)
        val cd1 = Disc(); val cd2 = Disc()
        cd1.add("DW2/DW2.SCN", scene); cd1.add("DW2/ENGLISH.SMP", smp1); cd1.add("DW2/INTRO.BMV", bytes(700, 74))
        cd2.add("DW2/DW2.SCN", scene); cd2.add("DW2/ENGLISH.SMP", smp2); cd2.add("DW2/CREDITS.BMV", bytes(800, 75))
        val picked = ArrayList<File>()
        for ((n, cd) in listOf(2 to cd2, 1 to cd1)) {       // picked in any order: disc 2's files first here
            picked += put("two/Discworld II (Disc $n).bin", Disc.raw(cd.image(Disc.Names.Plain), 1))
            picked += put("two/Discworld II (Disc $n).cue", "FILE \"Discworld II (Disc $n).bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n".toByteArray())
        }
        val sets = DiscImage.discs(picked.map(::src))
        check("two discs picked together are two discs, disc 1 first, each cue with its .bin",
            sets.map { it.first.name } == listOf("Discworld II (Disc 1).cue", "Discworld II (Disc 2).cue")
                && sets.map { s -> s.second.map { it.name } } == listOf(listOf("Discworld II (Disc 1).bin"), listOf("Discworld II (Disc 2).bin"))
                && DiscImage.discs(listOf(picked[2], picked[3]).map(::src)).size == 1)
        val read = sets.indices.map { File(base, "two-out/disc${it + 1}") }
        for ((d, folder) in sets.zip(read)) DiscImage(d.first, d.second).use { it.extract(folder, File(base, "two-audio")) }
        val merged = File(base, "two-merged")
        DiscImage.merge(read, merged)
        check("two discs as one folder: what they share once, what differs numbered by disc (ScummVM's names), the rest as it is",
            same(tree(merged), mapOf("DW2/DW2.SCN" to scene, "DW2/ENGLISH1.SMP" to smp1, "DW2/ENGLISH2.SMP" to smp2,
                "DW2/INTRO.BMV" to bytes(700, 74), "DW2/CREDITS.BMV" to bytes(800, 75))))
    }

    // 9. Which games play the disc's audio tracks, and which files count as having them.
    @Test fun music() {
        fun copy(game: String, description: String) = DetectedCopy(game = game, description = description)
        fun plays(c: DetectedCopy) = Installer.cdAudio[c.game]?.let { GameEdition.fits(it, c) } ?: false
        check("the CD and FM Towns copies play the disc's tracks; the Special Edition, a floppy copy and Discworld don't",
            plays(copy("monkey", "The Secret of Monkey Island (CD/DOS/English)")) && plays(copy("loom", "Loom (FM-TOWNS/English)"))
                && plays(copy("gob1", "Gobliiins (CD v1.02/DOS/English (US))")) && plays(copy("kq6", "King's Quest VI: Heir Today, Gone Tomorrow (CD/DOS/English)"))
                && plays(copy("t7g", "The 7th Guest (DOS/English)")) && plays(copy("zak", "Zak McKracken and the Alien Mindbenders (FM-TOWNS/English)"))
                && !plays(copy("monkey", "The Secret of Monkey Island (SE/DOS/English)")) && !plays(copy("monkey", "The Secret of Monkey Island (VGA/DOS/English)"))
                && !plays(copy("dw", "Discworld (CD/DOS/English)")) && !plays(copy("kq6", "King's Quest VI: Heir Today, Gone Tomorrow (DOS/English)")))
        val has = File(base, "has")
        put("has/a/Track01.flac", byteArrayOf(1)); put("has/b/tracker.wav", byteArrayOf(1)); put("has/c/CDDA.SOU", byteArrayOf(1)); put("has/d/track1.txt", byteArrayOf(1))
        check("a track by any of ScummVM's names counts, a file that only starts the same way doesn't", Installer.hasTracks(File(has, "a"))
            && !Installer.hasTracks(File(has, "b")) && Installer.hasTracks(File(has, "c")) && !Installer.hasTracks(File(has, "d")))
    }

    // 10. A game kept in more than one of the disc's folders (Discworld's CD, as a player's ISO had
    // it, 12 Dec 2026): the game in DISCWLD\, the timbres its music plays with in DRIVERS\, the
    // installer beside them. Read from the image, the game's folder gathers what it plays from
    // the others (Installer.gather). It starts without them too (tinsel_dw1_timbre_fallback.patch).
    // The game list is the checkout's (content/details.json, given to Catalog as the feed it would have read).
    @Test fun gathered() {
        val before = runCatching { Paths.appSupport }.getOrNull()
        try {
            Paths.appSupport = File(base, "support")
            Feed.catalogFile.parentFile!!.mkdirs()
            Feed.catalogFile.writeText(JSONObject().put("wall", JSONArray())
                .put("games", JSONObject(File("../../content/details.json").readText()).getJSONArray("games")).toString())
            Catalog.reload()
            val dw = Catalog.game("dw")!!
            val cd = Disc()
            cd.add("DISCWLD/DW.SCN", bytes(5000, 90)); cd.add("DISCWLD/INDEX", bytes(300, 91)); cd.add("DISCWLD/ENGLISH.SMP", bytes(900, 92))
            cd.add("DISCWLD/MIDI.DAT", bytes(400, 93))
            cd.add("DRIVERS/SAMPLE.AD", bytes(320, 94)); cd.add("DRIVERS/SAMPLE.OPL", bytes(320, 95)); cd.add("DRIVERS/FAT.OPL", bytes(330, 96))
            cd.add("DRIVERS/SBLASTER.MDI", bytes(150, 97)); cd.add("INSTALL.EXE", bytes(200, 98)); cd.add("README.TXT", bytes(100, 99))
            cd.add("EXTRA/MIDI.DAT", bytes(410, 100))                                   // a name the game already has: never brought in
            val staged = File(base, "dw-cd")
            DiscImage(src(put("dw-cd.iso", cd.image(Disc.Names.Joliet)))).use { it.extract(staged, File(base, "dw-audio")) }
            val game = File(staged, "DISCWLD")
            Installer.gather(dw, game, staged)
            check("gathered: the timbres in beside the game (FAT.OPL in drivers/, as the engine looks), nothing else, nothing replaced",
                same(tree(game), mapOf("DW.SCN" to bytes(5000, 90), "INDEX" to bytes(300, 91), "ENGLISH.SMP" to bytes(900, 92), "MIDI.DAT" to bytes(400, 93),
                    "SAMPLE.AD" to bytes(320, 94), "SAMPLE.OPL" to bytes(320, 95), "DRIVERS/FAT.OPL" to bytes(330, 96))))
            // Discworld II's discs told apart by a folder copy's files (Installer.missingDiscFile): one holding disc 1's
            // German file lacks disc 2's (a player's, 26 Dec 2026); a copy of one disc keeps its file unnumbered and names none.
            val dw2 = Catalog.game("dw2")!!
            put("one-disc/dw2.scn", bytes(600, 70)); put("one-disc/english.smp", bytes(500, 71))
            put("german-one/dw2.scn", bytes(600, 70)); put("german-one/german1.smp", bytes(500, 71))
            check("Discworld II with disc 1's German file lacks disc 2's GERMAN2.SMP; a copy of one disc names none",
                Installer.missingDiscFile(dw2, File(base, "german-one")) == Installer.DiscFile(2, "german2.smp")
                    && Installer.missingDisc(dw2, File(base, "one-disc")) == 1 && Installer.missingDiscFile(dw2, File(base, "one-disc")) == null)
            // The same disc copied into a folder of its own (a zip of the CD): where the folders part decides the place.
            put("dw-zip/Discworld CD/DISCWLD/DW.SCN", bytes(5000, 90)); put("dw-zip/Discworld CD/DRIVERS/FAT.OPL", bytes(330, 96))
            put("dw-zip/Discworld CD/DRIVERS/SAMPLE.AD", bytes(320, 94))
            val zipped = File(base, "dw-zip/Discworld CD/DISCWLD")
            Installer.gather(dw, zipped, File(base, "dw-zip"))
            check("a copy of the disc inside a folder gathers the same way",
                same(tree(zipped), mapOf("DW.SCN" to bytes(5000, 90), "SAMPLE.AD" to bytes(320, 94), "DRIVERS/FAT.OPL" to bytes(330, 96))))
        } finally {
            before?.let { Paths.appSupport = it }
            Catalog.reload()
        }
    }

    /** A small disc, laid out as ISO 9660: enough of the format for the reader's cases, no more. */
    class Disc {
        class Entry(val path: String, val long: String, val data: ByteArray, val form2: Boolean)
        enum class Names { Plain, Joliet, RockRidge, Xa }
        val files = ArrayList<Entry>()

        /** `path`: as ISO 9660 names it, folders and all. `long`: the name Joliet and Rock Ridge give it. */
        fun add(path: String, data: ByteArray, long: String? = null, form2: Boolean = false) { files += Entry(path, long ?: path, data, form2) }

        private class Folder(val path: String) { val kids = ArrayList<String>(); val files = ArrayList<Int>(); var lba = 0; var block = ByteArray(0) }

        /** The image: sixteen empty sectors, the volume descriptors, the folders, the files. */
        fun image(names: Names): ByteArray {
            // The tree, by the names this layout shows. A file's sectors are the same in each.
            // A path of tricks is kept as written in its last step ("../UP.DAT" is a file of that name).
            fun split(p: String): List<String> = if (p.startsWith("../") || p.startsWith("/") || !p.contains("/")) listOf(p) else p.split("/")
            val shown = files.map { if (names == Names.Plain || names == Names.Xa) it.path else it.long }
            val folders = arrayListOf(Folder(""))
            fun folder(path: String): Int {
                folders.indexOfFirst { it.path == path }.let { if (it >= 0) return it }
                val parent = folder(if (path.contains("/")) path.substringBeforeLast("/") else "")
                folders += Folder(path)
                folders[parent].kids += path
                return folders.size - 1
            }
            shown.forEachIndexed { i, p -> folders[folder(split(p).dropLast(1).joinToString("/"))].files += i }
            fun last(p: String) = split(p).lastOrNull() ?: p
            fun isoName(n: String, file: Boolean) = (if (file) (if (n.contains(".")) n else "$n.") + ";1" else n).toByteArray()
            fun jolietName(n: String, file: Boolean) = (if (file) "$n;1" else n).toByteArray(Charsets.UTF_16BE)
            fun nm(n: String) = "NM".toByteArray() + byteArrayOf((5 + n.toByteArray().size).toByte(), 1, 0) + n.toByteArray()
            // Sectors: 16 the primary descriptor, 17 Joliet's (or the end), 18 the end, 19 Rock Ridge's spare sector, 20 on the folders, then the files.
            val spare = 19
            val fileLBA = ArrayList<Int>(); var next = 20
            // Two passes: the first sizes the folders, the second writes them with every address known.
            for (pass in 0 until 2) {
                var at = 20
                for (i in folders.indices) {
                    val block = ByteArrayOutputStream()
                    fun append(r: ByteArray) {
                        if (block.size() / 2048 != (block.size() + r.size - 1) / 2048) block.write(ByteArray(2048 - block.size() % 2048))
                        block.write(r)
                    }
                    val own = (folders[i].block.size + 2047) / 2048 * 2048
                    append(record(byteArrayOf(0), folders[i].lba, own, true))
                    append(record(byteArrayOf(1), folders[i].lba, own, true))
                    for (kid in folders[i].kids) {
                        val k = folders.indexOfFirst { it.path == kid }
                        val name = last(kid); val size = (folders[k].block.size + 2047) / 2048 * 2048
                        when (names) {
                            Names.Joliet -> append(record(jolietName(name, false), folders[k].lba, size, true))
                            Names.RockRidge -> append(record("D$k".toByteArray(), folders[k].lba, size, true, nm(name)))
                            else -> append(record(isoName(name, false), folders[k].lba, size, true))
                        }
                    }
                    for (f in folders[i].files) {
                        val name = last(shown[f]); val lba = if (pass == 1) fileLBA[f] else 0; val size = files[f].data.size
                        when (names) {
                            Names.Joliet -> append(record(jolietName(name, true), lba, size, false))
                            Names.RockRidge ->
                                // The long name carried on in the spare sector (CE), for the file that has one; the rest in the record.
                                if (files[f].long != files[f].path) {
                                    val ce = "CE".toByteArray() + byteArrayOf(28, 1) + both32(spare) + both32(100) + both32(5 + name.toByteArray().size)
                                    append(record("F$f.;1".toByteArray(), lba, size, false, ce))
                                } else append(record("F$f.;1".toByteArray(), lba, size, false, nm(name)))
                            Names.Xa -> {
                                // CD-ROM XA: owner, attributes (Form 1 0x0800, Form 2 0x1000), "XA", the file number.
                                val attributes = if (files[f].form2) 0x1555 else 0x0D55
                                append(record(isoName(name, true), lba, size, false,
                                    byteArrayOf(0, 0, 0, 0, (attributes shr 8).toByte(), (attributes and 0xFF).toByte(), 0x58, 0x41, 1, 0, 0, 0, 0, 0)))
                            }
                            Names.Plain -> append(record(isoName(name, true), lba, size, false))
                        }
                    }
                    folders[i].block = block.toByteArray()
                    folders[i].lba = at
                    at += (block.size() + 2047) / 2048
                }
                if (pass == 0) {
                    next = at
                    for (f in files) { fileLBA += next; next += maxOf(1, (f.data.size + 2047) / 2048) }
                }
            }
            val out = ByteArray(2048 * next)
            fun write(d: ByteArray, sector: Int, offset: Int = 0) { d.copyInto(out, sector * 2048 + offset) }
            fun descriptor(type: Int): ByteArray {
                val d = ByteArray(2048)
                d[0] = type.toByte(); "CD001".toByteArray().copyInto(d, 1); d[6] = 1
                both32(next).copyInto(d, 80)
                record(byteArrayOf(0), folders[0].lba, (folders[0].block.size + 2047) / 2048 * 2048, true).copyInto(d, 156)
                return d
            }
            if (names == Names.Joliet) {
                // The primary tree is left empty: a reader that takes Joliet's never looks at it.
                val primary = descriptor(1)
                record(byteArrayOf(0), spare, 2048, true).copyInto(primary, 156)
                write(primary, 16)
                write(record(byteArrayOf(0), spare, 2048, true) + record(byteArrayOf(1), spare, 2048, true), spare)
                val joliet = descriptor(2)
                byteArrayOf(0x25, 0x2F, 0x45).copyInto(joliet, 88)
                write(joliet, 17)
            } else {
                write(descriptor(1), 16)
                write(descriptor(255), 17)
                if (names == Names.RockRidge) files.firstOrNull { it.long != it.path }?.let { write(nm(last(it.long)), spare, 100) }
            }
            write(descriptor(255), 18)
            for (folder in folders) write(folder.block, folder.lba)
            files.forEachIndexed { i, f -> if (f.data.isNotEmpty()) write(f.data, fileLBA[i]) }
            return out
        }

        /** An XA image wrapped as Mode 2, its Form 2 file's sectors as Form 2: the image, and what that file should come out as. */
        fun rawXA(image: ByteArray): Pair<ByteArray, ByteArray> {
            val f = files.firstOrNull { it.form2 } ?: return raw(image, 2) to ByteArray(0)
            // The file's first sector: where its bytes sit in the image.
            val head = f.data.copyOf(64)
            val first = (20 until image.size / 2048).firstOrNull { image.copyOfRange(it * 2048, it * 2048 + 64).contentEquals(head) } ?: 0
            val sectors = (first until first + f.data.size / 2048).toSet()
            val raw = raw(image, 2, form2 = sectors)
            return raw to raw.copyOfRange(first * 2352, (first + sectors.size) * 2352)
        }

        companion object {
            private fun both32(v: Int) = ByteArray(4) { (v shr (8 * it)).toByte() } + ByteArray(4) { (v shr (8 * (3 - it))).toByte() }

            /** One directory record. */
            private fun record(name: ByteArray, lba: Int, bytes: Int, directory: Boolean, use: ByteArray = ByteArray(0)): ByteArray {
                var d = byteArrayOf(0, 0) + both32(lba) + both32(bytes) + ByteArray(7) +
                    byteArrayOf(if (directory) 2 else 0, 0, 0, 1, 0, 0, 1, name.size.toByte()) + name
                if (name.size % 2 == 0) d += 0
                d += use
                if (d.size % 2 == 1) d += 0
                d[0] = d.size.toByte()
                return d
            }

            /** A 2048-byte image's sectors as a raw image's: the sync, the address (minutes,
             *  seconds, frames, two seconds on, in BCD) and the mode, then the data (after a
             *  subheader in Mode 2), then where the error codes go. The codes are left empty: the
             *  reader takes the data as it finds it. `stride` 2336 leaves out the sync and header,
             *  2448 adds subchannels. */
            fun raw(image: ByteArray, mode: Int, stride: Int = 2352, form2: Set<Int> = emptySet()): ByteArray {
                val out = ByteArrayOutputStream(image.size / 2048 * stride)
                fun bcd(v: Int) = ((v / 10) shl 4 or v % 10).toByte()
                for (lba in 0 until image.size / 2048) {
                    val s = ByteArrayOutputStream()
                    val frame = lba + 150
                    if (stride != 2336) { s.write(DiscImage.sync); s.write(byteArrayOf(bcd(frame / 4500), bcd(frame / 75 % 60), bcd(frame % 75), mode.toByte())) }
                    val submode: Byte = if (lba in form2) 0x20 else 0x08
                    if (mode == 2) s.write(byteArrayOf(0, 0, submode, 0, 0, 0, submode, 0))
                    s.write(image, lba * 2048, 2048)
                    // A Form 2 sector's data runs on to 2324 bytes: marked, so the reader's copy can be told from a Form 1 one.
                    if (lba in form2) s.write(ByteArray(276) { lba.toByte() })
                    s.write(ByteArray((if (stride == 2336) 2336 else 2352) - s.size()))
                    if (stride == 2448) s.write(ByteArray(96))
                    out.write(s.toByteArray(), 0, stride)
                }
                return out.toByteArray()
            }
        }
    }

    /** A CD track's file by its name, the one rule for "this copy has its CD music" (iOS's
     *  DiscImage.isTrack: ScummVM's four names, the formats it reads, and the app's own m4a). */
    @Test fun aTracksFileByItsName() {
        for (n in listOf("track1.ogg", "track01.mp3", "track_1.flac", "track_01.wav", "track12.fla", "track1.m4a")) assertTrue(n, DiscImage.isTrack(n))
        for (n in listOf("track1.txt", "tracks.ogg", "track1a.ogg", "soundtrack1.ogg", "track1", "cdda.sou")) assertTrue(n, !DiscImage.isTrack(n))
    }
}
