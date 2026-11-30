// The tab bar's outer corners (PixelTabBar.swift's VerbShape): the glass's curve, concentric at the
// tray's margin, stepped onto the pixel grid. Twin's mapping: a pixel shape is whole device pixels, and
// its outline strokes this same path (tools/uxlint.sh holds the drawing to pixelFill / pixelOutline on
// one shape); a screen-corner shape follows the display's real outline, never the reported radius's
// circle (the studio's Pixel, 27 Nov 2026).
package app.apexx.pointyclicky

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import app.apexx.pointyclicky.components.GlassCorner
import app.apexx.pointyclicky.components.VerbCorner
import app.apexx.pointyclicky.components.verbPoints
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor

class VerbShapeTest {
    /** the studio's Pixel 10a's outline, its bottom half (`config_mainDisplayShape`, what
     *  `Display.getShape()` returns on the phone, 1080x2424): cubics as x0,y0 .. x3,y3, lines as
     *  cubics whose controls are their ends. */
    private val pixel10a = listOf(
        floatArrayOf(1079.95f, 2228.66f, 1079.95f, 2228.66f, 1080.13f, 2250.29f, 1079.83f, 2261.1f),
        floatArrayOf(1079.83f, 2261.1f, 1079.56f, 2270.97f, 1079.44f, 2280.87f, 1078.3f, 2290.67f),
        floatArrayOf(1078.3f, 2290.67f, 1077.17f, 2300.41f, 1075.72f, 2310.17f, 1073.07f, 2319.62f),
        floatArrayOf(1073.07f, 2319.62f, 1070.36f, 2329.29f, 1066.86f, 2338.82f, 1062.24f, 2347.74f),
        floatArrayOf(1062.24f, 2347.74f, 1057.52f, 2356.87f, 1051.79f, 2365.57f, 1045.14f, 2373.42f),
        floatArrayOf(1045.14f, 2373.42f, 1038.45f, 2381.32f, 1030.76f, 2388.46f, 1022.45f, 2394.66f),
        floatArrayOf(1022.45f, 2394.66f, 1014.72f, 2400.43f, 1006.24f, 2405.27f, 997.46f, 2409.28f),
        floatArrayOf(997.46f, 2409.28f, 988.89f, 2413.19f, 979.841f, 2416.09f, 970.691f, 2418.33f),
        floatArrayOf(970.691f, 2418.33f, 961.731f, 2420.53f, 952.532f, 2421.7f, 943.352f, 2422.62f),
        floatArrayOf(943.352f, 2422.62f, 934.062f, 2423.55f, 924.703f, 2423.63f, 915.373f, 2423.85f),
        floatArrayOf(915.373f, 2423.85f, 905.144f, 2424.09f, 884.675f, 2423.95f, 884.675f, 2423.95f),
        floatArrayOf(884.675f, 2423.95f, 884.675f, 2423.95f, 195.323f, 2423.95f, 195.323f, 2423.95f),
        floatArrayOf(195.323f, 2423.95f, 195.323f, 2423.95f, 173.694f, 2424.12f, 162.885f, 2423.83f),
        floatArrayOf(162.885f, 2423.83f, 153.016f, 2423.56f, 143.116f, 2423.44f, 133.317f, 2422.3f),
        floatArrayOf(133.317f, 2422.3f, 123.578f, 2421.17f, 113.818f, 2419.71f, 104.379f, 2417.07f),
        floatArrayOf(104.379f, 2417.07f, 94.71f, 2414.36f, 85.18f, 2410.86f, 76.26f, 2406.24f),
        floatArrayOf(76.26f, 2406.24f, 67.12f, 2401.51f, 58.431f, 2395.78f, 50.591f, 2389.14f),
        floatArrayOf(50.591f, 2389.14f, 42.681f, 2382.44f, 35.552f, 2374.75f, 29.362f, 2366.45f),
        floatArrayOf(29.362f, 2366.45f, 23.592f, 2358.71f, 18.743f, 2350.24f, 14.743f, 2341.46f),
        floatArrayOf(14.743f, 2341.46f, 10.833f, 2332.89f, 7.933f, 2323.84f, 5.693f, 2314.69f),
        floatArrayOf(5.693f, 2314.69f, 3.493f, 2305.73f, 2.323f, 2296.53f, 1.403f, 2287.35f),
        floatArrayOf(1.403f, 2287.35f, 0.473f, 2278.06f, 0.393f, 2268.7f, 0.163f, 2259.37f),
        floatArrayOf(0.163f, 2259.37f, -0.077f, 2249.14f, 0.063f, 2228.67f, 0.063f, 2228.67f),
        floatArrayOf(0.063f, 2228.67f, 0.063f, 2228.67f, 0.054f, 195.334f, 0.054f, 195.334f)
    )
    private val screen = Size(1080f, 2424f)
    private val outline = pixel10a.flatMap { c ->
        (0 until 24).map { i ->
            val t = i / 24f; val u = 1 - t
            Offset(u * u * u * c[0] + 3 * u * u * t * c[2] + 3 * u * t * t * c[4] + t * t * t * c[6],
                   u * u * u * c[1] + 3 * u * u * t * c[3] + 3 * u * t * t * c[5] + t * t * t * c[7])
        }
    }

    private class Phone(val px: Float, val glass: (Boolean) -> GlassCorner, val widths: IntRange, val heights: IntRange)
    /** the studio's Pixel 10a in device pixels: px 5, its real outline moved in by the tray's 4-pixel margin,
     *  its boxes 336 or 337 wide (a third of 1010 each) and about 220 tall; the ranges bracket them.
     *  And a plain circle, the corner Android falls back to below API 34 (the reported radius), at
     *  an iPhone 17's sizes (px 6, radius 162, boxes 374 by about 290). It doesn't model iOS: iOS
     *  traces its glass's continuous corner now (`GlassCorner.traced`, PixelTabBar.swift). */
    private val phones = listOf(
        Phone(5f, { right -> GlassCorner.of(outline, screen, right, 20f) }, 320..350, 200..240),
        Phone(6f, { GlassCorner.circle(162f) }, 360..390, 270..310),
    )

    @Test fun theCornerIsWholePixelsAndHugsTheBox() {
        for (phone in phones) for (w in phone.widths) for (h in phone.heights) {
            val px = phone.px; val step = px * 2   // the step: Space.tight
            for (corner in listOf(VerbCorner.BottomLeft, VerbCorner.BottomRight)) {
                val s = Size(w.toFloat(), h.toFloat())
                val br = corner == VerbCorner.BottomRight
                val p = verbPoints(s, corner, phone.glass(br), step, px)
                val what = "$corner ${w}x$h px $px"
                for (q in p) {
                    assertTrue("$what: $q is off the device grid", q.x == floor(q.x) && q.y == floor(q.y))
                    assertTrue("$what: $q is outside the box", q.x in 0f..s.width && q.y in 0f..s.height)
                }
                for ((a, b) in (p + p.first()).zipWithNext())
                    assertTrue("$what: $a to $b isn't a pixel line", a.x == b.x || a.y == b.y)
                // The stair, from the side it leaves to the bottom it meets: it only ever steps in
                // (never a jog back out past its side: the Add box's first step, 27 Nov 2026), and
                // every corner of it is whole steps from the box's own corner.
                val first = p.indexOf(if (br) Offset(s.width, px) else Offset(s.width - px, s.height))
                val last = p.indexOf(if (br) Offset(px, s.height) else Offset(0f, px))
                val stair = p.subList(first, last + 1)
                for ((a, b) in stair.zipWithNext()) {
                    assertTrue("$what: $a to $b steps back out", b.x <= a.x)
                    assertTrue("$what: $a to $b turns back", if (br) b.y >= a.y else b.y <= a.y)
                }
                val anchor = Offset(if (br) s.width else 0f, s.height)
                for (q in stair.subList(1, stair.size - 1))
                    assertTrue("$what: $q isn't whole steps from the corner", (q.x - anchor.x) % step == 0f && (q.y - anchor.y) % step == 0f)
            }
        }
    }

    /** How far the drawn stair's edge is from the real glass (moved in by the margin), the worst row. */
    private fun offTheGlass(stairOf: GlassCorner, right: Boolean): Float {
        val px = 5f; val step = 10f; val s = Size(336f, 220f)
        val truth = GlassCorner.of(outline, screen, right, 20f)
        val p = verbPoints(s, if (right) VerbCorner.BottomRight else VerbCorner.BottomLeft, stairOf, step, px)
        var worst = 0f
        var up = step / 2
        while (up < s.height - px * 2) {
            val y = s.height - up
            // The stair's edge at this height: the side of the box it draws there.
            val edge = (p + p.first()).zipWithNext().filter { (a, b) -> a.x == b.x && (a.y - y) * (b.y - y) < 0f }
                .minOf { (a, _) -> if (right) s.width - a.x else a.x }
            worst = maxOf(worst, abs(edge - truth.inAt(up)))
            up += step
        }
        return worst
    }

    @Test fun theCornerFollowsThePixelsRealGlass() {
        for (right in listOf(false, true)) {
            // Along the whole curve, the stair's edge is within half a step of the glass (rounding to
            // the grid, nothing more).
            val real = offTheGlass(GlassCorner.of(outline, screen, right, 20f), right)
            assertTrue("right $right: the stair is $real px off the glass", real <= 5f + 0.01f)
            // The circle of the radius the phone reports (115, less the margin), the first port's
            // corner, misses it by more than a whole step: a circular-only corner fails here.
            val circle = offTheGlass(GlassCorner.circle(95f), right)
            assertTrue("right $right: a circle should miss the real glass, but is only $circle px off", circle > 10f)
        }
    }
}
