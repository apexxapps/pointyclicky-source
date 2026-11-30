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
import app.apexx.pointyclicky.models.Toast
import app.apexx.pointyclicky.services.Ratings
import app.apexx.pointyclicky.services.Roadmap
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.delay

/** Add › All games (28 Nov 2026): every game PointyClicky plays, A to Z or top rated first
 *  (Ratings; 29 Nov 2026), as the Hall of Fame's wall of boxes with each one's scores under
 *  its name, how many there are and a search. Players said "add more games" when
 *  the app already played three times what the Hall of Fame shows. A search also finds the games
 *  we don't play yet (ScummVM's list, AskList), each with a vote to add it (Roadmap); one that
 *  finds nothing anywhere is kept as a missed search. `toTop` brings the search field back into
 *  view (the pane's scroll is Add's). */
@Composable
fun AllGamesView(open: (Game) -> Unit, toTop: () -> Unit) {
    val theme = LocalTheme.current
    // Dev: `-find <words>` types a search; `-typing` raises the keyboard; `-ask` presses the first game's Ask;
    // `-top-rated` opens the wall top rated first.
    var query by rememberSaveable { mutableStateOf(DevArgs.value("-find") ?: "") }
    /** The wall's order: A to Z as it opens, or top rated first (Ratings.topRated). */
    var topRated by rememberSaveable { mutableStateOf(DevArgs.has("-top-rated")) }
    val searching = remember { FocusRequester() }
    val focus = LocalFocusManager.current

    /** One vote, said once: the row turns to Asked and the toast says thanks. */
    fun ask(game: Askable) {
        AppWork.launch("ask for a game") {
            if (Roadmap.ask(game)) Toast.say(AllGames.thanks(game.title))
            else { Sfx.play(Sfx.Error); Toast.say(AllGames.FAILED, good = false) }
        }
    }

    val shelf = remember(Catalog.all) { GameSearch.shelfOrder(Catalog.all) }
    val all = if (topRated) Ratings.topRated(shelf) else shelf
    val words = GameSearch.words(query)
    val shown = if (words.isEmpty()) all else all.filter { GameSearch.matches(GameSearch.name(it), words) }
    val asks = AskList.find(words)
    val typed = query.trim(' ')
    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.header) {
        PixelText(AllGames.countLine(all.size, topRated), color = theme.muted)
        PixelTextField(query, { query = it }, onSubmit = { focus.clearFocus() }, prompt = AllGames.PROMPT, focus = searching)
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
    // Nothing anywhere, still showing a moment and a half later: a missed search (as the site's).
    LaunchedEffect(typed) {
        if (shown.isNotEmpty() || asks.isNotEmpty()) return@LaunchedEffect
        delay(MISSED_AFTER)
        Roadmap.missed(typed)
    }
    // The players' ratings, asked for again as the wall opens (never waited for: the boxes are already there).
    LaunchedEffect(Unit) { Ratings.load() }
    LaunchedEffect(Unit) {
        if (DevArgs.has("-typing")) searching.requestFocus()
        if (DevArgs.has("-ask")) AskList.find(GameSearch.words(query)).firstOrNull()?.let(::ask)
    }
}

/** A search that found nothing is a missed one once it has stood this long. */
private const val MISSED_AFTER = 1500L

/** The words (through the copy editor on iOS, 28 Nov 2026: AllGamesView.swift's, word for word). */
private object AllGames {
    /** The most games-to-ask-for one search lists: keep typing to narrow it (as the site's search). */
    const val MOST_ASKS = 12
    fun countLine(count: Int, topRated: Boolean = false) = "PointyClicky plays $count games. Here's every one, ${if (topRated) "top rated first" else "A to Z"}."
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
