// Android: components/ProgressLine.kt (SaveStoryLines so far) (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A save as a moment in the story (12 Nov 2026): every save, rewind
/// point and Continue shows one.
///
///     MONKEY ISLAND 2                        34% COMPLETE
///     Part I: The Largo Embargo · Woodtick
///     You've met Largo LaGrande and begun gathering what you need ...
///     Saved 1d ago · 2h 14m into the game        REWIND TO HERE
///
/// The % is the walkthrough's steps done over the path's; the line is the
/// latest done step's `done_line` (or "Latest: <its title>" from a book
/// without lines). A game with no walkthrough shows the place, if the game
/// names it, and the times. Everything comes from the save's own journal
/// (SaveStory), so it tells the story as it was when the save was made.
struct SaveCard: View {
    @Environment(\.theme) private var theme
    let save: SaveSlot
    /// What heads it: the game's name where it is the subject (Rewind), or the
    /// save's kind among a game's saves (its page).
    let heading: String
    var headingIsGame = false
    /// The scene, on the game's page (Rewind shows its strip of scenes above).
    var picture: UIImage? = nil
    var showsPicture = false
    /// The save's % (off where the page already shows the game's progress above it).
    var showsPercent = true
    /// "Saved 1d ago · …" (off on the game page's last moment: LAST PLAYED is just above).
    var showsWhen = true
    var action: (() -> Void)? = nil

    private var story: SaveStory? { save.story }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.row) {
            PixelHStack(alignment: .top, spacing: Space.gap) {
                if showsPicture { SaveThumb(image: picture, icon: SaveFiles.icon(save.kind)) }
                PixelVStack(alignment: .leading, spacing: Space.tight) {
                    PixelHStack(alignment: .top, spacing: Space.gap) {
                        PixelText(headingIsGame ? heading.uppercased() : heading,
                                  face: headingIsGame ? .display : .small,
                                  color: headingIsGame ? theme.cream : theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer()
                        // One measure everywhere (Format.percent): the save's own (weighted)
                        // progress, as the game page and Home show it; only for walkthrough games, never 0%.
                        if showsPercent, story?.walkthrough == true, save.progressPercent > 0 {
                            PixelText("\(save.progressPercent)% COMPLETE", face: .small, color: theme.cyan).fixedSize()
                        }
                    }
                    if let place = story?.placeLine {
                        PixelText(place, face: .small, color: theme.cyan).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            if let line = story?.line {
                PixelText(line, color: theme.cream).fixedSize(horizontal: false, vertical: true)
            }
            if showsWhen || action != nil { PixelHStack(spacing: Space.gap) {
                if showsWhen { PixelText(SaveCard.when(save), face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true) }
                Spacer()
                if let action {
                    PixelButton("Rewind to here", style: .secondary, action: action)
                        .accessibilityLabel("Rewind to here, load this save")
                }
            } }
        }
    }

    /// "Saved 1d ago · 2h 14m into the game".
    static func when(_ save: SaveSlot) -> String {
        let saved = "Saved \(Format.date(save.date))"
        return save.playTime > 0 ? "\(saved) · \(Format.intoGame(save.playTime))" : saved
    }
}

/// Home's Continue card, where room is short: where the save Continue loads
/// left you, and its story line.
struct SaveStoryLines: View {
    @Environment(\.theme) private var theme
    let save: SaveSlot?
    var compact = false
    /// The story paragraph: the game's page and Rewind show it; Home is a launcher, the place is enough (12 Nov 2026).
    var showsLine = true

    var body: some View {
        if let story = save?.story {
            PixelVStack(alignment: .leading, spacing: Space.tight) {
                if let place = story.placeLine {
                    PixelText(place, face: .small, color: theme.cyan)
                        .lineLimit(compact ? 1 : nil)
                        .fixedSize(horizontal: false, vertical: !compact)
                }
                if !compact, showsLine, let line = story.line {
                    PixelText(line, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
}
