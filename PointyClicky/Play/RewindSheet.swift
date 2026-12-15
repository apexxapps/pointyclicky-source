// Android: play/RewindSheet.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// Rewind in play: the board (RewindBoard) as a sheet over the paused game, as tall as its
/// content, NOW the game's frame as it paused (`now`); purple, as everything in a game. On a
/// phone (always on its side in play) the card stands beside the picture; on a big screen as its
/// layout says. Before it loads a moment, where you are is saved as a kept moment (the seam,
/// PlaySession.keepPlace); a game that won't save then (a cutscene) isn't rewound. Its ✕ goes
/// `back` to the pause menu (docs/ipad/wireframes, frames 13 and 22). Upright over the Adventure
/// Deck (`upstairs`) it is a dialog like the pause menu's, in the game's half: the title bar
/// says Rewind, the count and the ✕; the board as a phone's sheet, its picture column as wide as
/// the half leaves beside a readable card (`Wide.rewindCardLeast`), the timeline scrolling.
/// The very beginning (`startAgain`, where there is a save to come back from): where you are is
/// autosaved first, so the place Start a new game keeps is this one, then Start again's confirm.
struct RewindSheet: View {
    @Environment(\.theme) private var theme
    @Environment(Library.self) private var library
    let game: Game
    let session: PlaySession
    var onLoaded: () -> Void = {}
    /// A big screen's play (PlayStage.bigScreen): the board as its layout arranges it.
    var big = false
    var now: UIImage? = nil
    /// The pause menu's Save this moment, offered on the board while there's nothing to rewind to
    /// (nil where the game saves only from its own menu).
    var saveMoment: (() async -> Void)? = nil
    var back: () -> Void = {}
    /// Upright over the Adventure Deck: a dialog in the game's half (PlayView.upstairs).
    var upstairs = false
    /// Where you are is saved: ask Start again's confirm (PlayView). nil, no very beginning.
    var startAgain: (() -> Void)? = nil
    let close: () -> Void

    @State private var busy = false
    @State private var refused: String?
    @State private var outcome = Outcome()

    /// Oldest first, so the newest sits at the right, where the strip opens.
    private var moments: [SaveSlot] { library.moments(for: game).reversed() }

    var body: some View {
        // Nothing leaves the sheet while a rewind is under way: its answer lands here.
        Overlay {
            if upstairs { dialog } else {
                PanelScroll(alignment: .center) {
                    board(beside: big ? nil : true) {
                        PixelText(RewindPage.count(moments.count), face: .small, color: theme.muted).fixedSize()
                            .smallOnBarCentre()
                        CloseButton(action: leave).disabled(busy)
                    }
                }
            }
        }
        .transition(.opacity)
        .sensoryFeedback(trigger: outcome) { _, o in o.ok ? .success : .error }
    }

    private func leave() { if !busy { back() } }

    /// Upright: the board in a dialog sized to the game's half (RewindDialog).
    private var dialog: some View {
        RewindDialog(count: moments.count, close: leave) { beside, column in
            board(beside: beside, heading: false, column: column) { EmptyView() }
        }
    }

    /// The board, once for the sheet and the dialog: only where it stands and what trails its heading differ.
    private func board<T: View>(beside: Bool?, heading: Bool = true, column: CGFloat = Wide.rewindPicturePhone,
                                @ViewBuilder trailing: () -> T) -> some View {
        RewindBoard(moments: moments, now: now ?? library.continueSave(for: game).flatMap(library.picture), busy: busy,
                    saveMoment: saveMoment.map { save in { Task { await save() } } },
                    refused: refused, beside: beside, heading: heading, pictureColumn: column,
                    beginning: startAgain.map { ask in { Task { await keepForStart(then: ask) } } }, trailing: trailing) { s in
            Task { await rewind(to: s) }
        }
    }

    private static let wontOpen = "That save wouldn't open. Your saves are untouched."

    /// The very beginning: where you are saved first, as an autosave (the newest save, which Start a
    /// new game keeps as a kept moment: Library.startNewGame), then the confirm asked.
    private func keepForStart(then ask: () -> Void) async {
        busy = true; refused = nil
        let result = await session.running { await session.save(.auto, wait: 10, library: library) }
        busy = false
        if case .saved = result { ask() } else { outcome.report(false); refused = RewindWords.cantStartAgain }
    }

    /// Where you are saved first (never lost to a rewind), then the moment loaded.
    private func rewind(to s: SaveSlot) async {
        busy = true; refused = nil
        let result = await session.rewind(to: s.slot, library: library)
        busy = false
        switch result {
        case .rewound: outcome.report(true); onLoaded(); close()
        case .notCalm: outcome.report(false); refused = RewindWords.cantKeep
        case .noRoom: outcome.report(false); refused = RewindWords.noRoom
        case .sceneHolds: outcome.report(false); refused = RewindWords.sceneHolds
        case .failed: outcome.report(false); refused = Self.wontOpen
        }
    }
}
