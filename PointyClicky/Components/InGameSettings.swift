// Android: components/InGameSettings.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// The in-game Settings (13 Dec 2026; wireframe 31): what the play screen's cog opens, over
/// the running game on a phone (the game plays on under it, its input held, so a change is heard
/// and seen at once), beside it on a big screen on its side (as NudgeAI is), and as a mode of the
/// Adventure Deck upright, at the deck's own size. Two tabs: Options (the mixer, Behind the game,
/// Scanlines, Subtitles) and Controls (Direct Touch | Trackpad and the game's Hold action over the controls guide, worded for
/// the one chosen). It always opens on Options (Simon's look, 13 Dec).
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
    /// What Subtitles' Off | On does in this copy (SubtitlesSetting.reach): in one with no subtitles
    /// (Simon 1's English talkie) the row is dimmed at Off.
    var subtitles = SubtitlesSetting.Reach.live
    var style = Style.dialog
    /// Beside the game, the panel is too narrow for names beside their controls (PlayRules.namesBeside,
    /// G7): every name over its control (`namesOver`).
    var stacked = false
    /// The mixer changed: the running game hears it (GameEngine.applySound).
    let applySound: () -> Void
    /// Subtitles changed: the running game shows it from its next line.
    let applySubtitles: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: px * (style == .deck ? Space.row : Space.panel)) {
            // In a dialog (a phone's sheet, the side panel) the tabs are its bar's (PixelDialog `tabs`,
            // Self.tabs); the deck has no bar, so its page carries them.
            if style == .deck { PixelTabs(items: Self.tabItems, selection: $tab, big: true) }
            switch tab {
            case .options: options
            case .controls: controlsPage
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
    }

    /// Options | Controls, for the dialog's title bar (PixelDialog `tabs`): the same tabs, one home.
    static func tabs(_ tab: Binding<Tab>) -> some View { PixelTabs(items: tabItems, selection: tab) }
    private static var tabItems: [(Tab, String)] { [(.options, optionsWord), (.controls, controlsWord)] }

    // MARK: Options

    /// The side panel's and the sheet's rows (the deck's page is its own, big: `deckPage`).
    private var size: SettingSize { .small }

    @ViewBuilder private var options: some View {
        switch style {
        // The side panel beside the framed game (PlayRules G7); a phone's sheet the same two
        // sections side by side, each stepped control under its name.
        case .beside: panel
        case .dialog: twoColumns
        case .deck: deckPage
        }
    }

    /// The side panel beside the framed game (PlayRules G7), under its bar's tabs: Sound and Screen (its
    /// line on voices under it) stacked from the top at the app's spacing, a section's gap between them, never
    /// spread to fill the panel; each section one SettingColumn, every name over its control or every
    /// name beside it as the screen says (`namesOver`).
    private var panel: some View {
        VStack(alignment: .leading, spacing: px * Space.screen) { soundSection; screenSection }
    }

    /// A phone's sheet: Sound and Screen side by side, the same two sections as the side panel's,
    /// every name over its control so both columns fit the sheet (learnt from the iPad's panel,
    /// Simon 13 Dec 2026; the column rule, SettingColumn). A note runs across the sheet's whole
    /// width under the columns, never down one of them (14 Dec 2026: Settings whole on every iPhone).
    private var twoColumns: some View {
        VStack(alignment: .leading, spacing: px * Space.header) {
            HStack(alignment: .top, spacing: px * Space.screen) {
                soundSection.frame(maxWidth: .infinity, alignment: .leading)
                screenSection(note: false).frame(maxWidth: .infinity, alignment: .leading)
            }
            voiceNote
        }
    }

    /// Sound (every setting here is for every game, so no section says so).
    private var soundSection: some View {
        VStack(alignment: .leading, spacing: px * Space.header) {
            Section(title: Self.soundWord)
            SettingColumn(size: size, stacked: namesOver) { s in
                SoundRows(voice: voice, size: size, stacked: s, apply: applySound)
            }
        }
    }

    private var screenSection: some View { screenSection(note: true) }

    private func screenSection(note: Bool) -> some View {
        VStack(alignment: .leading, spacing: px * Space.header) {
            Section(title: Self.screenWord)
            SettingColumn(size: size, stacked: namesOver) { s in
                SettingLine(BackdropSteps.title, size: size, stacked: s) { BackdropSteps() }
                SettingLine(ScanlinesSteps.title, size: size, stacked: s) { ScanlinesSteps() }
                SettingLine(SubtitlesSteps.title, size: size, enabled: subtitlesEnabled, stacked: s) {
                    SubtitlesSteps(enabled: subtitlesEnabled, dimmedOff: voice, apply: applySubtitles)
                }
            }
            if note { voiceNote }
        }
    }

    /// The Adventure Deck's page, its rows big: Sound and Screen one under the other, its names in one
    /// column (SettingRows), every setting its own row; the line on voices on Screen's own line, after
    /// its word, so the page fits the deck's surface without scrolling.
    private var deckPage: some View {
        SettingRows(size: .big) {
            Section(title: Self.soundWord)
            SoundRows(voice: voice, size: .big, apply: applySound)
            if hasVoiceNote {
                Section(title: Self.screenWord) { voiceNote }
            } else {
                Section(title: Self.screenWord)
            }
            SettingLine(BackdropSteps.title, size: .big, stacked: false) { BackdropSteps(big: true) }
            // Each its own row, its name in the names' column (the column rule; the deck's two switches
            // once shared a row, which Scanlines' three words made wider than an iPad mini's deck).
            SettingLine(ScanlinesSteps.title, size: .big, stacked: false) { ScanlinesSteps(big: true).fixedSize(horizontal: true, vertical: false) }
            SettingLine(SubtitlesSteps.title, size: .big, enabled: subtitlesEnabled, stacked: false) {
                SubtitlesSteps(enabled: subtitlesEnabled, dimmedOff: voice, big: true, apply: applySubtitles).fixedSize(horizontal: true, vertical: false)
            }
        }
    }

    // MARK: Controls

    /// Control style (Direct Touch | Trackpad) and the game's Hold action, each a setting as every
    /// other (SettingLine: its name, its steps, its line), laid out as the Options tab's on the same
    /// screen (`namesOver`), over the guide, which follows both live. The Adventure Deck shows Hold
    /// action alone: its pad is a trackpad either way, so its guide is the trackpad's (and follows the
    /// Hold action too). Hold action is this game's alone: only ever here, never in Setup.
    private var controlsPage: some View {
        let deck = style == .deck
        return VStack(alignment: .leading, spacing: px * Space.panel) {
            SettingColumn(size: deck ? .big : size, stacked: namesOver, stackedGap: Space.screen) { s in
                if !deck {
                    SettingLine(ControlsSteps.title, size: size, stacked: s) { ControlsSteps() } line: { ControlsSteps.Line() }
                }
                SettingLine(HoldActionSteps.title, size: deck ? .big : size, stacked: s) {
                    HoldActionSteps(game: game.id, big: deck)
                } line: {
                    HoldActionSteps.Line(game: game.id)
                }
            }
            ControlsGuideColumns(game: game, trackpadOnly: deck)
        }
    }

    /// Every name on this screen over its control, or every name beside it (docs/STYLE.md, "Settings":
    /// one arrangement for every setting on a screen): over on a phone's sheet and in a side panel too
    /// narrow for names beside (`stacked`, PlayRules.namesBeside); beside on the deck and a side panel
    /// that has the room. Both tabs, every section: the screen decides, never a section on its own.
    private var namesOver: Bool { style == .dialog || (style == .beside && stacked) }

    /// Subtitles' Off | On can be changed: a copy with speech and subtitles to switch.
    private var subtitlesEnabled: Bool { voice && subtitles != .none }

    /// There is a line on voices to show (`voiceNote`).
    private var hasVoiceNote: Bool { !voice || subtitles != .live }

    /// Why Speech and Subtitles are dimmed; why Subtitles alone is (a copy whose voices have no
    /// subtitles); or, in a game with voices whose engine reads Subtitles only as it starts, that a
    /// change waits for then.
    @ViewBuilder private var voiceNote: some View {
        if !voice {
            PixelText(Self.noVoicesLine, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
        } else if subtitles == .none {
            PixelText(Self.noSubtitlesLine, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
        } else if subtitles == .nextStart {
            PixelText(Self.nextStartLine, face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
        }
    }

    /// A part of the page: its word, small in the accent, and a dotted line to the edge; or, on
    /// the deck, a line of its own after the word (`trailing`).
    private struct Section<Trailing: View>: View {
        @Environment(\.px) private var px
        @Environment(\.theme) private var theme
        let title: String
        @ViewBuilder var trailing: Trailing
        init(title: String, @ViewBuilder trailing: () -> Trailing) { self.title = title; self.trailing = trailing() }
        /// A plain part: the dotted line after its word.
        init(title: String) where Trailing == Leader { self.init(title: title) { Leader() } }
        var body: some View {
            HStack(spacing: px * Space.header) {
                PixelText(title.uppercased(), face: .small, color: theme.amber).fixedSize()
                trailing
            }
        }
    }

    /// A part's dotted line to the edge, a pixel high.
    private struct Leader: View {
        @Environment(\.px) private var px
        var body: some View { DottedLeader().frame(height: px) }
    }

    // The words (the wireframe's, signed off 13 Dec 2026; Controls Simon's, 13 Dec; the last line
    // through the copy editor).
    static let title = "Settings"
    /// Its icon, the play screen's cog's: before its tabs where they are its title.
    static let icon = "gear"
    static let optionsWord = "Options"
    static let controlsWord = "Controls"
    static let soundWord = "Sound"
    static let screenWord = "Screen"
    static let noVoicesLine = "No voices in this game: Speech is off, and its words always show."
    static let nextStartLine = "A change to Subtitles shows the next time this game starts."
    static let noSubtitlesLine = "No subtitles in this copy: its lines are only spoken, so keep Speech on."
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
             verticalSpacing: px * Self.rowGap(size)) { content }
    }

    /// The space between two rows, beside or stacked (SettingColumn): the same either way.
    static func rowGap(_ size: SettingSize) -> CGFloat { size == .big ? Space.tight : Space.screen }
}

/// The rows' size: a phone's small type; Setup's card's reading type (`large`); the Adventure Deck's,
/// the steps stretched across (`big`).
enum SettingSize { case small, large, big }

/// A setting's name in the rows' first column: wrapped to `Space.settingLabel` (a long name, Behind
/// the game, on two lines), dimmed with its control. Drawn only by SettingLine, which places it.
private struct SettingName: View {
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

/// One arrangement for a column of settings (Simon, 14 and 29 Dec 2026; docs/STYLE.md, "Settings"):
/// every name beside its control (SettingRows), or every name over its control; names and controls
/// share one left edge either way. `stacked` says which (the in-game Settings: the screen's, the same
/// for every section, InGameSettings.namesOver); nil, whichever fits the column's width (Setup's one
/// column). `rows` builds the column's lines (SettingLine) for the arrangement it's given; anything
/// else in it (a note) runs across.
struct SettingColumn<Content: View>: View {
    @Environment(\.px) private var px
    let size: SettingSize
    var stacked: Bool? = nil
    /// Stacked, the space between lines where it isn't the rows' own (Setup's card, its notes
    /// close under their rows).
    var stackedGap: CGFloat? = nil
    @ViewBuilder let rows: (Bool) -> Content

    var body: some View {
        if let stacked {
            arranged(stacked)
        } else {
            ViewThatFits(in: .horizontal) { arranged(false); arranged(true) }
        }
    }

    @ViewBuilder private func arranged(_ over: Bool) -> some View {
        if over {
            VStack(alignment: .leading, spacing: px * (stackedGap ?? SettingRows<EmptyView>.rowGap(size))) { rows(true) }
        } else {
            SettingRows(size: size) { rows(false) }
        }
    }
}

/// One setting, the one component that draws a setting (docs/STYLE.md, "Settings"): its name, its
/// control, then what it does (`line`, where it has one), in that order. `stacked` (SettingColumn decides,
/// for the whole column): the name over its control and the line under it. Beside: a row of
/// SettingRows' grid, the name in the first column, the line under the control in the second.
struct SettingLine<Control: View, Line: View>: View {
    @Environment(\.px) private var px
    let word: String
    let size: SettingSize
    var enabled = true
    var stacked = false
    let control: Control
    let line: Line

    init(_ word: String, size: SettingSize, enabled: Bool = true, stacked: Bool,
         @ViewBuilder control: () -> Control, @ViewBuilder line: () -> Line) {
        self.word = word; self.size = size; self.enabled = enabled; self.stacked = stacked
        self.control = control(); self.line = line()
    }
    init(_ word: String, size: SettingSize, enabled: Bool = true, stacked: Bool, @ViewBuilder control: () -> Control) where Line == EmptyView {
        self.init(word, size: size, enabled: enabled, stacked: stacked, control: control) { EmptyView() }
    }

    private var name: SettingName { SettingName(word, size: size, enabled: enabled, stacked: stacked) }

    var body: some View {
        if stacked {
            VStack(alignment: .leading, spacing: px * Space.tight) { name; control; line }
        } else {
            GridRow { name; control }
            if Line.self != EmptyView.self {
                GridRow { Color.clear.gridCellUnsizedAxes([.horizontal, .vertical]); line }
            }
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
        SettingLine(word, size: size, enabled: enabled, stacked: stacked) {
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
    /// Dimmed, it shows what the game does: On in a game without voices (its words always show), Off
    /// in a copy whose voices have no subtitles.
    var dimmedOff = false
    var big = false
    var apply: () -> Void = {}

    var body: some View {
        PixelSteps.pair(low: SoundRows.offWord, high: Self.onWord,
                   on: Binding(get: { enabled ? (on ? 1 : 0) : (dimmedOff ? 0 : 1) }, set: { on = $0 == 1; apply() }),
                   enabled: enabled, big: big)
            .accessibilityLabel(Self.title)
    }

    // The words.
    static let title = "Subtitles"
    static let onWord = "On"
}

/// Scanlines' control (ScanlinesSetting): Off | Game | Everywhere, Subtitles' words in a row with a
/// third between (`PixelSteps.choice`). CRTOverlay and UIScanlines read the same setting, so the
/// running game and the app round it show a change at once.
struct ScanlinesSteps: View {
    @AppStorage(ScanlinesSetting.key) private var reach = ScanlinesSetting.standard
    var big = false

    var body: some View {
        PixelSteps.choice([SoundRows.offWord, Self.gameWord, Self.everywhereWord], pick: $reach, big: big)
            .accessibilityLabel(Self.title)
    }

    // The words (through the copy editor, 14 Dec 2026).
    static let title = "Scanlines"
    static let gameWord = "Game"
    static let everywhereWord = "Everywhere"
}

/// Hold action's control (HoldAction): Right-click | Left hold for this game alone, Subtitles' kind of
/// pair. TouchLayer reads the same setting as the next touch lands, and the guide under it follows.
struct HoldActionSteps: View {
    @AppStorage private var left: Bool
    var big = false
    init(game: String, big: Bool = false) { _left = Self.stored(game); self.big = big }
    /// This game's Hold action as a view watches it (the switch, its line, the guide's rows): true for Left hold.
    static func stored(_ game: String) -> AppStorage<Bool> {
        AppStorage(wrappedValue: HoldAction.setting.standard(game), HoldAction.setting.key(game))
    }

    var body: some View {
        PixelSteps.pair(low: Self.rightWord, high: Self.leftWord, on: Binding(get: { left ? 1 : 0 }, set: { left = $0 == 1 }), big: big)
            .accessibilityLabel(Self.title)
    }

    /// What hold and tap then hold do now, in a line (under the switch).
    struct Line: View {
        @Environment(\.theme) private var theme
        @AppStorage private var left: Bool
        init(game: String) { _left = HoldActionSteps.stored(game) }
        var body: some View {
            PixelText(left ? HoldActionSteps.leftLine : HoldActionSteps.rightLine, face: .small, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    /// What a hold does, in a few words: the Adventure Deck's first-use line (DeckSurface). At Left
    /// hold two fingers stay unsaid there (no room on one line); the Settings line says them.
    static func holdShort(left: Bool) -> String { left ? leftHoldShort : rightHoldShort }

    // The words: every word on what a hold does lives here (Simon's own, 29 Dec 2026; the deck's
    // Left hold and Setup's note through the copy editor, 29 Dec 2026; two fingers', 1.10.0,
    // too, added to Simon's lines).
    static let title = "Hold action"
    static let rightWord = "Right-click"
    static let leftWord = "Left hold"
    static let rightHold = "Hold to right-click"
    /// Two fingers (TwoTap): the right button at either Hold action.
    static let twoFinger = "Two fingers at once are always the right button, at the pointer."
    static let rightLine = "\(rightHold). Tap, then hold to keep the left button down. \(twoFinger)"
    static let leftLine = "Hold to keep the left button down. Tap, then hold to right-click. \(twoFinger)"
    static let rightHoldShort = "Hold or two-finger tap to right-click"
    static let leftHoldShort = "Hold to keep the button down"
    /// Setup's (While you play), under both ways to play: true for every game, whichever it starts at.
    static let setupNote = "In most games, a hold right-clicks and tap, then hold keeps the left button down. Each game's Hold action, in that game's own Settings, can swap the two. \(twoFinger) The Hold action never changes them."
}

/// Controls' control (ControlsSetting): Direct Touch | Trackpad, Subtitles' kind of pair. TouchLayer
/// reads the same setting, so the next touch plays the new way.
struct ControlsSteps: View {
    @AppStorage(ControlsSetting.key) private var mode = ControlsSetting.trackpad
    var big = false

    var body: some View {
        PixelSteps.pair(low: Self.directWord, high: Self.trackpadWord,
                        on: Binding(get: { ControlsSetting.place(mode) }, set: { mode = ControlsSetting.mode(at: $0) }), big: big)
            .accessibilityLabel(Self.title)
    }

    /// What the chosen way does, in a line (the in-game Settings' Controls tab, under the switch),
    /// without its hold: the game's Hold action, the next setting, says what hold does there.
    struct Line: View {
        @Environment(\.theme) private var theme
        @AppStorage(ControlsSetting.key) private var mode = ControlsSetting.trackpad
        var body: some View {
            PixelText(ControlsSteps.ways(mode), face: .small, color: theme.muted)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    /// A way's line, without its hold (HoldActionSteps says what a hold does).
    static func ways(_ mode: Int) -> String { mode == ControlsSetting.direct ? directWays : trackpadWays }

    // The words (through the copy editor, 25 Dec 2026; the name, Simon's, 29 Dec 2026: "Controls" is the tab's).
    static let title = "Control style"
    static let trackpadWord = "Trackpad"
    static let directWord = "Direct Touch"
    static let trackpadWays = "Slide anywhere to move the pointer. Tap to click where it is."
    static let directWays = "Tap to interact. Slide to explore."
}
