// Twin: PlayView+Signoff.swift (rewindProof only; the sign-off rig itself has no twin)
package app.apexx.pointyclicky.play

import app.apexx.pointyclicky.services.AppLog
import android.graphics.Bitmap
import android.graphics.PointF
import app.apexx.pointyclicky.hints.Journal
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File

/** `-rewind-proof` (with `-play <id> -resume`): save before rewind, proved on a real save. After
 *  Continue: where you are (room A, picture A); a moment to go back to (one from another room if the
 *  saves have one, else the newest; with none, a quicksave made now); the real rewind
 *  (PlaySession.rewind: the seam kept, then the moment loaded: room B); then the seam loaded, which
 *  must land back in room A with the same hero and things held (the game's own state: in a game of
 *  several heroes, Day of the Tentacle, "the room" is the active one's). A scene that refuses every
 *  load (MI2's coffin) rewinds nothing and keeps nothing. Writes rewind-proof.json and the three frames (rewind-a.png,
 *  rewind-b.png, rewind-seam.png) to the dev mailbox, then leaves the game. DEBUG only. */
object RewindProof {
    suspend fun run(game: Game, session: PlaySession, library: Library, engine: GameEngine,
                    booted: () -> Boolean, resumeOK: () -> Boolean, quit: () -> Unit) {
        val out = JSONObject().put("phase", "rewind").put("game", game.id)
        val t0 = System.currentTimeMillis()
        while (!booted() && System.currentTimeMillis() - t0 < 120_000) delay(1000)
        delay(8000)
        out.put("booted", booted()).put("resume_ok", resumeOK())
        // The pointer in the middle of the picture, as a player's would be (Broken Sword II holds
        // its icon bar open at the top edge, and won't save while it is).
        engine.hover(PointF(engine.nativeWidth / 2f, engine.nativeHeight / 2f))
        delay(2000)
        val roomA = engine.currentRoom()
        out.put("room_a", roomA)
        // The game's own state where you are (the active character, its room, what it holds).
        val stateA = proofState(engine)
        out.put("state_a", JSONObject(stateA as Map<*, *>))
        frame(engine, "rewind-a.png")
        var moments = library.moments(game).filter { !it.isSeam }
        if (moments.isEmpty()) {
            out.put("made_quicksave", session.running { session.save(SaveFiles.Kind.Quick, wait = 10.0, library = library) }.toString())
            moments = library.moments(game).filter { !it.isSeam }
        }
        val roomOf = { s: SaveSlot -> Journal.load(game.id, s.slot)?.lastRoom ?: -1 }
        val target = moments.firstOrNull { roomOf(it) >= 0 && roomOf(it) != roomA } ?: moments.firstOrNull()
        if (target == null) {
            out.put("ok", false).put("note", "no moment to rewind to"); write(out); quit(); return
        }
        out.put("target_slot", target.slot).put("target_room", roomOf(target))
        // A game busy at that moment (a cutscene) refuses the save, and so the rewind, as a player
        // would see it: ask again a little later, a few times.
        val filesBefore = SaveFiles.files(game).size
        var result = session.rewind(target.slot, library)
        var asked = 1
        while (result == PlaySession.RewindResult.NotCalm && asked < 4) {
            asked += 1; delay(10_000); result = session.rewind(target.slot, library)
        }
        out.put("rewind", result.toString()).put("rewind_asks", asked)
        // A scene that refuses every load (MI2's coffin): no rewind, and nothing kept either.
        if (result == PlaySession.RewindResult.SceneHolds) {
            val keptNothing = SaveFiles.files(game).size == filesBefore
            out.put("kept_nothing", keptNothing).put("ok", keptNothing); write(out); quit(); return
        }
        val seam = (result as? PlaySession.RewindResult.Rewound)?.seam
        if (seam == null) { out.put("ok", false); write(out); quit(); return }
        delay(4000)
        out.put("room_b", engine.currentRoom())
        frame(engine, "rewind-b.png")
        val listed = library.saves(game).firstOrNull { it.slot == seam }
        out.put("seam_slot", seam).put("seam_marked", listed?.isSeam ?: false)
            .put("seam_label", listed?.let(SaveFiles::label) ?: "").put("seam_name_in_engine", listed?.description ?: "")
            .put("seam_journal", Journal.load(game.id, seam)?.seam ?: false)
        // The moment rewound to may be one the game won't load from at once (MI2's coffin scene):
        // ask again a little later, as a player would.
        var back = session.running { session.load(seam, library = library) }
        var loads = 1
        while (!back && loads < 8) { loads += 1; delay(4000); back = session.running { session.load(seam, library = library) } }
        out.put("seam_load_asks", loads)
        // Read at once: a game that carries on by itself (a cutscene, a walk) changes room later.
        val stateS = proofState(engine)
        out.put("state_seam", JSONObject(stateS as Map<*, *>))
        delay(4000)
        val roomS = engine.currentRoom()
        out.put("seam_loaded", back).put("room_seam", roomS).put("room_seam_at_once", stateS["room"] ?: -1)
        frame(engine, "rewind-seam.png")
        // Back where you were: the same hero, room and things held as the moment the seam was made.
        val same = stateA.isEmpty() || stateA == stateS
        out.put("state_same", same)
        out.put("ok", back && (listed?.isSeam ?: false) && same).put("rooms_verified", roomA >= 0)
        write(out)
        delay(1000)
        quit()
    }

    /** The game's own state for the proof: the active character (`ego`), its room, the inventory's
     *  object numbers, sorted. Empty for an engine that reports none. */
    private suspend fun proofState(engine: GameEngine): Map<String, Int> {
        if (!engine.supportsState) return emptyMap()
        val s = engine.captureState() ?: return emptyMap()
        val out = mutableMapOf("room" to s.room)
        s.vars["ego"]?.let { out["ego"] = it }
        out["inventory_hash"] = s.inventoryIds.sorted().fold(17) { h, id -> h * 31 + id }
        out["inventory_count"] = s.inventoryIds.size
        return out
    }

    private suspend fun frame(engine: GameEngine, name: String) {
        val image = engine.screenshot() ?: return
        runCatching { File(Paths.documents, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun write(out: JSONObject) {
        runCatching { File(Paths.documents, "rewind-proof.json").writeText(out.toString()) }
        AppLog.note("signoff", out.toString())
    }
}
