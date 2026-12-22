// Android: play/AmbientBackdrop.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UIKit

/// The scene, spilled out past its edges: the game's own frame scaled to fill
/// the screen and blurred heavily. Nothing else; the blur is the look.
/// Behind the game (Setup and the in-game Settings) lays a black shroud over it in
/// steps, from Black to the full glow (two players asked for black; Simon,
/// 6 Dec 2026): the full glow stays the default. The glow always runs underneath and
/// the setting moves only the shroud (13 Dec 2026), so a step, Black included,
/// shows as you tap: nothing is dropped at Black or rebuilt on the way back.
struct AmbientBackdrop: View {
    /// How much of the glow shows (BackdropSetting): 0 is just black, `steps` the full glow.
    @AppStorage(BackdropSetting.key) private var glow = BackdropSetting.steps
    @Environment(\.theme) private var theme
    let image: UIImage?            // the game's frame, refreshed every 10 seconds
    let tint: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shown: Shapes?

    /// Where play turns (`Orientation.big`: an iPad, the opened Duo) the glow is made for both
    /// ways up at once, at each refresh: turning the screen shows the other, already made, at
    /// once. A turn never redraws it or fades it (on the opened Duo that fade held the main
    /// thread for seconds, the game juddering: 22 Dec 2026); only a new frame fades in,
    /// on the regular beat. A phone plays one way up, so it makes only that one.
    struct Shapes { let wide: UIImage?; let tall: UIImage? }

    /// The screen's long and short sides: the same both ways up, so a turn starts no render.
    private struct Key: Equatable { let id: ObjectIdentifier?; let long: Int; let short: Int; let turns: Bool }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                theme.ink
                if let shown, let pic = geo.size.width >= geo.size.height ? shown.wide ?? shown.tall : shown.tall ?? shown.wide {
                    // Stretched back to full screen, nearest neighbour: sharp cells.
                    Image(uiImage: pic)
                        .resizable()
                        .interpolation(.none)
                        .scaledToFill()
                        .frame(width: geo.size.width, height: geo.size.height)
                        .clipped()
                        .transition(.opacity)
                }
                // The shroud, the setting's only effect: the middle steps dim the glow, and at
                // Black it is solid, plain black over all of it.
                theme.shroud(1 - Double(glow) / Double(BackdropSetting.steps))
            }
            .task(id: Key(id: image.map(ObjectIdentifier.init), long: Int(max(geo.size.width, geo.size.height)),
                          short: Int(min(geo.size.width, geo.size.height)), turns: Orientation.big)) {
                guard let image, geo.size.height > 0 else { shown = nil; return }
                let long = max(geo.size.width, geo.size.height), short = min(geo.size.width, geo.size.height)
                let wide = geo.size.width >= geo.size.height, turns = Orientation.big
                // Off the main thread; a newer size or frame cancels it (an iPad's window dragged).
                let job = Task.detached { () -> Shapes? in
                    let w = turns || wide ? Self.render(image, screen: CGSize(width: long, height: short)) : nil
                    if Task.isCancelled { return nil }
                    let t = turns || !wide ? Self.render(image, screen: CGSize(width: short, height: long)) : nil
                    return Task.isCancelled ? nil : Shapes(wide: w, tall: t)
                }
                let made = await withTaskCancellationHandler { await job.value } onCancel: { job.cancel() }
                guard let made, !Task.isCancelled else { return }
                withAnimation(reduceMotion ? nil : .easeInOut(duration: 5)) { shown = made }
            }
        }
        .animation(.easeInOut(duration: 0.25), value: glow)
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    /// The backdrop: the frame, scaled to FILL a canvas 200 px high with the
    /// screen's shape, blurred heavily, then every pixel snapped to the room's
    /// palette (the colours on screen, at most 256). The view stretches it back
    /// to full screen with no smoothing. Shrinking before the blur is the same
    /// picture as blurring at screen size (radius 40 points) and shrinking
    /// after, for a quarter of the work.
    nonisolated private static let ciContext = CIContext(options: nil)

    nonisolated static func render(_ frame: UIImage, screen: CGSize) -> UIImage? {
        let h: CGFloat = 200, w = (h * screen.width / screen.height).rounded()
        let fill = max(w / frame.size.width, h / frame.size.height)
        let drawn = CGSize(width: frame.size.width * fill, height: frame.size.height * fill)
        let origin = CGPoint(x: (w - drawn.width) / 2, y: (h - drawn.height) / 2)
        let fmt = UIGraphicsImageRendererFormat(); fmt.scale = 1
        let small = UIGraphicsImageRenderer(size: CGSize(width: w, height: h), format: fmt).image { ctx in
            ctx.cgContext.interpolationQuality = .high
            frame.draw(in: CGRect(origin: origin, size: drawn))
        }
        guard let ci = CIImage(image: small), let blur = CIFilter(name: "CIGaussianBlur") else { return nil }
        blur.setValue(ci.clampedToExtent(), forKey: kCIInputImageKey)
        blur.setValue(40.0 * h / screen.height, forKey: kCIInputRadiusKey)   // 40 points on screen, in canvas pixels
        guard let out = blur.outputImage?.cropped(to: ci.extent),
              let cg = ciContext.createCGImage(out, from: ci.extent) else { return nil }
        let blurred = UIImage(cgImage: cg)
        return quantise(blurred, to: palette(of: frame)) ?? blurred
    }

    /// Every distinct colour in the frame, most used first, at most 256: a
    /// SCUMM room never has more, so this is the artist's palette for the room.
    nonisolated static func palette(of frame: UIImage) -> [SIMD3<Float>] {
        guard let bytes = rgba(frame, width: Int(frame.size.width), height: Int(frame.size.height)) else { return [] }
        var counts: [UInt32: Int] = [:]
        var i = 0
        while i < bytes.count {
            counts[UInt32(bytes[i]) << 16 | UInt32(bytes[i + 1]) << 8 | UInt32(bytes[i + 2]), default: 0] += 1
            i += 4
        }
        return counts.sorted { $0.value > $1.value }.prefix(256).map { entry in
            let k = entry.key
            return SIMD3(Float((k >> 16) & 0xFF), Float((k >> 8) & 0xFF), Float(k & 0xFF))
        }
    }

    nonisolated static func quantise(_ image: UIImage, to palette: [SIMD3<Float>]) -> UIImage? {
        let w = Int(image.size.width), h = Int(image.size.height)
        guard !palette.isEmpty, var bytes = rgba(image, width: w, height: h) else { return nil }
        var cache: [UInt32: SIMD3<Float>] = [:]
        var o = 0
        while o < bytes.count {
            let c = SIMD3(Float(bytes[o]), Float(bytes[o + 1]), Float(bytes[o + 2]))
            let key = UInt32(bytes[o]) << 16 | UInt32(bytes[o + 1]) << 8 | UInt32(bytes[o + 2])
            let best: SIMD3<Float>
            if let hit = cache[key] { best = hit } else {
                var b = palette[0], bd = Float.greatestFiniteMagnitude
                for q in palette {
                    let d = q - c
                    let dist = d.x * d.x * 0.3 + d.y * d.y * 0.59 + d.z * d.z * 0.11
                    if dist < bd { bd = dist; b = q }
                }
                cache[key] = b; best = b
            }
            bytes[o] = UInt8(best.x); bytes[o + 1] = UInt8(best.y); bytes[o + 2] = UInt8(best.z); bytes[o + 3] = 255
            o += 4
        }
        return self.image(fromRGBA: bytes, width: w, height: h)
    }

    nonisolated private static func rgba(_ image: UIImage, width: Int, height: Int) -> [UInt8]? {
        guard let cg = image.cgImage, width > 0, height > 0 else { return nil }
        var data = [UInt8](repeating: 0, count: width * height * 4)
        let ok = data.withUnsafeMutableBytes { buf -> Bool in
            guard let ctx = CGContext(data: buf.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            ctx.interpolationQuality = .none
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return ok ? data : nil
    }

    nonisolated private static func image(fromRGBA data: [UInt8], width: Int, height: Int) -> UIImage? {
        var data = data
        return data.withUnsafeMutableBytes { buf -> UIImage? in
            guard let ctx = CGContext(data: buf.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue),
                  let cg = ctx.makeImage() else { return nil }
            return UIImage(cgImage: cg)
        }
    }
}
