// Android: components/TrophyMoment.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A new trophy, its own moment (18 Dec 2026; docs/wireframes/the-end/carousel1.html, "Play the
/// moment"): when a finish crosses a milestone (Trophy.won), after the frame's reveal (TheEndCard). On the
/// dark, the trophy held until now (before the first, the wood one's grey shape) shakes, flashes white and
/// comes back as the new metal with rays turning behind it, then its name and its line, then the way on.
/// With Reduce Motion the old trophy simply fades into the new, the words with it.
struct TrophyMoment: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.accessibilityReduceMotion) private var still
    /// The trophy won, and the way on.
    let tier: Trophy.Tier
    let done: () -> Void

    /// The trophy's size here, in UI pixels to an image pixel.
    static let scale: CGFloat = 2
    /// The shake's reach, in UI pixels, and its tilt.
    static let shake: CGFloat = 6
    static let tilt = 3.0
    /// The rays' square behind it, in UI pixels.
    static let rays: CGFloat = 260

    enum Step: Int, Comparable {
        case waiting, shaking, flashing, won, named, lined, ready
        static func < (a: Step, b: Step) -> Bool { a.rawValue < b.rawValue }
    }
    @State private var step = Step.waiting
    /// The shake's place (-1…1), the flash (0…1), the new trophy's size.
    @State private var sway: CGFloat = 0
    @State private var flash = 0.0
    @State private var size: CGFloat = 1

    /// The trophy before this one: the last metal, or before the first the wood one's grey shape.
    private var before: (tier: Trophy.Tier, grey: Bool) {
        let i = Trophy.tiers.firstIndex(of: tier) ?? 0
        return i > 0 ? (Trophy.tiers[i - 1], false) : (tier, true)
    }

    var body: some View {
        ZStack {
            Palette.edgeDark.ignoresSafeArea()
            PixelVStack(alignment: .center, spacing: Space.screen) {
                ZStack {
                    if step < .won {
                        TrophyCup(tier: before.tier, grey: before.grey, scale: Self.scale)
                            .brightness(flash)
                            .offset(x: px * Self.shake * sway)
                            .rotationEffect(.degrees(Self.tilt * Double(sway)))
                            .transition(.opacity)
                    } else {
                        TrophyCup(tier: tier, scale: Self.scale)
                            .brightness(flash)
                            .scaleEffect(size)
                            .transition(.opacity)
                    }
                }
                .background {
                    if step >= .won && !still {
                        PixelRays().frame(width: px * Self.rays, height: px * Self.rays)
                            .transition(.opacity).allowsHitTesting(false)
                    }
                }
                PixelVStack(alignment: .center, spacing: Space.tight) {
                    PixelText(EndWords.trophyName(tier), face: .display, color: theme.gold)
                        .opacity(step >= .named ? 1 : 0)
                    PixelText(EndWords.won(tier), color: theme.cream)
                        .multilineTextAlignment(.center)
                        .opacity(step >= .lined ? 1 : 0)
                }
                PixelButton(EndWords.seeCollection, trailing: "chevron-right", style: .primary, caps: true, action: done)
                    .opacity(step >= .ready ? 1 : 0)
                    .allowsHitTesting(step >= .ready)
            }
            .pad(.all, Space.dialogMargin)
        }
        .accessibilityAddTraits(.isModal)
        .task { await play() }
    }

    /// The moment, step by step (the wireframe's timings). In development builds `-trophy-still <step>`
    /// holds it at that step (1 shaking … 6 ready), for screenshots of the moment mid-way.
    private func play() async {
        var hold: Step?
        #if DEBUG
        hold = DevArgs.value("-trophy-still").flatMap(Int.init).flatMap(Step.init(rawValue:))
        #endif
        func reached(_ s: Step) -> Bool { step = s; return hold == s }
        if still {
            try? await Task.sleep(for: .milliseconds(400))
            withAnimation(.easeInOut(duration: 0.6)) { step = .lined }
            announce()
            try? await Task.sleep(for: .milliseconds(600))
            withAnimation(.easeOut(duration: 0.3)) { step = .ready }
            return
        }
        try? await Task.sleep(for: .milliseconds(400))
        if reached(.shaking) { sway = 1; return }
        // Two shakes, each there and back twice, slowing.
        for reach in [1.0, -1.0, 0.7, -0.7, 1.0, -1.0, 0.7, -0.7, 0] {
            withAnimation(.easeInOut(duration: 0.12)) { sway = reach }
            try? await Task.sleep(for: .milliseconds(120))
        }
        if reached(.flashing) { flash = 0.6; return }
        withAnimation(.easeIn(duration: 0.35)) { flash = 1 }
        try? await Task.sleep(for: .milliseconds(350))
        // The new metal, from white, a little too big and settling.
        size = 0.6
        withAnimation(.easeOut(duration: 0.15)) { step = .won }
        Sfx.play(.chime)
        withAnimation(.spring(duration: 0.7, bounce: 0.45)) { size = 1 }
        withAnimation(.easeOut(duration: 0.7)) { flash = 0 }
        if hold == .won { return }
        try? await Task.sleep(for: .milliseconds(650))
        withAnimation(.easeOut(duration: 0.5)) { step = .named }
        if hold == .named { return }
        try? await Task.sleep(for: .milliseconds(500))
        withAnimation(.easeOut(duration: 0.5)) { step = .lined }
        announce()
        if hold == .lined { return }
        try? await Task.sleep(for: .milliseconds(600))
        withAnimation(.easeOut(duration: 0.3)) { step = .ready }
    }

    private func announce() {
        AccessibilityNotification.Announcement(EndWords.newTrophy(tier)).post()
    }
}

/// The rays behind a new trophy: gold wedges from the middle, faint, turning slowly, drawn at the UI pixel
/// (no smoothing: stepped edges, as everything on the screen), as far as the edge of the square they're given, and redrawn a few times a second as they turn.
struct PixelRays: View {
    @Environment(\.px) private var px
    /// How many rays, how much of each ray's arc is lit, how fast they turn (degrees a second), how
    /// often they're redrawn, how faint they are.
    static let rays = 18
    static let lit = 0.4
    static let turn = 15.0
    static let fps = 12.0
    static let glow = 0.16

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / Self.fps)) { time in
            Canvas { ctx, size in
                let w = max(1, Int(size.width / px)), h = max(1, Int(size.height / px))
                let angle = time.date.timeIntervalSinceReferenceDate * Self.turn * .pi / 180
                if let image = Self.picture(width: w, height: h, angle: angle) {
                    ctx.withCGContext { cg in
                        cg.interpolationQuality = .none
                        cg.draw(image, in: CGRect(origin: .zero, size: size))
                    }
                }
            }
        }
        .accessibilityHidden(true)
    }

    /// The rays at one UI pixel to a picture pixel, without smoothing.
    private static func picture(width: Int, height: Int, angle: Double) -> CGImage? {
        guard let cg = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                                 space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        cg.setShouldAntialias(false)
        cg.setFillColor(UIColor(Palette.amber).withAlphaComponent(glow).cgColor)
        let mid = CGPoint(x: Double(width) / 2, y: Double(height) / 2)
        let reach = Double(min(width, height)) / 2
        let arc = 2 * Double.pi / Double(rays)
        for i in 0 ..< rays {
            let a = angle + Double(i) * arc, b = a + arc * lit
            cg.move(to: mid)
            cg.addLine(to: CGPoint(x: mid.x + cos(a) * reach, y: mid.y + sin(a) * reach))
            cg.addLine(to: CGPoint(x: mid.x + cos(b) * reach, y: mid.y + sin(b) * reach))
            cg.closePath()
        }
        cg.fillPath()
        return cg.makeImage()
    }
}
