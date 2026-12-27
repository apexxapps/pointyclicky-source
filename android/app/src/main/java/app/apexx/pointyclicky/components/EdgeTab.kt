// Twin: EdgeTab.swift, PixelNavigation.swift, PixelCheckbox.swift, PixelTextField.swift (and
// AddGamesView.swift's `.scrollDismissesKeyboard`: dragDropsKeyboard)
package app.apexx.pointyclicky.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.NotchedRect
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelIcon
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.pixelPanel
import app.apexx.pointyclicky.design.pixelStyle
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.ui
import app.apexx.pointyclicky.design.pixelFill
import app.apexx.pointyclicky.design.pixelOutline
import app.apexx.pointyclicky.services.Sfx

/** A little panel poking out of the screen's right edge, like a drawer pull: notched on the
 *  corners that show, square where it meets the glass, the bevel on its open sides. Home uses it
 *  for the cog beside the wordmark. It sits out past the pane's margin, to the glass. */
@Composable
fun EdgeTab(icon: String, label: String, modifier: Modifier = Modifier, pip: Boolean = false, action: () -> Unit) {
    // `pip`: the amber pip on its corner (updatePip: this phone is behind the store).
    // `label`: what TalkBack says.
    val px = LocalPx.current; val theme = LocalTheme.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    KeyFeel(pressed)
    Box(
        modifier.offset(x = ui(Space.screen) + if (pressed) ui(1f) else ui(0f))
            .clickable(source, null, role = Role.Button) { Sfx.play(Sfx.Tap); action() }
            .semantics { contentDescription = label }
            .drawBehind {
                pixelFill(sideTab(size, px), theme.panel)
                drawRect(theme.edgeLight, Offset(px, 0f), Size(size.width - px, px))
                drawRect(theme.edgeLight, Offset(0f, px), Size(px, size.height - px * BOTH_ENDS))
                drawRect(theme.edgeDark, Offset(px, size.height - px), Size(size.width - px, px))
            }
            .updatePip(pip)
            .padding(start = ui(Space.panel), end = ui(Space.header), top = ui(Space.header), bottom = ui(Space.header)),
    ) { PixelIcon(icon, color = theme.muted) }
}

/** Notched on the left, open on the right. */
private fun sideTab(s: Size, n: Float) = Path().apply {
    moveTo(n, 0f); lineTo(s.width, 0f); lineTo(s.width, s.height); lineTo(n, s.height); lineTo(n, s.height - n)
    lineTo(0f, s.height - n); lineTo(0f, n); lineTo(n, n); close()
}

/** Pushed screens get a pixel back button instead of the system bar. The system's Back (gesture
 *  or button) does the same (RootView's BackHandler). The Back's room is real, not a touch past what
 *  it draws, and all of it is the Back's own (the bar adds none): a screen step above, the same below
 *  and after its word, so it sits clear of the corner and is easy to hit (iOS's BackLink, 22 Dec 2026). */
@Composable
fun PixelNavigation(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val theme = LocalTheme.current
    Column(Modifier.fillMaxSize().background(theme.ink)) {
        Row(Modifier.fillMaxWidth().background(theme.ink).padding(start = ui(Space.panel), end = ui(Space.panel)),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clickable { Sfx.play(Sfx.Back); back() }.semantics { role = Role.Button; contentDescription = "Back" }
                .padding(top = ui(Space.screen), bottom = ui(Space.screen), end = ui(Space.screen))) {
                PixelHStack(spacing = Space.tight) {
                    PixelIcon("chevron-left", color = theme.amber)
                    PixelText("Back", color = theme.amber)
                }
            }
            Spacer(Modifier.weight(1f))
            PixelText(title, color = theme.muted)
        }
        content()
    }
}

/** A tick box on the grid: a notched well, amber and ticked when on. The box: an icon (12) and a
 *  two-pixel border each side. */
@Composable
fun PixelCheckbox(on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val px = LocalPx.current; val theme = LocalTheme.current
    SelectionFeel(on)
    Box(
        Modifier.pixels(BOX, BOX).alpha(if (enabled) 1f else DIMMED)
            .clickable(remember { MutableInteractionSource() }, null) { if (enabled) { Sfx.play(Sfx.Tap); onChange(!on) } }
            .semantics { role = Role.Checkbox; toggleableState = ToggleableState(on) }
            .drawBehind {
                val shape = NotchedRect.path(size, px)
                pixelFill(shape, if (on) theme.amber else theme.edgeDark)
                pixelOutline(shape, if (enabled) theme.edgeLight else theme.raised, px)
            },
        contentAlignment = Alignment.Center,
    ) { if (on) PixelIcon("check", color = theme.ink) }
}
private const val BOX = 16f

/** The one text field in the app (the code in Setup, the review sheet's note, All games'
 *  search): the reading face on the grid, sitting into the screen (5 Dec 2026: the ink,
 *  the bevel reversed). A note (`lines`) grows over a few lines and keeps the keyboard's
 *  corrections. `prompt`: what the empty field says it's for (a search), in the dim ink. `focus`:
 *  the screen's hold on the keyboard, where it needs to raise it (`requestFocus`; dropping it is
 *  the focus manager's `clearFocus`). `search`: the magnifier at its start. A one-line field with
 *  something in it can be emptied in one tap: a small X laid over the field's end, so the box
 *  never grows, its touch wider than it (Twin's mapping: a touch area past its own frame).
 *
 *  Twin's mapping (a `TextField` bound to a `@State` string): Compose's state-based field, kept in
 *  step with the caller's String. A caller's value goes into the field only when the field didn't
 *  report it itself, so fast typing is never overwritten by a value coming back a frame late. The
 *  prompt lies in a Box over the field's own line (Twin's mapping: a placeholder), so a tap on it
 *  is a tap on the field. */
@Composable
fun PixelTextField(
    text: String, onChange: (String) -> Unit, caps: Boolean = false, onSubmit: () -> Unit = {},
    lines: IntRange? = null, email: Boolean = false, prompt: String? = null, focus: FocusRequester? = null,
    search: Boolean = false,
) {
    val px = LocalPx.current; val theme = LocalTheme.current
    val state = rememberTextFieldState(text)
    val reported = remember { arrayOf(text) }
    LaunchedEffect(text) {
        if (text != reported[0] && text != state.text.toString()) state.setTextAndPlaceCursorAtEnd(text)
        reported[0] = text
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { t -> if (t != reported[0]) { reported[0] = t; onChange(t) } }
    }
    val clearable = lines == null && state.text.isNotEmpty()
    BasicTextField(
        state,
        Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .pixelPanel(fill = theme.ink, pressed = true).padding(ui(Space.row)),
        textStyle = pixelStyle(PixelFace.Ui, px, LocalDensity.current, theme.cream),
        cursorBrush = SolidColor(theme.amber),
        lineLimits = if (lines == null) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(lines.first, lines.last),
        keyboardOptions = KeyboardOptions(
            capitalization = if (caps) KeyboardCapitalization.Characters else if (lines == null) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            autoCorrectEnabled = lines != null, keyboardType = if (email) KeyboardType.Email else KeyboardType.Text,
            imeAction = if (lines == null) ImeAction.Done else ImeAction.Default,
        ),
        onKeyboardAction = { onSubmit() },
        decorator = TextFieldDecorator { field ->
            Box(contentAlignment = Alignment.CenterEnd) {
                PixelHStack(Modifier.fillMaxWidth().padding(end = if (clearable) ui(Space.screen) else ui(0f)), spacing = Space.gap) {
                    if (search) PixelIcon("search", color = theme.muted)
                    Box(Modifier.weight(1f)) {
                        if (prompt != null && state.text.isEmpty()) PixelText(prompt, color = theme.dim, maxLines = 1, softWrap = false)
                        field()
                    }
                }
                if (clearable) Box(
                    Modifier.touchPast(ui(Space.row))
                        .clickable(remember { MutableInteractionSource() }, null) { state.setTextAndPlaceCursorAtEnd("") }
                        .padding(ui(Space.row))
                        .clearAndSetSemantics { contentDescription = "Clear"; role = Role.Button },
                ) { PixelIcon("clear", color = theme.muted) }
            }
        },
    )
}

/** A touch area `n` past what's drawn on every side that takes no room in the layout (iOS's
 *  `.contentShape(Rectangle().inset(by: -n))`; Twin's mapping): reports its size less the margin
 *  and places the content at (-n, -n). The `clickable` and a `padding(n)` follow it in the chain. */
private fun Modifier.touchPast(n: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val m = n.roundToPx()
    val p = measurable.measure(constraints.offset(2 * m, 2 * m))
    layout(maxOf(0, p.width - 2 * m), maxOf(0, p.height - 2 * m)) { p.place(-m, -m) }
}

/** A list under a text field: dragging it puts the keyboard away (iOS's
 *  `.scrollDismissesKeyboard(.immediately)`). Only a finger's drag: the list moving by itself (a
 *  field coming into view over the keyboard) leaves the keyboard up. */
@Composable
fun Modifier.dragDropsKeyboard(): Modifier {
    val focus = LocalFocusManager.current
    return nestedScroll(remember(focus) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) focus.clearFocus()
                return Offset.Zero
            }
        }
    })
}
