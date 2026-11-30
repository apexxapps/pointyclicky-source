// Twin: Ratings.swift's rule for "top rated" (docs/DESIGN.md, "Ratings"; iOS has no test of its
// own: android/DECISIONS.md, 29 Nov 2026) and the server's answer as the app reads it.
package app.apexx.pointyclicky

import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.services.Ratings
import app.apexx.pointyclicky.services.score
import app.apexx.pointyclicky.services.topRated
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatingsTest {
    private fun game(id: String, critic: Int?) = Game(id, id, critic = critic)

    /** The players' average where the server shows one (five stars are 100, so 4.6 is 92), else the critics' score. */
    @Test fun oneNumberOutOfAHundred() {
        val players = mapOf("a" to Ratings.Players(12, 4.6))
        assertEquals(92.0, score(game("a", 70), players)!!, 1e-9)
        assertEquals(85.0, score(game("b", 85), players)!!, 1e-9)
        assertNull(score(game("c", null), players))
    }

    /** Highest first; a tie goes to the higher critics' score, then the order they came in (the shelf's A to Z); a game with neither number is last. */
    @Test fun topRatedFirst() {
        val shelf = listOf(game("none", null), game("a", 80), game("b", 90), game("c", 80), game("d", 70), game("e", 95))
        val players = mapOf("d" to Ratings.Players(10, 4.5), "a" to Ratings.Players(11, 4.5))     // both 90, as b's critics
        assertEquals(listOf("e", "b", "a", "d", "c", "none"), topRated(shelf, players).map { it.id })
        assertEquals(listOf("e", "b", "a", "c", "d", "none"), topRated(shelf, emptyMap()).map { it.id })
    }

    /** The game list's `critic`, and none from a list without it. */
    @Test fun theListsCritic() {
        assertEquals(87, Game.decode(JSONObject("""{"id": "x", "title": "X", "critic": 87}""")).critic)
        assertNull(Game.decode(JSONObject("""{"id": "x", "title": "X"}""")).critic)
    }

    /** `GET /v1/ratings` as the server sends it (server/api/src/ratings.ts); anything else is no list. */
    @Test fun theServersList() {
        assertEquals(mapOf("monkey2" to Ratings.Players(12, 4.3)), Ratings.parse("""{"games": {"monkey2": {"n": 12, "avg": 4.3}}}"""))
        assertEquals(emptyMap<String, Ratings.Players>(), Ratings.parse("""{"games": {}}"""))
        assertNull(Ratings.parse("<html>")); assertNull(Ratings.parse("""{"ok": true}"""))
    }
}
