// Twin: ManualBook.swift
package app.apexx.pointyclicky.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import app.apexx.pointyclicky.design.LocalTheme
import app.apexx.pointyclicky.services.Sfx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// MARK: - The booklet
//
// A game's manual as the booklet it came in (24 Dec 2026: "I want to turn the pages again,
// almost smell the booklet"). The second named exception to the pixel law, after GOG's sign-in
// (STYLE.md, "The manual's pages"): the pages are the manual's own scans, drawn smooth at the
// screen's resolution on a soft paper tone, with a gutter shadow at the spine, a few page edges on the
// thicker side and a soft shadow under the booklet. iOS turns them with UIKit's page curl; Android has
// no such furniture, so the booklet is a pager (android/DECISIONS.md, 25 Dec 2026): a spread follows the
// finger and the one going shades as it leaves. Everything round the booklet is pixel (ManualReader).
// Nothing else may use what is here.

/** The paper's look: one tone, a whisper of grain, the spine's shade. Nothing else is skeuomorphic.
 *  Lengths in dp, iOS's points (the booklet is not on the pixel grid). */
object Paper {
    /** Warm, not yellow: a scan's white becomes this (multiplied), its ink stays ink. */
    val tone = Color(0.957f, 0.933f, 0.875f)
    /** The page edges under the top page, a shade darker each one down. */
    val edge = Color(0.90f, 0.87f, 0.80f)
    val edgeLine = Color(0.55f, 0.50f, 0.42f, 0.55f)
    /** The gutter: the shade a page takes as it bends into the spine, as a share of its width. */
    const val GUTTER_WIDTH = 0.11f
    const val GUTTER_SHADE = 0.26f
    /** The spine's side of a single page (upright): stapled, so lighter. */
    const val SPINE_SHADE = 0.14f
    /** The most page edges a side shows, and each one's step out and down. */
    const val EDGES = 6
    const val EDGE_STEP = 1.5f
    const val EDGE_DROP = 0.9f
    /** The booklet's shadow on the table (Android's elevation shadow: soft, below). */
    const val SHADOW_DROP = 10f
    const val SHADOW_ELEVATION = 18f
    /** Room round the booklet for its edges and shadow: at least this, or a share of its short side. */
    const val MARGIN = 16f
    const val MARGIN_SHARE = 0.05f
    fun margin(w: Float, h: Float, density: Float) = max(MARGIN * density, (min(w, h) * MARGIN_SHARE).roundToInt().toFloat())
    /** The grain: a tile of soft noise, multiplied, between these two greys. */
    const val GRAIN_LOW = 0.955f
    /** How dark a spread gets as it turns away (Android's turn: the pager's shade, no curl). */
    const val TURN_SHADE = 0.35f

    /** A 128-pixel tile of paper grain, made once (seeded, so every page has the same paper). */
    val grain: Bitmap by lazy {
        val side = 128
        val bytes = IntArray(side * side) { 255 }
        var seed = 0x5EED.toUInt()
        fun next(): Float { seed = seed * 1_664_525u + 1_013_904_223u; return (seed shr 8).toFloat() / (1 shl 24).toFloat() }
        // Fibres: short, faint horizontal runs over fine noise.
        for (i in bytes.indices) bytes[i] = (255 * (1 - (1 - GRAIN_LOW) * next() * 0.6f)).toInt()
        repeat(220) {
            val y = (next() * side).toInt(); val x0 = (next() * side).toInt(); val len = 3 + (next() * 9).toInt()
            val v = (255 * (1 - (1 - GRAIN_LOW) * (0.7f + 0.3f * next()))).toInt()
            for (k in 0 until len) { val at = y * side + (x0 + k) % side; bytes[at] = min(bytes[at], v) }
        }
        Bitmap.createBitmap(bytes.map { g -> (0xFF shl 24) or (g shl 16) or (g shl 8) or g }.toIntArray(), side, side, Bitmap.Config.ARGB_8888)
    }
}

// MARK: - Sheets into pages
//
// The reader takes a PDF as it comes (ours, GOG's or a player's own Manual.pdf) and never relies on
// a file being cut or tidied first. A PDF page is a sheet; a booklet page is a sheet whole, or one
// half of a spread (a scan of the open booklet, two pages to a sheet). Every sheet is measured as
// a viewer shows it: PdfRenderer's page size is PDFium's, its crop box (what a viewer shows, and what's
// drawn, so measuring and drawing agree) turned by its rotation, as iOS's `shown` measures it.

/** How a manual's sheets become the booklet's pages: pure, the sheets' shapes in (width for height,
 *  as shown), the pages, the paper and the open booklet's sides out. Null (`of`) for a PDF with no
 *  sheet of any size (the reader says it can't open it). JUnit: ManualsTest, iOS's ManualPlanTest case for case. */
class ManualPlan private constructor(
    val shapes: List<Float>,
    /** The single page's width for its height: the booklet's paper. A page of another shape is
     *  drawn whole on it, its shape kept, centred. */
    val paper: Float,
    val pages: List<Page>,
    /** The open booklet, two sides to a spread, the left one even: the cover alone on the right
     *  first, and each spread's halves always together, facing. */
    val sides: List<Side>,
) {
    /** A booklet page: a sheet (from 0) whole, or one half of it. */
    data class Page(val sheet: Int, val half: Half)
    enum class Half(
        /** Its share of the sheet's width, from the sheet's left edge. */
        val from: Float, val to: Float,
    ) { Whole(0f, 1f), Left(0f, 0.5f), Right(0.5f, 1f) }
    /** One side of the open booklet: nothing (left of the cover, after the back), blank paper (a
     *  spread kept together when it would have fallen across a turn), or a page. */
    sealed class Side {
        data object None : Side()
        data object Blank : Side()
        data class Of(val page: Int) : Side()
    }

    /** The page's width for its height: its sheet's, or half of it. */
    fun shape(i: Int): Float = shapes[pages[i].sheet] * (if (pages[i].half == Half.Whole) 1f else 0.5f)

    /** A booklet page kept inside the booklet: the one clamp for every place it opens at (a remembered
     *  page, `-manual-page`, the book's start). */
    fun clamped(page: Int): Int = page.coerceIn(0, pages.size - 1)

    /** The first page of a sheet (a place remembered before pages were sheets' halves), clamped. */
    fun page(ofSheet: Int): Int {
        val s = ofSheet.coerceIn(0, shapes.size - 1)
        return pages.indexOfFirst { it.sheet == s }.coerceAtLeast(0)
    }

    /** The open booklet's side (even: the left) showing page `i`. */
    fun side(i: Int): Int = sides.indexOf(Side.Of(i)).coerceAtLeast(0)

    companion object {
        /** A sheet this many single pages wide is two pages, left then right (Indy 3's diary is 2.3; a
         *  fold-out map or a back inlay isn't near twice, and stays whole). Named as tools/manuals.py
         *  names it (`SPREAD`, its `single` and `spreads`): one rule for the reader and the tidy-up. */
        val SPREAD = 1.7f..2.4f
        /** A manual whose narrowest sheet is wider than this for its height was scanned open throughout
         *  (Gabriel Knight's 1.26, Kyrandia's 2.03): its single page is half that sheet. Booklets are
         *  upright or square; a landscape booklet would be read as spreads. tools/manuals.py: `OPEN`. */
        const val OPEN = 1.1f

        /** The single page: the narrowest sheet, or half of it when even that is landscape (`OPEN`).
         *  Null when no sheet has a size. */
        fun single(shapes: List<Float>): Float? {
            val narrowest = shapes.filter { it.isFinite() && it > 0f }.minOrNull() ?: return null
            return if (narrowest > OPEN) narrowest / 2 else narrowest
        }

        /** Null for a PDF with no sheet of any size (the reader says it can't open it). */
        fun of(shapes: List<Float>): ManualPlan? {
            val single = single(shapes) ?: return null
            val pages = shapes.withIndex().flatMap { (i, shape) ->
                if (shape.isFinite() && shape / single in SPREAD) listOf(Page(i, Half.Left), Page(i, Half.Right)) else listOf(Page(i, Half.Whole))
            }
            val sides = mutableListOf<Side>(Side.None)
            for ((i, page) in pages.withIndex()) {
                // A spread's left half goes on a left side (even): the gap before it is paper inside
                // the booklet, nothing before its first page.
                if (page.half == Half.Left && sides.size % 2 == 1) sides += if (i == 0) Side.None else Side.Blank
                sides += Side.Of(i)
            }
            if (sides.size % 2 == 1) sides += Side.None
            // A booklet scanned open throughout opens on its first spread, not on an empty one.
            if (sides.size > 2 && sides[0] == Side.None && sides[1] == Side.None) { sides.removeAt(0); sides.removeAt(0) }
            return ManualPlan(shapes, single, pages, sides)
        }

        /** A PDF's sheets' shapes, as shown (PdfRenderer: PDFium's crop box, turned); 0 for a sheet
         *  with no size. Nothing drawn. */
        fun shapes(pdf: PdfRenderer): List<Float> = (0 until pdf.pageCount).map { i ->
            runCatching { pdf.openPage(i).use { if (it.height > 0) it.width.toFloat() / it.height else 0f } }.getOrDefault(0f)
        }

        /** A PDF file's plan, from its sheets' boxes alone; null if it can't be read. */
        fun of(file: File): ManualPlan? = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { of(shapes(it)) } }
        }.getOrNull()
    }
}

/** A manual's pages, rendered from the PDF (PdfRenderer) at the size they're shown, on paper, cached
 *  by their bytes (the Pages sheet's thumbnails in a small cache of their own, so they never push the
 *  booklet's pages out), and rendered ahead of the turn. Pages are booklet pages (ManualPlan): a
 *  spread's halves are two. One document, one thread: PdfRenderer opens a page at a time. `close` when
 *  the reader goes. */
class ManualPages private constructor(private val fd: ParcelFileDescriptor, private val pdf: PdfRenderer, val plan: ManualPlan) {
    val count: Int get() = plan.pages.size
    /** The paper's width for its height: every page is laid out at it. */
    val aspect: Float get() = plan.paper
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "manual-pages") }
    private val dispatcher = thread.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private val thumbs = object : LruCache<String, Bitmap>(THUMB_BYTES) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    @Volatile private var closed = false

    companion object {
        /** The pages' cache, in bytes: a sixth of what the app may hold (Android's heap, not the
         *  phone's memory as iOS measures it), from 24 to 96 MB. */
        val CACHE_BYTES = (Runtime.getRuntime().maxMemory() / 6).coerceIn(24L shl 20, 96L shl 20).toInt()
        const val THUMB_BYTES = 8 shl 20
        /** A page this small (pixels wide) is a thumbnail. */
        const val THUMB_WIDTH = 400

        /** Null for a PDF the reader can't lay out (no pages, or none with a size): the reader says it
         *  can't open it (ManualWords.WONT_OPEN). */
        fun open(file: File): ManualPages? = runCatching {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val pdf = try { PdfRenderer(fd) } catch (e: Throwable) { fd.close(); throw e }
            val plan = ManualPlan.of(ManualPlan.shapes(pdf))
            if (plan == null) { pdf.close(); fd.close(); return null }
            ManualPages(fd, pdf, plan)
        }.getOrNull()
    }

    private fun key(i: Int?, w: Int) = "${i ?: -1}@$w"
    private fun store(w: Int) = if (w <= THUMB_WIDTH) thumbs else cache

    fun cached(i: Int?, w: Int): Bitmap? = store(w)[key(i, w)]

    /** Page `i` (from 0; null: blank paper) at `w`×`h` pixels, off the main thread: from the cache, or rendered now. */
    suspend fun image(i: Int?, w: Int, h: Int): Bitmap? = cached(i, w) ?: withContext(dispatcher) { render(i, w, h) }

    /** The pages about to be needed, rendered in the background. */
    fun prefetch(indices: IntRange, w: Int, h: Int) {
        for (i in indices) if (i in 0 until count && cached(i, w) == null) scope.launch { render(i, w, h) }
    }

    /** The scan on white, then laid on the paper (multiplied: the white takes the paper's tone and
     *  grain, the ink stays), so a transparent scan and a white one look the same. On the one thread. */
    private fun render(i: Int?, w: Int, h: Int): Bitmap? {
        cached(i, w)?.let { return it }
        if (closed || w <= 0 || h <= 0) return null
        val scan = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        scan.eraseColor(android.graphics.Color.WHITE)
        if (i != null) runCatching { draw(i, scan) }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(android.graphics.Color.argb(255, (Paper.tone.red * 255).roundToInt(), (Paper.tone.green * 255).roundToInt(), (Paper.tone.blue * 255).roundToInt()))
            val multiply = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = BitmapShader(Paper.grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); xfermode = multiply })
            drawBitmap(scan, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = multiply })
        }
        scan.recycle()
        store(w).put(key(i, w), out)
        return out
    }

    /** Page `i` drawn once, whole, its shape kept, centred in the bitmap. PdfRenderer places the sheet
     *  as shown (its crop box, turned by its rotation) in its own points, so nothing here repeats that: it
     *  only scales the sheet and slides its half into place, clipped to the half. On the one thread. */
    private fun draw(i: Int, onto: Bitmap) {
        val page = plan.pages[i]
        pdf.openPage(page.sheet).use { sheet ->
            val sw = sheet.width.toFloat(); val sh = sheet.height.toFloat()
            val partW = sw * (page.half.to - page.half.from)
            if (partW <= 0f || sh <= 0f) return
            val k = min(onto.width / partW, onto.height / sh)
            val w = (partW * k).roundToInt(); val h = (sh * k).roundToInt()
            val x = ((onto.width - w) / 2f).roundToInt(); val y = ((onto.height - h) / 2f).roundToInt()
            val m = android.graphics.Matrix().apply { setScale(w / partW, h / sh); postTranslate(x - sw * page.half.from * (w / partW), y.toFloat()) }
            sheet.render(onto, android.graphics.Rect(x, y, x + w, y + h), m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        thread.execute { runCatching { pdf.close(); fd.close() } }
        thread.shutdown()
    }
}

/** The chrome's way to the booklet (its arrows, the contents, the ✕ over a zoomed page): set by the
 *  booklet once it's laid out. */
class ManualLink {
    var turn: (Int) -> Unit = {}
    var open: (Int) -> Unit = {}
    var closeZoom: () -> Unit = {}
    var showZoom: () -> Unit = {}
}

/** The booklet's slots (as iOS's BookletController): open, a slot is a side of the booklet
 *  (ManualPlan.sides: the cover alone on the right first, a spread's halves facing). Upright, a slot
 *  is a page. A pure rule, with its cases. */
data class BookletSlots(val plan: ManualPlan, val spread: Boolean) {
    val count: Int get() = plan.pages.size
    val slots: Int get() = if (spread) plan.sides.size else count
    fun side(s: Int): ManualPlan.Side = if (s !in 0 until slots) ManualPlan.Side.None else if (spread) plan.sides[s] else ManualPlan.Side.Of(s)
    fun index(s: Int): Int? = (side(s) as? ManualPlan.Side.Of)?.page
    fun slot(index: Int): Int { val i = plan.clamped(index); return if (spread) plan.side(i) / 2 * 2 else i }
    /** The pager's pages: one spread (two slots) or one page each. */
    val turns: Int get() = if (spread) slots / 2 else count
    fun firstSlot(turn: Int) = if (spread) turn * 2 else turn
    fun turnOf(slot: Int) = if (spread) slot / 2 else slot
    /** The pages showing at a slot (from 0). */
    fun showing(slot: Int): IntRange {
        val ids = (if (spread) listOf(slot, slot + 1) else listOf(slot)).mapNotNull(::index)
        return (ids.firstOrNull() ?: 0)..(ids.lastOrNull() ?: 0)
    }
}

/** The zoom's state: the page lifted out of the booklet, its rect on screen as `scale` and `shift` of
 *  the page fitted to the reader (`fit`). */
private class Zoom(val index: Int, val from: Rect, val fit: Rect, val first: Bitmap?) {
    var scale by mutableStateOf(1f)
    var shift by mutableStateOf(Offset.Zero)
    var dim by mutableStateOf(0f)
    /** Still under the fingers that pinched it out (not yet let go). */
    var lifting by mutableStateOf(true)
    var sharp by mutableStateOf<Bitmap?>(null)
    /** Shown as this rect. */
    fun set(r: Rect) { scale = r.width / fit.width; shift = r.center - fit.center }
}

/** The booklet: the manual's pages laid out as a stapled booklet (two pages and the spine in the middle
 *  on its side, the cover alone on the right first; one page and the spine at the left upright), its
 *  edges and shadow behind it, turned by a pager under the finger, and a pinch or a double tap into a page. */
@Composable
fun ManualBook(pages: ManualPages, link: ManualLink, onPage: (IntRange) -> Unit, onZoom: (Boolean) -> Unit, start: Int = 0, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val view = LocalView.current
    val scope = rememberCoroutineScope()    // view-only: the booklet's own turns and zoom, gone with it
    BoxWithConstraints(modifier.fillMaxSize()) {
        val bw = constraints.maxWidth.toFloat(); val bh = constraints.maxHeight.toFloat()
        if (bw <= 0 || bh <= 0) return@BoxWithConstraints
        val spread = bw > bh
        val slots = remember(pages, spread) { BookletSlots(pages.plan, spread) }
        val m = Paper.margin(bw, bh, density)
        val roomW = bw - 2 * (m + Paper.EDGES * Paper.EDGE_STEP * density); val roomH = bh - 2 * m
        val across = if (spread) 2 else 1
        val h = floor(min(roomH, roomW / (across * pages.aspect)))
        val w = floor(h * pages.aspect)
        // A little high of centre, so the shadow below has room and the booklet sits on the table.
        val book = Rect(Offset(((bw - w * across) / 2).roundToInt().toFloat(), ((bh - h) / 2 - Paper.SHADOW_DROP * density / 3).roundToInt().toFloat()), Size(w * across, h))
        val pw = w.roundToInt(); val ph = h.roundToInt()

        // The page last read survives a turn of the phone (a spread to one page and back).
        val reading = remember { intArrayOf(slots.plan.clamped(start)) }
        val pager = androidx.compose.runtime.key(slots) { rememberPagerState(initialPage = slots.turnOf(slots.slot(reading[0]))) { slots.turns } }
        var zoom by remember { mutableStateOf<Zoom?>(null) }

        fun showing() = slots.showing(slots.firstSlot(pager.currentPage))
        fun halfRect(left: Boolean) = Rect(Offset(if (spread && !left) book.left + w else book.left, book.top), Size(w, h))
        val zoomFit = run {
            val mm = Paper.MARGIN * density
            val zh = min(bh - 2 * mm, (bw - 2 * mm) / pages.aspect); val zw = zh * pages.aspect
            Rect(Offset((bw - zw) / 2, (bh - zh) / 2), Size(zw, zh))
        }
        fun lift(index: Int, from: Rect): Zoom {
            val z = Zoom(index, from, zoomFit, pages.cached(index, pw))
            z.set(from)
            zoom = z
            onZoom(true)
            // A sharper page for the zoom: the fitted size ×4 at most, its long side at most 2400 pixels.
            scope.launch {
                val cap = min(1f, 2400f / (max(zoomFit.width, zoomFit.height) * 4))
                val zw = (zoomFit.width * 4 * cap).roundToInt(); val zh = (zoomFit.height * 4 * cap).roundToInt()
                z.sharp = pages.image(index, zw, zh)
            }
            return z
        }
        /** The page under a point of the booklet, and its rect. */
        fun pageUnder(p: Offset): Pair<Int, Rect>? {
            val first = slots.firstSlot(pager.currentPage)
            val left = slots.index(first); val right = if (spread) slots.index(first + 1) else null
            return when {
                !spread -> left?.let { it to halfRect(true) }
                left != null && right != null -> if (p.x < book.center.x) left to halfRect(true) else right to halfRect(false)
                left != null -> left to halfRect(true)
                right != null -> right to halfRect(false)
                else -> null
            }
        }
        fun closeZoom() {
            val z = zoom ?: return
            onZoom(false)
            scope.launch {
                val s = Animatable(z.scale); val x = Animatable(z.shift.x); val y = Animatable(z.shift.y); val d = Animatable(z.dim)
                val toScale = z.from.width / z.fit.width; val to = z.from.center - z.fit.center
                launch { s.animateTo(toScale) { z.scale = value } }
                launch { x.animateTo(to.x) { z.shift = Offset(value, z.shift.y) } }
                launch { y.animateTo(to.y) { z.shift = Offset(z.shift.x, value) } }
                d.animateTo(0f) { z.dim = value }
                if (zoom === z) zoom = null
            }
        }
        fun zoomIn(index: Int, from: Rect, at: Offset) {
            if (zoom != null || pager.isScrollInProgress) return
            val z = lift(index, from); z.lifting = false
            scope.launch {
                // Brought in close round the tapped spot (2.5 the fitted page).
                val k = 2.5f
                val f = z.fit
                val p = Offset(f.left + (at.x - from.left) / from.width * f.width, f.top + (at.y - from.top) / from.height * f.height)
                val target = p + (f.center - p) * k
                val s = Animatable(z.scale); val x = Animatable(z.shift.x); val y = Animatable(z.shift.y); val d = Animatable(0f)
                launch { s.animateTo(k) { z.scale = value } }
                launch { x.animateTo(target.x - z.fit.center.x) { z.shift = Offset(value, z.shift.y) } }
                launch { y.animateTo(target.y - z.fit.center.y) { z.shift = Offset(z.shift.x, value) } }
                d.animateTo(0.9f) { z.dim = value }
            }
        }

        link.turn = { by -> if (zoom == null && !pager.isScrollInProgress) scope.launch { pager.animateScrollToPage((pager.currentPage + by).coerceIn(0, slots.turns - 1)) } }
        link.open = { i -> if (zoom == null) scope.launch { pager.animateScrollToPage(slots.turnOf(slots.slot(i))) } }
        link.closeZoom = { closeZoom() }
        link.showZoom = {
            val first = slots.firstSlot(pager.currentPage)
            val right = (if (spread) slots.index(first + 1) else null)?.let { it to halfRect(false) } ?: slots.index(first)?.let { it to halfRect(true) }
            right?.let { (i, r) -> zoomIn(i, r, Offset(r.left + r.width * 0.3f, r.top + r.height * 0.3f)) }
        }

        // A turn under way: the page's paper sound as it goes; landed: a light tap, the pages said,
        // the next spreads each way rendered ahead.
        LaunchedEffect(pager) {
            onPage(showing())
            pages.prefetch((showing().first - 4)..(showing().last + 4), pw, ph)
            snapshotFlow { pager.targetPage }.drop(1).collect { if (it != pager.settledPage) Sfx.play(Sfx.Page) }
        }
        LaunchedEffect(pager) {
            snapshotFlow { pager.settledPage }.drop(1).collect {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
                reading[0] = showing().first
                onPage(showing())
                pages.prefetch((showing().first - 4)..(showing().last + 4), pw, ph)
            }
        }

        // The shadow under what's open, and the page edges beneath.
        val first = slots.firstSlot(pager.settledPage)
        val leftHere = spread && slots.side(first) != ManualPlan.Side.None
        val rightHere = slots.side(if (spread) first + 1 else first) != ManualPlan.Side.None
        val open = listOfNotNull(if (leftHere) halfRect(true) else null, if (rightHere) halfRect(!spread) else null)
            .reduceOrNull { a, b -> Rect(min(a.left, b.left), a.top, max(a.right, b.right), a.bottom) }
        val leaves = if (spread) slots.slots / 2 else slots.slots
        fun count(under: Int, total: Int) = if (under <= 0) 0 else max(1, ceil(under.toDouble() / max(1, total) * Paper.EDGES).toInt())
        val underLeft = if (spread) first / 2 - 1 else 0
        val underRight = if (spread) (slots.slots - first) / 2 - 1 else slots.slots - 1 - first
        val stacks = buildList {
            if (leftHere) add(Triple(halfRect(true), count(underLeft, leaves - 1), true))
            if (rightHere) add(Triple(halfRect(!spread), count(underRight, leaves - 1), false))
        }
        open?.let { o ->
            Box(Modifier.offset { IntOffset(o.left.roundToInt(), (o.top + Paper.SHADOW_DROP * density / 2).roundToInt()) }
                .size(with(LocalDensity.current) { o.width.toDp() }, with(LocalDensity.current) { (o.height - Paper.SHADOW_DROP * density / 2).toDp() })
                .shadow(Paper.SHADOW_ELEVATION.dp, RectangleShape, clip = false))
        }
        Box(Modifier.fillMaxSize().drawBehind { for ((r, n, leftward) in stacks) drawEdges(r, n, leftward, density) })

        // The pages, a spread (or a page) a turn; the one going shades as it leaves.
        HorizontalPager(pager, Modifier.fillMaxSize().clearAndSetSemantics {}, beyondViewportPageCount = 1, userScrollEnabled = zoom == null) { turn ->
            val s0 = slots.firstSlot(turn)
            val off = (pager.currentPage - turn) + pager.currentPageOffsetFraction
            Box(Modifier.fillMaxSize()) {
                for ((k, s) in (if (spread) listOf(s0, s0 + 1) else listOf(s0)).withIndex()) {
                    if (slots.side(s) == ManualPlan.Side.None) continue
                    val i = slots.index(s)      // null: blank paper
                    val r = if (spread) halfRect(k == 0) else halfRect(true)
                    BookPage(pages, i, pw, ph, side = if (!spread) 0 else if (k == 0) -1 else 1, rect = r, shade = min(1f, abs(off)) * Paper.TURN_SHADE)
                }
            }
        }

        // Two fingers on the booklet lift a page into the zoom (never a turn); a double tap brings it in close.
        Box(Modifier.fillMaxSize()
            .pointerInput(slots, zoom == null) {
                if (zoom != null) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var z: Zoom? = null; var span0 = 0f; var at0 = Offset.Zero; var k = 1f
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val down = e.changes.filter { it.pressed }
                        if (down.isEmpty()) break
                        if (down.size >= 2) {
                            val a = down[0].position; val b = down[1].position
                            val span = max(1f, hypot(a.x - b.x, a.y - b.y)); val mid = (a + b) / 2f
                            if (z == null) {
                                val hit = pageUnder(mid) ?: break
                                scope.launch { pager.animateScrollToPage(pager.currentPage) }   // the turn lets go: a pinch is never a turn
                                z = lift(hit.first, hit.second); span0 = span; at0 = mid
                            }
                            k = max(0.7f, span / span0)
                            val f = z.from
                            z.set(Rect(Offset(at0.x + (f.left - at0.x) * k + (mid.x - at0.x), at0.y + (f.top - at0.y) * k + (mid.y - at0.y)), Size(f.width * k, f.height * k)))
                            z.dim = min(1f, max(0f, (k - 1) * 1.6f)) * 0.9f
                        }
                        if (z != null) e.changes.forEach { it.consume() }
                    }
                    val lifted = z ?: return@awaitEachGesture
                    if (k < 1.12f) closeZoom() else { lifted.lifting = false; lifted.scale = lifted.scale.coerceIn(1f, 4f) }
                }
            }
            .pointerInput(slots) {
                detectTapGestures(onDoubleTap = { p -> pageUnder(p)?.let { (i, r) -> zoomIn(i, r, p) } })
            })

        zoom?.let { z -> ZoomLayer(z, pages, pw) { closeZoom() } }
    }
}

/** The page edges under the top page, on the thicker side of each half, a shade darker each one down. */
private fun DrawScope.drawEdges(r: Rect, n: Int, leftward: Boolean, density: Float) {
    for (i in n downTo 1) {
        val d = i.toFloat()
        val leaf = r.translate(Offset((if (leftward) -1 else 1) * d * Paper.EDGE_STEP * density, d * Paper.EDGE_DROP * density))
        val shade = 1 - 0.025f * d
        val line = 0.5f * density
        drawRect(Paper.edgeLine, leaf.topLeft, leaf.size)
        drawRect(Color(Paper.edge.red * shade, Paper.edge.green * shade, Paper.edge.blue * shade), leaf.topLeft + Offset(line, line), Size(leaf.width - 2 * line, leaf.height - 2 * line))
    }
}

/** One side of the booklet (ManualPlan.Side): a page on its paper (`index`), or blank paper (null),
 *  shaded where it bends into the spine (`side` -1 the left page, 1 the right, 0 a single page), and
 *  darker by `shade` as it turns away. */
@Composable
private fun BookPage(pages: ManualPages, index: Int?, w: Int, h: Int, side: Int, rect: Rect, shade: Float) {
    val image by produceState(pages.cached(index, w), index, w, h) { value = pages.image(index, w, h) }
    val d = LocalDensity.current
    Box(Modifier.offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
        .size(with(d) { rect.width.toDp() }, with(d) { rect.height.toDp() })
        .background(Paper.tone)) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Box(Modifier.fillMaxSize().drawBehind {
            val s = if (side == 0) Paper.SPINE_SHADE else Paper.GUTTER_SHADE
            val gw = size.width * Paper.GUTTER_WIDTH * (if (side == 0) 0.6f else 1f)
            // Toward the spine: the left page's right edge, the right page's (and a single page's) left.
            val x0 = if (side < 0) size.width - gw else 0f
            val colours = listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = s * 0.35f), Color.Black.copy(alpha = s))
            val stops = arrayOf(0f to colours[0], 0.7f to colours[1], 1f to colours[2])
            val brush = if (side < 0) Brush.horizontalGradient(*stops, startX = x0, endX = size.width)
                else Brush.horizontalGradient(*stops, startX = gw, endX = 0f)
            drawRect(brush, Offset(x0, 0f), Size(gw, size.height))
            if (shade > 0f) drawRect(Color.Black.copy(alpha = shade))
        })
    }
}

/** A page lifted out of the booklet: fitted to the reader on the dim, pinched and dragged (1× to 4×),
 *  a double tap in close or back, a pinch below the fitted size or a tap off it puts it back. */
@Composable
private fun ZoomLayer(z: Zoom, pages: ManualPages, w: Int, close: () -> Unit) {
    val d = LocalDensity.current
    val scope = rememberCoroutineScope()    // view-only: the zoom's own animation
    val ink = LocalTheme.current.ink
    Box(Modifier.fillMaxSize().background(ink.copy(alpha = z.dim))
        .pointerInput(z.lifting) {
            if (z.lifting) return@pointerInput
            var under = false
            detectTransformGestures { centroid, pan, zoomBy, _ ->
                val next = z.scale * zoomBy
                if (next < 0.85f) under = true
                // Round the fingers' middle, as UIScrollView zooms.
                val c = z.fit.center + z.shift
                z.shift += pan + (c - centroid) * (zoomBy - 1)
                z.scale = next.coerceIn(0.7f, 4f)
                z.dim = min(0.9f, max(0f, z.scale - 0.55f) * 2)
                if (under) { under = false; close() }
            }
        }
        .pointerInput(z.lifting) {
            if (z.lifting) return@pointerInput
            detectTapGestures(
                onDoubleTap = { p ->
                    scope.launch {
                        // In close round the tapped spot (2.5×), or back to the fitted page, centred.
                        val startScale = z.scale; val startShift = z.shift
                        val target = if (startScale > 1.01f) 1f else 2.5f
                        val c0 = z.fit.center + startShift
                        Animatable(startScale).animateTo(target) {
                            z.scale = value
                            z.shift = if (target == 1f) startShift * (1 - (value - startScale) / (target - startScale))
                                else p + (c0 - p) * (value / startScale) - z.fit.center
                        }
                    }
                },
                onTap = { p ->
                    val shown = Rect(z.fit.center + z.shift - Offset(z.fit.width * z.scale / 2, z.fit.height * z.scale / 2), Size(z.fit.width * z.scale, z.fit.height * z.scale))
                    if (!shown.contains(p)) close()     // a tap on the dim round the page closes it, as the ✕ does
                },
            )
        }
        .clearAndSetSemantics {}) {
        val bmp = z.sharp ?: z.first
        Box(Modifier.offset { IntOffset(z.fit.left.roundToInt(), z.fit.top.roundToInt()) }
            .size(with(d) { z.fit.width.toDp() }, with(d) { z.fit.height.toDp() })
            .graphicsLayer { scaleX = z.scale; scaleY = z.scale; translationX = z.shift.x; translationY = z.shift.y }
            .shadow(Paper.SHADOW_ELEVATION.dp, RectangleShape, clip = false)
            .background(Paper.tone)) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        }
    }
}
