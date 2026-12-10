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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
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

/** The one CONTINUE / PLAY button (Home and a game's page): big, full width, with the caret
 *  blinking on the button in its ink (12 Nov 2026; back on 10 Dec: "feels dynamic and
 *  alive"). PLAY AGAIN once the playthrough has reached its ending, with no caret: `again` asks
 *  (StartAgainDialog: a new game, every save kept; THE END). While the game is coming in there's
 *  nothing to play: the button is the download's bar (13 Nov 2026). */
@Composable
fun ContinueButton(game: Game, play: (Game, Int?) -> Unit, again: (() -> Unit)? = null) {
    val library = LocalLibrary.current; val theme = LocalTheme.current
    if (Installs.stage[game.id] != null) { InstallBar(game); return }
    if (again != null && library.playthroughFinished(game)) {
        PixelButton(EndWords.PLAY_AGAIN.uppercase(), icon = "play", style = PixelButtonStyle.Primary, fullWidth = true, big = true, action = again)
        return
    }
    val save = library.continueSave(game)
    Box(contentAlignment = Alignment.CenterStart) {
        PixelButton(if (save != null) "CONTINUE" else "PLAY", trailing = "chevron-right", style = PixelButtonStyle.Primary, fullWidth = true, big = true) {
            play(game, save?.slot)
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

/** A blinking block cursor, like a prompt waiting for you. Steady with motion off ("Remove
 *  animations", Twin's mapping for Reduce Motion) and in a store shot, so every take shows it lit. */
@Composable
fun BlinkCursor(modifier: Modifier = Modifier, color: Color? = null) {
    val theme = LocalTheme.current
    val still = Shot.name != null || reduceMotion()
    var on by remember { mutableStateOf(true) }
    // Restarted whenever stillness changes, and lit first: motion going off mid-blink never leaves the caret dark.
    LaunchedEffect(still) { on = true; while (!still) { delay(530); on = !on } }
    Box(modifier.pixels(CARET_W, CARET_H).alpha(if (on) 1f else 0f).background(color ?: theme.amber).clearAndSetSemantics {})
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

/** A message that slides in then away: on the shelf from the bottom, in a game from the top. The
 *  icon says how it went. */
@Composable
fun PixelToast(message: String, modifier: Modifier = Modifier, icon: String = "check", color: Color? = null) {
    val theme = LocalTheme.current
    Row(
        modifier.pixelShadow().pixelPanel(fill = theme.raised).padding(horizontal = ui(Space.panel), vertical = ui(Space.header)),
        Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically,
    ) {
        PixelIcon(icon, color = color ?: theme.amber)
        PixelText(message, color = theme.cream)
    }
}

/** Folder tabs on a rule, like a card index: small caps, the open one a panel bevelled on top
 *  and joined to the page below, the others recessed behind it. `star`: the tab that wears the
 *  small gold star after its word (Library's PERFECTION once earned, 13 Nov 2026). */
@Composable
fun <T> PixelTabs(items: List<Pair<T, String>>, selection: T, onSelect: (T) -> Unit, fill: Color? = null, star: T? = null) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val open = fill ?: theme.panel
    SelectionFeel(selection)
    Row(
        Modifier.fillMaxWidth().drawBehind { drawRect(theme.edgeLight, Offset(0f, size.height - px), Size(size.width, px)) },
        Arrangement.spacedBy(ui(1f)), Alignment.Bottom,
    ) {
        for ((key, title) in items) {
            val on = key == selection
            Row(
                Modifier
                    .drawBehind {
                        pixelFill(tabPath(size, px), if (on) open else theme.edgeDark)
                        pixelOutline(tabPath(Size(size.width - px, size.height - px), px, Offset(px / 2, px / 2)), if (on) theme.edgeLight else theme.raised, px) // iOS pads it
                        // The open tab joins the page: its foot is the page's colour over the rule.
                        if (on) drawRect(open, Offset(px, size.height - px), Size(size.width - px * BOTH_ENDS, px))
                    }
                    .clickable(remember { MutableInteractionSource() }, null) { if (!on) { Sfx.play(Sfx.Tap); onSelect(key) } }
                    .padding(start = ui(Space.header), end = ui(Space.header), top = ui(Space.row), bottom = ui(Space.row + if (on) 1f else 0f)),
                Arrangement.spacedBy(ui(Space.tight)), Alignment.CenterVertically,
            ) {
                PixelText(title.uppercase(), face = PixelFace.Small, color = if (on) theme.cream else theme.muted, maxLines = 1, softWrap = false)
                if (star == key) GoldStar(GoldStar.Size.Small)
            }
        }
    }
}

/** A row of small filters over a list (Add › Games: All · Hall of Fame · Free · Your GOG; Simon,
 *  4 Dec 2026). Lighter than the tabs above it, so it reads as a way of looking at the same list,
 *  not another page: each word in a notched box, the picked one raised with a light edge, the
 *  others muted on the dark edge colour. */
@Composable
fun <T> PixelFilter(items: List<Pair<T, String>>, selection: T, onSelect: (T) -> Unit) {
    SelectionFeel(selection)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically) {
        for ((key, title) in items) {
            val on = key == selection
            FilterBox(title, on, Modifier
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { if (!on) { Sfx.play(Sfx.Tap); onSelect(key) } }
                .semantics { selected = on })
        }
    }
}

/** A setting in steps between two words (Behind the game: Black ▮▮▮ Glow; 6 Dec 2026): the
 *  words are the two ends, the cells between them the steps, lit up to the pick. A tap picks; the
 *  ends are the filters' boxes (FilterBox), no slider. Spoken as one adjustable control (iOS's
 *  `accessibilityAdjustableAction`): Compose's progress range with `setProgress`. */
@Composable
fun PixelSteps(low: String, high: String, steps: Int, level: Int, label: String, onPick: (Int) -> Unit) {
    val px = LocalPx.current; val theme = LocalTheme.current
    fun pick(v: Int) { if (v != level) { Sfx.play(Sfx.Tap); onPick(v) } }
    SelectionFeel(level)
    Row(
        Modifier.height(IntrinsicSize.Min).clearAndSetSemantics {
            contentDescription = label
            stateDescription = if (level == 0) low else if (level == steps) high else "$level of $steps"
            progressBarRangeInfo = ProgressBarRangeInfo(level.toFloat(), 0f..steps.toFloat(), steps - 1)
            setProgress { v -> pick(v.roundToInt().coerceIn(0, steps)); true }
        },
        Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically,
    ) {
        FilterBox(low, level == 0, Modifier.clickable(remember { MutableInteractionSource() }, null) { pick(0) })
        for (i in 1 until steps) {
            val lit = i <= level
            Box(
                Modifier.width(ui(Space.screen * 2)).fillMaxHeight()
                    .drawBehind {
                        pixelFill(NotchedRect.path(size, px), if (lit) theme.amber else theme.edgeDark)
                        pixelOutline(NotchedRect.path(Size(size.width - px, size.height - px), px, Offset(px / 2, px / 2)), if (lit) theme.edgeLight else theme.raised, px) // iOS pads it
                    }
                    .clickable(remember { MutableInteractionSource() }, null) { pick(i) },
            )
        }
        FilterBox(high, level == steps, Modifier.clickable(remember { MutableInteractionSource() }, null) { pick(steps) })
    }
}

/** One word in a notched box: the filters' (PixelFilter) and the steps' two ends (PixelSteps). On:
 *  raised, with a light edge; off: muted on the dark edge colour. `modifier` carries the tap. */
@Composable
private fun FilterBox(word: String, on: Boolean, modifier: Modifier) {
    val px = LocalPx.current; val theme = LocalTheme.current
    Box(
        Modifier
            .drawBehind {
                pixelFill(NotchedRect.path(size, px), if (on) theme.raised else theme.edgeDark)
                pixelOutline(NotchedRect.path(Size(size.width - px, size.height - px), px, Offset(px / 2, px / 2)), if (on) theme.edgeLight else theme.raised, px) // iOS pads it
            }
            .then(modifier)
            .padding(horizontal = ui(Space.header), vertical = ui(Space.row)),
    ) {
        PixelText(word.uppercase(), face = PixelFace.Small, color = if (on) theme.cream else theme.muted, maxLines = 1, softWrap = false)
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

/** A word on the game's picture: small cream type on dark glass, the one way text ever sits over the art. */
@Composable
fun GlassLabel(text: String) {
    val theme = LocalTheme.current
    Box(Modifier.background(theme.glass).padding(horizontal = ui(Space.tight), vertical = ui(1f))) {
        PixelText(text, face = PixelFace.Small, color = theme.cream)
    }
}

/** The dimmed backdrop every dialog sits on. A tap outside dismisses when the dialog can be
 *  walked away from. A box never goes past the screen, and never near its top or bottom ( *  15 Nov 2026, a cast-iron rule): it keeps a wide margin above and below. Everything beneath is
 *  hidden from TalkBack (Twin's mapping: a covering page). */
@Composable
fun Overlay(dismiss: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val theme = LocalTheme.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().background(theme.scrim).clickable(remember { MutableInteractionSource() }, null) { dismiss?.invoke() })
        Box(Modifier.safeDrawingPadding().padding(ui(Space.systemPadding))
            .padding(horizontal = ui(Space.screen), vertical = ui(Space.dialogMargin)), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/** A yes/no: the question in the tab, one line on what it means, Keep on the left and the deed,
 *  in red, on the right. `extra`: anything the choice needs between the message and the buttons. */
@Composable
fun ConfirmDialog(
    title: String, message: String, deed: String, keep: String = "Keep it", icon: String? = null,
    extra: (@Composable () -> Unit)? = null, cancel: () -> Unit, confirm: () -> Unit,
) {
    val theme = LocalTheme.current
    Overlay(dismiss = cancel) {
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

/** Classic dialogue-box style frame with a title tab. Every dialog is `width` wide (the screen
 *  less its margins, if narrower). `note`: a short note at the right of the title bar (`mark`
 *  before it: the hint screen's gold ticket, its pass held). `action`:
 *  a small action after the note. `footer`: the buttons, always in view below the content, which
 *  scrolls on its own when the screen is short (15 Nov 2026). */
@Composable
fun PixelDialog(
    title: String, width: Float = Space.dialog, note: String? = null, mark: (@Composable () -> Unit)? = null, action: Pair<String, () -> Unit>? = null,
    footer: (@Composable () -> Unit)? = null, content: @Composable () -> Unit,
) {
    val theme = LocalTheme.current
    Column(Modifier.pixelShadow(depth = 2f).pixelPanel(fill = theme.panel).pixels(maxWidth = width)) {
        Row(
            Modifier.fillMaxWidth().background(theme.amber).padding(horizontal = ui(Space.header), vertical = ui(Space.row)),
            Arrangement.spacedBy(ui(Space.gap)), Alignment.CenterVertically,
        ) {
            PixelText(title.uppercase(), face = PixelFace.Display, color = theme.ink)
            Spacer(Modifier.weight(1f))
            if (mark != null) mark()
            if (note != null) PixelText(note, face = PixelFace.Small, color = theme.ink)
            if (action != null) Box(Modifier.clickable(onClick = action.second).pixelPanel(fill = theme.cream).padding(horizontal = ui(Space.tight), vertical = ui(Space.line))) {
                PixelText(action.first, face = PixelFace.Small, color = theme.ink)
            }
        }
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

/** Row with a label on the left and a value on the right. */
@Composable
fun PixelRow(label: String, value: String) {
    val theme = LocalTheme.current
    Row(Modifier.fillMaxWidth().padding(vertical = ui(1f)), verticalAlignment = Alignment.CenterVertically) {
        PixelText(label, color = theme.muted)
        Spacer(Modifier.weight(1f))
        PixelText(value, color = theme.cream)
    }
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
