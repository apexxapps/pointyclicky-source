// Twin: ManualReader.swift
package app.apexx.pointyclicky.components

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.apexx.pointyclicky.BuildConfig
import app.apexx.pointyclicky.app.DevArgs
import app.apexx.pointyclicky.design.LocalPx
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.design.PixelColumns
import app.apexx.pointyclicky.design.PixelFace
import app.apexx.pointyclicky.design.PixelGrid
import app.apexx.pointyclicky.design.PixelHStack
import app.apexx.pointyclicky.design.PixelRule
import app.apexx.pointyclicky.design.PixelGap
import app.apexx.pointyclicky.design.PixelText
import app.apexx.pointyclicky.design.PixelVStack
import app.apexx.pointyclicky.design.Space
import app.apexx.pointyclicky.design.ownScanlines
import app.apexx.pointyclicky.design.pad
import app.apexx.pointyclicky.design.Edges
import app.apexx.pointyclicky.design.pixels
import app.apexx.pointyclicky.design.uiScanlines
import app.apexx.pointyclicky.models.Catalog
import app.apexx.pointyclicky.models.Game
import app.apexx.pointyclicky.models.Paths
import app.apexx.pointyclicky.play.PlayHost
import app.apexx.pointyclicky.services.Manuals
import app.apexx.pointyclicky.services.Plus
import app.apexx.pointyclicky.services.Prefs
import app.apexx.pointyclicky.services.Sfx
import app.apexx.pointyclicky.services.Trim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** A game's manual: the PDF it came with, and the name it's shown under. */
data class Manual(val file: File, val title: String, /** The game it belongs to, whose place in it is remembered (null: a dev PDF, never remembered). */ val gameID: String? = null) {
    /** Where to open in `plan`: the booklet page last read (from 0; a spread's halves are two,
     *  ManualPlan), kept inside the booklet (`-manual-page <n>`, debug: booklet page n, from 1). Per
     *  game, with the app's other small per-game settings (prefs.xml, moving to a new phone as iOS's
     *  UserDefaults key does), never in saves. */
    fun start(plan: ManualPlan): Int {
        if (BuildConfig.DEBUG) DevArgs.value("-manual-page")?.toIntOrNull()?.let { return plan.clamped(it - 1) }
        val g = gameID ?: return 0
        // Until the reader read spreads (28 Dec 2026) the place was a PDF page: read once, as that
        // sheet's first page, then forgotten.
        Prefs.int(LEGACY_PAGE_KEY + g)?.let { legacy ->
            Prefs.remove(LEGACY_PAGE_KEY + g)
            if (!Prefs.has(PAGE_KEY + g)) Prefs.set(PAGE_KEY + g, plan.page(ofSheet = legacy))
        }
        return plan.clamped(Prefs.int(PAGE_KEY + g) ?: 0)
    }

    /** The booklet page now showing first, remembered. */
    fun read(page: Int) { gameID?.let { Prefs.set(PAGE_KEY + it, page) } }

    /** Its booklet pages, counted once (the game page's row says how many, as the reader counts them:
     *  a spread is two); null if the PDF can't be read. */
    val pageCount: Int? get() = counts.getOrPut(file.path) { Optional(ManualPlan.of(file)?.pages?.size) }.value

    /** Our own collection's manual of a game, as the game list names it (`Game.manual`, from
     *  content/manuals.json): `v` its content hash (a new one replaces the phone's copy), its size in
     *  bytes and pages, both checked when it arrives (Manuals). */
    data class Listing(val v: String, val size: Long, val pages: Int) {
        companion object {
            fun decode(o: JSONObject): Listing? = runCatching { Listing(o.getString("v"), o.getLong("size"), o.getInt("pages")) }.getOrNull()
        }
    }

    private data class Optional(val value: Int?)

    companion object {
        const val PAGE_KEY = "manual.at."
        const val LEGACY_PAGE_KEY = "manual.page."
        private val counts = ConcurrentHashMap<String, Optional>()

        /** A file at this place was replaced or removed (Manuals): its pages are counted again. */
        fun reread(file: File) { counts.remove(file.path) }

        /** How many sheets (PDF pages) a PDF has (PdfRenderer), as the collection's listing counts them; null if it can't be read. */
        fun countPages(file: File): Int? = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { it.pageCount } }
        }.getOrNull()?.takeIf { it > 0 }

        /** The file is a PDF by its first bytes (`%PDF-`): the one check of what arrived, ours (Manuals)
         *  and GOG's (GOGAccount.fileManual) alike. */
        fun isPDF(file: File): Boolean = runCatching {
            file.inputStream().use { s -> val b = ByteArray(5); s.read(b) == 5 && String(b, Charsets.US_ASCII) == "%PDF-" }
        }.getOrDefault(false)

        /** Where a game's manual is, if it has one: the one check every way in asks (the game's page, the
         *  pause menu). Never for a game whose files aren't on the device. Our collection's first
         *  (files/Manuals/<id>.pdf, Manuals), then its folder's Manual.pdf (GOG's, fetched or in its
         *  download, or the one its own files brought). */
        fun url(game: Game): File? {
            val folder = Paths.game(game)
            if (!folder.exists()) return null
            return listOf(Manuals.file(game.id), File(folder, Trim.MANUAL_NAME)).firstOrNull { it.exists() }
        }

        /** The game's manual, under its name; null when it has none (then nothing offers one). */
        fun of(game: Game): Manual? = url(game)?.let { Manual(it, game.title, game.id) }

        /** `-manual <path-or-game>` (debug): a game's id is its manual (`of`); anything else a PDF, a full
         *  path as it is, a bare name in the dev mailbox. */
        fun dev(arg: String): Manual? {
            if (!BuildConfig.DEBUG) return null
            Catalog.game(arg)?.let { return of(it) }
            val f = if (arg.startsWith("/")) File(arg) else File(Paths.documents, arg)
            return Manual(f, f.nameWithoutExtension)
        }
    }
}

/** The manual reader (24 Dec 2026): the booklet in the middle (ManualBook, the pixel law's
 *  named exception) and pixel chrome round it: a bar with the game's name, the page, arrows, the pages
 *  to jump to, and the ✕. Full screen, landscape (the booklet open, two pages): its own Activity, as
 *  play is (iOS: a controller of its own). */
object ManualReader {
    /** From the shelf (a game's page) it opens as play does; from the pause menu (`overPlay`) over the
     *  paused game, whose play screen waits under it with its menu up, and closing goes back there. */
    fun open(manual: Manual, overPlay: Boolean = false) {
        val from = Plus.Front.activity ?: return
        from.startActivity(Intent(from, ManualActivity::class.java)
            .putExtra("file", manual.file.path).putExtra("title", manual.title)
            .putExtra("game", manual.gameID).putExtra("overPlay", overPlay))
        PlayHost.noTransition(from, opening = true)
    }

    /** The reader over a paused game, closed (its ✕; `-steps-live`'s `manual:close`). */
    fun closeOverPlay() {
        overPlay?.get()?.let { it.finish(); PlayHost.noTransition(it, opening = false) }
        overPlay = null
    }
    internal var overPlay: WeakReference<Activity>? = null
}

/** The reader's Activity: landscape, immersive, never recreated by a turn (the manifest's
 *  configChanges), no transition in or out, as PlayActivity. Back puts a zoomed page back, then closes. */
class ManualActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Sfx.volumeKeys(this)
        val path = intent.getStringExtra("file") ?: run { finish(); return }
        val manual = Manual(File(path), intent.getStringExtra("title") ?: "", intent.getStringExtra("game"))
        if (intent.getBooleanExtra("overPlay", false)) ManualReader.overPlay = WeakReference(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent { PixelGrid { ManualReaderScreen(manual) { close() } } }
    }

    private fun close() {
        if (ManualReader.overPlay?.get() === this) ManualReader.overPlay = null
        finish()
        PlayHost.noTransition(this, opening = false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** The reader's screen: the bar over the booklet, the Pages sheet over both. */
@Composable
fun ManualReaderScreen(manual: Manual, close: () -> Unit) {
    val theme = LocalTheme.current
    var pages by remember { mutableStateOf<ManualPages?>(null) }
    var tried by remember { mutableStateOf(false) }
    var showing by remember { mutableStateOf(0..0) }
    var zoomed by remember { mutableStateOf(false) }
    var contents by remember { mutableStateOf(false) }
    val link = remember { ManualLink() }

    LaunchedEffect(Unit) {
        pages = withContext(Dispatchers.IO) { ManualPages.open(manual.file) }
        tried = true
        if (BuildConfig.DEBUG) tour(link) { contents = true }
    }
    DisposableEffect(Unit) { onDispose { pages?.close() } }
    // Back: a page open in the zoom goes back first, as the ✕ does; then the reader closes.
    BackHandler { if (zoomed) link.closeZoom() else { Sfx.play(Sfx.Back); close() } }

    Box(Modifier.fillMaxSize().background(theme.ink)) {
        PixelVStack(Modifier.fillMaxSize(), spacing = 0f) {
            Bar(manual, pages, showing, zoomed, link, { contents = true }) { if (zoomed) link.closeZoom() else close() }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val p = pages
                if (p != null) {
                    ManualBook(p, link, onPage = { showing = it; manual.read(it.first) }, onZoom = { zoomed = it },
                        start = manual.start(p.plan), modifier = Modifier.ownScanlines())
                } else if (tried) {
                    PixelText(ManualWords.WONT_OPEN, Modifier.align(Alignment.Center), color = theme.muted)
                }
            }
        }
        val p = pages
        if (contents && p != null) {
            ManualContents(p, showing, pick = { i -> contents = false; link.open(i) }) { contents = false }
        }
    }
}

/** The bar: the game's name, then the page and its arrows, the pages, and the ✕ (which, over a page
 *  opened in the zoom, puts the page back first). */
@Composable
private fun Bar(manual: Manual, pages: ManualPages?, showing: IntRange, zoomed: Boolean, link: ManualLink, openContents: () -> Unit, closeTapped: () -> Unit) {
    val theme = LocalTheme.current
    Box(Modifier.fillMaxWidth().background(theme.panel).uiScanlines()) {
        PixelHStack(Modifier.fillMaxWidth().pad(Edges.Horizontal, Space.screen).pad(Edges.Vertical, Space.tight), spacing = Space.gap) {
            // The name takes what's left and truncates (iOS: its text, then a flexible spacer). Two weights
            // would split the room and leave the far end empty.
            PixelText(manual.title.uppercase(), Modifier.weight(1f), face = PixelFace.Display, color = theme.cream, maxLines = 1)
            PixelGap(Space.screen)
            if (pages != null) {
                PixelButton("", icon = "chevron-left", style = PixelButtonStyle.Ghost, enabled = !zoomed && showing.first > 0) { link.turn(-1) }
                PixelText(ManualWords.page(showing, pages.count), color = theme.muted, maxLines = 1, softWrap = false)
                PixelButton("", icon = "chevron-right", style = PixelButtonStyle.Ghost, enabled = !zoomed && showing.last < pages.count - 1) { link.turn(1) }
                PixelButton(ManualWords.PAGES, Modifier.pad(Edges.Leading, Space.gap), icon = "book", enabled = !zoomed, action = openContents)
            }
            CloseButton(outside = false, action = closeTapped)
        }
        PixelRule(theme.edgeDark, Modifier.align(Alignment.BottomCenter))
    }
}

/** `-manual-tour` (with `-manual`): the booklet shown off for a recording, no hands (agents never
 *  drive the screen): four turns on, a page opened in the zoom and put back, one turn back.
 *  `-manual-contents`: the pages sheet open. `-manual-page <n>`: opened at booklet page n (Manual.start). (iOS's `-manual-sideways` has no twin: Android is phones
 *  only, and the reader is always on its side.) */
private suspend fun tour(link: ManualLink, openContents: () -> Unit) {
    if (DevArgs.has("-manual-contents")) { delay(1000); openContents() }
    if (!DevArgs.has("-manual-tour")) return
    delay(2500)
    repeat(4) { link.turn(1); delay(1800) }
    link.showZoom(); delay(3000)
    link.closeZoom(); delay(1500)
    link.turn(-1); delay(1800)
    link.turn(1)
}

/** The reader's words: labels only. */
object ManualWords {
    const val PAGES = "Pages"
    /** The way in, on a game's page and in the pause menu (the copy editor, 24 Dec 2026: one name in both). */
    const val OPEN = "The manual"
    /** The game page's row: "The manual · 36 pages", like Rewind's; the name alone if the count can't be read. */
    fun row(pages: Int?): String = if (pages == null) OPEN else "$OPEN · $pages " + if (pages == 1) "page" else "pages"
    const val WONT_OPEN = "We can't open this manual."
    /** "12 / 32" upright, "12–13 / 32" open at a spread. */
    fun page(showing: IntRange, count: Int): String {
        val a = showing.first + 1; val b = showing.last + 1
        return (if (a == b) "$a" else "$a–$b") + " / $count"
    }
}

/** Every page small, to jump to: a scrolling sheet (Overlay law), the pages showing outlined in gold. */
@Composable
fun ManualContents(pages: ManualPages, showing: IntRange, pick: (Int) -> Unit, close: () -> Unit) {
    val theme = LocalTheme.current
    Overlay {
        PixelDialog(ManualWords.PAGES, width = Space.sheet, kind = OverlayKind.Sheet, close = close) {
            PixelColumns(minimum = THUMB, spacing = Space.panel, rowSpacing = Space.panel, items = (0 until pages.count).map { i ->
                @Composable {
                    val on = i in showing
                    PixelVStack(Modifier.clickable { Sfx.play(Sfx.Page); pick(i) }, spacing = Space.tight) {
                        Box(Modifier.background(if (on) theme.amber else theme.edgeDark).pad(Space.line)) {
                            ManualThumb(pages, i)
                        }
                        PixelText("${i + 1}", face = PixelFace.Small, color = if (on) theme.amber else theme.muted)
                    }
                }
            })
        }
    }
}

/** A page's picture in the sheet, in UI pixels across. */
private const val THUMB = 40f

/** One page, small (rendered off the main thread, on its paper). */
@Composable
private fun ManualThumb(pages: ManualPages, index: Int) {
    val w = (LocalPx.current * THUMB).roundToInt(); val h = (w / pages.aspect).roundToInt()
    var image by remember(index, w) { mutableStateOf(pages.cached(index, w)) }
    LaunchedEffect(index, w) { if (image == null) image = pages.image(index, w, h) }
    Box(Modifier.pixels(width = THUMB, height = THUMB / pages.aspect).background(Paper.tone)) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}
