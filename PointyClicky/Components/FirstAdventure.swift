// Android: components/FirstAdventure.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A new player's first launch, on every screen (docs/ipad/wireframes, frames 14 to 16 and 20;
/// its words WelcomeWords). Before a pick, YOUR FIRST ADVENTURE, the line under it and each free
/// game a card the whole of which gets it (side by side on an iPad on its side, one under another
/// otherwise), and "I already have games ›" (on a phone right under the line, the column
/// scrolling; on an iPad under the cards). After it, the game as Home's hero (HeroCard, its
/// scene; its bar where PLAY will be) and ALSO FREE beside it or under it.
struct FirstAdventure: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    @Environment(\.layout) private var layout
    @Environment(Library.self) private var library
    let games: [Game]
    let picked: Game?
    let pick: (Game) -> Void
    let play: (Game) -> Void
    let bringMore: () -> Void

    var body: some View {
        // Upright never wider than a game's page (an 11-inch's column), centred beyond it: the
        // scenes are drawn at the one pixel and never stretch.
        Group { if let picked { onItsWay(picked) } else { choose } }
            .pixels(maxWidth: layout == .wide ? nil : Wide.page)
            .frame(maxWidth: .infinity)
    }

    // MARK: The pick (frames 14 and 16)

    private var choose: some View {
        PixelVStack(alignment: .leading, spacing: Wide.gutter) {
            PixelVStack(alignment: .leading, spacing: Space.header) {
                SectionHeader(title: WelcomeWords.heading, accent: true)
                PixelText(WelcomeWords.pickLine(games.count), color: theme.muted).fixedSize(horizontal: false, vertical: true)
                // A phone's column scrolls: the way past the free games is right here (frame 20).
                if layout == .compact {
                    PixelHStack { Spacer(); ForwardLink(title: WelcomeWords.mine) { Installer.endWelcome(); bringMore() } }
                }
            }
            if layout == .wide {
                PixelHStack(alignment: .top, spacing: Wide.cardGap) {
                    ForEach(games) { game in card(game).frame(maxHeight: .infinity) }
                }
                .fixedSize(horizontal: false, vertical: true)
            } else {
                PixelVStack(spacing: Wide.cardGap) { ForEach(games) { card($0) } }
            }
            if layout != .compact { PixelHStack {
                if layout == .wide { Spacer() }
                PixelButton(WelcomeWords.mine, trailing: "chevron-right", style: .secondary, fullWidth: layout != .wide) {
                    Installer.endWelcome(); bringMore()
                }
            } }
        }
    }

    /// One free game: its scene with the box over the scene's foot and FREE in its corner;
    /// beside the box its title, maker and year; its hook; GET GAME. All of it a button.
    private func card(_ game: Game) -> some View {
        // An iPad upright has the room to put the button beside the words; elsewhere they stack.
        let wide = layout != .regular
        let below = layout == .wide ? Wide.welcomeBoxBelow : layout == .compact ? Wide.welcomeBoxBelowPhone : Wide.welcomeBoxBelowUpright
        let scene = layout == .wide ? Wide.welcomeScene : layout == .compact ? Wide.welcomeScenePhone : Wide.welcomeSceneUpright
        return Button { pick(game) } label: {
            PixelVStack(alignment: .leading, spacing: 0) {
                SceneWithBox(pad: Space.panel, below: below, least: Space.tight) {
                    SceneCrop(name: game.scene, height: scene)
                        .overlay(alignment: .topTrailing) { PixelBadge(text: "Free", color: theme.green).pad(Space.gap) }
                } box: {
                    PixelImage(game.cover).endStamp(game).pixelShadow(depth: 2)
                } words: {
                    if wide {
                        titleAndMaker(game)
                    } else {
                        PixelHStack(alignment: .bottom, spacing: Space.screen) {
                            PixelVStack(alignment: .leading, spacing: Space.header) { titleAndMaker(game); hook(game) }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            getButton(game, fullWidth: false).fixedSize()
                        }
                    }
                }
                if wide {
                    hook(game).pad(.top, layout == .compact ? Space.panel : Space.screen)
                    PixelSpacer(layout == .compact ? Space.panel : Space.screen)
                    getButton(game, fullWidth: true)
                }
            }
            .pad(layout == .compact ? Space.header : Space.panel)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .pixelPanel(fill: theme.raised)
            .pixelShadow(depth: 2)
            .touchable()
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Get \(game.title), free")
    }

    private func titleAndMaker(_ game: Game) -> some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            PixelText(game.title.uppercased(), face: .display, color: theme.cream).fixedSize(horizontal: false, vertical: true)
            PixelText("\(game.developer) · \(String(game.year))", face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private func hook(_ game: Game) -> some View {
        if let hook = game.hook { PixelText(hook, color: theme.cream).fixedSize(horizontal: false, vertical: true) }
    }

    private func getButton(_ game: Game, fullWidth: Bool) -> some View {
        PixelButton(WelcomeWords.get, trailing: "chevron-right", style: .primary, fullWidth: fullWidth, big: true) { pick(game) }
            .accessibilityHidden(true)      // the card says it
    }

    // MARK: Picked (frame 15)

    @ViewBuilder private func onItsWay(_ game: Game) -> some View {
        let ready = library.isOnDevice(game) && Installs.shared.stage[game.id] == nil
        let others = games.filter { $0.id != game.id }
        let hero = PixelVStack(alignment: .leading, spacing: Space.screen) {
            SectionHeader(title: ready ? "Ready to play" : "On its way", accent: true)
            if let scene = Feed.image(named: game.scene) {
                HeroCard(game: game, picture: scene) { g, _ in play(g) }
            }
        }
        let also = PixelVStack(alignment: .leading, spacing: Space.screen) {
            if !others.isEmpty {
                SectionHeader(title: "Also free")
                PixelVStack(alignment: .leading, spacing: Space.screen) {
                    PixelHStack(alignment: .top, spacing: Wide.gutter) {
                        ForEach(others) { g in
                            NavigationLink(value: g) { GameCard(game: g, wall: true) }.buttonStyle(.plain)
                        }
                    }
                    if let line = WelcomeWords.othersLine(others) {
                        PixelText(line, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
                    }
                }
                .pixelCard(pad: Wide.panelPad, raised: true)
            }
            PixelButton(WelcomeWords.howToBring, trailing: "chevron-right", style: .secondary, fullWidth: true, action: bringMore)
        }
        if layout == .wide {
            PixelHStack(alignment: .top, spacing: Wide.gutter) { hero; also.pixels(width: Wide.column) }
        } else {
            PixelVStack(alignment: .leading, spacing: Space.screen) { hero; also }
        }
    }
}

/// A bundled scene (`scene-<id>`) at the one pixel, cropped to the width it's given and
/// `height` pixels, a little below its middle (where the wireframe crops it).
struct SceneCrop: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let name: String
    let height: CGFloat
    /// How far down the crop sits: the share of the spare height above it.
    private static let fall: CGFloat = 0.6

    var body: some View {
        let image = Feed.image(named: name)
        let spare = max(0, (image?.size.height ?? 0) - height)
        Color.clear
            .frame(maxWidth: .infinity)
            .frame(height: px * height)
            .background(theme.ink)
            .overlay(alignment: .top) {
                PixelImage(name).offset(y: -px * (spare * Self.fall).rounded())
            }
            .clipped()
            .sceneEdge()
    }
}

/// A brand-new player's first choice, in words (FirstAdventure draws it): pick one of the
/// free classics to get started, or say they already have games. Getting it shows each step a
/// game goes through (download, unpack, recognise), the same as a game bought on GOG, so the
/// first minute is a demo of the app. Then it says the others are free any time in All games,
/// and how to bring more (Lure of the Temptress, the third, isn't on the Hall of Fame wall).
enum WelcomeWords {
    // Through the copy editor, 4 Dec 2026; the heading and I already have games, 8 Dec 2026;
    // Get game (9 Dec 2026: it replaced Download on every screen).
    static let heading = "Your first adventure"
    static let get = "Get game"
    static let mine = "I already have games"
    static let howToBring = "Got more games? Here's how"
    private static let counted = ["No classics", "One classic", "Two classics", "Three classics", "Four classics", "Five classics"]
    static func pickLine(_ count: Int) -> String {
        "\(counted[min(count, counted.count - 1)]), free from their makers. Tap one and it's yours."
    }
    /// The free games not picked, said once the picked one is ready.
    static func othersLine(_ others: [Game]) -> String? {
        switch others.count {
        case 0: return nil
        case 1: return "\(others[0].title) is free too. It's in All games, under Add, whenever you want it."
        default:
            let names = others.dropLast().map(\.title).joined(separator: ", ") + " and " + others.last!.title
            return "\(names) are free too. They're in All games, under Add, whenever you want them."
        }
    }
}
