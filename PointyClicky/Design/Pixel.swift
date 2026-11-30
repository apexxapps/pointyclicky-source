// Android: design/Pixel.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

// MARK: - The pixel grid
//
// Every length in the UI is a multiple of one "pixel" (`px`, in points), and
// that pixel is the VGA game's: the whole-device-pixel zoom a 320×200 game
// gets when it fills the screen in landscape. iPhone 17 Pro: 6 device pixels
// (2pt); iPhone 17: 5. It is the same number on the shelf and
// in play, so Guybrush and the button beside him are drawn at one pixel.
// A 640×480 game draws its own picture at its own (smaller) zoom; the chrome
// over it stays at the VGA pixel, because that is the app's resolution.

private struct PixelScaleKey: EnvironmentKey {
    static let defaultValue: CGFloat = 2
}

extension EnvironmentValues {
    var px: CGFloat {
        get { self[PixelScaleKey.self] }
        set { self[PixelScaleKey.self] = newValue }
    }
}

enum PixelScale {
    static let vga = CGSize(width: 320, height: 200)

    /// The UI pixel for a screen of this size, whichever way it is held: the
    /// zoom a 320×200 game gets on it.
    static func forScreen(_ size: CGSize, displayScale: CGFloat) -> CGFloat {
        zoom(native: vga, in: size, displayScale: displayScale)
    }

    /// The zoom a picture of `native` size gets to fill `size` in landscape:
    /// whole device pixels, so every game pixel is a crisp block, unless the
    /// whole number would waste more than a fifth of the screen (a 640×480
    /// title on a small phone), when it fits exactly instead.
    /// The game picture: always as big as the screen allows (the full height
    /// in landscape), whatever its resolution (11 Nov 2026: no small
    /// box for 640x480 games). The UI's own pixel stays whole (`zoom`).
    static func fill(native: CGSize, in size: CGSize) -> CGFloat {
        let long = max(size.width, size.height), short = min(size.width, size.height)
        return min(long / native.width, short / native.height)
    }

    static func zoom(native: CGSize, in size: CGSize, displayScale: CGFloat) -> CGFloat {
        let long = max(size.width, size.height), short = min(size.width, size.height)
        let fit = min(long / native.width, short / native.height)
        let whole = (fit * displayScale).rounded(.down) / displayScale
        return (whole >= 1 / displayScale && whole / fit >= 0.78) ? whole : fit
    }
}

// MARK: - Spacing
//
// The few distances the UI is built from, in pixels. If a gap isn't one of
// these, it's wrong.

enum Space {
    static let screen: CGFloat = 8    // the margin round a pane, and between its sections
    static let header: CGFloat = 4    // a section header to what it heads
    static let panel: CGFloat = 5     // inside a card or panel
    static let row: CGFloat = 3       // inside a list row, and between rows
    static let gap: CGFloat = 3       // between things on a line: icon to word, button to button
    static let tight: CGFloat = 2     // between the lines of one thing: a title and its caption
    static let dialog: CGFloat = 180  // a dialog's width, or the screen less its margins if narrower
    static let dialogMargin: CGFloat = 16 // above and below every overlaid box: the wide margin (Overlay)
    static let wideDialog: CGFloat = 340 // the in-play dialogs (hints, Rewind): most of a landscape phone, for the big type
    static let line: CGFloat = 1      // one pixel: a rule, the inset of a highlight
    static let hud: CGFloat = 14      // the in-play corner buttons' distance from the top and bottom
    static let hudButton: CGFloat = 22 // a HUDButton's width: the 14-pixel icon and 4 each side
}

// MARK: - Palette
//
// A 16-colour palette: midnight blues for chrome, cream for ink, amber for
// action, cyan for information, plus a few semantic colours.

enum Palette {
    static let ink        = Color(hex: 0x16161B)   // app background: the icon's own dark
    static let panel      = Color(hex: 0x1B1836)   // cards, bars
    static let raised     = Color(hex: 0x2A2650)   // buttons, raised panels
    static let edgeLight  = Color(hex: 0x4A4486)   // bevel highlight
    static let edgeDark   = Color(hex: 0x07061A)   // bevel shadow
    static let cream      = Color(hex: 0xF3E9D2)   // primary text
    static let parchment  = Color(hex: 0xD9CDB0)   // secondary text on amber
    static let muted      = Color(hex: 0x9A94BD)   // secondary text
    static let dim        = Color(hex: 0x5C5886)   // tertiary text, disabled
    static let amberHex: UInt32 = 0xFFC43D
    static let amber      = Color(hex: amberHex)   // primary action
    static let amberDark  = Color(hex: 0xB8731A)
    static let cyan       = Color(hex: 0x52D6E8)   // info, links, progress
    static let cyanDark   = Color(hex: 0x1B7C8C)
    static let green      = Color(hex: 0xBFE052)   // a game from us (free downloads, the FREE tag, the private collection): the Day of the Tentacle title green's hue, lightness matched to amber and cyan (4 Nov 2026)
    static let red        = Color(hex: 0xEF5F5F)   // destructive
    static let magenta    = Color(hex: 0xE46BC2)   // shop
    // Bevels for the coloured buttons (the primary one takes its highlight from the theme's accent).
    static let greenLight = Color(hex: 0xDDF57A)
    static let greenDark  = Color(hex: 0x66800A)
    static let redLight   = Color(hex: 0xFFA3A3)
    static let redDark    = Color(hex: 0x7A1F1F)
    static let white      = Color(hex: 0xFFFFFF)
}

extension Color {
    /// Part of the way to white: a bevel's highlight from its fill.
    func lifted(_ amount: CGFloat) -> Color {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        func up(_ v: CGFloat) -> CGFloat { v + (1 - v) * amount }
        return Color(red: up(r), green: up(g), blue: up(b), opacity: a)
    }

    init(hex: UInt32, alpha: Double = 1) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: alpha
        )
    }
}

// MARK: - Type
//
// Two faces on one 8-pixel grid, every font pixel exactly one UI pixel.
// `display` is the chunky arcade caps for titles; `ui` is the lowercase face
// for everything you read. `small` is the same face as `ui`, kept as a name
// for captions so a view says what a line is for.

enum PixelFace {
    case display, ui, small

    var name: String {
        switch self {
        case .display: return PixelFonts.displayName
        case .ui, .small: return PixelFonts.uiName
        }
    }

    /// Native pixel grid of the face (em height in font pixels).
    var grid: CGFloat { PixelFonts.grid }
}

enum PixelFonts {
    // Both true integer-grid faces (see docs/research-fonts-and-touch.md).
    static let displayName = "PressStart2P-Regular"   // arcade caps
    static let uiName = "Tiny5-Regular"               // lowercase, captions and reading alike
    static let grid: CGFloat = 8
}

extension Font {
    /// A pixel font sized so every font pixel covers a whole number of
    /// device pixels: `pointsPerPixel` is snapped to the display scale.
    static func pixel(_ face: PixelFace, pointsPerPixel: CGFloat, displayScale: CGFloat) -> Font {
        let devicePixels = max(1, (pointsPerPixel * displayScale).rounded())
        // fixedSize: Dynamic Type must never knock glyphs off the pixel grid.
        return .custom(face.name, fixedSize: face.grid * devicePixels / displayScale)
    }
}

/// Text on the pixel grid. Every font pixel is exactly `scale` UI pixels
/// (default 1, and nothing in the app passes anything else), so type sits
/// on the same grid as the art and the box covers.
struct PixelText: View {
    @Environment(\.displayScale) private var displayScale
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let text: String
    var face: PixelFace = .ui
    var scale: CGFloat = 1
    var color: Color? = nil

    init(_ text: String, face: PixelFace = .ui, scale: CGFloat = 1, color: Color? = nil) {
        self.text = text
        self.face = face
        self.scale = scale
        self.color = color
    }

    var body: some View {
        let ppp = px * scale
        Text(text)
            .font(.pixel(face, pointsPerPixel: ppp, displayScale: displayScale))
            .foregroundStyle(color ?? theme.cream)
            .lineSpacing(ppp * 2)
    }
}

// MARK: - Shapes

/// A rectangle with the classic one-pixel notched corners.
struct NotchedRect: Shape {
    var notch: CGFloat

    func path(in r: CGRect) -> Path {
        let n = notch
        var p = Path()
        p.move(to: CGPoint(x: r.minX + n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.maxX - n, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.minX, y: r.maxY - n))
        p.addLine(to: CGPoint(x: r.minX, y: r.minY + n))
        p.addLine(to: CGPoint(x: r.minX + n, y: r.minY + n))
        p.closeSubpath()
        return p
    }
}

// MARK: - Modifiers

struct PixelBevel: ViewModifier {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    var fill: Color?
    var light: Color?
    var dark: Color?
    var pressed: Bool

    func body(content: Content) -> some View {
        let light = light ?? theme.edgeLight, dark = dark ?? theme.edgeDark
        content
            .background {
                ZStack {
                    NotchedRect(notch: px).fill(fill ?? theme.panel)
                    // Bevel: light on top/left, dark on bottom/right (reversed when pressed).
                    BevelEdges(px: px, light: pressed ? dark : light, dark: pressed ? light : dark)
                }
            }
    }
}

/// A hard, offset pixel shadow in the theme's shadow colour (no blur: this is a 1980s screen).
struct PixelShadow: ViewModifier {
    @Environment(\.theme) private var theme
    @Environment(\.px) private var px
    var color: Color?
    var depth: CGFloat
    func body(content: Content) -> some View {
        content.background(NotchedRect(notch: px).fill(color ?? theme.edgeDark).offset(x: px * depth, y: px * depth))
    }
}

private struct BevelEdges: View {
    let px: CGFloat
    let light: Color
    let dark: Color

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height
            Path { p in
                p.addRect(CGRect(x: px, y: 0, width: w - 2 * px, height: px))      // top
                p.addRect(CGRect(x: 0, y: px, width: px, height: h - 2 * px))      // left
            }
            .fill(light)
            Path { p in
                p.addRect(CGRect(x: px, y: h - px, width: w - 2 * px, height: px)) // bottom
                p.addRect(CGRect(x: w - px, y: px, width: px, height: h - 2 * px)) // right
            }
            .fill(dark)
        }
    }
}

extension View {
    /// Raised panel with a one-pixel bevel and notched corners.
    func pixelPanel(fill: Color? = nil,
                    light: Color? = nil,
                    dark: Color? = nil,
                    pressed: Bool = false) -> some View {
        modifier(PixelBevel(fill: fill, light: light, dark: dark, pressed: pressed))
    }

    /// A card on a screen: padded, full width, on a panel; `raised` adds the
    /// drop shadow Home's cards have. Every screen's cards are drawn by this.
    func pixelCard(raised: Bool = false) -> some View {
        pad(Space.panel)
            .frame(maxWidth: .infinity, alignment: .leading)
            .pixelPanel()
            .if(raised) { $0.pixelShadow(depth: 2) }
    }

    func pixelShadow(_ color: Color? = nil, depth: CGFloat = 1) -> some View {
        modifier(PixelShadow(color: color, depth: depth))
    }

}

/// Crisp pixel-art image: scales by whole pixels only.
struct PixelImage: View {
    @Environment(\.px) private var px
    let name: String
    var scale: CGFloat = 1      // UI pixels per image pixel

    init(_ name: String, scale: CGFloat = 1) {
        self.name = name
        self.scale = scale
    }

    var body: some View {
        if let ui = Feed.image(named: name) {
            Image(uiImage: ui)
                .interpolation(.none)
                .resizable()
                .frame(width: ui.size.width * scale * px, height: ui.size.height * scale * px)
                .accessibilityHidden(true)
        }
    }
}

/// Small 12×12 glyph from the icon sheet, tinted.
struct PixelIcon: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let name: String
    var color: Color? = nil
    var scale: CGFloat = 1

    init(_ name: String, color: Color? = nil, scale: CGFloat = 1) {
        self.name = name
        self.color = color
        self.scale = scale
    }

    var body: some View {
        if let ui = UIImage(named: "icon-\(name)") {
            Image(uiImage: ui)
                .renderingMode(.template)
                .interpolation(.none)
                .resizable()
                .foregroundStyle(color ?? theme.cream)
                .frame(width: ui.size.width * scale * px, height: ui.size.height * scale * px)
        }
    }
}

extension UIImage {
    /// The image reduced to exactly `size` pixels by averaging, so it can be
    /// drawn one image pixel per UI pixel instead of resampled on the fly.
    func pixelated(to size: CGSize) -> UIImage {
        let fmt = UIGraphicsImageRendererFormat(); fmt.scale = 1
        return UIGraphicsImageRenderer(size: size, format: fmt).image { ctx in
            ctx.cgContext.interpolationQuality = .medium
            draw(in: CGRect(origin: .zero, size: size))
        }
    }
}
