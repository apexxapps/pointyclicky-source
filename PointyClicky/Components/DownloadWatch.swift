// Android: components/DownloadWatch.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The GOG screen's live panel, one panel through the whole wait: the
/// game's box, what's happening, and a strip of pixel cells.
/// Watching: cyan, a scanner sweeping the width (information).
/// Arriving: amber, the scanner keeps sweeping (a download in progress).
/// Found: amber, the strip fills left to right and holds, locked on, with
/// ADD TO LIBRARY under it. Adding: the scanner sweeps again until it's in.
/// Ready: checked and in the library, the strip lit, PLAY NOW under it.
/// With a GOG account connected the wait is on the GOG library instead:
/// watchingGOG (cyan, like Watching), then fromGOG (amber, the install's own
/// progress). An install under way (fromGOG, grabbing) says it in the one
/// caption every install bar uses (Installs.Stage.caption), percentage and all
/// (14 Nov 2026).
struct DownloadWatch: View {
    /// arriving: the size so far (Candidate.arrivingLabel). grabbing: the
    /// install's stage, nil until it first reports.
    enum Stage: Equatable { case watching, arriving(String), found(String), grabbing(Installs.Stage?), ready, watchingGOG, fromGOG(Installs.Stage) }

    @Environment(\.theme) private var theme
    let game: Game
    let stage: Stage
    /// A file in Downloads that doesn't say it's this game (nor any game of ours):
    /// named as itself, with no box, never as the game the screen is for. What it
    /// holds is decided when it goes in (Installer). King's Quest VII's download
    /// read as Broken Sword II on its screen (12 Dec 2026).
    var file: String? = nil
    var grab: () -> Void = {}

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelHStack(alignment: .top, spacing: Space.gap) {
                if file == nil {
                    PixelImage(game.smallCover).endStamp(game, small: true).pixelShadow(depth: 1)
                }
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelHStack(spacing: Space.tight) {
                        PixelIcon(icon, color: color)
                        PixelText(heading, color: color)
                    }
                    if !installing {
                        PixelText(detail, face: .small, color: theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            // A download from GOG is the one download bar, stop and all (14 Nov 2026);
            // the moving light is for waiting on something that isn't ours to stop.
            if installing {
                InstallBar(game: game)
            } else {
                CellStrip(color: color, trail: watching ? theme.cyanDark : theme.amberDark, locked: isFound, progress: progress)
            }
            if case .found = stage {
                PixelButton("Install", icon: "download", style: .primary, fullWidth: true, big: true, action: grab)
            } else if case .grabbing = stage {
                PixelButton("Installing…", icon: "download", style: .primary, fullWidth: true, big: true) {}
            } else if stage == .ready {
                PixelButton("PLAY NOW", trailing: "chevron-right", style: .primary, fullWidth: true, big: true, action: grab)
            }
        }
        .pixelCard()
    }

    /// A real download or unpack fills the strip as a progress bar (10 Nov    /// 2026), the same bar as the game's page (Installs.Stage.bar); everything
    /// else keeps the moving light.
    private var installing: Bool {
        if case .fromGOG = stage, Installs.shared.stage[game.id] != nil { return true }
        return false
    }

    private var progress: Double? {
        switch stage { case .fromGOG(let s): s.bar; case .grabbing(let s): s?.bar; default: nil }
    }
    private var isFound: Bool { if case .found = stage { return true }; return stage == .ready }
    private var watching: Bool { stage == .watching || stage == .watchingGOG }
    private var color: Color { watching ? theme.cyan : theme.amber }
    private var icon: String {
        switch stage { case .watching, .watchingGOG: "eye"; case .arriving, .grabbing, .fromGOG: "download"; case .found, .ready: "check" }
    }
    private var heading: String {
        switch stage {
        case .watching: "Watching Downloads"; case .arriving: "Arriving"; case .found: "Found it"; case .grabbing: "Installing"; case .ready: "Ready to play"
        case .watchingGOG: "Watching your GOG library"; case .fromGOG: "From your GOG library"
        }
    }
    /// What's landing: the game, or the file that doesn't say it is.
    private var named: String { file ?? game.shortTitle }
    private var detail: String {
        switch stage {
        case .watching: "\(game.shortTitle) appears here the moment it lands."
        case .arriving(let sofar): "\(named) is landing… \(sofar)"
        case .found(let size): "\(named), \(size), all here."
        case .grabbing(let s): s?.caption() ?? "Installing \(named)…"
        case .ready: "\(game.shortTitle) is installed, every file checked."
        case .watchingGOG: "\(game.shortTitle) downloads the moment it's yours. GOG can take a minute to show a new purchase."
        case .fromGOG(let s): s.caption(size: game.downloadBytes(route: .gog).map(Format.bytes))
        }
    }
}

/// A row of pixel cells. Unlocked: a bright head runs back and forth with a
/// two-cell trail. Locked: the cells fill left to right and stay lit. Stepped,
/// never smooth, like a 1990s progress light.
private struct CellStrip: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let color: Color
    let trail: Color
    let locked: Bool
    /// 0…1: a progress bar, cells lit left to right as far as it's got.
    var progress: Double? = nil
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var head = 0
    @State private var step = 1
    @State private var filled = 0
    private let cell: CGFloat = 3, gap: CGFloat = 1

    var body: some View {
        GeometryReader { geo in
            let count = max(8, Int(geo.size.width / (px * (cell + gap))))
            HStack(spacing: px * gap) {
                ForEach(0..<count, id: \.self) { i in
                    Rectangle().fill(shade(i, of: count)).frame(width: px * cell, height: px * cell)
                }
            }
            .task(id: "\(count)-\(locked)") {
                if still { filled = locked ? count : 0; head = 0; return }
                if locked {
                    filled = 0
                    while filled < count && !Task.isCancelled {
                        try? await Task.sleep(for: .milliseconds(18))
                        filled += 1
                    }
                    return
                }
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(60))
                    if head + step >= count || head + step < 0 { step = -step }
                    head += step
                }
            }
        }
        .frame(height: px * cell)
        .accessibilityHidden(true)
    }

    private func shade(_ i: Int, of count: Int) -> Color {
        if let p = progress { return i < Int((min(max(p, 0), 1) * Double(count)).rounded(.down)) ? color : theme.raised }
        if locked { return i < filled ? color : theme.raised }
        if i == head { return color }
        let behind = (head - i) * step      // cells behind the head, in the direction it came from
        return behind == 1 || behind == 2 ? trail : theme.raised
    }
}
