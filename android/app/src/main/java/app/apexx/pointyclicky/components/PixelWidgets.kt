// Twin: PixelWidgets.swift
package app.apexx.pointyclicky.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clipToBounds
import app.apexx.pointyclicky.design.Palette
import app.apexx.pointyclicky.design.uiScanlines
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import app.apexx.pointyclicky.models.PIXEL_STEPS_TOP
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import app.apexx.pointyclicky.app.Shot
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.Fill
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.NotchedRect
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.Wide
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelShadow
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.design.pixelOutline
import app.apexx.pointyclicky.models.Format
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Installs
import app.apexx.pointyclicky.models.LocalLibrary
import app.apexx.pointyclicky.services.Installer
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.downloadBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Segmented progress bar, the kind you watched fill while a floppy loaded. The bar is a whole
 *  number of blocks: whatever width it's given, the track and its border shrink to the last whole
 *  block (left-aligned), so a full bar always ends on a full block, never a gap. */
/** The bar's height, in pixels, unless a caller asks for another (ProgressLine's slim). */
const val PROGRESS_STANDARD = 6f

@Composable
fun PixelProgressBar(progress: Double, modifier: Modifier = Modifier, color: Color? = null, height: Float = PROGRESS_STANDARD) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val lit = color ?: theme.cyan
    Box(modifier.fillMaxWidth().height(ui(height + 2)).drawBehind {
        val segment = px * BLOCK; val gap = px; val border = px
        val count = maxOf(1, ((size.width - 2 * border + gap) / (segment + gap)).toInt())
        // Filled from the whole percentage printed beside it (Format.percent), so the two always agree:
        // 100% is every block, 99% never is; anything from 1% shows its first block (Fill.lit).
        val on = Fill.lit(count, Format.percent(progress) / 100.0)
        val inner = count * segment + (count - 1) * gap
        val w = inner + 2 * border
        drawRect(theme.edgeDark, Offset.Zero, Size(w, size.height))
        for (i in 0 until count) drawRect(if (i < on) lit else theme.edgeDark, Offset(border + i * (segment + gap), border), Size(segment, height * px))
        // The frame: a notched one-pixel line round the track, in the rect iOS pads half a pixel in.
        pixelOutline(NotchedRect.path(Size(w - px, size.height - px), px, Offset(px / 2, px / 2)), theme.edgeLight, px) // iOS pads it
    })
}
/** One block of the bar is this wide, with a one-pixel gap. */
private const val BLOCK = 3f

/** The one CONTINUE / PLAY button (Home, a game's page, THE END's first card): big, full width, with
 *  the caret blinking on the button in its ink (12 Nov 2026; back on 10 Dec: "feels dynamic and
 *  alive"). PLAY AGAIN once the playthrough has reached its ending, with no caret: `again` asks
 *  (StartAgainDialog: a new game, every save kept; THE END). A free game not on the device
 *  (`bringIn`): PLAY starts it coming in instead of playing it (Installer.pick). While the game is
 *  coming in there's nothing to play: the button is the download's bar (13 Nov 2026). */
@Composable
fun ContinueButton(game: Game, play: (Game, Int?) -> Unit, again: (() -> Unit)? = null, bringIn: (() -> Unit)? = null) {
    val library = LocalLibrary.current; val theme = LocalTheme.current
    if (Installs.stage[game.id] != null) { InstallBar(game); return }
    if (again != null && library.playthroughFinished(game)) {
        PixelButton(EndWords.PLAY_AGAIN.uppercase(), icon = "play", style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = again)
        return
    }
    Box(contentAlignment = Alignment.CenterStart) {
        if (bringIn != null && !library.isOnDevice(game)) {
            PixelButton("PLAY", trailing = "chevron-right", style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = bringIn)
        } else {
            val save = library.continueSave(game)
            PixelButton(if (save != null) "CONTINUE" else "PLAY", trailing = "chevron-right", style = PixelButtonStyle.Primary, fullWidth = true, big = true) {
                play(game, save?.slot)
            }
        }
        BlinkCursor(Modifier.pad(Edges.Leading, Space.header), color = theme.ink)
    }
}

/** A game coming in: the amber bar and its one caption (Installs.Stage.caption), wherever an
 *  install shows. Nothing while the game isn't on its way. */
@Composable
fun InstallBar(game: Game) {
    val theme = LocalTheme.current
    val stage = Installs.stage[game.id] ?: return
    val bytes = Installer.expecting(game.id)?.let { game.downloadBytes(it.route) }
    val stopping = Installs.stopping[game.id] == true
    PixelVStack(alignment = Alignment.Start, spacing = Space.tight) {
        PixelHStack(spacing = Space.gap) {
            PixelProgressBar(stage.bar, Modifier.weight(1f), color = if (stopping) theme.dim else theme.amber)
            if (!stopping) InstallStop(game)
        }
        PixelText(if (stopping) "Stopping…" else stage.caption(bytes?.let(Format::bytes)), face = PixelFace.Small, color = theme.muted)
    }
}

/** Every download bar can stop its download (14 Nov 2026): a ×, then STOP? to be sure. */
@Composable
private fun InstallStop(game: Game) {
    val theme = LocalTheme.current
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {
        if (asking) { Installs.stop(game.id); asking = false } else { asking = true; scope.launch { delay(3000); asking = false } }   // view-only: STOP? fades after 3 s, this button's own state
    }.semantics { contentDescription = if (asking) "Tap again to stop downloading ${game.shortTitle}" else "Stop downloading ${game.shortTitle}" }) {
        if (asking) PixelText("STOP?", face = PixelFace.Small, color = theme.amber) else PixelIcon("close", color = theme.muted)
    }
}

/** A size under its button: small, muted, centred. Only a size we've measured; nothing without one. */
@Composable
fun SizeLine(bytes: Long?, words: SizeWords = SizeWords.Download) {
    val theme = LocalTheme.current
    bytes ?: return
    val size = Format.bytes(bytes)
    val text = when (words) { SizeWords.Download -> "$size to download"; SizeWords.Install -> "$size to install"; is SizeWords.From -> "${words.lead} · $size" }
    PixelText(text, Modifier.fillMaxWidth(), face = PixelFace.Small, color = theme.muted, align = TextAlign.Center)
}

sealed class SizeWords {
    /** "12.4 MB to download" */
    data object Download : SizeWords()
    /** "1.1 GB to install": files already here, going in */
    data object Install : SizeWords()
    /** "From your GOG library · 5.47 GB" */
    data class From(val lead: String) : SizeWords()
}

/** Shown and hidden in steady beats while `active` (iOS's `.blinking`): the caret, the TV button's lamp. Steady
 *  with motion off and in a store shot; restarted whenever stillness changes, and lit first, so motion going off
 *  mid-blink never leaves it dark. */
@Composable
fun Blinking(active: Boolean, content: @Composable () -> Unit) {
    val still = Shot.name != null || reduceMotion() || !active
    var on by remember { mutableStateOf(true) }
    LaunchedEffect(still) { on = true; while (!still) { delay(530); on = !on } }
    Box(Modifier.alpha(if (on) 1f else 0f)) { content() }
}

/** A blinking block cursor, like a prompt waiting for you. Steady with motion off ("Remove
 *  animations", Twin's mapping for Reduce Motion) and in a store shot, so every take shows it lit. */
@Composable
fun BlinkCursor(modifier: Modifier = Modifier, color: Color? = null) {
    val theme = LocalTheme.current
    Blinking(true) { Box(modifier.pixels(CARET_W, CARET_H).background(color ?: theme.amber).clearAndSetSemantics {}) }
}
/** The caret: four wide, a line of text tall. */
private const val CARET_W = 4f
private const val CARET_H = 7f

/** "READY TO PLAY!": the moment an install lands on a game's page (12 Nov 2026). One line
 *  in the display caps over the big button, flashing like a 1990s score banner, with the success
 *  blip and a light tap. Motion off: no flashing, just the hold. */
@Composable
fun ReadyToPlay(done: () -> Unit) {
    val theme = LocalTheme.current
    val view = androidx.compose.ui.platform.LocalView.current
    val still = reduceMotion()
    var lit by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        Sfx.play(Sfx.Download)
        view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
        if (!still) { repeat(6) { delay(130); lit = !lit }; lit = true }
        delay(2600)
        done()
    }
    Box(Modifier.fillMaxWidth().alpha(if (lit) 1f else 0f).semantics { contentDescription = "Ready to play" }, contentAlignment = Alignment.Center) {
        PixelHStack(Modifier.pixelShadow(depth = 1f), spacing = Space.gap) {
            QualityMark(best = false)
            PixelText("READY TO PLAY!", face = PixelFace.Display, color = theme.amber)
        }
    }
}

/** Small coloured label: INSTALLED, FREE, 3.2 MB... */
@Composable
fun PixelBadge(text: String, modifier: Modifier = Modifier, color: Color? = null, ink: Color? = null) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val fill = color ?: theme.cyan
    Box(modifier.drawBehind { pixelFill(NotchedRect.path(size, px), fill) }.padding(horizontal = ui(Space.tight), vertical = ui(Space.line))) {
        PixelText(text.uppercase(), face = PixelFace.Small, color = ink ?: theme.ink, maxLines = 1, softWrap = false)
    }
}

/** EXPERIMENTAL: a game that runs but not yet the way the list's games do. Raised, in red ink. */
@Composable
fun ExperimentalBadge(modifier: Modifier = Modifier) {
    val theme = LocalTheme.current
    PixelBadge("Experimental", modifier, color = theme.raised, ink = theme.red)
}

/** Section title with a dotted leader line, in the style of a 90s menu. */
@Composable
fun SectionHeader(
    title: String, action: (() -> Unit)? = null, actionTitle: String = "See all",
    /** The title in amber: Home heads its hero so (Playing now). */
    accent: Boolean = false,
    /** A quiet word at the leader's end (when it was last played). */
    note: String? = null,
    /** The action in amber, as Home draws its Library link. */
    actionAccent: Boolean = false,
) {
    val theme = LocalTheme.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(Space.gap)), Alignment.Bottom) {
        // The title takes its width first; the leader fills what's left. A title wider than its row wraps, as iOS's.
        PixelText(title.uppercase(), face = PixelFace.Display, color = if (accent) theme.amber else theme.cream)
        DottedLeader(Modifier.weight(1f).padding(bottom = ui(1f)))
        if (note != null) PixelText(note, face = PixelFace.Small, color = theme.muted, maxLines = 1, softWrap = false)
        if (action != null) Box(Modifier.clickable { Sfx.play(Sfx.Tap); action() }) {
            PixelText(actionTitle, color = if (actionAccent) theme.amber else theme.cyan, maxLines = 1, softWrap = false)
        }
    }
}

/** A dot every two pixels. */
@Composable
fun DottedLeader(modifier: Modifier = Modifier) {
    val px = LocalPx.current; val theme = LocalTheme.current
    Box(modifier.height(ui(1f)).drawBehind {
        val n = (size.width / (px * PITCH)).toInt()
        for (i in 0 until n) drawRect(theme.dim, Offset(i * PITCH * px, 0f), Size(px, px))
    })
}

/** A message that slides in then away: on the shelf from the bottom, in a game from the top, always
 *  in the Overlay law's room (`OverlayRoom`'s `edge`: clear of the safe area and its margins on every
 *  side, as every box is). The icon says how it went. */
@Composable
fun PixelToast(message: String, modifier: Modifier = Modifier, icon: String = "check", color: Color? = null) {
    val theme = LocalTheme.current
    Row(
        modifier.uiScanlines().pixelShadow().pixelPanel(fill = theme.raised).padding(horizontal = ui(Space.panel), vertical = ui(Space.header)),
        Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically,
    ) {
        PixelIcon(icon, color = color ?: theme.amber)
        PixelText(message, color = theme.cream)
    }
}

/** Filing-cabinet tabs, the one look for every set of tabs in the app (docs/STYLE.md, "Tabs"; Simon,
 *  14 Dec 2026, B with a 2 px gap): a `tight` step below the top of what they sit in, every tab the
 *  same height and its own word's width (15 Dec 2026: "I prefer the tabs to fit the text
 *  across the board"), each word centred on its tab; the open tab is the page
 *  it opens onto come up into the row (the page's fill, a light edge on its top and sides, nothing at
 *  its foot: one piece with the page); the others sit back in the surface the row stands on (that
 *  surface a shade darker, no edge). A pane's, a dialog's (as its title, in its bar), the in-game
 *  Settings' (Options | Controls); the tray is the only other tab row. Where the row and the page are
 *  the same colour (a screen's, a panel's), a light rule along the row's foot, broken under the open
 *  tab, says where the page begins; in a title bar the bar's foot does. The tray (PixelTabBar) is the
 *  only other row of tabs, and it is not these. `star`: the tab that wears the small gold star after its word (Library's PERFECTION once earned,
 *  13 Nov 2026). The open tab changes at once: nothing fades or slides. */
@Composable
fun <T> PixelTabs(items: List<Pair<T, String>>, selection: T, onSelect: (T) -> Unit, star: T? = null) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val surface = LocalTabsSurface.current
    val inBar = surface?.bar == true
    // The page the open tab opens onto: the surface the tabs are drawn in says, else the screen's ink.
    val page = surface?.page ?: theme.ink
    val ground = surface?.ground ?: theme.ink
    SelectionFeel(selection)
    @Composable fun label(item: Pair<T, String>, on: Boolean, modifier: Modifier = Modifier) =
        Row(modifier, Arrangement.spacedBy(ui(Space.tight)), Alignment.CenterVertically) {
            PixelText(item.second.uppercase(), face = if (inBar) PixelFace.Display else PixelFace.Small,
                color = if (on) theme.amber else if (inBar) theme.ink else theme.muted, maxLines = 1, softWrap = false)
            if (star == item.first) GoldStar(GoldStar.Size.Small)
        }
    Row(
        (if (inBar) Modifier.fillMaxHeight() else Modifier.fillMaxWidth().pad(Edges.Top, Space.tight))
            // The row's rule (the page's top edge), where the row and the page are one colour: the open
            // tab, drawn over it, breaks it.
            .drawBehind { if (!inBar) drawRect(theme.edgeLight, Offset(0f, size.height - px), Size(size.width, px)) },
        Arrangement.spacedBy(ui(1f)), Alignment.Bottom,
    ) {
        for (item in items) {
            val on = item.first == selection
            Box(
                Modifier
                    .then(if (inBar) Modifier.fillMaxHeight() else Modifier)
                    .drawBehind {
                        // The open tab's fill reaches a pixel past the row's foot, over the row's rule: no seam
                        // between tab and page. A closed tab sits back: the surface a shade darker, no edge,
                        // the row's rule running on across its foot.
                        val body = Size(size.width, size.height + if (on) px else 0f)
                        pixelFill(tabPath(body, px), if (on) page else ground)
                        if (!on) pixelFill(tabPath(size, px), Palette.black.copy(alpha = TAB_RECESS))
                        if (on) pixelOutline(tabPath(Size(size.width - px, size.height - px / 2), px, Offset(px / 2, px / 2)), theme.edgeLight, px) // iOS pads it
                        else if (!inBar) drawRect(theme.edgeLight, Offset(0f, size.height - px), Size(size.width, px))
                    }
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { if (!on) { Sfx.play(Sfx.Tap); onSelect(item.first) } }
                    .semantics { selected = on }
                    .padding(horizontal = ui(Space.header))
                    .then(if (inBar) Modifier else Modifier.padding(vertical = ui(Space.row))),
                contentAlignment = Alignment.Center,
            ) {
                label(item, on)
            }
        }
    }
}

/** How much darker than its surface a tab that isn't open is. */
private const val TAB_RECESS = 0.25f

/** Where a row of tabs is drawn (PixelTabs): the surface it stands on, the page its open tab opens
 *  onto, and whether it is a title bar (the tabs as tall as its row, the bar's foot the page's edge). */
data class TabsSurface(val ground: Color, val page: Color, val bar: Boolean = false)

/** Set by the box the tabs sit in (PixelDialog); null on a screen's ink. */
val LocalTabsSurface = staticCompositionLocalOf<TabsSurface?> { null }

/** A row of small filters over a list (Add › Games: All · Hall of Fame · Free · Your GOG; Simon,
 *  4 Dec 2026). Lighter than the tabs above it, so it reads as a way of looking at the same list,
 *  not another page: each word in a notched box, the picked one raised with a light edge, the
 *  others muted on the dark edge colour. Only ever filters: tabs are always PixelTabs (STYLE.md,
 *  "Tabs"; the app's uxlint holds it). */
@Composable
fun <T> PixelFilter(items: List<Pair<T, String>>, selection: T, onSelect: (T) -> Unit) {
    SelectionFeel(selection)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically) {
        for ((key, title) in items) {
            val on = key == selection
            FilterBox(title, on, modifier = Modifier
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { if (!on) { Sfx.play(Sfx.Tap); onSelect(key) } }
                .semantics { selected = on })
        }
    }
}

/** A setting in steps between two words (Behind the game: Black ▮▮▮ Glow; the mixer's Off ▮▮▮
 *  Full; Simon, 6 and 13 Dec 2026): the words are the two ends, the cells between them the steps,
 *  lit up to the pick, and an end lit when it is the pick, so the top reads as the top of the scale
 *  and the bottom as the bottom. A tap picks; the ends are the filters' boxes (FilterBox), no slider.
 *  Every stepped control has exactly `PIXEL_STEPS_MIDDLE` steps between its ends (13 Dec 2026:
 *  five levels, 0, 25, 50, 75 and 100%, so the half is always there); a two-way switch (Subtitles'
 *  Off | On) is the same ends with none between (`PixelStepsPair`), and a few named choices (Scanlines'
 *  Off | Game | Everywhere) are the ends' boxes in a row, one per word (`PixelStepsChoice`). `upright`: standing in a column,
 *  the high end at the top (fight mode's Fight keys beside the game).
 *  Spoken as one adjustable control (iOS's `accessibilityAdjustableAction`): Compose's progress range
 *  with `setProgress`. `enabled` false: dimmed and untappable (Speech in a game without voices).
 *  Every cell and end is a 48 dp target: Compose widens a small pointer target's touch to the
 *  platform's minimum (iOS's TapArea, 44 points: Android's own furniture, android/DECISIONS.md). */
@Composable
fun PixelSteps(low: String, high: String, level: Int, label: String, enabled: Boolean = true, upright: Boolean = false, onPick: (Int) -> Unit) =
    Steps(low, high, PIXEL_STEPS_TOP, level, label, enabled, upright, onPick = onPick)

/** A two-way switch in the steps' family: the two ends, no steps between (Subtitles: Off | On). */
@Composable
fun PixelStepsPair(low: String, high: String, on: Boolean, label: String, enabled: Boolean = true, onPick: (Boolean) -> Unit) =
    PixelStepsChoice(listOf(low, high), if (on) 1 else 0, label, enabled) { onPick(it == 1) }

/** Named choices in the steps' family, one box per word, the pick lit (Scanlines: Off | Game |
 *  Everywhere); `pick` is the word's place, from 0. */
@Composable
fun PixelStepsChoice(words: List<String>, pick: Int, label: String, enabled: Boolean = true, onPick: (Int) -> Unit) =
    Steps(words.first(), words.last(), maxOf(words.size - 1, 1), pick, label, enabled, false, words, onPick)

@Composable
private fun Steps(low: String, high: String, steps: Int, level: Int, label: String, enabled: Boolean, upright: Boolean,
                  words: List<String>? = null, onPick: (Int) -> Unit) {
    val px = LocalPx.current; val theme = LocalTheme.current
    fun pick(v: Int) { if (enabled && v != level) { Sfx.play(Sfx.Tap); onPick(v) } }
    SelectionFeel(level)
    val speech = Modifier.alpha(if (enabled) 1f else DIMMED).clearAndSetSemantics {
        contentDescription = label
        stateDescription = words?.let { it[level.coerceIn(0, it.size - 1)] } ?: if (level == 0) low else if (level == steps) high else "$level of $steps"
        progressBarRangeInfo = ProgressBarRangeInfo(level.toFloat(), 0f..steps.toFloat(), steps - 1)
        if (enabled) setProgress { v -> pick(v.roundToInt().coerceIn(0, steps)); true }
    }
    @Composable fun end(word: String, at: Int) =
        FilterBox(word, false, lit = level == at, grey = !enabled, modifier = Modifier.clickable(remember { MutableInteractionSource() }, null, enabled = enabled) { pick(at) })
    @Composable fun cell(i: Int, size: Modifier) {
        val lit = i <= level && enabled
        Box(
            size.drawBehind {
                pixelFill(NotchedRect.path(this.size, px), if (lit) theme.amber else theme.edgeDark)
                pixelOutline(NotchedRect.path(Size(this.size.width - px, this.size.height - px), px, Offset(px / 2, px / 2)), if (lit) theme.edgeLight else theme.raised, px) // iOS pads it
            }.clickable(remember { MutableInteractionSource() }, null, enabled = enabled) { pick(i) },
        )
    }
    if (upright) {
        // As tall as a step is wide, the high end at the top.
        Column(speech, Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterHorizontally) {
            end(high, steps)
            for (i in (1 until steps).reversed()) cell(i, Modifier.pixels(Space.step, Space.step))
            end(low, 0)
        }
    } else {
        Row(Modifier.height(IntrinsicSize.Min).then(speech), Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically) {
            if (words != null) {
                // Named choices: every level a word in an end's box, no cells.
                words.forEachIndexed { i, w -> end(w, i) }
            } else {
                end(low, 0)
                for (i in 1 until steps) cell(i, Modifier.width(ui(Space.step)).fillMaxHeight())
                end(high, steps)
            }
        }
    }
}

/** A control that can't be used here, drawn faded: the steps, the tickboxes (PixelCheckbox),
 *  the settings' names (SettingName). The one dimming of a control (iOS's PixelSteps.dimmed). */
const val DIMMED = 0.35f

/** One word in a notched box: the filters' (PixelFilter) and the steps' two ends (PixelSteps). On:
 *  raised, with a light edge; off: muted on the dark edge colour; lit: the accent, as a lit step is
 *  (a step's end when it's the chosen level). `grey`: a dimmed control's (iOS's saturation 0): lit
 *  draws as raised. `modifier` carries the tap. (iOS's `small`, the iPad's filters, and `big`, the
 *  Adventure Deck's steps, are big screens' and wait for them.) */
@Composable
private fun FilterBox(word: String, on: Boolean, modifier: Modifier, lit: Boolean = false, grey: Boolean = false) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val accent = lit && !grey
    val fill = if (accent) theme.amber else if (on || lit) theme.raised else theme.edgeDark
    val edge = if (accent || on || lit) theme.edgeLight else theme.raised
    Box(
        Modifier
            .drawBehind {
                pixelFill(NotchedRect.path(size, px), fill)
                pixelOutline(NotchedRect.path(Size(size.width - px, size.height - px), px, Offset(px / 2, px / 2)), edge, px) // iOS pads it
            }
            .then(modifier)
            .padding(horizontal = ui(Space.header), vertical = ui(Space.row)),
    ) {
        PixelText(word.uppercase(), face = PixelFace.Small, color = if (accent) theme.ink else if (on) theme.cream else theme.muted,
            maxLines = 1, softWrap = false)
    }
}

/** A tab: notched at the top two corners, square and open at the bottom. Filled in its own rect and
 *  stroked in that rect padded half a pixel in, as iOS's TabShape. */
private fun tabPath(s: Size, n: Float, at: Offset = Offset.Zero): Path = Path().apply {
    val x0 = at.x; val y0 = at.y; val x1 = at.x + s.width; val y1 = at.y + s.height
    moveTo(x0, y1); lineTo(x0, y0 + n); lineTo(x0 + n, y0 + n); lineTo(x0 + n, y0)
    lineTo(x1 - n, y0); lineTo(x1 - n, y0 + n); lineTo(x1, y0 + n); lineTo(x1, y1)
}

/** The name of a pane, top left, in the display caps. One per screen. */
@Composable
fun ScreenTitle(title: String) {
    PixelText(title.uppercase(), face = PixelFace.Display, color = LocalTheme.current.cream)
}

/** The dimmed backdrop every dialog sits on. A box with a ✕ (CloseButton) also closes by a tap on
 *  the dim, and by nothing else (no swipe: STYLE.md, "One close"); a box without one is asking
 *  something and waits for its answer. The ✕ is the one source: nothing passes the Overlay a dismiss
 *  of its own. Everything beneath is hidden from TalkBack (Twin's mapping: a covering page).
 *
 *  The Overlay law (15 Nov 2026; all four sides, 13 Dec 2026): a box never goes past the
 *  screen and never comes near its edges. It keeps clear of the safe area on every side (the
 *  camera's cutout, the system bars, the gesture bar: `WindowInsets.safeDrawing`, so it holds over
 *  play too, which draws under them) by `dialogMargin` above and below and `screen` at the sides,
 *  and never nearer a side of the screen than `dialogMargin` (`overlayClear`). What's in the room
 *  left is one of the two kinds (`OverlayKind`, PixelDialog's `kind`). The box is centred on the
 *  window wherever the Overlay starts (OverlayPlace; iOS's upstairs, over the Adventure Deck, is a big screen's). */
@Composable
fun Overlay(content: @Composable () -> Unit) {
    val theme = LocalTheme.current
    // What the box's ✕ does, as its CloseButton says it.
    val close = remember { OverlayClose() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().background(theme.scrim).clickable(remember { MutableInteractionSource() }, null) { close.run?.invoke() })
        OverlayRoom { CompositionLocalProvider(LocalOverlayClose provides close, content = content) }
    }
}

/** The Overlay law's room without the dim: the box in it centred (Overlay), or at its top or its foot
 *  (`edge`: a toast, PixelToast, which asks nothing and takes no tap). The one place a box is placed. */
@Composable
fun OverlayRoom(edge: VerticalEdge? = null, content: @Composable () -> Unit) {
    val px = LocalPx.current
    val density = LocalDensity.current; val dir = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing
    val clear = overlayClear(
        Edges4(safe.getTop(density) / px, safe.getLeft(density, dir) / px, safe.getBottom(density) / px, safe.getRight(density, dir) / px))
    OverlayPlace(clear, edge, content)
}

/** A room's top or foot (SwiftUI's `VerticalEdge`): where OverlayRoom puts a toast. */
enum class VerticalEdge { Top, Bottom }

/** Where an Overlay's box sits (iOS's OverlayPlace): sized in the law's room, then centred on the
 *  window, moved only as far as it must to stay in the room. Centring in the room put the box
 *  off-centre wherever the safe area isn't even (a phone on its side with its cutout down one side).
 *  A box that fills the room is where it always was. `room` is from the window's edges
 *  (`overlayClear`); an Overlay that starts inside the window (a pushed page's, under its Back) takes
 *  off what it doesn't reach, never nearer its own edge than a screen step (iOS's `clear(of:)`). */
@Composable
private fun OverlayPlace(room: Edges4, edge: VerticalEdge?, content: @Composable () -> Unit) {
    val px = LocalPx.current
    // Where this Overlay is in the window and the window's size, read at placement (layout reads them).
    val at = remember { mutableStateOf(Rect.Zero) }
    val window = remember { mutableStateOf(Size.Zero) }
    Layout(content, Modifier.fillMaxSize().onPlaced { c ->
        val o = c.positionInWindow(); val r = c.findRootCoordinates().size
        at.value = Rect(o.x, o.y, o.x + c.size.width, o.y + c.size.height)
        window.value = Size(r.width.toFloat(), r.height.toFloat())
    }) { measurables, constraints ->
        val w = constraints.maxWidth; val h = constraints.maxHeight
        val f = at.value; val win = if (window.value == Size.Zero) Size(w.toFloat(), h.toFloat()) else window.value
        val side = Space.screen * px
        fun edge(clear: Float, reach: Float) = maxOf(clear * px - reach, side).roundToInt()
        val l = edge(room.leading, f.left); val t = edge(room.top, f.top)
        val r = edge(room.trailing, win.width - f.right); val b = edge(room.bottom, win.height - f.bottom)
        val inW = maxOf(0, w - l - r); val inH = maxOf(0, h - t - b)
        val placeables = measurables.map { it.measure(Constraints(maxWidth = inW, maxHeight = inH)) }
        layout(w, h) {
            fun at(mid: Int, length: Int, lo: Int, hi: Int) = minOf(maxOf(mid - length / 2, lo), maxOf(lo, hi - length))
            val midX = (win.width / 2 - f.left).roundToInt(); val midY = (win.height / 2 - f.top).roundToInt()
            placeables.forEach { p ->
                val y = when (edge) { VerticalEdge.Top -> t; VerticalEdge.Bottom -> maxOf(t, h - b - p.height); null -> at(midY, p.height, t, h - b) }
                p.place(at(midX, p.width, l, w - r), y)
            }
        }
    }
}

/** What closes the box an Overlay holds: its ✕'s action, said by the CloseButton once it is placed
 *  (not state: saying it never redraws anything), for the tap on the dim. iOS says it as a preference
 *  its own Overlay reads; here each Overlay hands its own down (LocalOverlayClose), so an Overlay
 *  further out never hears it. */
class OverlayClose {
    var run: (() -> Unit)? = null
    /** The ✕ that said it last (a box swapped for another: the old one's going never clears the new one's). */
    var owner: Any? = null
}

/** The Overlay a box is on: where its ✕ (CloseButton) says how it closes. */
val LocalOverlayClose = staticCompositionLocalOf<OverlayClose?> { null }

/** The one way to close a box you opened (STYLE.md, "One close"): the ✕ at the right of its title
 *  bar, the same everywhere: the 12-pixel icon at the one pixel, the bar's section gap (`Space.screen`)
 *  between it and whatever is beside it (in a row whose own spacing is `Space.gap`), a 48 dp target.
 *  Its colour follows the bar (ink on the accent, cream on a dark panel or NudgeAI's purple). The ✕
 *  means close and nothing else (leaving a game is the door). TalkBack says "Close". `outside`: a tap
 *  on the dim closes the box as this does (off while that would lose typed words). */
@Composable
fun CloseButton(color: Color? = null, outside: Boolean = true, enabled: Boolean = true, action: () -> Unit) {
    val theme = LocalTheme.current
    val overlay = LocalOverlayClose.current
    val id = remember { Any() }
    val press = { Sfx.play(Sfx.Back); action() }
    val now by rememberUpdatedState(Triple(enabled, outside, press))
    DisposableEffect(overlay) { onDispose { if (overlay?.owner === id) overlay.run = null } }
    // On an Overlay, a tap on the dim closes it too, as this does (and not while it can't). Said only by
    // a ✕ that is placed: of a title bar's two forms (FirstThatFits' probe, or the form not shown) only
    // the one on screen (iOS's preference, read by its own Overlay alone).
    Box(Modifier.onPlaced {
        overlay?.owner = id
        overlay?.run = { val (on, dim, go) = now; if (on && dim) go() }
    }.pad(Edges.Leading, Space.barGap)
        .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button) { press() }
        .semantics { contentDescription = "Close" }) {
        PixelIcon("close", color = color ?: theme.cream)
    }
}

/** Four sides, in the app's pixels. */
data class Edges4(val top: Float, val leading: Float, val bottom: Float, val trailing: Float)

/** How far in from each side of the screen an overlaid box must keep (the Overlay law; iOS's
 *  `Overlay.clear` for an overlay that covers the window): the safe area and its margin
 *  (`dialogMargin` above and below, `screen` at the sides), never less than `dialogMargin` from
 *  the screen's edge. In the app's pixels, as `safe` is. */
fun overlayClear(safe: Edges4): Edges4 {
    fun edge(s: Float, margin: Float) = maxOf(maxOf(s + margin, Space.dialogMargin), Space.screen)
    // Across, the two sides keep the same room (the wider's), so a box as wide as the room is still
    // centred where the safe area isn't even (a cutout down one side).
    val across = maxOf(edge(safe.leading, Space.screen), edge(safe.trailing, Space.screen))
    return Edges4(edge(safe.top, Space.dialogMargin), across, edge(safe.bottom, Space.dialogMargin), across)
}

/** The two kinds of box an Overlay holds (13 Dec 2026), one rule each, both inside the
 *  Overlay law's room. PixelDialog draws both. */
enum class OverlayKind {
    /** A fixed card (the pause menu, a yes/no, the type box): a fixed layout, as wide as its
     *  measure (`width`) and as tall as its content. Its buttons are its footer. On a screen too
     *  short for it (the law's net, never its design) its content scrolls as a sheet's does. */
    Card,
    /** A scrolling sheet, for content that can grow (the in-game Settings, the hint sheet, a readme,
     *  a list, a long message): never wider than `Space.sheet`, its body scrolling with our scroll
     *  bar, a ✕ in its title bar, and any buttons that act (Install) in a fixed bar at its foot that
     *  never scrolls away. */
    Sheet,
}

/** A yes/no: the question in the tab, one line on what it means, Keep on the left and the deed,
 *  in red, on the right. `extra`: anything the choice needs between the message and the buttons. */
@Composable
fun ConfirmDialog(
    title: String, message: String, deed: String, keep: String = "Keep it", icon: String? = null,
    extra: (@Composable () -> Unit)? = null, cancel: () -> Unit, confirm: () -> Unit,
) {
    val theme = LocalTheme.current
    Overlay {
        PixelDialog(title, footer = {
            PixelHStack(Modifier.fillMaxWidth(), spacing = Space.gap) {
                PixelButton(keep, Modifier.weight(1f), style = PixelButtonStyle.Secondary, fullWidth = true, action = cancel)
                PixelButton(deed, Modifier.weight(1f), icon = icon, style = PixelButtonStyle.Danger, fullWidth = true, action = confirm)
            }
        }) {
            PixelVStack(alignment = Alignment.Start, spacing = Space.header) {
                PixelText(message, color = theme.cream)
                extra?.invoke()
            }
        }
    }
}

/** The app's own scroll bar (15 Nov 2026): a pixel track down the right edge with the
 *  accent for where you are, there for as long as there's more than fits (never fading away). */
@Composable
fun Modifier.pixelScrollBar(state: ScrollState): Modifier {
    val px = LocalPx.current; val theme = LocalTheme.current
    return drawWithContent {
        drawContent()
        val visible = size.height; val content = visible + state.maxValue
        if (state.maxValue <= 0) return@drawWithContent
        val track = visible - px * Space.gap * BOTH_ENDS
        val thumb = maxOf(px * Space.screen, Math.round(track * visible / content / px) * px)
        val along = (state.value.toFloat() / state.maxValue).coerceIn(0f, 1f)
        val y = Math.round((track - thumb) * along / px) * px
        val x = size.width - px * Space.line - px * Space.tight
        val top = px * Space.gap
        drawRect(theme.edgeDark, Offset(x, top), Size(px * Space.tight, track))
        drawRect(theme.amber, Offset(x, top + y), Size(px * Space.tight, thumb))
    }
}

/** Classic dialogue-box style frame with a title tab. Every dialog is `width` wide (the room the
 *  Overlay leaves, if narrower); a sheet's (`kind`, OverlayKind) is capped at `Space.sheet`. `note`:
 *  a short note at the right of the title bar (`mark` before it: the hint screen's gold ticket, its
 *  pass held). `action`: the header chip (STYLE.md, "The header chip"): at most one per title bar, the
 *  one deed about the box's own subject, after the note; never a close. `footer`: the buttons
 *  (Install, Keep / the deed), always in view below the content, which scrolls on its own when the
 *  screen is short (15 Nov 2026); never one that only closes: that is `close`.
 *  `close`: a box you opened: its one way to close, the ✕ at the right of the title bar (CloseButton);
 *  the note and action stay in the bar beside it where they fit, and take their own line under the
 *  bar where they don't. `outsideCloses`: with `close`, a tap on the dim closes it too (STYLE.md, "One
 *  close"); false while closing would lose something typed and not yet sent (the type box with words
 *  in its field). `tabs`: a box whose content switches between views (the in-game Settings: Options |
 *  Controls): its PixelTabs are its title (14 Dec 2026): the box's `icon`, then the tabs in the
 *  bar, filing cabinet, a `tight` step below the bar's top and standing on its foot, the open one
 *  running into the page; the title's word goes. (iOS's fallback, the tabs on their own line where the
 *  bar has no room, is a narrow side panel's: big screens only.) Nothing inside is ever drawn outside
 *  the box (14 Dec 2026): clipped to it. */
@Composable
fun PixelDialog(
    title: String, width: Float = Space.dialog, kind: OverlayKind = OverlayKind.Card, note: String? = null, mark: (@Composable () -> Unit)? = null, action: Pair<String, () -> Unit>? = null,
    footer: (@Composable () -> Unit)? = null, close: (() -> Unit)? = null, closeEnabled: Boolean = true, outsideCloses: Boolean = true,
    tabs: (@Composable () -> Unit)? = null, icon: String? = null,
    /** What NudgeAI's answer had behind it (SourceDots), at the bar's right end: the recap, a hint. */
    source: AnswerSource? = null, content: @Composable () -> Unit,
) {
    val theme = LocalTheme.current
    Column(Modifier.uiScanlines().pixelShadow(depth = 2f).pixelPanel(fill = theme.panel).clipToBounds()
        .pixels(maxWidth = if (kind == OverlayKind.Sheet) minOf(width, Space.sheet) else width)) {
        val notes = mark != null || note != null || action != null
        @Composable fun bar(withNotes: Boolean) = TitleBar(title, if (withNotes) note else null, if (withNotes) mark else null,
            if (withNotes) action else null, close, closeEnabled, outsideCloses, tabs, icon, source)
        if (close != null && notes) {
            // The note and action beside the ✕ where they fit; else on their own line under the bar.
            FirstThatFits(Modifier.fillMaxWidth(), probe = { bar(true) }, first = { bar(true) }, then = {
                Column {
                    bar(false)
                    UnderBar(note, mark, action)
                }
            })
        } else bar(true)
        // The content scrolls inside the room left (iOS's ViewThatFits: as it is, else in a ScrollView).
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f, fill = false).pixelScrollBar(scroll).verticalScroll(scroll).padding(ui(Space.panel))) { content() }
        // Scrolling: the content ends at a rule with a row's space under it, so a line cut by the
        // scroll never runs into the footer's buttons (the hint offer's small print sat under
        // the way out, 29 Nov 2026). Content that fits brings its own padding.
        if (footer != null && scroll.maxValue > 0) { PixelRule(theme.edgeDark); Spacer(Modifier.height(ui(Space.row))) }
        if (footer != null) Box(Modifier.padding(start = ui(Space.panel), end = ui(Space.panel), bottom = ui(Space.panel))) { footer() }
    }
}

/** The title bar: the title (or its icon and tabs), the note and action, and the ✕ of a box you
 *  opened. One pixel more above than below: the display capitals fill the top seven rows of their
 *  eight, so this puts their cap height on the bar's centre (STYLE.md, "One optical centre"). */
@Composable
private fun TitleBar(title: String, note: String?, mark: (@Composable () -> Unit)?, action: Pair<String, () -> Unit>?,
                     close: (() -> Unit)?, closeEnabled: Boolean, outsideCloses: Boolean, tabs: (@Composable () -> Unit)?, icon: String?,
                     source: AnswerSource?) {
    val theme = LocalTheme.current
    val words = theme.ink
    val down = Space.row
    // Everything but the tabs keeps the bar's padding; the tabs run from a `tight` step below its top to its foot.
    val padded = Modifier.pad(Edges.Top, down + Space.line).pad(Edges.Bottom, down)
    Row(
        Modifier.fillMaxWidth().background(theme.amber).height(IntrinsicSize.Min).padding(horizontal = ui(Space.header)),
        Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically,
    ) {
        if (tabs != null) {
            if (icon != null) PixelIcon(icon, padded.pad(Edges.Trailing, Space.barGap), color = words)
            Box(Modifier.fillMaxHeight().pad(Edges.Top, Space.tight), contentAlignment = Alignment.BottomStart) {
                CompositionLocalProvider(LocalTabsSurface provides TabsSurface(ground = theme.amber, page = theme.panel, bar = true), content = tabs)
            }
        } else {
            PixelText(title.uppercase(), padded, face = PixelFace.Display, color = words)
        }
        Spacer(Modifier.weight(1f))
        if (mark != null) Box(padded) { mark() }
        if (note != null) PixelText(note, padded.smallOnBarCentre(), face = PixelFace.Small, color = words, maxLines = 1, softWrap = false)
        if (action != null) ChipButton(action, padded.smallOnBarCentre())
        if (source != null) SourceDots(source, words, padded)
        if (close != null) Box(padded) { CloseButton(color = words, outside = outsideCloses, enabled = closeEnabled, action = close) }
    }
}

/** The note and action on their own line under the bar: on one line if they fit, the action under it if not. */
@Composable
private fun UnderBar(note: String?, mark: (@Composable () -> Unit)?, action: Pair<String, () -> Unit>?) {
    val theme = LocalTheme.current
    val words = theme.amber
    Box(Modifier.pad(Edges.Horizontal, Space.panel).pad(Edges.Top, Space.panel)) {
        FirstThatFits(Modifier.fillMaxWidth(), probe = {
            PixelHStack(alignment = Alignment.CenterVertically) {
                mark?.invoke(); if (note != null) PixelText(note, face = PixelFace.Small, maxLines = 1, softWrap = false); if (action != null) ChipButton(action)
            }
        }, first = {
            PixelHStack(Modifier.fillMaxWidth(), alignment = Alignment.CenterVertically) {
                mark?.invoke()
                if (note != null) PixelText(note, face = PixelFace.Small, color = words, maxLines = 1, softWrap = false)
                Spacer(Modifier.weight(1f))
                if (action != null) ChipButton(action)
            }
        }, then = {
            PixelVStack(alignment = Alignment.Start, spacing = Space.row) {
                mark?.invoke()
                if (note != null) PixelText(note, face = PixelFace.Small, color = words)
                if (action != null) ChipButton(action)
            }
        })
    }
}

/** The header chip's button (the hint screen's "Unlock hints"). */
@Composable
private fun ChipButton(action: Pair<String, () -> Unit>, modifier: Modifier = Modifier) {
    val theme = LocalTheme.current
    Box(modifier.clickable(onClick = action.second).pixelPanel(fill = theme.cream).padding(horizontal = ui(Space.tight), vertical = ui(Space.line))) {
        PixelText(action.first, face = PixelFace.Small, color = theme.ink)
    }
}

/** The small face on a title bar's (or a heading's) optical centre: raised half a pixel (One optical
 *  centre): its line is an odd number of pixels, so centred in the bar's even row its capitals' centre
 *  sits half a pixel below the title's; raised, it is on the bar's centre. */
@Composable
fun Modifier.smallOnBarCentre(): Modifier = offset(y = -ui(Space.half))

/** One way to buy on an offer (the hint sheet's: a game's Hint Pass, PointyClicky+): its name and
 *  price, what it gives, how it's paid for, and its button at the foot. Two side by side
 *  (`OfferCards`) are the same width and height, with the same button: neither is the lesser one.
 *  Just bought (`yours`), the button gives way to the words that say so, with the gold ticket for
 *  a pass and a sparkle (Yours), in the button's own room so nothing moves. */
@Composable
fun RowScope.OfferCard(label: String, what: String, how: String?, button: String, icon: String? = null,
                       yours: Pair<String, Boolean>? = null, action: () -> Unit) {
    val theme = LocalTheme.current
    Column(Modifier.weight(1f).fillMaxHeight().pixelPanel().padding(ui(Space.tight)), verticalArrangement = Arrangement.spacedBy(ui(Space.line))) {
        PixelText(label, face = PixelFace.Small, color = theme.amber)
        PixelText(what, color = theme.cream)
        if (how != null) PixelText(how, face = PixelFace.Small, color = theme.muted)
        Spacer(Modifier.weight(1f).heightIn(min = ui(Space.line)))
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.alpha(if (yours == null) 1f else 0f).then(if (yours != null) Modifier.clearAndSetSemantics { } else Modifier)) {
                PixelButton(button, icon = icon, style = PixelButtonStyle.Primary, fullWidth = true, enabled = yours == null, action = action)
            }
            if (yours != null) Yours(yours.first, ticket = yours.second)
        }
    }
}

/** The row of offers: as tall as the taller one, each sharing the width. */
@Composable
fun OfferCards(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(ui(Space.header)), Alignment.Top, content)

/** Row with a label on the left and a value on the right (PixelPair). */
@Composable
fun PixelRow(label: String, value: String) {
    val theme = LocalTheme.current
    Box(Modifier.fillMaxWidth().padding(vertical = ui(1f))) {
        PixelPair(words = { PixelText(label, color = theme.muted) }, value = { PixelText(value, color = theme.cream) })
    }
}

/** Words and their value: on one row, the value at its end, only while both fit whole; where they
 *  don't, the value goes under the words. Never the words squeezed until they break mid-word (the
 *  closed Duo's Rewind card: "KEPT / MOMEN / T" beside "1% COMPLETE", 15 Dec 2026). Every
 *  label-and-value row is one: PixelRow, SaveCard's heading. */
@Composable
fun PixelPair(modifier: Modifier = Modifier, words: @Composable () -> Unit, value: @Composable () -> Unit) {
    FirstThatFits(modifier.fillMaxWidth(),
        probe = { Row(horizontalArrangement = Arrangement.spacedBy(ui(Space.gap))) { words(); value() } },
        first = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                words()
                Spacer(Modifier.weight(1f).widthIn(min = ui(Space.gap)))
                value()
            }
        },
        then = { Column(verticalArrangement = Arrangement.spacedBy(ui(Space.tight))) { words(); value() } })
}

/** "Remove animations" (Settings › Accessibility): Android's Reduce Motion (Twin's mapping). */
@Composable
fun reduceMotion(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}


/** A dot every two pixels. */
private const val PITCH = 2f
/** A line along an edge stops a pixel short of either end (the notches). */
internal const val BOTH_ENDS = 2f

/** The chosen thing's outline (a moment on Rewind's timeline; dashed for NOW, `dash` in UI pixels:
 *  drawn, gone): `Wide.chosenLine` thick, a pixel clear of what it rings. Hard pixels (pixelFill).
 *  Drawn only while `on`. */
@Composable
fun Modifier.chosenOutline(color: Color, on: Boolean = true, dash: FloatArray? = null): Modifier {
    if (!on) return this
    val px = LocalPx.current
    return drawWithContent {
        drawContent()
        val w = px * Wide.chosenLine
        val out = px * (Wide.chosenLine + Space.line)
        val l = -out; val t = -out; val r = size.width + out; val b = size.height + out
        val path = Path()
        fun run(x: Float, y: Float, length: Float, across: Boolean) {
            // One edge, whole or in dashes along it.
            var at = 0f; var drawn = true
            while (at < length) {
                val step = if (dash == null) length else px * (if (drawn) dash[0] else dash[1])
                val piece = minOf(step, length - at)
                if (drawn || dash == null) path.addRect(if (across) Rect(x + at, y, x + at + piece, y + w) else Rect(x, y + at, x + w, y + at + piece))
                at += piece; drawn = !drawn
            }
        }
        run(l, t, r - l, true); run(l, b - w, r - l, true)
        run(l, t, b - t, false); run(r - w, t, b - t, false)
        pixelFill(path, color)
    }
}

/** Parts side by side while each gets `least` pixels, else one under another (13 Dec 2026:
 *  rules, not screens): the controls guide's parts in a phone's sheet beside, in an iPad's side panel
 *  stacked. Beside, they share the width `Space.panel` apart; stacked, `Space.screen` apart.
 *  `content` draws the parts, each with the modifier it is given (its share of the row, or the
 *  whole width). */
@Composable
fun BesideOrStacked(parts: Int, least: Float, content: @Composable (part: Modifier) -> Unit) {
    val px = LocalPx.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val n = maxOf(parts, 1)
        val beside = (constraints.maxWidth / px - Space.panel * (n - 1)) / n >= least
        if (beside) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(Space.panel)), Alignment.Top) { content(Modifier.weight(1f)) }
        else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(Space.screen))) { content(Modifier.fillMaxWidth()) }
    }
}

/** iOS's `ViewThatFits(in: .horizontal)` for one choice (Twin's mapping: `FirstThatFits`): `first`
 *  where `probe` (the parts of it that can't wrap: a row of names and steps, never a paragraph,
 *  whose one-line width would never fit) fits the width offered at its natural width, else `then`. */
@Composable
fun FirstThatFits(modifier: Modifier = Modifier, probe: @Composable () -> Unit, first: @Composable () -> Unit, then: @Composable () -> Unit) {
    SubcomposeLayout(modifier) { c ->
        val fits = subcompose("probe", probe).all { it.maxIntrinsicWidth(Constraints.Infinity) <= c.maxWidth }
        val placeables = subcompose(if (fits) "first" else "then", if (fits) first else then).map { it.measure(c.copy(minWidth = 0, minHeight = 0)) }
        val w = placeables.maxOfOrNull { it.width } ?: 0; val h = placeables.maxOfOrNull { it.height } ?: 0
        layout(w, h) { placeables.forEach { it.place(0, 0) } }
    }
}
