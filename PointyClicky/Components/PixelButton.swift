// Android: components/PixelButton.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

enum PixelButtonStyle {
    case primary    // amber: the one thing to do on this screen
    case download   // green: getting a game from us
    case secondary  // raised panel
    case ghost      // text only, no chrome
    case link       // a ghost on its column's left edge, the words where the text above starts (its touch the same as a ghost's)
    case danger     // red: the deed, only inside a ConfirmDialog
    case destructive // muted red: the door to something that can't be undone (Reset progress, Remove game, Start over)
}

/// A chunky bevelled button. It physically presses down one pixel.
struct PixelButton: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// Off (`.disabled`): any style greys to a flat dim key, so a call to action never looks ready
    /// before it is (PLAY ON TV's Let's play with the code half typed, the studio's phone, 30 Dec 2026).
    @Environment(\.isEnabled) private var enabled
    let title: String
    var icon: String? = nil
    var trailing: String? = nil         // an icon after the word, like a chevron
    var star = false                    // the small gold star after the word: the way to the best version
    var detail: String? = nil           // a small word at the far end: a price
    var style: PixelButtonStyle = .secondary
    var fullWidth = false
    var big = false
    /// Small capitals: a second action in the big one's voice, at the everyday size.
    var caps = false
    /// As tall as it's offered: two buttons side by side, one with icons taller than the other's
    /// words, stand the same height (`pairedHeight`).
    var fillsHeight = false
    let action: () -> Void

    init(_ title: String, icon: String? = nil, trailing: String? = nil, star: Bool = false, detail: String? = nil, style: PixelButtonStyle = .secondary,
         fullWidth: Bool = false, big: Bool = false, caps: Bool = false, action: @escaping () -> Void) {
        self.title = title
        self.icon = icon
        self.trailing = trailing
        self.star = star
        self.detail = detail
        self.style = style
        self.fullWidth = fullWidth
        self.big = big
        self.caps = caps
        self.action = action
    }

    /// Fills the height it's offered: for a row of buttons sized to its tallest (`fixedSize` vertically).
    func pairedHeight() -> PixelButton { var b = self; b.fillsHeight = true; return b }

    private var fill: Color {
        if !enabled, style != .ghost, style != .link { return theme.panel }
        switch style {
        case .primary: return theme.amber
        case .download: return theme.green
        case .secondary: return theme.raised
        case .ghost, .link: return .clear
        case .danger: return theme.red
        case .destructive: return Palette.redMuted
        }
    }
    private var ink: Color {
        if !enabled { return theme.dim }
        switch style {
        case .primary, .download: return theme.ink
        case .secondary: return theme.cream
        case .ghost, .link: return theme.muted
        case .danger: return theme.cream
        case .destructive: return Palette.redLight
        }
    }
    private var light: Color {
        if !enabled { return theme.edgeLight }
        switch style {
        case .primary: return theme.amber.lifted(0.5)   // follows a game's own accent
        case .download: return Palette.greenLight
        case .danger: return Palette.redLight
        case .destructive: return Palette.redMutedLight
        default: return theme.edgeLight
        }
    }
    /// A coloured key's own side; nil, the key's side from its fill (PixelKeyFace: `Color.side`).
    private var dark: Color? {
        if !enabled { return nil }
        switch style {
        case .primary: return theme.amberDark
        case .download: return Palette.greenDark
        case .danger: return Palette.redDark
        default: return nil
        }
    }

    /// Room round a button's label, in pixels: a word, a big call to action,
    /// and an icon alone (square, so it reads as a key).
    static let pad = (h: CGFloat(6), v: CGFloat(4))
    private static let padBig = (h: CGFloat(8), v: CGFloat(7))
    private static let padIcon: CGFloat = 4

    var body: some View {
        Button(action: {
            Sfx.play(style == .primary || style == .download ? .confirm : .tap)
            action()
        }) {
            HStack(spacing: px * Space.gap) {
                if let icon { PixelIcon(icon, color: ink) }
                if !title.isEmpty { PixelText(big || caps ? title.uppercased() : title, face: big ? .display : .ui, color: ink).lineLimit(1) }
                if let trailing { PixelIcon(trailing, color: ink) }
                if star { GoldStar(size: .small) }
                if let detail {
                    Spacer(minLength: px * Space.gap)
                    PixelText(detail, face: .small, color: ink)
                }
            }
            // An icon on its own gets a square pad, so it reads as a key.
            .padding(.horizontal, style == .link ? 0 : px * (title.isEmpty ? Self.padIcon : big ? Self.padBig.h : Self.pad.h))
            .padding(.vertical, px * (big ? Self.padBig.v : Self.pad.v))
            .frame(maxWidth: fullWidth ? .infinity : nil, maxHeight: fillsHeight ? .infinity : nil)
            .contentShape(Rectangle().inset(by: style == .link ? -px * Self.pad.h : 0))
        }
        .buttonStyle(style == .ghost || style == .link ? PixelKey() : PixelKey(fill: fill, light: light, dark: dark, shadow: theme.edgeDark))
    }
}

/// The one press (STYLE.md: "it physically presses down one pixel"): a
/// bevelled key that goes down a pixel onto its shadow, with the key feel
/// (`keyFeel`: a firm tick down, a soft one up).
/// PixelButton and RevealRow (the hint sheet's steps) wear it; the tap's
/// sound is the action's (a confirm or a tap). No `fill`: no chrome, as a
/// ghost button; no `shadow`: a key lying flat. No `dark`: the key's side is its fill taken down
/// (`Color.side`), never the gap's near-black, so every key reads as tall as it is (STYLE.md, "Buttons").
struct PixelKey: ButtonStyle {
    var fill: Color? = nil
    var light: Color? = nil
    var dark: Color? = nil
    var shadow: Color? = nil

    func makeBody(configuration: Configuration) -> some View {
        PixelKeyFace(label: configuration.label, pressed: configuration.isPressed, fill: fill, light: light, dark: dark, shadow: shadow)
            .keyFeel(configuration.isPressed)
    }
}

/// A key's face as PixelKey draws it, for a key whose press is tracked by its owner (PlayKey: the
/// key and its name one button, only the key going down).
struct PixelKeyFace<Label: View>: View {
    @Environment(\.px) private var px
    let label: Label
    let pressed: Bool
    var fill: Color? = nil, light: Color? = nil, dark: Color? = nil, shadow: Color? = nil

    var body: some View {
        label
            .if(fill != nil) { $0.pixelPanel(fill: fill, light: light, dark: dark ?? fill?.side, pressed: pressed) }
            .offset(y: pressed ? px : 0)
            .padding(.bottom, px) // room for the shadow
            .background(alignment: .bottom) {
                if let shadow { NotchedRect(notch: px).fill(shadow).padding(.top, px) }
            }
    }
}

/// Reports press state without changing the label's appearance (the HUD's
/// glass buttons and the edge tab, which press their own way), and gives the
/// press its feel: a tracked press always feels like a key.
struct PressTracking: ButtonStyle {
    @Binding var pressed: Bool
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .onChange(of: configuration.isPressed) { _, new in pressed = new }
            .keyFeel(configuration.isPressed)
    }
}

extension View {
    /// The one feel of a press, worn by every key (PixelKey, and through
    /// PressTracking the HUD's glass buttons and the edge tab): a firm tick as it goes down, a soft one as it
    /// comes back up, so a button feels like a real key, not a buzz.
    func keyFeel(_ pressed: Bool) -> some View {
        sensoryFeedback(trigger: pressed) { _, down in
            down ? .impact(flexibility: .rigid, intensity: 0.9) : .impact(flexibility: .soft, intensity: 0.45)
        }
    }

    @ViewBuilder
    func `if`<T: View>(_ condition: Bool, transform: (Self) -> T) -> some View {
        if condition { transform(self) } else { self }
    }
}
