// Android: components/ManualReader.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import SwiftUI

/// A game's manual: the PDF it came with, and the name it's shown under.
struct Manual: Identifiable {
    let url: URL
    let title: String
    /// The game it belongs to, whose place in it is remembered (nil: a dev PDF, never remembered).
    var gameID: String? = nil
    var id: URL { url }

    /// The booklet page last read (from 0; a spread's halves are two, ManualPlan): per game, with
    /// the app's other small per-game settings, never in saves.
    static let pageKey = "manual.at."
    /// Until the reader read spreads (28 Dec 2026) the place was a PDF page: read once, as that
    /// sheet's first page, then forgotten.
    static let legacyPageKey = "manual.page."

    /// Where to open in `plan`: the place last read, kept inside the booklet (`-manual-page <n>`,
    /// DEBUG: booklet page n, from 1).
    func start(in plan: ManualPlan) -> Int {
        #if DEBUG
        if let n = DevArgs.value("-manual-page").flatMap(Int.init) { return plan.clamped(n - 1) }
        #endif
        guard let gameID else { return 0 }
        let d = UserDefaults.standard
        if let legacy = d.object(forKey: Self.legacyPageKey + gameID) as? Int {
            d.removeObject(forKey: Self.legacyPageKey + gameID)
            if d.object(forKey: Self.pageKey + gameID) == nil { d.set(plan.page(ofSheet: legacy), forKey: Self.pageKey + gameID) }
        }
        return plan.clamped(d.integer(forKey: Self.pageKey + gameID))
    }

    /// The booklet page now showing first, remembered.
    func read(_ page: Int) {
        if let gameID { UserDefaults.standard.set(page, forKey: Self.pageKey + gameID) }
    }

    /// Its booklet pages, counted once (the game page's row says how many, as the reader counts
    /// them: a spread is two); nil if the PDF can't be read.
    var pageCount: Int? {
        if let n = Self.counts[url] { return n }
        let n = CGPDFDocument(url as CFURL).flatMap(ManualPlan.of)?.pages.count
        Self.counts[url] = n
        return n
    }
    nonisolated(unsafe) private static var counts: [URL: Int?] = [:]
    /// A file at this place was replaced or removed (Manuals): its pages are counted again.
    static func reread(_ url: URL) { counts[url] = nil }

    /// The file is a PDF by its first bytes (`%PDF-`): the one check of what arrived, ours (Manuals)
    /// and GOG's (GOGAccount.fileManual) alike.
    nonisolated static func isPDF(_ url: URL) -> Bool {
        guard let h = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? h.close() }
        return (try? h.read(upToCount: 5)) == Data("%PDF-".utf8)
    }

    /// Our own collection's manual of a game, as the game list names it (`Game.manual`, from
    /// content/manuals.json): `v` its content hash (a new one replaces the phone's copy), its size
    /// in bytes and pages, both checked when it arrives (Manuals).
    struct Listing: Codable, Hashable { let v: String; let size: Int64; let pages: Int }

    /// Where a game's manual is, if it has one: the one check every way in asks (the game's page,
    /// the pause menu). Never for a game whose files aren't on the device. Our collection's first
    /// (Documents/Manuals/<id>.pdf, Manuals), then its folder's Manual.pdf (GOG's, fetched or in its
    /// download, or the one its own files brought).
    static func url(for game: Game) -> URL? {
        let fm = FileManager.default, folder = Paths.game(for: game)
        guard fm.fileExists(atPath: folder.path) else { return nil }
        return [Manuals.file(game.id), folder.appendingPathComponent(Trim.manualName)]
            .first { fm.fileExists(atPath: $0.path) }
    }

    /// The game's manual, under its name; nil when it has none (then nothing offers one).
    static func of(_ game: Game) -> Manual? { url(for: game).map { Manual(url: $0, title: game.title, gameID: game.id) } }

    /// `-manual <path-or-game>` (DEBUG): a game's id is its manual (`of`); anything else a PDF, a
    /// full path as it is, a bare name in Documents.
    #if DEBUG
    static func dev(_ arg: String) -> Manual? {
        if let game = Catalog.game(arg) { return of(game) }
        let url = arg.hasPrefix("/") ? URL(fileURLWithPath: arg) : Paths.documents.appendingPathComponent(arg)
        return Manual(url: url, title: url.deletingPathExtension().lastPathComponent)
    }
    #endif
}

/// The manual reader (24 Dec 2026): the booklet in the middle (ManualBook, the pixel law's
/// named exception) and pixel chrome round it: a bar with the game's name, the page, arrows, the
/// pages to jump to, and the ✕. Full screen, landscape on a phone (the booklet open, two pages),
/// any way on a big screen (upright, one page at a time).
struct ManualReader: View {
    @Environment(\.theme) private var theme
    /// The reader, full screen in a controller of its own (so the window's pixel and lines are its
    /// own): landscape on a phone as play is (the booklet open at a spread), a big screen any way.
    /// From the shelf (a game's page) it is presented as play is; from the pause menu (`overPlay`)
    /// over the paused game, which waits under it with its menu up, and closing goes back there.
    static func open(_ manual: Manual, overPlay: Bool = false) {
        guard overPlay else { Orientation.present(page(manual) { Orientation.dismissPlay() }); return }
        let host = PlayHostController(rootView: page(manual) { closeOverPlay() })
        // Over the game, never in its place: the play screen stays in the window, paused, its menu up.
        host.modalPresentationStyle = .overFullScreen
        host.view.backgroundColor = UIColor(Theme.app.ink)
        overPlayHost = host
        Orientation.top?.present(host, animated: false)
    }

    /// The reader over a paused game, closed (its ✕; `-steps-live`'s `manual:close`).
    static func closeOverPlay() {
        overPlayHost?.dismiss(animated: false)
        overPlayHost = nil
    }
    private static weak var overPlayHost: UIViewController?

    private static func page(_ manual: Manual, close: @escaping () -> Void) -> some View {
        ManualReader(manual: manual, close: close)
            #if DEBUG
            .modifier(ManualSidewaysRig())
            #endif
            .pixelGrid(play: true)
    }

    let manual: Manual
    let close: () -> Void
    @State private var pages: ManualPages?
    @State private var tried = false
    @State private var showing: ClosedRange<Int> = 0...0
    @State private var zoomed = false
    @State private var contents = false
    @State private var link = ManualLink()

    var body: some View {
        ZStack {
            theme.ink.ignoresSafeArea()
            PixelVStack(spacing: 0) {
                bar
                if let pages {
                    ManualBook(pages: pages, link: link, onPage: { showing = $0; manual.read($0.lowerBound) },
                               onZoom: { zoomed = $0 }, start: manual.start(in: pages.plan))
                        .ownScanlines()
                        .ignoresSafeArea(edges: [.bottom, .horizontal])
                } else {
                    PixelSpacer()
                    if tried { PixelText(ManualWords.wontOpen, color: theme.muted) }
                    PixelSpacer()
                }
            }
            if contents, let pages {
                ManualContents(pages: pages, showing: showing, pick: { i in contents = false; link.booklet?.open(i) },
                               close: { contents = false })
            }
        }
        .task {
            guard pages == nil else { return }
            let url = manual.url
            pages = await Task.detached { ManualPages(url: url) }.value
            tried = true
            #if DEBUG
            await tour()
            #endif
        }
    }

    /// The bar: the game's name, then the page and its arrows, the pages, and the ✕ (which, over a
    /// page opened in the zoom, puts the page back first).
    private var bar: some View {
        PixelHStack(spacing: Space.gap) {
            PixelText(manual.title.uppercased(), face: .display, color: theme.cream)
                .lineLimit(1)
                .truncationMode(.tail)
            PixelSpacer(Space.screen)
            if let pages {
                PixelButton("", icon: "chevron-left", style: .ghost) { link.booklet?.turn(-1) }
                    .disabled(zoomed || showing.lowerBound == 0)
                PixelText(ManualWords.page(showing, of: pages.count), color: theme.muted)
                    .monospacedDigit()
                    .fixedSize()
                PixelButton("", icon: "chevron-right", style: .ghost) { link.booklet?.turn(1) }
                    .disabled(zoomed || showing.upperBound >= pages.count - 1)
                PixelButton(ManualWords.pages, icon: "book", style: .secondary) { contents = true }
                    .disabled(zoomed)
                    .pad(.leading, Space.gap)
            }
            CloseButton(outside: false) {
                if zoomed { link.booklet?.closeZoom() } else { close() }
            }
        }
        .pad(.horizontal, Space.screen)
        .pad(.vertical, Space.tight)
        .background {
            ZStack(alignment: .bottom) { theme.panel; PixelRule(theme.edgeDark) }.ignoresSafeArea(edges: [.top, .horizontal])
        }
        .uiScanlines()
    }
}

#if DEBUG
extension ManualReader {
    /// `-manual-tour` (with `-manual`): the booklet shown off for a recording, no hands (agents never
    /// drive the screen): four turns on, a page opened in the zoom and put back, one turn back.
    /// `-manual-contents`: the pages sheet open. `-manual-sideways`: ManualSidewaysRig.
    /// `-manual-page <n>`: opened at booklet page n (Manual.start).
    func tour() async {
        if DevArgs.has("-manual-contents") { try? await Task.sleep(for: .seconds(1)); contents = true }
        guard DevArgs.has("-manual-tour") else { return }
        func wait(_ s: Double) async { try? await Task.sleep(for: .seconds(s)) }
        await wait(2.5)
        for _ in 0..<4 { link.booklet?.turn(1); await wait(1.8) }
        link.booklet?.showZoom(); await wait(3)
        link.booklet?.closeZoom(); await wait(1.5)
        link.booklet?.turn(-1); await wait(1.8)
        link.booklet?.turn(1)
    }
}

/// `-manual-sideways` (with `-manual`): the reader drawn on its side in the window, as a big screen
/// held sideways would show it, for a headless Simulator, which can't be turned without its window
/// and refuses an iPad app's own request to turn (the recording is turned back afterwards).
struct ManualSidewaysRig: ViewModifier {
    /// An iPad's status bar, in points (the window's insets read nothing once the rig ignores them).
    static let statusBar: CGFloat = 24
    func body(content: Content) -> some View {
        if DevArgs.has("-manual-sideways") {
            GeometryReader { g in
                // The upright status bar stays where it was, now down the reader's right side: kept clear.
                content
                    .padding(.trailing, Self.statusBar)
                    .frame(width: g.size.height, height: g.size.width)
                    .rotationEffect(.degrees(-90))
                    .position(x: g.size.width / 2, y: g.size.height / 2)
            }
            .ignoresSafeArea()
        } else {
            content
        }
    }
}
#endif

/// The reader's words: labels only.
enum ManualWords {
    static let pages = "Pages"
    /// The way in, on a game's page and in the pause menu (the copy editor, 24 Dec 2026: one name in both).
    static let open = "The manual"
    /// The game page's row: "The manual · 36 pages", like Rewind's; the name alone if the count can't be read.
    static func row(_ pages: Int?) -> String {
        guard let pages else { return open }
        return open + " · \(pages) " + (pages == 1 ? "page" : "pages")
    }
    static let wontOpen = "We can't open this manual."
    /// "12 / 32" upright, "12–13 / 32" open at a spread.
    static func page(_ showing: ClosedRange<Int>, of count: Int) -> String {
        let a = showing.lowerBound + 1, b = showing.upperBound + 1
        return (a == b ? "\(a)" : "\(a)–\(b)") + " / \(count)"
    }
}

/// Every page small, to jump to: a scrolling sheet (Overlay law), the pages showing outlined in gold.
struct ManualContents: View {
    @Environment(\.px) private var px
    @Environment(\.theme) private var theme
    let pages: ManualPages
    let showing: ClosedRange<Int>
    let pick: (Int) -> Void
    let close: () -> Void
    /// A page's picture in the sheet, in UI pixels across.
    static let thumb: CGFloat = 40

    var body: some View {
        Overlay {
            PixelDialog(title: ManualWords.pages, width: Space.sheet, kind: .sheet, close: close) {
                PixelColumns(minimum: Self.thumb, spacing: Space.panel, rowSpacing: Space.panel) {
                    ForEach(0..<pages.count, id: \.self) { i in
                        Button { Sfx.play(.page); pick(i) } label: {
                            PixelVStack(spacing: Space.tight) {
                                ManualThumb(pages: pages, index: i)
                                    .frame(width: px * Self.thumb, height: px * Self.thumb / pages.aspect)
                                    .overlay { Rectangle().stroke(showing.contains(i) ? theme.amber : theme.edgeDark, lineWidth: px) }
                                PixelText("\(i + 1)", face: .small, color: showing.contains(i) ? theme.amber : theme.muted)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }
}

/// One page, small (rendered off the main thread, on its paper).
private struct ManualThumb: View {
    @Environment(\.px) private var px
    @Environment(\.displayScale) private var displayScale
    let pages: ManualPages
    let index: Int
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color(Paper.tone)
            if let image { Image(uiImage: image).resizable() }
        }
        .task {
            let w = (px * ManualContents.thumb * displayScale).rounded()
            let size = CGSize(width: w, height: (w / pages.aspect).rounded())
            if let hit = pages.cached(index, pixels: size) { image = hit; return }
            pages.load(index, pixels: size) { image = $0 }
        }
    }
}
