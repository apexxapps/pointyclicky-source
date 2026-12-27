// Android: components/MT32Panel.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI
import UniformTypeIdentifiers

/// Setup › MT-32 sound (12 Nov 2026): what the MT-32 is, one button
/// that takes anything (files, a folder, a zip), and two boxes that show what
/// was kept: "Control: CM-32L 1.02", "Sounds: CM-32L", each ticked, a well
/// while empty. The tick when both are in. With the private collection
/// unlocked, both can come from us. When installed games hold a better pair
/// (a "Not now" on the harvest's offer, say), a line names the game and
/// "Use them for every game" does what the offer's Keep does. The choosing
/// is MT32's.
struct MT32Panel: View {
    @Environment(\.theme) private var theme
    /// Removing a file asks first; Setup shows the dialog.
    let askRemove: (MT32.Slot) -> Void
    @State private var picking = false
    @State private var said: (text: String, bad: Bool)?
    private var mt32: MT32 { MT32.shared }
    private var harvest: MT32Harvest { MT32Harvest.shared }

    var body: some View {
        PixelVStack(alignment: .leading, spacing: Space.header) {
            SectionHeader(title: "MT-32 sound")
            PixelText("Many classic soundtracks were written for the Roland MT-32, a sound module of the day, and the games still carry that version of their music. PointyClicky plays it in every game that has one, with two files from an MT-32 or CM-32L you own: its control file and its sound file.",
                      color: theme.muted).fixedSize(horizontal: false, vertical: true)
            // The private collection's own pair first, above the do-it-yourself route (12 Nov 2026).
            if Extras.shared.unlocked, !mt32.ready {
                PixelButton(mt32.busy ? "Downloading…" : "From Si's private collection",
                            icon: "download", style: .download, fullWidth: true, caps: true) {
                    guard !mt32.busy else { return }
                    said = nil
                    Task { report(await mt32.downloadFromPrivateCollection()) }
                }
            }
            // Files the games came with that beat Setup's: the offer's Keep, here too.
            if let found = harvest.inGames, !mt32.goldStandard {
                PixelText(found.setupLine, color: theme.cream).fixedSize(horizontal: false, vertical: true)
                PixelButton(mt32.busy ? "Adding…" : "Use them for every game", icon: "plus", style: .secondary, fullWidth: true) {
                    guard !mt32.busy else { return }
                    said = nil
                    Task { await harvest.useInGames() }
                }
            }
            PixelButton(mt32.busy ? "Looking…" : "Add MT-32 files", icon: "folder", style: .secondary, fullWidth: true) {
                guard !mt32.busy else { return }
                said = nil; picking = true
            }
            PixelText("Pick the files, a folder or a zip: PointyClicky finds the right two and keeps only those.",
                      face: .small, color: theme.muted).fixedSize(horizontal: false, vertical: true)
            box(.control)
            box(.pcm)
            if mt32.ready {
                let best = mt32.goldStandard
                PixelHStack(alignment: .top, spacing: Space.gap) {
                    QualityMark(best: best)
                    PixelText(best ? "The best MT-32 sound there is, on for every game that uses it."
                                   : "MT-32 sound is on for every game that uses it.", color: theme.cream)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if !best {
                    PixelText("A CM-32L pair (control 1.02) would be the gold standard.", face: .small, color: theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            } else if let missing = mt32.missing {
                PixelText(missing, face: .small, color: theme.cream).fixedSize(horizontal: false, vertical: true)
            }
            if let said {
                PixelText(said.text, face: .small, color: said.bad ? theme.red : theme.muted).fixedSize(horizontal: false, vertical: true)
            }
        }
        // What the installed games hold, looked at again whenever Setup's pair changes.
        .task(id: (mt32.control?.sha1 ?? "-") + "|" + (mt32.pcm?.sha1 ?? "-")) { await harvest.refresh() }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.item, .folder, .zip], allowsMultipleSelection: true) { result in
            guard case .success(let urls) = result, !urls.isEmpty else { return }
            Task { report(await mt32.add(urls)) }
        }
    }

    private func report(_ outcome: MT32.Outcome) {
        if let problem = outcome.problem { said = (problem, true); Sfx.play(.error); return }
        if case .found(let better) = outcome {
            said = better ? nil : ("Nothing better than the files already here.", false)
            Sfx.play(better ? .confirm : .tap)
        }
    }

    /// One kept file: what it is and a tick, or a well while there's none.
    /// Tap to pick again (a better file replaces it); the bin removes it.
    private func box(_ slot: MT32.Slot) -> some View {
        let rom = mt32.rom(slot)
        let label = slot.label
        // The button is the whole box but the bin: its pad inside the touch, a row of at least 44 points (tapRow).
        return PixelHStack(spacing: 0) {
            Button {
                guard !mt32.busy else { return }
                Sfx.play(.tap); said = nil; picking = true
            } label: {
                PixelHStack(spacing: Space.gap) {
                    PixelText(rom.map { "\(label): \($0.name)" } ?? "\(label): not yet", color: rom == nil ? theme.muted : theme.cream)
                    if rom != nil { QualityMark(best: false) }   // the files: valid; the star is the pair's, on the line below
                    Spacer()
                }
                .pad(Space.row)
                .tapRow()
            }
            .buttonStyle(.plain)
            .accessibilityLabel(rom.map { "\(label): \($0.name), in place" } ?? "\(label): not yet. Add MT-32 files")
            if rom != nil {
                PixelButton("", icon: "trash", style: .destructive) { askRemove(slot) }
                    .accessibilityLabel("Remove the \(slot.file)")
                    .pad(.vertical, Space.row)
                    .pad(.trailing, Space.row)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        // Empty, a well to fill; filled, raised like everything else that's in place.
        .pixelPanel(fill: rom == nil ? theme.edgeDark : theme.raised, pressed: rom == nil)
    }
}
