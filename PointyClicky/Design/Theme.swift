// Android: design/Theme.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The colours of the chrome. The shelf uses the app's own (`Theme.app`);
/// inside a game every button, dialog, badge and glow takes the game's, so
/// pausing or asking for a hint never feels like leaving. Authored per game
/// in Resources/Themes/theme-<id>.json next to its book and its cover, and sent
/// with the game list too (the feed's `themes`), so a new game brings its colours
/// and a theme can be tuned without an app update; a game without one gets a
/// theme derived from its cover art.
struct Theme: Equatable {
    /// Pure black, whatever the game: the play screen's backdrop at the player's Black (BackdropSetting)
    /// (an OLED screen's pixels off, so the picture sits in the phone's own edge).
    var black: Color { .black }
    /// Black laid over the play screen's glow, 0 (none) to 1 (just black).
    func shroud(_ amount: Double) -> Color { .black.opacity(amount) }
    var ink: Color          // the background behind everything
    var panel: Color        // cards, bars
    var raised: Color       // buttons, raised panels
    var edgeLight: Color    // bevel highlight
    var edgeDark: Color     // bevel shadow
    var cream: Color        // primary text
    var parchment: Color    // secondary text on the accent
    var muted: Color        // secondary text
    var dim: Color          // tertiary text, disabled
    var amber: Color        // the accent: primary action, selection, glow
    var amberDark: Color    // accent shadow
    var cyan: Color         // info, progress, "right here"
    var cyanDark: Color
    var green: Color        // a game from us; nothing else
    var red: Color          // destructive
    var magenta: Color      // shop
    var white: Color
    /// The gold standard: the star that means "the best there is" (a game's
    /// version, the MT-32 files). The same gold in every theme (12 Nov 2026).
    var gold: Color { Palette.amber }

    /// PointyClicky's own colours, as in `Palette`.
    static let app = Theme(
        ink: Palette.ink, panel: Palette.panel, raised: Palette.raised,
        edgeLight: Palette.edgeLight, edgeDark: Palette.edgeDark,
        cream: Palette.cream, parchment: Palette.parchment, muted: Palette.muted, dim: Palette.dim,
        amber: Palette.amber, amberDark: Palette.amberDark, cyan: Palette.cyan, cyanDark: Palette.cyanDark,
        green: Palette.green, red: Palette.red, magenta: Palette.magenta, white: Palette.white)

    // MARK: Per game

    private static var cache: [String: Theme] = [:]
    /// A new feed may bring new covers and new themes: forget the ones made from the old.
    static func clearCache() { cache = [:]; served = nil }

    /// The authored theme if there is one, else one derived from the cover.
    @MainActor
    static func `for`(_ game: Game) -> Theme {
        if let t = cache[game.id] { return t }
        let t = load(gameID: game.id) ?? derived(from: game)
        cache[game.id] = t
        return t
    }

    /// The game's theme: the server's copy (the feed's `themes`, kept with the game list), else
    /// the one the app shipped with (Resources/Themes/theme-<id>.json, the same file: the feed is
    /// built from them), else none. Either must be whole and readable, or it isn't used.
    static func load(gameID: String) -> Theme? {
        if let file = servedFiles()[gameID] { return Theme(file) }
        guard let url = Bundle.main.url(forResource: "theme-\(gameID)", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let file = try? JSONDecoder().decode(File.self, from: data), file.isValid else { return nil }
        return Theme(file)
    }

    /// The themes in the game list we have (Feed.catalogFile), read once per feed. No list yet
    /// (an offline first launch), or one from before themes travelled: none, so the bundled ones.
    private static var served: [String: File]?
    private static func servedFiles() -> [String: File] {
        if let served { return served }
        var files: [String: File] = [:]
        if let data = try? Data(contentsOf: Feed.catalogFile),
           let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let themes = root["themes"] as? [String: Any] {
            for (id, entry) in themes {     // one by one: a bad theme costs only its own game
                guard let json = try? JSONSerialization.data(withJSONObject: entry),
                      let file = try? JSONDecoder().decode(File.self, from: json), file.isValid else {
                    AppLog.note("theme: the server's %@ won't read; using the app's own", id); continue
                }
                files[id] = file
            }
        }
        served = files
        return files
    }

    /// The JSON shape: hex strings, names an author can reason about.
    struct File: Codable {
        var game: String
        var mood: String? = nil         // one line for the author: "night harbour, lantern gold"
        var background: String          // ink
        var panel: String
        var raised: String
        var edgeLight: String
        var edgeDark: String
        var text: String                // cream
        var textOnAccent: String        // parchment
        var muted: String
        var dim: String
        var accent: String              // amber
        var accentDark: String
        var info: String                // cyan
        var infoDark: String
        var good: String                // green
        var bad: String                 // red
        var extra: String? = nil        // magenta; defaults to the accent

        /// Every colour a real "#RRGGBB" (a typo would otherwise show as magenta).
        var isValid: Bool {
            [background, panel, raised, edgeLight, edgeDark, text, textOnAccent, muted, dim,
             accent, accentDark, info, infoDark, good, bad, extra ?? accent].allSatisfy(Self.isHex)
        }
        static func isHex(_ s: String) -> Bool {
            s.count == 7 && s.first == "#" && s.dropFirst().allSatisfy(\.isHexDigit)
        }
    }

    init(_ f: File) {
        ink = Color(hex: f.background); panel = Color(hex: f.panel); raised = Color(hex: f.raised)
        edgeLight = Color(hex: f.edgeLight); edgeDark = Color(hex: f.edgeDark)
        cream = Color(hex: f.text); parchment = Color(hex: f.textOnAccent); muted = Color(hex: f.muted); dim = Color(hex: f.dim)
        amber = Color(hex: f.accent); amberDark = Color(hex: f.accentDark)
        cyan = Color(hex: f.info); cyanDark = Color(hex: f.infoDark)
        green = Color(hex: f.good); red = Color(hex: f.bad)
        magenta = Color(hex: f.extra ?? f.accent); white = .white
    }

    init(ink: Color, panel: Color, raised: Color, edgeLight: Color, edgeDark: Color, cream: Color, parchment: Color,
         muted: Color, dim: Color, amber: Color, amberDark: Color, cyan: Color, cyanDark: Color, green: Color,
         red: Color, magenta: Color, white: Color) {
        self.ink = ink; self.panel = panel; self.raised = raised; self.edgeLight = edgeLight; self.edgeDark = edgeDark
        self.cream = cream; self.parchment = parchment; self.muted = muted; self.dim = dim
        self.amber = amber; self.amberDark = amberDark; self.cyan = cyan; self.cyanDark = cyanDark
        self.green = green; self.red = red; self.magenta = magenta; self.white = white
    }

    // MARK: Dumping (dev)

    /// `-dump-themes`: writes theme-<id>.json for every catalogue game into
    /// Documents, from the authored file or the derived palette, so the derived
    /// ones can be committed as a starting point and hand-tuned.
    @MainActor static func dumpAll() {
        func hex(_ c: Color) -> String {
            var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
            UIColor(c).getRed(&r, green: &g, blue: &b, alpha: &a)
            return String(format: "#%02X%02X%02X", Int(r * 255), Int(g * 255), Int(b * 255))
        }
        for game in Catalog.all {
            let t = Theme.for(game)
            let f = File(game: game.id, mood: load(gameID: game.id) == nil ? "derived from the cover; tune by hand" : nil,
                         background: hex(t.ink), panel: hex(t.panel), raised: hex(t.raised), edgeLight: hex(t.edgeLight), edgeDark: hex(t.edgeDark),
                         text: hex(t.cream), textOnAccent: hex(t.parchment), muted: hex(t.muted), dim: hex(t.dim),
                         accent: hex(t.amber), accentDark: hex(t.amberDark), info: hex(t.cyan), infoDark: hex(t.cyanDark),
                         good: hex(t.green), bad: hex(t.red), extra: hex(t.magenta))
            let enc = JSONEncoder(); enc.outputFormatting = [.prettyPrinted, .sortedKeys]
            if let d = try? enc.encode(f) { try? d.write(to: Paths.documents.appendingPathComponent("theme-\(game.id).json")) }
        }
        AppLog.note("themes: dumped %d", Catalog.all.count)
    }

    // MARK: Derived

    /// A theme from the cover: the cover's dark tones become the chrome, the
    /// catalogue accent becomes the accent. Good enough for every game we
    /// haven't sat down with.
    static func derived(from game: Game) -> Theme {
        let accent = HSB(hex: Palette.amberHex)     // PointyClicky amber; authored themes carry the game's own
        // Dark base: the cover's average dark hue, or the accent's hue, kept very dark.
        let baseHue = Feed.image(named: game.cover).flatMap(dominantDarkHue) ?? accent.h
        let ink = HSB(h: baseHue, s: 0.45, b: 0.09)
        let panel = HSB(h: baseHue, s: 0.42, b: 0.17)
        let raised = HSB(h: baseHue, s: 0.38, b: 0.27)
        let edgeLight = HSB(h: baseHue, s: 0.35, b: 0.45)
        let edgeDark = HSB(h: baseHue, s: 0.5, b: 0.04)
        let info = HSB(h: fmod(accent.h + 0.5, 1), s: 0.55, b: 0.85)
        return Theme(
            ink: ink.color, panel: panel.color, raised: raised.color, edgeLight: edgeLight.color, edgeDark: edgeDark.color,
            cream: Palette.cream, parchment: Palette.parchment,
            muted: HSB(h: baseHue, s: 0.18, b: 0.72).color, dim: HSB(h: baseHue, s: 0.25, b: 0.45).color,
            amber: HSB(h: accent.h, s: min(1, accent.s * 1.1), b: max(0.75, accent.b)).color,
            amberDark: HSB(h: accent.h, s: min(1, accent.s * 1.2), b: accent.b * 0.55).color,
            cyan: info.color, cyanDark: HSB(h: info.h, s: info.s, b: 0.5).color,
            green: Palette.green, red: Palette.red, magenta: Palette.magenta, white: .white)
    }

    private struct HSB {
        var h: CGFloat, s: CGFloat, b: CGFloat
        init(h: CGFloat, s: CGFloat, b: CGFloat) { self.h = h; self.s = s; self.b = b }
        init(hex: UInt32) {
            var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0
            UIColor(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
                    blue: CGFloat(hex & 0xFF) / 255, alpha: 1).getHue(&h, saturation: &s, brightness: &b, alpha: nil)
            self.h = h; self.s = s; self.b = b
        }
        var color: Color { Color(UIColor(hue: h, saturation: s, brightness: b, alpha: 1)) }
    }

    /// The hue that dominates the cover's darker half, by a 24×24 sample.
    private static func dominantDarkHue(_ image: UIImage) -> CGFloat? {
        let n = 24
        guard let cg = image.cgImage,
              let ctx = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4,
                                  space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        ctx.interpolationQuality = .medium
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: n, height: n))
        guard let p = ctx.data?.assumingMemoryBound(to: UInt8.self) else { return nil }
        var bins = [CGFloat](repeating: 0, count: 12)
        for i in 0..<(n * n) {
            let r = CGFloat(p[i * 4]) / 255, g = CGFloat(p[i * 4 + 1]) / 255, b = CGFloat(p[i * 4 + 2]) / 255
            var h: CGFloat = 0, s: CGFloat = 0, v: CGFloat = 0
            UIColor(red: r, green: g, blue: b, alpha: 1).getHue(&h, saturation: &s, brightness: &v, alpha: nil)
            guard v < 0.5, s > 0.2 else { continue }      // dark and coloured
            bins[Int(h * 11.99)] += s
        }
        guard let best = bins.indices.max(by: { bins[$0] < bins[$1] }), bins[best] > 0 else { return nil }
        return (CGFloat(best) + 0.5) / 12
    }
}

private struct ThemeKey: EnvironmentKey { static let defaultValue = Theme.app }
extension EnvironmentValues {
    var theme: Theme {
        get { self[ThemeKey.self] }
        set { self[ThemeKey.self] = newValue }
    }
}

extension Color {
    /// "#RRGGBB" or "RRGGBB".
    init(hex string: String) {
        let s = string.trimmingCharacters(in: CharacterSet(charactersIn: "# "))
        self.init(hex: UInt32(s, radix: 16) ?? 0xFF00FF)
    }
}
