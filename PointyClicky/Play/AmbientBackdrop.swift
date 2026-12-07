// Android: play/AmbientBackdrop.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UIKit

/// The scene, spilled out past its edges: the game's own frame scaled to fill
/// the screen and blurred heavily. Nothing else; the blur is the look.
/// Behind the game (Setup and the pause menu) lays a black shroud over it in
/// steps, from Black to the full glow (two players asked for black; Simon,
/// 6 Dec 2026): the full glow stays the default.
struct AmbientBackdrop: View {
    /// How much of the glow shows (BackdropSetting): 0 is just black, `steps` the full glow.
    @AppStorage(BackdropSetting.key) private var glow = BackdropSetting.steps
    private var black: Bool { BackdropSetting.isBlack(glow) }
    @Environment(\.theme) private var theme
    let image: UIImage?            // the game's frame, refreshed every 10 seconds
    let tint: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shown: UIImage?
    /// Black when the backdrop last rendered: a step up from it shows as you tap, not over 5 s.
    @State private var wasBlack = false

    /// Black is in the key: a step up from it renders the frame there is, at once.
    private struct Key: Equatable { let id: ObjectIdentifier?; let w: Int; let h: Int; let black: Bool }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                black ? theme.black : theme.ink
                if !black, let shown {
                    // Stretched back to full screen, nearest neighbour: sharp cells.
                    Image(uiImage: shown)
                        .resizable()
                        .interpolation(.none)
                        .scaledToFill()
                        .frame(width: geo.size.width, height: geo.size.height)
                        .clipped()
                        .transition(.opacity)
                    theme.shroud(1 - Double(glow) / Double(BackdropSetting.steps))
                }
            }
            .task(id: Key(id: image.map(ObjectIdentifier.init), w: Int(geo.size.width), h: Int(geo.size.height), black: black)) {
                let stepUp = wasBlack && !black
                wasBlack = black
                guard !black, let image, geo.size.height > 0 else { shown = nil; return }
                let size = geo.size
                let g = await Task.detached { Self.render(image, screen: size) }.value
                withAnimation(reduceMotion ? nil : .easeInOut(duration: stepUp ? 0.25 : 5)) { shown = g }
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
