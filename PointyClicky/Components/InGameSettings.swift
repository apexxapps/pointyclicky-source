// Android: components/InGameSettings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The in-game Settings (13 Dec 2026; wireframe 31): what the play screen's cog opens, over
/// the running game on a phone (the game plays on under it, its input held, so a change is heard
/// and seen at once), beside it on a big screen on its side (as NudgeAI is), and as a mode of the
/// Adventure Deck upright, at the deck's own size. Two tabs: Options (the mixer, Behind the game,
/// Subtitles) and Controls (the controls guide). It always opens on Options (Simon's look, 13 Dec).
struct InGameSettings: View {
    enum Style { case dialog, beside, deck }
    enum Tab: Hashable { case options, controls }

    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    /// The tab showing: Options each time Settings open (PlayView holds it).
    @Binding var tab: Tab
    let game: Game
    /// This copy has speech (the game's flag or its files): without, Speech and Subtitles are dimmed.
    let voice: Bool
    var style = Style.dialog
    /// Beside the game: each stepped control on its own line under its name, where the panel is too
    /// narrow for both on one (PlayRules.namesBeside, G7).
    var stacked = false
    /// The mixer changed: the running game hears it (GameEngine.applySound).
    let applySound: () -> Void
    /// Subtitles changed: the running game shows it from its next line.
    let applySubtitles: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: px * (style == .deck ? Space.row : Space.panel)) {
            PixelTabs(items: [(Tab.options, Self.optionsWord), (Tab.controls, Self.controlsWord)],
                      selection: $tab, fill: style == .deck ? theme.ink : nil, big: style == .deck)
            switch tab {
            case .options: options
            case .controls: ControlsGuideColumns(game: game)
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
    }

    // MARK: Options

    private var size: SettingSize { style == .deck ? .big : .small }

    @ViewBuilder private var options: some View {
        switch style {
        // The side panel beside the framed game (PlayRules G7); a phone's sheet the same two
        // sections side by side, each stepped control under its name.
        case .beside: panel
        case .dialog: twoColumns
        case .deck: column
        }
    }

    /// The side panel beside the framed game (PlayRules G7): the tabs, then Sound and Screen (its line on
    /// voices under it) stacked from the top at the app's spacing, a section's gap between them, never
    /// spread to fill the panel; each stepped control under its name where the panel is narrow
    /// (`stacked`), Subtitles' Off | On always beside its name.
    private var panel: some View {
        VStack(alignment: .leading, spacing: px * Space.screen) { soundSection; screenSection }
    }

    /// A phone's sheet: Sound and Screen side by side, the same two sections as the side panel's,
    /// each stepped control under its name so both columns fit the sheet (learnt from the iPad's
    /// panel, Simon 13 Dec 2026).
    private var twoColumns: some View {
        HStack(alignment: .top, spacing: px * Space.screen) {
            soundSection.frame(maxWidth: .infinity, alignment: .leading)
            screenSection.frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private var soundSection: some View {
        VStack(alignment: .leading, spacing: px * Space.header) {
            Section(title: Self.soundWord)
            rows { SoundRows(voice: voice, size: size, stacked: stacked, apply: applySound) }
            PixelText(Self.everyGameWord, face: .small, color: theme.dim)
        }
    }

    private var screenSection: some View {
        VStack(alignment: .leading, spacing: px * Space.header) {
            Section(title: Self.screenWord)
            rows {
                SettingLine(name: SettingName(BackdropSteps.title, size: size, stacked: stacked), stacked: stacked) { BackdropSteps() }
            }
            SettingRows(size: size) {
                GridRow {
                    SettingName(SubtitlesSteps.title, size: size, enabled: voice)
                    SubtitlesSteps(enabled: voice, apply: applySubtitles)
                }
            }
            voiceNote
        }
    }

    /// Rows in the panel: in SettingRows' columns, or one under another where stacked.
    @ViewBuilder private func rows<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        if stacked {
            VStack(alignment: .leading, spacing: px * Space.screen) { content() }
        } else {
            SettingRows(size: size) { content() }
        }
    }

    /// Sound and Screen side by side, each a column of rows with its names in one column
    /// (SettingRows), the line on voices under Screen's rows.
    private var column: some View {
        SettingRows(size: size) {
            Section(title: style == .deck ? "\(Self.soundWord) · \(Self.everyGameWord)" : Self.soundWord)
            soundRows
            if style != .deck { PixelText(Self.everyGameWord, face: .small, color: theme.dim) }
            Section(title: Self.screenWord)
            screenRows
            if style != .deck { voiceNote }
        }
    }

    @ViewBuilder private var soundRows: some View {
        SoundRows(voice: voice, size: size, apply: applySound)
    }

    @ViewBuilder private var screenRows: some View {
        GridRow {
            SettingName(BackdropSteps.title, size: size)
            BackdropSteps(big: size == .big)
        }
        GridRow {
            SettingName(SubtitlesSteps.title, size: size, enabled: voice)
            if style == .deck {
                // The deck's page fits its surface without scrolling: the line beside Off | On.
                HStack(spacing: px * Space.screen) {
                    SubtitlesSteps(enabled: voice, big: true, apply: applySubtitles).fixedSize()
                    voiceNote
                }
            } else {
                SubtitlesSteps(enabled: voice, big: size == .big, apply: applySubtitles)
            }
        }
    }

    /// Why Speech and Subtitles are dimmed; or, in a game with voices whose engine reads
    /// Subtitles only as it starts, that a change waits for then.
    @ViewBuilder private var voiceNote: some View {
        if !voice {
            PixelText(Self.noVoicesLine, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
        } else if !SubtitlesSetting.live(game) {
            PixelText(Self.nextStartLine, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
    }

    /// A part of the page: its word, small in the accent, and a dotted line to the edge.
    private struct Section: View {
        @Environment(\.px) private var px
        @Environment(\.theme) private var theme
        let title: String
        var body: some View {
            HStack(spacing: px * Space.header) {
                PixelText(title.uppercased(), face: .small, color: theme.amber).fixedSize()
                DottedLeader().frame(height: px)
            }
        }
    }

    // The words (the wireframe's, signed off 13 Dec 2026; Controls Simon's, 13 Dec; the last line
    // through the copy editor).
    static let title = "Settings"
    static let optionsWord = "Options"
    static let controlsWord = "Controls"
    static let soundWord = "Sound"
    static let screenWord = "Screen"
    static let everyGameWord = "For every game"
    static let noVoicesLine = "No voices in this game: Speech is off, and its words always show."
    static let nextStartLine = "A change to Subtitles shows the next time this game starts."
    static let doneWord = "Done"
}

/// The settings' rows (13 Dec 2026: Subtitles a proper row, not an afterthought): each
/// setting's name in one column, its control beside it in the same family (PixelSteps), every row
/// the same height and the same space apart. In the in-game Settings and Setup's While you play
/// card; anything that isn't a row (a part's title, a note) runs across both columns.
struct SettingRows<Content: View>: View {
    @Environment(\.px) private var px
    let size: SettingSize
    @ViewBuilder let content: Content

    var body: some View {
        Grid(alignment: .leading, horizontalSpacing: px * (size == .small ? Space.gap : Space.panel),
             verticalSpacing: px * (size == .big ? Space.tight : Space.screen)) { content }
    }
}

/// The rows' size: a phone's small type; Setup's card's reading type (`large`); the Adventure Deck's,
/// the steps stretched across (`big`).
enum SettingSize { case small, large, big }

/// A setting's name in the rows' first column: wrapped to `Space.settingLabel` (a long name, Behind
/// the game, on two lines), dimmed with its control.
struct SettingName: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let word: String
    let size: SettingSize
    var enabled = true
    /// Over its control, not in a column: its own width.
    var stacked = false
    init(_ word: String, size: SettingSize, enabled: Bool = true, stacked: Bool = false) {
        self.word = word; self.size = size; self.enabled = enabled; self.stacked = stacked
    }

    var body: some View {
        PixelText(word, face: size == .small ? .small : .ui, color: theme.cream)
            .fixedSize(horizontal: false, vertical: true)
            .frame(width: stacked ? nil : px * (size == .small ? Space.settingLabel : Space.settingLabelLarge), alignment: .leading)
            .opacity(enabled ? 1 : PixelSteps.dimmed)
            .accessibilityHidden(true)
    }
}

/// One setting's line: a row of SettingRows' grid, its name in the first column; or, `stacked`,
/// the name over its control (a column too narrow for both side by side: a big screen's Setup).
struct SettingLine<Control: View>: View {
    @Environment(\.px) private var px
    let name: SettingName
    var stacked = false
    @ViewBuilder let control: Control

    var body: some View {
        if stacked {
            VStack(alignment: .leading, spacing: px * Space.tight) { name; control }
        } else {
            GridRow { name; control }
        }
    }
}

/// The mixer's rows (SoundSetting): Music, Speech and Effects, each Off ▮▮▮ Full (PixelSteps, as
/// Behind the game). In the in-game Settings, where the running game hears each change (`apply`),
/// and Setup's While you play card. Without voices Speech is dimmed, untappable, shown at Off.
struct SoundRows: View {
    @AppStorage(SoundSetting.Channel.music.key) private var music = SoundSetting.standard
    @AppStorage(SoundSetting.Channel.speech.key) private var speech = SoundSetting.standard
    @AppStorage(SoundSetting.Channel.effects.key) private var effects = SoundSetting.standard
    var voice = true
    let size: SettingSize
    var stacked = false
    var apply: () -> Void = {}

    var body: some View {
        row(Self.musicWord, $music)
        row(Self.speechWord, voice ? $speech : .constant(0), enabled: voice)
        row(Self.effectsWord, $effects)
    }

    private func row(_ word: String, _ level: Binding<Int>, enabled: Bool = true) -> some View {
        SettingLine(name: SettingName(word, size: size, enabled: enabled, stacked: stacked), stacked: stacked) {
            PixelSteps(low: Self.offWord, high: Self.fullWord,
                       level: Binding(get: { level.wrappedValue }, set: { level.wrappedValue = $0; apply() }),
                       enabled: enabled, big: size == .big)
                .accessibilityLabel(word)
        }
    }

    // The words (the wireframe's, signed off 13 Dec 2026).
    static let musicWord = "Music"
    static let speechWord = "Speech"
    static let effectsWord = "Effects"
    static let offWord = "Off"
    static let fullWord = "Full"
}

/// Subtitles' control (SubtitlesSetting): Off | On, the steps' two ends with no steps between, the
/// chosen one lit. Where the game has no voices it is dimmed, shown On, and can't be changed
/// (`enabled`): the words are the dialogue there. `apply` tells the running game at once.
struct SubtitlesSteps: View {
    @AppStorage(SubtitlesSetting.key) private var on = true
    var enabled = true
    var big = false
    var apply: () -> Void = {}

    var body: some View {
        PixelSteps.pair(low: SoundRows.offWord, high: Self.onWord,
                   on: Binding(get: { on || !enabled ? 1 : 0 }, set: { on = $0 == 1; apply() }),
                   enabled: enabled, big: big)
            .accessibilityLabel(Self.title)
    }

    // The words.
    static let title = "Subtitles"
    static let onWord = "On"
}
