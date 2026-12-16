// Twin: AllGamesView.swift
package app.apexx.pointyclicky.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import app.apexx.pointyclicky.app.AppWork
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.components.GameWall
import app.apexx.pointyclicky.components.PixelButton
import app.apexx.pointyclicky.components.PixelButtonStyle
import app.apexx.pointyclicky.components.PixelFilter
import app.apexx.pointyclicky.components.PixelTextField
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.models.AskList
import app.apexx.pointyclicky.models.Askable
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.GameSearch
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.services.GOGAccount
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Ratings
import app.apexx.pointyclicky.services.Roadmap
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay

/** Add › Games (28 Nov 2026): every game PointyClicky plays, A to Z or top rated first
 *  (Ratings; 29 Nov 2026), as the Hall of Fame's wall of boxes with each one's scores under
 *  its name, how many there are and a search. Players said "add more games" when the app already
 *  played three times what the Hall of Fame shows. A search also finds the games we don't play
 *  yet (ScummVM's list, AskList), each with a vote to add it (Roadmap); one that finds nothing
 *  anywhere is kept as a missed search. A filter over the wall (4 Dec 2026): All (the only
 *  one with the search and the sort), Hall of Fame (Simon's 21 in their own order, the pitch, as
 *  Add opens: a filter rather than a tab, second in the row, 5 Dec 2026), Free (the games we
 *  give away, Installer.freeOffer; where Add opens for a player with no games yet, "start here", *  16 Dec 2026) or Your GOG (the ones in the player's GOG library: the only
 *  list of them, 5 Dec 2026; not connected, it offers the connection; none of ours, it
 *  points to the Hall of Fame filter). `toTop` brings the search field back into view (the pane's
 *  scroll is Add's); `connectGOG` opens GOG's sign-in (Add's GOG flow). */
@Composable
fun AllGamesView(open: (Game) -> Unit, toTop: () -> Unit, connectGOG: () -> Unit) {
    val theme = LocalTheme.current
    // Dev: `-find <words>` types a search; `-typing` raises the keyboard; `-ask` presses the first game's Ask;
    // `-top-rated` opens the wall top rated first; `-all-games` opens on All; `-filter hof|all|free|gog` opens it filtered.
    var query by rememberSaveable { mutableStateOf(DevArgs.value("-find") ?: "") }
    /** The wall's order: A to Z as it opens, or top rated first (Ratings.topRated). */
    var topRated by rememberSaveable { mutableStateOf(DevArgs.has("-top-rated")) }
    val devFilter = DevArgs.value("-filter")?.let { mapOf("hof" to AllGames.Filter.HallOfFame, "free" to AllGames.Filter.Free, "gog" to AllGames.Filter.Gog)[it] ?: AllGames.Filter.All }
        ?: if (DevArgs.has("-all-games")) AllGames.Filter.All else null
    var filter by rememberSaveable { mutableStateOf(devFilter ?: AllGames.Filter.HallOfFame) }
    val library = LocalLibrary.current
    /** The player has no games yet, so Free is where to start. */
    val starter = library.games.isEmpty()
    val searching = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val gog = GOGAccount

    /** One vote, said once: the row turns to Asked and the toast says thanks. */
    fun ask(game: Askable) {
        AppWork.launch("ask for a game") {
            if (Roadmap.ask(game)) Toast.say(AllGames.thanks(game.title))
            else { Sfx.play(Sfx.Error); Toast.say(AllGames.FAILED, good = false) }
        }
    }

    val shelf = AllGames.filtered(remember(Catalog.all) { GameSearch.shelfOrder(Catalog.all) }, filter)
    val all = if (topRated && filter == AllGames.Filter.All) Ratings.topRated(shelf) else shelf
    val words = GameSearch.words(query)
    val shown = if (words.isEmpty()) all else all.filter { GameSearch.matches(GameSearch.name(it), words) }
    val asks = AskList.find(words)
    val typed = query.trim(' ')
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        PixelFilter(listOf(AllGames.Filter.All to AllGames.ALL_WORD, AllGames.Filter.HallOfFame to AllGames.TO_WALL_WORD,
            AllGames.Filter.Free to AllGames.FREE_WORD, AllGames.Filter.Gog to AllGames.GOG_WORD), filter) { filter = it }
        if (filter == AllGames.Filter.HallOfFame) {
            // The Hall of Fame: Simon's 21, three covers across, in its own order.
            PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                PixelText(AllGames.WALL_LINE, color = theme.muted)
                GameWall(Catalog.hallOfFame, open = open)
            }
        } else {
            // All, Free and Your GOG: the count and the wall. Only All has the search and the sort
            // (5 Dec 2026): the others are short enough to see at a glance, A to Z.
            PixelText(AllGames.countLine(all.size, filter, topRated, starter), color = theme.muted)
            if (filter == AllGames.Filter.Gog && !gog.connected) {
                PixelButton(GOG_CONNECT_WORD, icon = "external", style = PixelButtonStyle.Primary, fullWidth = true, action = connectGOG)
            } else if (filter == AllGames.Filter.Gog && shelf.isEmpty()) {
                PixelButton(AllGames.TO_WALL_WORD, icon = "chevron-right", style = PixelButtonStyle.Secondary, fullWidth = true) { filter = AllGames.Filter.HallOfFame }
            } else if (filter != AllGames.Filter.All) {
                GameWall(shelf, scores = true, open = open)
            } else {
                PixelTextField(query, { query = it }, onSubmit = { focus.clearFocus() }, prompt = AllGames.PROMPT, focus = searching, search = true)
                // The other order, named by what a press gives.
                PixelButton(if (topRated) AllGames.SORT_AZ else AllGames.SORT_TOP, style = PixelButtonStyle.Ghost, fullWidth = true) { topRated = !topRated }
                if (shown.isEmpty() && typed.isNotEmpty()) PixelText(AllGames.nothing(typed), color = theme.cream)
                GameWall(shown, scores = true, open = open)
                if (typed.isNotEmpty()) {
                    if (asks.isNotEmpty()) {
                        // The games we don't play that match the search, each with its vote.
                        PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                            PixelText(AllGames.ASK_LINE, color = theme.muted)
                            for (game in asks.take(AllGames.MOST_ASKS)) {
                                PixelVStack(Modifier.fillMaxWidth().pixelPanel(fill = theme.panel).pad(Space.panel), alignment = Alignment.Start, spacing = Space.row) {
                                    PixelText(game.title, color = theme.cream)
                                    if (game.id in Roadmap.asked) {
                                        PixelHStack(spacing = Space.gap) { PixelIcon("check", color = theme.amber); PixelText(AllGames.ASKED_WORD, color = theme.muted) }
                                    } else {
                                        PixelButton(AllGames.ASK_BUTTON, icon = "plus", style = PixelButtonStyle.Secondary) { ask(game) }
                                    }
                                }
                            }
                        }
                    } else if (shown.isEmpty() && typed.length >= Roadmap.SHORTEST) {
                        PixelText(AllGames.CANT_ADD, color = theme.muted)
                    }
                } else {
                    // The foot of the wall: the way to a game that isn't on it.
                    PixelVStack(Modifier.pad(Edges.Top, Space.header), alignment = Alignment.Start, spacing = Space.header) {
                        PixelText(AllGames.FOOT_LINE, color = theme.muted)
                        PixelButton(AllGames.PROMPT, style = PixelButtonStyle.Secondary, fullWidth = true) { toTop(); searching.requestFocus() }
                    }
                }
            }
        }
    }
    // Nothing anywhere, still showing a moment and a half later: a missed search (as the site's).
    // Only on the whole wall: a filtered one shows less than we play.
    LaunchedEffect(typed) {
        if (filter != AllGames.Filter.All || shown.isNotEmpty() || asks.isNotEmpty()) return@LaunchedEffect
        delay(MISSED_AFTER)
        Roadmap.missed(typed)
    }
    // The players' ratings, asked for again as the wall opens (never waited for: the boxes are already there).
    LaunchedEffect(Unit) { Ratings.load() }
    LaunchedEffect(Unit) {
        // A player with no games yet opens on Free: where to start (16 Dec 2026); a dev flag's filter still wins.
        if (starter) filter = AllGames.Filter.Free
        devFilter?.let { filter = it }
        if (DevArgs.has("-typing")) searching.requestFocus()
        if (DevArgs.has("-ask")) AskList.find(GameSearch.words(query)).firstOrNull()?.let(::ask)
    }
}

/** A search that found nothing is a missed one once it has stood this long. */
private const val MISSED_AFTER = 1500L

/** The words (through the copy editor on iOS, 28 Nov 2026, the filter's 4 and 5 Dec 2026:
 *  AllGamesView.swift's, word for word). */
internal object AllGames {
    /** What the wall shows. */
    enum class Filter { HallOfFame, All, Free, Gog }

    /** The shelf, filtered: Free is the games we give away; Your GOG is the games the connected
     *  GOG account owns (none while not connected). */
    fun filtered(shelf: List<Game>, filter: Filter): List<Game> = when (filter) {
        Filter.HallOfFame -> Catalog.hallOfFame
        Filter.All -> shelf
        Filter.Free -> shelf.filter { it.id in Installer.freeOffer }
        Filter.Gog -> if (GOGAccount.connected) shelf.filter(GOGAccount::owns) else emptyList()
    }

    /** The most games-to-ask-for one search lists: keep typing to narrow it (as the site's search). */
    const val MOST_ASKS = 12
    /** `starter`: the player has no games yet, so Free is where to start. */
    fun countLine(count: Int, filter: Filter = Filter.All, topRated: Boolean = false, starter: Boolean = false): String = when (filter) {
        Filter.HallOfFame -> WALL_LINE
        Filter.All -> "PointyClicky plays $count games. Here's every one, ${if (topRated) "top rated first" else "A to Z"}."
        Filter.Free if starter ->
            if (count == 1) "No games yet, so start here. This game is free, and it downloads in one tap."
            else "No games yet, so start here. These $count games are free, and each downloads in one tap."
        Filter.Free -> if (count == 1) "1 game is free. It downloads here in one tap." else "$count games are free. Each one downloads here in one tap."
        Filter.Gog -> when {
            !GOGAccount.connected -> "Connect your GOG account to see which of your games you can play in PointyClicky."
            count == 0 -> "None of your GOG games are supported just yet. Find a new adventure in the Hall of Fame."
            count == 1 -> "You own 1 game you can play in PointyClicky."
            else -> "You own $count games you can play in PointyClicky."
        }
    }
    const val ALL_WORD = "All"
    const val FREE_WORD = "Free"
    const val GOG_WORD = "Your GOG"
    const val TO_WALL_WORD = "Hall of Fame"
    /** The Hall of Fame's line (13 Nov 2026). */
    const val WALL_LINE = "The classics PointyClicky was built for. Pick one to start."
    // The sort's two names (through the copy editor on iOS, 29 Nov 2026).
    const val SORT_TOP = "Sort top rated first"
    const val SORT_AZ = "Sort A to Z"
    const val PROMPT = "Find a game"
    fun nothing(typed: String) = "Nothing we play matches “$typed”."
    const val ASK_LINE = "We don't play these yet. Ask for one and that's a vote. We add the games with the most votes first."
    const val CANT_ADD = "It isn't on ScummVM's list either, so we can't add it."
    const val ASK_BUTTON = "Ask us to add it"
    const val ASKED_WORD = "Asked"
    fun thanks(title: String) = "Thanks. That's a vote for $title."
    const val FAILED = "Couldn't send your vote. Check your connection and try again."
    const val FOOT_LINE = "Can't find a game? Search for it. If we don't play it yet, ask us to add it."
}
