// Twin: Rewind.swift
package app.apexx.pointyclicky.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.design.pixelCard
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.models.Edition
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Library
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.models.SaveFiles
import app.apexx.pointyclicky.models.SaveSlot
import app.apexx.pointyclicky.services.Sfx

/** Rewind's words, shared by the page (RewindPage) and the sheet in play (RewindSheet). */
object RewindWords {
    /** With no moments yet. */
    const val NOTHING_YET = "Nothing to rewind to yet. Quicksave, or Save this moment from the pause menu."
    /** The toast when Quicksave or Save this moment meets such a scene. */
    const val CANT_SAVE = "Can't save during this scene"
    /** In play, the game wouldn't save where you are (a cutscene): no rewind (through the copy editor, 9 Dec 2026). */
    const val CANT_KEEP = "$CANT_SAVE, so we haven't rewound. Try again in a moment."
    /** From a game's page, where you are couldn't be copied (there was room): no rewind. */
    const val COULDNT_KEEP = "We couldn't save where you are, so we haven't rewound. Your saves are untouched."
    /** In play, a scene that refuses every load while you're in it (Monkey Island 2's coffin): no
     *  rewind, nothing kept (through the copy editor, 9 Dec 2026). From a game's page the game
     *  starts in the moment, which every scene allows, so the page never says it. */
    /** In play, the very beginning chosen but the game wouldn't save where you are: no new game. */
    const val CANT_START_AGAIN = "$CANT_SAVE, so we haven't started again. Try again in a moment."
    /** (Through the copy editor, 26 Dec 2026.) The way that always works is said (a player in Steel Sky's restore panel, 26 Dec 2026): from the
     *  game's page, Rewind starts the game in the moment. */
    const val SCENE_HOLDS = "This scene won't let us rewind. Leave the game and use Rewind on its page instead. Rewind there works from anywhere."
    /** In play or from a game's page, the player's own kept moments fill every kept slot (seams
     *  make room for themselves): no rewind (through the copy editor, 9 Dec 2026). */
    const val NO_ROOM = "Every kept slot holds a moment you saved, so there's no room to keep where you are. We haven't rewound."
    /** The button that keeps where you are (the pause menu, an empty Rewind), and how it's spoken. */
    const val SAVE_MOMENT = "Save this moment"
    const val SAVE_MOMENT_SPOKEN = "Save this moment, save game"
    /** The timeline's first entry: a new game, from the game's opening (13 Dec 2026, from a
     *  review: a game that boots into its autosave couldn't be started again). Its kind's line, and
     *  how it's spoken (through the copy editor, 13 Dec 2026). */
    const val BEGINNING = "The very beginning"
    const val BEGINNING_KIND = "New game"
    const val BEGINNING_SPOKEN = "The very beginning, new game"
    /** Its picture's icon: home, where the game starts out from. */
    const val BEGINNING_ICON = "home"
    /** The reassurance under Rewind to here (through the copy editor, 8 Dec 2026). */
    const val KEPT = "Your progress so far is saved before you rewind."
    /** Under the NOW picture. */
    const val HERE = "You are here"

    /** "4 moments", as the button that opens the page says. */
    fun count(n: Int): String = "$n ${if (n == 1) "moment" else "moments"}"
}

/** Starting a game from a page that isn't the shelf's own (RewindPage): RootView provides its `start`. */
val LocalPlay = staticCompositionLocalOf<(Game, Int?) -> Unit> { { _, _ -> } }

/** NOW's frame: three pixels drawn, two gone. */
private val DASH = floatArrayOf(3f, 2f)
/** The shade behind the NOW tag. */
private const val TAG_SHADE = 0.8

/** Rewind, on every screen (docs/ipad/wireframes, frames 11 to 13 and 22): the page from a game's
 *  details (RewindPage) and the sheet over a paused game (RewindSheet) are this one board. The
 *  chosen moment big; under it the timeline, oldest on the left, opened at its right end, which is
 *  NOW (where you are: not a moment to rewind to); beside it (`beside`: a phone's game) or under it
 *  the moment's card, SaveCard without a box, Rewind to here and the line under it. The moments are
 *  quicksaves and kept moments, never autosaves; the place kept before a rewind ("Before you went
 *  back") stands apart in the timeline, a seam. First of all, at the timeline's left end, the very
 *  beginning (`beginning`): a new game, which asks Start again's confirm (StartAgainDialog) and does
 *  what the page's Start a new game does. Every entry is exactly its tile's width, its words wrapping
 *  inside (`entryWidth`); the strip opens at its right end, the newest and NOW in view. Its colour
 *  is the theme's: gold from a game's page, the game's purple in play. Android is phones only: `beside` is the phone's tight sheet, else the
 *  board is stacked (iOS's big-screen side by side has no twin yet). */
@Composable
fun RewindBoard(
    moments: List<SaveSlot>, now: Bitmap?, showsNow: Boolean = true, busy: Boolean = false, saveMoment: (() -> Unit)? = null,
    refused: String? = null, beside: Boolean = false,
    /** The very beginning, first in the timeline, chosen: null where there's no save to come back
     *  from (the caller asks Start again's confirm). */
    beginning: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit, rewind: (SaveSlot) -> Unit,
) {
    val theme = LocalTheme.current
    var picked by remember { mutableStateOf<Int?>(null) }
    val chosen = moments.firstOrNull { it.slot == picked } ?: moments.lastOrNull()
    // A phone's sheet over its game, on its side: little height, so the scenes a size down, the
    // picture a set width and the card taking the rest, the gaps the phone's.
    val tight = beside
    val gap = if (tight) Space.screen else Wide.gutter

    PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = if (tight) Space.header else Space.screen) {
        // The heading: REWIND, a dotted leader, and the way back with the count, or the count and the ✕
        // (CloseButton). One optical centre, as a title bar's (STYLE.md): the word and what trails it
        // centred on one line, the leader on the word's baseline.
        PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.CenterVertically, spacing = Space.gap) {
            PixelHStack(Modifier.weight(1f), alignment = Alignment.Bottom, spacing = Space.gap) {
                PixelText("REWIND", face = PixelFace.Display, color = theme.amber, softWrap = false)
                DottedLeader(Modifier.weight(1f).pad(Edges.Bottom, Space.line))
            }
            trailing()
        }
        if (moments.isEmpty()) {
            // Nothing kept yet: the iPhone's own line, not an empty strip ending at NOW; the very
            // beginning, where there is one, still above it.
            if (beginning != null) Timeline(moments, null, now, showsNow, tight, gap, busy, beginning) { picked = it }
            PixelText(RewindWords.NOTHING_YET, face = PixelFace.Small, color = theme.muted)
            if (refused != null) PixelText(refused, face = PixelFace.Small, color = theme.red)
            if (saveMoment != null) PixelButton(RewindWords.SAVE_MOMENT, icon = "star", style = PixelButtonStyle.Primary, caps = true,
                label = RewindWords.SAVE_MOMENT_SPOKEN, action = saveMoment)
        } else if (tight) {
            PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.Top, spacing = gap) {
                PixelVStack(Modifier.pixels(width = Wide.rewindPicturePhone), alignment = Alignment.Start, spacing = Space.header) {
                    Picture(chosen, true)
                    Timeline(moments, chosen, now, showsNow, true, gap, busy, beginning) { picked = it }
                }
                Card(chosen, true, busy, refused, Modifier.weight(1f), rewind)
            }
        } else {
            PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = gap) {
                Picture(chosen, false)
                Timeline(moments, chosen, now, showsNow, false, gap, busy, beginning) { picked = it }
                Card(chosen, false, busy, refused, Modifier.fillMaxWidth(), rewind)
            }
        }
    }
}

/** The chosen moment, as big as its column, crisp (SceneImage). */
@Composable
private fun Picture(chosen: SaveSlot?, tight: Boolean) {
    val library = LocalLibrary.current
    val image = chosen?.let { library.picture(it) } ?: return
    SceneImage(image, Modifier.pixelShadow(depth = 2f), banner = if (tight) Wide.rewindScenePhone else Wide.rewindScene)
}

/** The very beginning (oldest of all, so first), the moments and NOW, scrolling sideways; opened at
 *  its right end, the newest and NOW in view, the beginning a scroll to the left. Older ones run off
 *  the column's own edge (the strip starts a margin left of it, for the outlines round a thumb).
 *  Where the strip runs on past an edge, that edge fades over a tile's width: a tile cut by the edge
 *  shows no scraps of its words (a fade, not a snap). */
@Composable
private fun Timeline(moments: List<SaveSlot>, chosen: SaveSlot?, now: Bitmap?, showsNow: Boolean, tight: Boolean, gap: Float,
                     busy: Boolean, beginning: (() -> Unit)?, pick: (Int) -> Unit) {
    val px = LocalPx.current
    val strip = rememberScrollState()
    LaunchedEffect(moments.size, strip.maxValue) { strip.scrollTo(strip.maxValue) }
    val fade = px * (entryWidth(tight) + gap)
    Box(Modifier.fillMaxWidth().layout { m, c ->
        // `.padding(.leading, -row)`: as wide again by a margin, placed a margin to the left.
        val extra = (Space.row * px).toInt()
        val p = m.measure(c.copy(maxWidth = c.maxWidth + extra, minWidth = c.minWidth + extra))
        layout(c.maxWidth, p.height) { p.place(-extra, 0) }
    }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        // A timeline edge's fade, clear at the edge over half a tile, then in over the rest.
        val w = size.width
        if (strip.value > 0) drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = fade),
            size = Size(fade, size.height), blendMode = BlendMode.DstIn)
        if (strip.value < strip.maxValue) drawRect(Brush.horizontalGradient(0f to Color.Black, 0.5f to Color.Transparent, 1f to Color.Transparent, startX = w - fade, endX = w),
            topLeft = Offset(w - fade, 0f), size = Size(fade, size.height), blendMode = BlendMode.DstIn)
    }, contentAlignment = Alignment.TopEnd) {   // `.defaultScrollAnchor(.trailing)` also lays a strip shorter than its column at the trailing end
        PixelHStack(Modifier.horizontalScroll(strip).pad(Space.row), alignment = Alignment.Top, spacing = gap) {
            if (beginning != null) Box(Modifier.clickable(enabled = !busy) { Sfx.play(Sfx.Tap); beginning() }
                .clearAndSetSemantics { role = Role.Button; contentDescription = RewindWords.BEGINNING_SPOKEN }) { VeryBeginning(tight) }
            for (s in moments) {
                val on = s.slot == chosen?.slot
                Box(Modifier.pad(Edges.Horizontal, if (s.isSeam) Space.row else 0f)
                    .clickable(enabled = !busy) { if (!on) { Sfx.play(Sfx.Tap); pick(s.slot) } }
                    .clearAndSetSemantics {
                        role = Role.Button; selected = on
                        contentDescription = if (s.isSeam) "${SaveFiles.SEAM_NAME}, ${SaveFiles.KEPT_NAME}, ${Format.date(s.date)}"
                                             else "${SaveFiles.label(s.kind)}, ${Format.date(s.date)}"
                    }) { Moment(s, on, tight) }
            }
            if (showsNow) NowMoment(now, tight)
        }
    }
}

/** Every entry's column, the rule for the whole timeline: exactly its tile's width (the gap between
 *  them is the strip's), its words wrapping inside it, never into the next. Only the seam stands
 *  further apart (a break either side). */
private fun entryWidth(tight: Boolean): Float = if (tight) SaveThumbSize.W else SaveThumbSize.LARGE_W

/** Every tile: its time, then its kind's short word (SaveFiles.tileLabel: the tile rule), the seam's
 *  in the place's cyan. */
@Composable
private fun Moment(s: SaveSlot, on: Boolean, tight: Boolean) {
    val theme = LocalTheme.current
    val library = LocalLibrary.current
    PixelVStack(Modifier.pixels(width = entryWidth(tight)), alignment = Alignment.Start, spacing = Space.tight) {
        Box(Modifier.pixelShadow(depth = 2f).chosenOutline(theme.amber, on = on)) {
            SaveThumb(library.picture(s), icon = SaveFiles.icon(s.kind), accent = on, large = !tight)
        }
        PixelVStack(alignment = Alignment.Start, spacing = 0f) {
            PixelText(Format.date(s.date), face = PixelFace.Small, color = if (on) theme.amber else theme.cream, maxLines = 1)
            PixelText(SaveFiles.tileLabel(s), face = PixelFace.Small, color = if (s.isSeam) theme.cyan else theme.muted)
        }
    }
}

/** The very beginning: no save, so no picture; its icon in the thumb. On a phone's sheet its kind's
 *  line goes, as the moments' do (its name already takes the column's two lines). */
@Composable
private fun VeryBeginning(tight: Boolean) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.pixels(width = entryWidth(tight)), alignment = Alignment.Start, spacing = Space.tight) {
        Box(Modifier.pixelShadow(depth = 2f)) { SaveThumb(null, icon = RewindWords.BEGINNING_ICON, accent = true, large = !tight) }
        PixelVStack(alignment = Alignment.Start, spacing = 0f) {
            PixelText(RewindWords.BEGINNING, face = PixelFace.Small, color = theme.cream)
            if (!tight) PixelText(RewindWords.BEGINNING_KIND, face = PixelFace.Small, color = theme.muted)
        }
    }
}

/** NOW: the current place in a cyan dashed frame; not a moment to tap. */
@Composable
private fun NowMoment(image: Bitmap?, tight: Boolean) {
    val theme = LocalTheme.current
    PixelVStack(Modifier.pixels(width = entryWidth(tight)).semantics(mergeDescendants = true) {}, alignment = Alignment.Start,
        spacing = Space.tight) {
        Box(Modifier.chosenOutline(theme.cyan, dash = DASH)) {
            SaveThumb(image, icon = "play", large = !tight)
            PixelText("NOW", Modifier.pad(Space.tight).background(theme.shroud(TAG_SHADE)).pad(Edges.Horizontal, Space.line),
                face = PixelFace.Small, color = theme.cyan)
        }
        PixelText(RewindWords.HERE, face = PixelFace.Small, color = theme.cyan)
    }
}

/** The chosen moment's card: SaveCard without a box, Rewind to here, and what happens to where you are. */
@Composable
private fun Card(chosen: SaveSlot?, tight: Boolean, busy: Boolean, refused: String?, modifier: Modifier, rewind: (SaveSlot) -> Unit) {
    val theme = LocalTheme.current
    val s = chosen ?: return
    PixelVStack(modifier.pixelCard(pad = if (tight) Space.panel else Wide.panelPad, raised = true),
        alignment = Alignment.Start, spacing = Space.screen) {
        SaveCard(s, SaveFiles.label(s).uppercase(), Modifier.fillMaxWidth(), headingAccent = true)
        PixelVStack(Modifier.fillMaxWidth(), alignment = Alignment.Start, spacing = Space.row) {
            PixelButton("Rewind to here", style = PixelButtonStyle.Primary, fullWidth = true, big = true, enabled = !busy,
                label = "Rewind to here, load this save") { rewind(s) }
            if (refused != null) PixelText(refused, face = PixelFace.Small, color = theme.red)
            else PixelText(RewindWords.KEPT, face = PixelFace.Small, color = theme.muted)
        }
    }
}

/** A game's moments as a page of its own, opened from "Rewind · N moments" on its page (the
 *  iPhone's take-back, 9 Dec 2026); gold, the shelf's colours. The game's name in the heading goes
 *  back to its page. Rewinding starts the game from that moment, where you are kept first as the
 *  seam (Library.keepPlace). NOW is the save Continue loads, so the timeline holds the others; the
 *  very beginning first, wherever there is such a save to come back from (Start again's confirm, as
 *  the page's Start a new game). */
@Composable
fun RewindPage(game: Game, onClose: () -> Unit, play: (Game, Int?) -> Unit = LocalPlay.current) {
    val theme = LocalTheme.current
    val library = LocalLibrary.current
    var refused by remember { mutableStateOf<String?>(null) }
    /** The very beginning chosen: Start again's confirm is up. */
    var startingAgain by remember { mutableStateOf(false) }
    val here = library.continueSave(game)
    val moments = library.moments(game).filter { it.slot != here?.slot }.reversed()
    Box(Modifier.fillMaxSize()) {
    PixelVStack(Modifier.fillMaxSize().background(theme.ink).verticalScroll(rememberScrollState()).pad(Space.screen),
        alignment = Alignment.Start, spacing = Space.screen) {
        RewindBoard(moments, now = here?.let { library.picture(it) }, showsNow = here != null,
            refused = refused, beginning = if (here == null) null else ({ startingAgain = true }),
            trailing = {
                PixelHStack(Modifier.weight(1f, fill = false).clickable { Sfx.play(Sfx.Back); onClose() }
                    .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = "Back to ${game.title}" },
                    spacing = Space.tight) {
                    PixelIcon("chevron-left", color = theme.cream)
                    PixelText(game.title, Modifier.weight(1f, fill = false), face = PixelFace.Small, color = theme.cream, maxLines = 1)
                }
                PixelText("· " + RewindWords.count(moments.count()), face = PixelFace.Small, color = theme.muted, softWrap = false)
            },
        ) { s ->
            // Where you are kept as a moment first; if it can't be, no rewind.
            when (library.keepPlace(game)) {
                is Library.Kept.Done, Library.Kept.Nothing -> { refused = null; play(game, s.slot) }
                Library.Kept.NoRoom -> refused = RewindWords.NO_ROOM
                Library.Kept.Failed -> refused = RewindWords.COULDNT_KEEP
            }
        }
        // Saves from another copy of the game may not load (Edition).
        if (Edition.mismatch(game)) PixelText("These saves were made with a different copy of the game, so some may not load.",
            face = PixelFace.Small, color = theme.red)
    }
    if (startingAgain) StartAgainDialog(game, close = { startingAgain = false }, play = play)
    }
}
